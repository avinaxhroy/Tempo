/**
 * Background Service Worker for Tempo Stats.
 * Receives media state from content scripts, drives PlaybackTracker,
 * manages sync alarms, handles popup requests, and persists state across hibernation.
 */

import type { RawMediaState, NowPlaying, Play, Settings, TabTrackState, YoutubeChannelSuggestion, PhoneSocketMessage, PairingInfo, ProbeResult, DiscoverySessionState } from '../shared/types';
import { MessageType, TrackEventType, DEFAULT_SETTINGS, SocketState } from '../shared/types';
import { PlaybackTracker } from './tracker';
import { shouldTrack, extractSiteHost, getSourceApp, getSourceAppHost, isPlainYouTubeHost } from './site-detect';
import { normalize, cleanTitle, cleanArtist, parseYoutubeVideo } from './normalize';
import * as storage from './storage';
import { syncToPhone, quickHealPhoneAddress, getSyncStatus, initAutoSync, adjustSyncInterval, initHeartbeat, initTokenRefresh, executeHeartbeat, refreshToken, restoreBackoffState, resetSyncState, resetRecoveryCooldown, hasHostPermission, SYNC_ALARM_NAME, RETRY_ALARM_NAME, HEARTBEAT_ALARM_NAME, TOKEN_REFRESH_ALARM_NAME, removeHostPermission } from './sync';
import { getActiveTransport } from './transport';
import { signRequest, validatePingResponse, restoreClockOffset } from '../shared/security';
import { PhoneSocket, RECONNECT_ALARM_NAME, KEEPALIVE_ALARM_NAME, clearStaleAlarms } from './websocket';
import { DiscoveryController, PAIRING_DISCOVERY_ALARM_NAME, probePhoneEndpoint, fetchPhoneBatteryInfo, parsePhoneAddress, connectViaQuickCode, parseQuickConnectCode, hostOriginPattern } from './discovery';
import { DISMISSED_CHANNELS_KEY, DISMISS_TTL_MS, normalizeChannelKey, pruneDismissedRecords } from '../shared/yt-prompt';


const tracker = new PlaybackTracker();

// Per-tab now-playing snapshots for popup display
const tabNowPlaying = new Map<number, NowPlaying>();
const MAX_YT_SUGGESTIONS = 20;
const tabYoutubeSuggestions = new Map<number, YoutubeChannelSuggestion>();

function setTabYoutubeSuggestion(tabId: number, suggestion: YoutubeChannelSuggestion): void {
  if (tabYoutubeSuggestions.has(tabId)) {
    tabYoutubeSuggestions.delete(tabId);
  }
  tabYoutubeSuggestions.set(tabId, suggestion);
  while (tabYoutubeSuggestions.size > MAX_YT_SUGGESTIONS) {
    const oldest = tabYoutubeSuggestions.keys().next().value;
    if (oldest === undefined) break;
    tabYoutubeSuggestions.delete(oldest);
  }
}

// ── YouTube channel-prompt snooze store ─────────────────────────────────────
// Single writer for the 24h "Not now" dismissals shared by the in-page prompt
// and the extension-popup card. In-memory map is authoritative once loaded;
// storage is the cold-start backup. Expiry is checked at read time so stale
// entries never need a sweep.
let ytSnoozeMap = new Map<string, number>();
let _ytSnoozeLoaded = false;
let _ytSnoozePromise: Promise<void> | null = null;

function ytSnoozeGate(): Promise<void> {
  if (_ytSnoozeLoaded) return Promise.resolve();
  if (!_ytSnoozePromise) {
    _ytSnoozePromise = (async () => {
      try {
        const result = await chrome.storage.local.get(DISMISSED_CHANNELS_KEY);
        const { records, changed } = pruneDismissedRecords(result[DISMISSED_CHANNELS_KEY]);
        ytSnoozeMap = new Map(Object.entries(records));
        if (changed) {
          await chrome.storage.local.set({ [DISMISSED_CHANNELS_KEY]: records });
        }
      } catch (err) {
        console.warn('[Tempo] Could not load YouTube channel dismissals:', err);
      } finally {
        _ytSnoozeLoaded = true;
      }
    })();
  }
  return _ytSnoozePromise;
}

function isYtChannelSnoozed(channelKey: string, now: number = Date.now()): boolean {
  const dismissedAt = ytSnoozeMap.get(channelKey);
  if (dismissedAt === undefined) return false;
  if (now - dismissedAt >= DISMISS_TTL_MS) {
    ytSnoozeMap.delete(channelKey);
    return false;
  }
  return true;
}

/** Write the in-memory snooze map back to storage, pruned and capped. */
async function persistYtSnooze(): Promise<void> {
  try {
    const { records } = pruneDismissedRecords(Object.fromEntries(ytSnoozeMap));
    ytSnoozeMap = new Map(Object.entries(records));
    await chrome.storage.local.set({ [DISMISSED_CHANNELS_KEY]: records });
  } catch (err) {
    console.warn('[Tempo] Could not persist YouTube channel dismissals:', err);
  }
}

function deleteYoutubeSuggestionsForChannel(channelKey: string): void {
  for (const [tabId, suggestion] of tabYoutubeSuggestions) {
    if (normalizeChannelKey(suggestion.channel) === channelKey) {
      tabYoutubeSuggestions.delete(tabId);
    }
  }
}

// Per-tab FIFO serialization lock so concurrent updates/stops/removals for a
// single tab never interleave across await boundaries.
const tabLocks = new Map<number, Promise<void>>();
async function withTabLock<T>(tabId: number, fn: () => Promise<T>): Promise<T> {
  const prev = tabLocks.get(tabId) ?? Promise.resolve();
  let release!: () => void;
  const gate = new Promise<void>(r => { release = r; });
  const tail = prev.then(() => gate, () => gate);
  tabLocks.set(tabId, tail);
  await prev.catch(() => {});
  try {
    return await fn();
  } finally {
    release();
    if (tabLocks.get(tabId) === tail) {
      tabLocks.delete(tabId);
    }
  }
}

// WebSocket connection to paired phone
const phoneSocket = new PhoneSocket(
  () => storage.getPairing(),
  (msg: PhoneSocketMessage) => handleSocketMessage(msg),
  (state: SocketState) => {
    if (state === SocketState.Disconnected || state === SocketState.IdleSuspended) {
      lastPushedNowPlayingKey = '';
    }
    chrome.runtime.sendMessage({ type: MessageType.SocketStateChanged, state }).catch(() => {});
  },
  // Policy: phone contact requires pairing AND offline mode being off.
  async () => !!(await storage.getPairing()) && !_settings.offlineMode,
  () => tracker.hasActivePlayback(),
);

let _badgeSuccessUntil = 0;

function flashPairingSuccessBadge(): void {
  _badgeSuccessUntil = Date.now() + 5_000;
  try {
    chrome.action.setBadgeText({ text: '✓' });
    chrome.action.setBadgeBackgroundColor({ color: '#10b981' });
  } catch { /* non-critical */ }
  setTimeout(() => {
    _badgeSuccessUntil = 0;
    scheduleBadgeUpdate();
  }, 5_000);
}

const discoveryController = new DiscoveryController({
  getPairing: () => storage.getPairing(),
  getConnectionHistory: () => storage.getConnectionHistory(),
  canRunNetwork: async () => {
    await ensureSettingsLoaded();
    return !_settings.offlineMode;
  },
  onPairingFound: async (probe: ProbeResult, token: string) => {
    const pairing: PairingInfo = {
      phoneIp: probe.ip,
      phonePort: probe.port,
      authToken: token,
      deviceName: probe.deviceName || 'Phone',
      pairedAt: new Date().toISOString(),
    };
    await removePreviousPairingPermission(pairing);
    await storage.savePairing(pairing);
    await storage.clearConnectionHealth();
    await resetSyncState();
    await storage.recordConnectionSuccess(probe.ip, probe.port, 'discovery');
    for (const altIp of probe.addresses ?? []) {
      if (altIp && altIp !== probe.ip) {
        await storage.recordConnectionSuccess(altIp, probe.port, 'discovery-alt').catch(() => {});
      }
    }
    await storage.recordHealthPing(true);
    await chrome.alarms.clear(RETRY_ALARM_NAME);
    await initAutoSync();
    await initHeartbeat();
    await initTokenRefresh();
    if (!_settings.offlineMode) {
      await phoneSocket.reconnect();
    }
    flashPairingSuccessBadge();
    console.log(`[Tempo] Background pairing completed with ${pairing.deviceName} at ${pairing.phoneIp}:${pairing.phonePort}`);
  },
  onRebuildFound: async (probe: ProbeResult) => {
    const updated = await storage.updatePairing((curr) => {
      if (!curr) return null;
      return {
        ...curr,
        phoneIp: probe.ip,
        phonePort: probe.port,
        deviceName: probe.deviceName || curr.deviceName,
      };
    });
    if (!updated) return;
    await storage.recordConnectionSuccess(probe.ip, probe.port, 'rebuild');
    for (const altIp of probe.addresses ?? []) {
      if (altIp && altIp !== probe.ip) {
        await storage.recordConnectionSuccess(altIp, probe.port, 'rebuild-alt').catch(() => {});
      }
    }
    await storage.recordHealthPing(true);
    resetRecoveryCooldown();
    await chrome.alarms.clear(RETRY_ALARM_NAME);
    if (!_settings.offlineMode) {
      await phoneSocket.reconnect();
      const queueCount = await storage.getQueueCount();
      if (queueCount > 0) {
        void getActiveTransport().sync().then(() => {
          scheduleBadgeUpdate();
          return adjustSyncInterval();
        }).catch(() => {});
      }
    }
    console.log(`[Tempo] Connection rebuilt to ${probe.ip}:${probe.port}`);
  },
  onStateChange: (state: DiscoverySessionState) => {
    chrome.runtime.sendMessage({ type: MessageType.DiscoveryStateChanged, state }).catch(() => {});
  },
});

// Dedup: recent play keys (title|artist → timestamp_utc)
const recentPlayKeys = new Map<string, number>();
const DEDUP_WINDOW_MS = 60_000;

// Now-playing push dedup: push to the phone immediately when the track key
// or playing state changes; unchanged ticks only refresh local activity.
let lastPushedNowPlayingKey = '';

// Memoization for parseYoutubeVideo (pure function of its inputs plus the
// settings epoch — knownArtists can change the parsed result). LRU-capped.
const PARSE_YT_CACHE_CAP = 50;
const parseYtCache = new Map<string, { title: string; artist: string; album?: string; label?: string }>();


/**
 * Memoized call into normalize's parseYoutubeVideo. The parser is a pure
 * function of title/channel/metadata plus knownArtists; knownArtists changes
 * are covered by bumping _settingsEpoch whenever _settings is replaced.
 */
function parseYoutubeVideoCached(
  videoTitle: string,
  channelName: string,
  originalChannel: string,
  ytMusicTagMetadata: RawMediaState['ytMusicTagMetadata'],
  ytDescriptionMetadata: RawMediaState['ytDescriptionMetadata']
): { title: string; artist: string; album?: string; label?: string } {
  const tagKey = ytMusicTagMetadata
    ? `${ytMusicTagMetadata.title ?? ''}\0${ytMusicTagMetadata.artist ?? ''}\0${ytMusicTagMetadata.album ?? ''}\0${ytMusicTagMetadata.label ?? ''}`
    : '';
  const descKey = ytDescriptionMetadata
    ? `${ytDescriptionMetadata.title ?? ''}\0${ytDescriptionMetadata.artist ?? ''}\0${ytDescriptionMetadata.album ?? ''}\0${ytDescriptionMetadata.label ?? ''}`
    : '';
  const key = `${videoTitle}|${originalChannel}|${channelName}|${tagKey}|${descKey}|${_settingsEpoch}`;
  const hit = parseYtCache.get(key);
  if (hit) {
    // Refresh insertion order so the Map acts as an LRU.
    parseYtCache.delete(key);
    parseYtCache.set(key, hit);
    return hit;
  }

  const parsed = parseYoutubeVideo(videoTitle, channelName, _settings.knownArtists, ytMusicTagMetadata, ytDescriptionMetadata);
  parseYtCache.set(key, parsed);
  while (parseYtCache.size > PARSE_YT_CACHE_CAP) {
    const oldest = parseYtCache.keys().next().value;
    if (oldest === undefined) break;
    parseYtCache.delete(oldest);
  }
  return parsed;
}

// Startup maintenance markers (session storage): cleared on browser restart.
const LAST_MAINTENANCE_DAY_KEY = 'lastMaintenanceDay';
const ALARMS_BOOTSTRAPPED_KEY = 'tempoAlarmsBootstrapped';

// Whether the periodic stale-session sweep alarm currently exists. The alarm
// is created lazily (only while sessions may need sweeping) and cleared by
// runStaleSweep once nothing needs sweeping anymore.
let _sweepAlarmActive = false;
let _settingsEpoch = 0;

function bumpSettingsEpoch(): void {
  _settingsEpoch++;
  parseYtCache.clear();
}

// Cached tracking-enabled flag — avoids reading chrome.storage on every poll
let _trackingEnabled = true;

// Cached policy settings for the hot media-update path. The service worker may
// be woken for every position tick, so avoid a storage read unless settings
// actually change.
let _settings: Settings = { ...DEFAULT_SETTINGS };
let _settingsLoaded = false;
let _settingsLoadPromise: Promise<void> | null = null;

// Tracker-restore gate: media updates must not be processed until the tracker
// has been restored from session storage, or a fresh in-memory tracker would
// clobber the restored accumulated listen time. Resolved once restore runs.
let _trackerRestored = false;
let _trackerRestorePromise: Promise<void> | null = null;
let _resolveTrackerRestore: (() => void) | null = null;

function trackerRestoreGate(): Promise<void> {
  if (_trackerRestored) return Promise.resolve();
  if (!_trackerRestorePromise) {
    _trackerRestorePromise = new Promise<void>((resolve) => {
      _resolveTrackerRestore = resolve;
    });
  }
  return _trackerRestorePromise;
}

function markTrackerRestored(): void {
  _trackerRestored = true;
  _resolveTrackerRestore?.();
  _resolveTrackerRestore = null;
}

// Badge debounce timer
let _badgeTimer: ReturnType<typeof setTimeout> | null = null;

// Valid message types for validation

const VALID_MESSAGE_TYPES = new Set<string>([
  MessageType.MediaStateUpdate,
  MessageType.MediaStopped,
  MessageType.GetNowPlaying,
  MessageType.GetYoutubeChannelSuggestion,
  MessageType.GetQueueCount,
  MessageType.GetQueueItems,
  MessageType.SyncNow,
  MessageType.GetSyncStatus,
  MessageType.GetPairing,
  MessageType.SetPairing,
  MessageType.RemovePairing,
  MessageType.GetSettings,
  MessageType.SetSettings,
  MessageType.AddYoutubeChannel,
  MessageType.BlockYoutubeChannel,
  MessageType.DismissYoutubeChannel,
  MessageType.GetStats,
  MessageType.ClearQueue,
  MessageType.DeletePlay,
  MessageType.RetryFailedPlays,
  MessageType.GetNowPlayingForTab,
  MessageType.ExportPlays,
  MessageType.GetPollingInterval,
  MessageType.PingPhone,
  MessageType.GetConnectionHealth,
  MessageType.GetConnectionHistory,
  MessageType.GetSocketState,
  MessageType.GetPopupState,
  MessageType.StartPairingDiscovery,
  MessageType.StopPairingDiscovery,
  MessageType.StartRebuildConnection,
  MessageType.GetDiscoveryState,
  MessageType.SwitchEndpoint,
  MessageType.GetPhoneBattery,
  MessageType.ConnectQuickCode,
  MessageType.AutoHealEndpoint,
]);

function formatSnapshotForTab(
  snapshot: NowPlaying,
  urlHint?: string | null,
  site?: string | null,
): NowPlaying {
  if (urlHint) {
    snapshot.sourceApp = getSourceApp(urlHint);
  }
  if (site !== undefined) {
    snapshot.site = site;
  }
  const cleanedTitle = cleanTitle(snapshot.title);
  if (cleanedTitle) snapshot.title = cleanedTitle;
  const cleanedArtist = cleanArtist(snapshot.artist);
  if (cleanedArtist) snapshot.artist = cleanedArtist;
  return snapshot;
}

async function handleTrackingDisabled(): Promise<void> {
  const tabIds = tracker.getTabIds();
  for (const tabId of tabIds) {
    await withTabLock(tabId, async () => {
      const prevUrl = tracker.getTabUrl(tabId);
      const event = tracker.onPlaybackStopped(tabId);
      if (event.type === TrackEventType.ReadyToLog) {
        await finalizeReadyPlay(event.nowPlaying, prevUrl, 'Finalized on tracking disabled', event.endedAtMs);
      }
      tabNowPlaying.delete(tabId);
      tabYoutubeSuggestions.delete(tabId);
    });
  }
  tabNowPlaying.clear();
  tabYoutubeSuggestions.clear();
  tracker.clearAll();
  await persistTrackerStateNow();
  await armSweepAlarm();
}

// Init

console.log('[Tempo Stats] Service worker starting...');

initServiceWorker();

async function handleSocketMessage(msg: PhoneSocketMessage): Promise<void> {
  switch (msg.type) {
    case 'sync_now':
      try {
        await syncToPhone();
        scheduleBadgeUpdate();
        await adjustSyncInterval();
        phoneSocket.ensureConnected();
      } catch (err) {
        console.warn('[Tempo] Socket-triggered sync failed:', err);
      }
      break;

    case 'ip_changed':
      if (msg.newIp || (Array.isArray(msg.addresses) && msg.addresses.length > 0)) {
        const current = await storage.getPairing();
        if (!current) break;

        const candidates = [msg.newIp, ...(Array.isArray(msg.addresses) ? msg.addresses : [])]
          .filter((ip): ip is string => typeof ip === 'string' && ip.length > 0);
        for (const ip of candidates) {
          await storage.recordConnectionSuccess(ip, current.phonePort, ip === msg.newIp ? 'ws-push' : 'ws-push-alt').catch(() => {});
        }

        // Keep working USB/Hotspot connection intact when another interface (e.g. Wi-Fi) comes up.
        if (candidates.includes(current.phoneIp)) {
          break;
        }

        // Current IP disappeared — find which new address is actually reachable from this PC.
        let targetIp: string | null = null;
        for (const candidateIp of candidates) {
          const probe = await probePhoneEndpoint(candidateIp, current.phonePort, current.authToken, { timeoutMs: 2_000 });
          if (probe.outcome === 'ok') {
            targetIp = candidateIp;
            break;
          }
        }
        if (!targetIp && msg.newIp) {
          targetIp = msg.newIp;
        }
        if (targetIp && targetIp !== current.phoneIp) {
          const updated = await storage.updatePairing(curr => curr ? { ...curr, phoneIp: targetIp } : null);
          if (updated) {
            console.log(`[Tempo] Phone reported IP change: ${current.phoneIp} -> ${targetIp}`);
            await phoneSocket.reconnect();
          }
        }
      }
      break;

    case 'token_refresh':
      if (msg.next_token) {
        const updated = await storage.updatePairing(curr => curr ? { ...curr, authToken: msg.next_token } : null);
        if (updated) {
          console.log('[Tempo] Token rotated via WebSocket');
        }
      }
      break;

    case 'pairing_invalidated':
      await storage.removePairing();
      await storage.clearConnectionHistory();
      await storage.clearConnectionHealth();
      await resetSyncState();
      phoneSocket.disconnect();
      chrome.runtime.sendMessage({ type: MessageType.PairingInvalidated }).catch(() => {});
      break;
  }
}

async function initServiceWorker() {
  // Clear the legacy 'tempo-ws-keepalive' alarm from pre-1.0.8 installs —
  // no longer scheduled; its firing is recovery-only until it dies here.
  void clearStaleAlarms();
  // Restore tracker state from session storage
  try {
    const savedStates = await storage.loadSessionState();
    if (savedStates && savedStates.length > 0) {
      tracker.restoreFrom(savedStates);
      console.log(`[Tempo] Restored ${savedStates.length} tab tracker states`);

      // Rebuild in-memory now-playing snapshots so the popup shows the current
      // track immediately after hibernation instead of waiting for the next
      // media tick.
      for (const state of savedStates) {
        const snapshot = tracker.buildLiveSnapshotForTab(state.tabId);
        if (snapshot) {
          const urlHint = state.url || state.sourceApp;
          formatSnapshotForTab(snapshot, urlHint || null, state.site ?? null);
          if (!urlHint) snapshot.sourceApp = 'Web Browser';
          tabNowPlaying.set(state.tabId, snapshot);
        }
      }

      // Reconcile stale maps against live tabs: a service worker can be
      // hibernated while tabs are closed elsewhere, leaving orphaned
      // now-playing snapshots, channel suggestions, and tracker sessions.
      try {
        const tabs = await chrome.tabs.query({});
        const aliveTabIds = new Set<number>();
        for (const tab of tabs) {
          if (typeof tab.id === 'number') aliveTabIds.add(tab.id);
        }
        for (const tabId of tabNowPlaying.keys()) {
          if (!aliveTabIds.has(tabId)) tabNowPlaying.delete(tabId);
        }
        for (const tabId of tabYoutubeSuggestions.keys()) {
          if (!aliveTabIds.has(tabId)) tabYoutubeSuggestions.delete(tabId);
        }
        let removedOrphans = false;
        for (const tabId of tracker.getTabIds()) {
          if (!aliveTabIds.has(tabId)) {
            tracker.removeTab(tabId);
            removedOrphans = true;
          }
        }
        if (removedOrphans) {
          await persistTrackerStateNow();
        }
      } catch { /* Non-critical — tabs query unavailable */ }
    }
  } catch (err) {
    console.warn('[Tempo] Could not restore tracker state:', err);
  } finally {
    // Release the gate regardless of outcome so media updates aren't blocked
    // forever if restore throws or finds nothing.
    markTrackerRestored();
  }

  // Sweep-alarm lifecycle (lazy one-shot): arm only when a restored session
  // could still need sweeping; otherwise retire any leftover registration.
  // The legacy 'tempo-dedup-cleanup' alarm is folded into runStaleSweep, so
  // clear it on every boot to clean up upgraded installs.
  await chrome.alarms.clear('tempo-dedup-cleanup');
  _sweepAlarmActive = false;
  await armSweepAlarm();

  // Restore clock skew offset + sync backoff state across hibernation
  await restoreClockOffset();
  try {
    await restoreBackoffState();
  } catch { /* Non-critical */ }

  // Cache settings used by the hot media-update path.
  await ensureSettingsLoaded();

  // Bootstrap periodic alarms once per browser session (avoids opening
  // IndexedDB on every cold SW wake after hibernation).
  let alarmsBootstrapped = false;
  try {
    const alarmFlag = await chrome.storage.session.get(ALARMS_BOOTSTRAPPED_KEY);
    alarmsBootstrapped = alarmFlag[ALARMS_BOOTSTRAPPED_KEY] === true;
  } catch { /* session storage unavailable */ }

  if (!alarmsBootstrapped) {
    await initAutoSync();
    await initHeartbeat();
    await initTokenRefresh();
    try {
      await chrome.storage.session.set({ [ALARMS_BOOTSTRAPPED_KEY]: true });
    } catch { /* non-critical */ }
  }

  // Connect WebSocket only when paired, online, AND playback is actually active.
  // Idle wakes must not open a WebSocket and hold the SW/phone radio awake.
  const pairing = await storage.getPairing();
  if (pairing && !_settings.offlineMode) {
    await chrome.alarms.clear(PAIRING_DISCOVERY_ALARM_NAME).catch(() => {});
    if (tracker.hasActivePlayback()) {
      phoneSocket.connect().catch(err => {
        console.warn('[Tempo] WebSocket connect failed:', err);
      });
    }
  } else if (!pairing) {
    const pendingQr = await discoveryController.getPendingQrSession();
    if (!pendingQr) {
      await chrome.alarms.clear(PAIRING_DISCOVERY_ALARM_NAME).catch(() => {});
    }
  }

  // Initial badge update
  scheduleBadgeUpdate();

  // Clean up old records / enforce caps / retry failed plays at most once per
  // calendar day. The marker lives in session storage, so it is cleared when
  // the browser restarts — the first boot of a browser session still retries
  // failed plays from the previous one.
  try {
    const today = new Date().toISOString().slice(0, 10);
    const stored = await chrome.storage.session.get(LAST_MAINTENANCE_DAY_KEY);
    const lastDay = stored[LAST_MAINTENANCE_DAY_KEY] as string | undefined;
    if (lastDay !== today) {
      await storage.cleanupOldRecords();
      await storage.enforceMaxRecords();

      try {
        const retried = await storage.retryFailedPlays();
        if (retried > 0) {
          console.log(`[Tempo] Retried ${retried} failed plays from previous session`);
        }
      } catch { /* Non-critical */ }

      await chrome.storage.session.set({ [LAST_MAINTENANCE_DAY_KEY]: today });
    }
  } catch { /* Non-critical */ }
}

async function ensureSettingsLoaded(): Promise<void> {
  if (_settingsLoaded) return;
  if (_settingsLoadPromise) return _settingsLoadPromise;

  _settingsLoadPromise = storage.getSettings().then(settings => {
    _settings = settings;
    bumpSettingsEpoch();
    _trackingEnabled = settings.trackingEnabled;
    _settingsLoaded = true;
  }).catch(() => {
    _settings = { ...DEFAULT_SETTINGS };
    bumpSettingsEpoch();
    _trackingEnabled = _settings.trackingEnabled;
    _settingsLoaded = true;
  }).finally(() => {
    _settingsLoadPromise = null;
  });

  return _settingsLoadPromise;
}

// First Install / Update

chrome.runtime.onInstalled.addListener(async (details) => {
  if (details.reason === 'install') {
    console.log('[Tempo] First install — setting defaults');
    await storage.saveSettings({ ...DEFAULT_SETTINGS });
    _settings = { ...DEFAULT_SETTINGS };
    bumpSettingsEpoch();
    _settingsLoaded = true;
    _trackingEnabled = true;

    try {
      const retried = await storage.retryFailedPlays();
      if (retried > 0) {
        console.log(`[Tempo] Retried ${retried} failed plays from previous session`);
      }
    } catch { /* Non-critical */ }
  } else if (details.reason === 'update') {
    console.log(`[Tempo] Updated from ${details.previousVersion}`);
    _settings = await storage.updateSettings(existing => existing);
    bumpSettingsEpoch();
    _trackingEnabled = _settings.trackingEnabled;
    _settingsLoaded = true;
  }

  // Reconcile alarms immediately on install/update so upgraded installs migrate
  // away from legacy alarm intervals right away.
  await initAutoSync();
  await initHeartbeat();
  await initTokenRefresh();
  try {
    await chrome.storage.session.set({ [ALARMS_BOOTSTRAPPED_KEY]: true });
  } catch { /* non-critical */ }
});

chrome.storage.onChanged.addListener((changes, areaName) => {
  if (areaName !== 'local' || !changes.settings?.newValue) return;
  const wasTrackingEnabled = _trackingEnabled;
  _settings = storage.sanitizeSettings(changes.settings.newValue);
  bumpSettingsEpoch();
  _trackingEnabled = _settings.trackingEnabled;
  _settingsLoaded = true;
  if (wasTrackingEnabled && !_trackingEnabled) {
    void handleTrackingDisabled();
  }
});

// Message Handling

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  // Ignore messages destined for the ephemeral MV3 offscreen document
  if (message?.target === 'offscreen') {
    return false;
  }

  if (sender.id !== chrome.runtime.id) {
    console.warn('[Tempo] Rejected message from unknown sender:', sender.id);
    sendResponse({ error: 'Unauthorized sender' });
    return false;
  }

  handleMessage(message, sender).then(sendResponse).catch(err => {
    console.error('[Tempo] Message handler error:', err);
    sendResponse({ error: err.message || String(err) });
  });
  return true;
});

function validateMessage(message: any): { valid: boolean; error?: string } {
  if (!message || typeof message !== 'object') {
    return { valid: false, error: 'Invalid message format' };
  }
  if (typeof message.type !== 'string') {
    return { valid: false, error: 'Missing or invalid message type' };
  }
  if (!VALID_MESSAGE_TYPES.has(message.type)) {
    return { valid: false, error: `Unknown message type: ${message.type}` };
  }

  if (message.type === MessageType.SetPairing) {
    const p = message.pairing;
    if (!p || typeof p !== 'object' || typeof p.phoneIp !== 'string' || typeof p.authToken !== 'string' || !p.authToken.trim()) {
      return { valid: false, error: 'Invalid pairing data' };
    }
    if (typeof p.phonePort !== 'number' || !Number.isInteger(p.phonePort) || p.phonePort < 1 || p.phonePort > 65535) {
      return { valid: false, error: 'Invalid port number' };
    }
  }

  if (message.type === MessageType.SetSettings && message.settings) {
    const s = message.settings;
    if (s.syncIntervalMinutes !== undefined && (typeof s.syncIntervalMinutes !== 'number' || s.syncIntervalMinutes < 1)) {
      return { valid: false, error: 'Invalid sync interval' };
    }
    if (s.pollingIntervalSeconds !== undefined && (typeof s.pollingIntervalSeconds !== 'number' || s.pollingIntervalSeconds < 1)) {
      return { valid: false, error: 'Invalid polling interval' };
    }
    if (s.knownArtists !== undefined) {
      if (!Array.isArray(s.knownArtists)) return { valid: false, error: 'Invalid known artists' };
      if (s.knownArtists.length > 200) return { valid: false, error: 'Too many artists' };
      for (const a of s.knownArtists) {
        if (typeof a !== 'string' || a.length > 100) return { valid: false, error: 'Invalid artist name' };
      }
    }
    if (s.youtubeChannels !== undefined) {
      if (!Array.isArray(s.youtubeChannels)) return { valid: false, error: 'Invalid YouTube channels' };
      if (s.youtubeChannels.length > 200) return { valid: false, error: 'Too many channels' };
      for (const c of s.youtubeChannels) {
        if (typeof c !== 'string' || c.length > 100) return { valid: false, error: 'Invalid channel name' };
      }
    }
    if (s.blockedYoutubeChannels !== undefined) {
      if (!Array.isArray(s.blockedYoutubeChannels)) return { valid: false, error: 'Invalid blocked YouTube channels' };
      if (s.blockedYoutubeChannels.length > 200) return { valid: false, error: 'Too many blocked channels' };
      for (const c of s.blockedYoutubeChannels) {
        if (typeof c !== 'string' || c.length > 100) return { valid: false, error: 'Invalid blocked channel name' };
      }
    }
  }

  if (
    message.type === MessageType.AddYoutubeChannel ||
    message.type === MessageType.BlockYoutubeChannel ||
    message.type === MessageType.DismissYoutubeChannel
  ) {
    const channel = message.channel;
    if (typeof channel !== 'string') return { valid: false, error: 'Invalid channel name' };
    const cleaned = channel.replace(/\s+/g, ' ').trim();
    if (!cleaned || cleaned.length > 100) return { valid: false, error: 'Invalid channel name' };
  }

  if (message.type === MessageType.StartPairingDiscovery) {
    if (message.localIpHints !== undefined && !Array.isArray(message.localIpHints)) {
      return { valid: false, error: 'Invalid local IP hints' };
    }
    if (message.boosted !== undefined && typeof message.boosted !== 'boolean') {
      return { valid: false, error: 'Invalid boosted flag' };
    }
    if (message.forceNew !== undefined && typeof message.forceNew !== 'boolean') {
      return { valid: false, error: 'Invalid forceNew flag' };
    }
  }

  if (message.type === MessageType.StartRebuildConnection) {
    if (message.localIpHints !== undefined && !Array.isArray(message.localIpHints)) {
      return { valid: false, error: 'Invalid local IP hints' };
    }
  }

  if (message.type === MessageType.SwitchEndpoint) {
    if (typeof message.ip !== 'string' || !parsePhoneAddress(message.ip, 8765)) {
      return { valid: false, error: 'Invalid endpoint address' };
    }
    if (
      message.port !== undefined &&
      (typeof message.port !== 'number' || !Number.isInteger(message.port) || message.port < 1 || message.port > 65535)
    ) {
      return { valid: false, error: 'Invalid port number' };
    }
  }

  if (message.type === MessageType.GetPhoneBattery) {
    if (message.ip !== undefined && typeof message.ip !== 'string') {
      return { valid: false, error: 'Invalid ip' };
    }
    if (
      message.port !== undefined &&
      (typeof message.port !== 'number' || !Number.isInteger(message.port) || message.port < 1 || message.port > 65535)
    ) {
      return { valid: false, error: 'Invalid port' };
    }
  }

  if (message.type === MessageType.ConnectQuickCode) {
    if (typeof message.code !== 'string' || !parseQuickConnectCode(message.code)) {
      return { valid: false, error: 'Invalid Quick Connect code' };
    }
  }

  if (message.type === MessageType.AutoHealEndpoint) {
    if (message.localIpHints !== undefined && !Array.isArray(message.localIpHints)) {
      return { valid: false, error: 'Invalid local IP hints' };
    }
  }

  return { valid: true };
}

async function handleMessage(message: any, sender: chrome.runtime.MessageSender): Promise<any> {
  const validation = validateMessage(message);
  if (!validation.valid) {
    return { error: validation.error };
  }

  switch (message.type) {
    case MessageType.MediaStateUpdate: {
      const tabId = sender.tab?.id ?? -1;
      return withTabLock(tabId, () => handleMediaUpdate(message.data, sender));
    }

    case MessageType.MediaStopped: {
      const tabId = sender.tab?.id ?? -1;
      return withTabLock(tabId, () => handleMediaStopped(sender));
    }

    case MessageType.GetNowPlaying: {
      await trackerRestoreGate();
      const bestTabId = tracker.getBestTabId();
      return {
        nowPlaying: bestTabId !== null ? (tabNowPlaying.get(bestTabId) ?? null) : null,
        suggestion: getBestYoutubeSuggestion(),
      };
    }

    case MessageType.GetPopupState: {
      await trackerRestoreGate();
      // Single round-trip bootstrap for the popup. Independent reads run in
      // parallel; syncStatus derives from queueCount so it waits on that.
      const bestTabId = tracker.getBestTabId();
      const [pairing, queueCount, connectionHealth, discoveryState, pendingQrSession, connectionHistory] = await Promise.all([
        storage.getPairing(),
        storage.getQueueCount(),
        storage.getConnectionHealth(),
        discoveryController.getState(),
        discoveryController.getPendingQrSession(),
        storage.getConnectionHistory(),
      ]);
      // A popup open is an explicit user presence check: never answer with a
      // stale parked/reconnecting state while the phone may be reachable.
      // Kick a revival first, then report the CURRENT (likely Connecting) state;
      // the SocketStateChanged broadcast flips the chip to Live on success.
      if (pairing && !_settings.offlineMode && phoneSocket.state !== SocketState.Connected) {
        phoneSocket.ensureConnected();
        if (!connectionHealth || Date.now() - connectionHealth.lastPing > 60_000) {
          void executeHeartbeat(false, true)
            .then(() => storage.getConnectionHealth())
            .then((freshHealth) => {
              chrome.runtime.sendMessage({
                type: MessageType.SocketStateChanged,
                state: phoneSocket.state,
                health: freshHealth,
              }).catch(() => {});
            })
            .catch(() => {});
        }
      }
      return {
        pairing,
        nowPlaying: bestTabId !== null ? (tabNowPlaying.get(bestTabId) ?? null) : null,
        ytSuggestion: getBestYoutubeSuggestion(),
        queueCount,
        syncStatus: getSyncStatus(queueCount),
        connectionHealth,
        socketState: phoneSocket.state,
        discoveryState,
        pendingQrSession,
        connectionHistory: connectionHistory.slice(0, 5),
      };
    }

    case MessageType.GetYoutubeChannelSuggestion:
      return { suggestion: getBestYoutubeSuggestion() };

    case MessageType.GetNowPlayingForTab: {
      await trackerRestoreGate();
      const tabId = message.tabId;
      if (typeof tabId === 'number') {
        return { nowPlaying: tabNowPlaying.get(tabId) ?? null };
      }
      return { nowPlaying: null };
    }

    case MessageType.GetQueueCount:
      return { count: await storage.getQueueCount() };

    case MessageType.GetQueueItems:
      return { plays: await storage.getAllPlays(50) };

    case MessageType.SyncNow:
      return handleManualSync();

    case MessageType.GetPollingInterval: {
      const settings = await storage.getSettings();
      return { pollingIntervalSeconds: settings.pollingIntervalSeconds };
    }

    case MessageType.GetSyncStatus: {
      const count = await storage.getQueueCount();
      return getSyncStatus(count);
    }

    case MessageType.GetPairing:
      return { pairing: await storage.getPairing() };

    case MessageType.SetPairing: {
      const previous = await storage.getPairing();
      const isNewPairing = !previous || previous.authToken !== String(message.pairing.authToken).trim();
      await discoveryController.stop('idle');
      await discoveryController.clearQrSession();
      await removePreviousPairingPermission(message.pairing);
      await storage.savePairing(message.pairing);
      await storage.recordConnectionSuccess(message.pairing.phoneIp, message.pairing.phonePort, 'manual');
      if (isNewPairing) {
        await storage.clearConnectionHealth();
        await resetSyncState();
      } else {
        resetRecoveryCooldown();
      }
      await chrome.alarms.clear(RETRY_ALARM_NAME);
      // All three initializers self-gate on pairing + offline mode, so this
      // is safe for both states.
      await initAutoSync();
      await initHeartbeat();
      await initTokenRefresh();
      if (!_settings.offlineMode) {
        await phoneSocket.reconnect();
      }
      return { ok: true };
    }

    case MessageType.RemovePairing: {
      const pairing = await storage.getPairing();
      await discoveryController.stop('idle');
      await discoveryController.clearQrSession();
      phoneSocket.disconnect();
      await storage.removePairing();
      await storage.clearConnectionHistory();
      await storage.clearConnectionHealth();
      await resetSyncState();
      await chrome.alarms.clear(RETRY_ALARM_NAME);
      await chrome.alarms.clear(SYNC_ALARM_NAME);
      await chrome.alarms.clear(HEARTBEAT_ALARM_NAME);
      await chrome.alarms.clear(TOKEN_REFRESH_ALARM_NAME);
      if (pairing) {
        await removeHostPermission(hostOriginPattern(pairing.phoneIp, pairing.phonePort));
      }
      return { ok: true };
    }

    case MessageType.GetSettings:
      return { settings: await storage.getSettings() };

    case MessageType.SetSettings: {
      const wasTrackingEnabled = _trackingEnabled;
      const incoming = storage.sanitizeSettings(message.settings);
      _settings = await storage.updateSettings(() => incoming);
      bumpSettingsEpoch();
      _trackingEnabled = _settings.trackingEnabled;
      _settingsLoaded = true;
      if (wasTrackingEnabled && !_trackingEnabled) {
        await handleTrackingDisabled();
      }
      // Re-evaluate every phone-contacting alarm + socket against the new
      // settings (offline toggle, sync interval). Each init self-gates.
      await initAutoSync();
      await initHeartbeat();
      await initTokenRefresh();
      if (_settings.offlineMode) {
        // Kill any pending network work from the online era — a stale retry
        // alarm must not wake the worker just to no-op (or pre-fix, dial).
        await chrome.alarms.clear(RETRY_ALARM_NAME);
        await discoveryController.stop('idle');
        phoneSocket.disconnect();
      } else if (await storage.getPairing()) {
        phoneSocket.ensureConnected();
      }
      return { ok: true };
    }

    case MessageType.AddYoutubeChannel: {
      const channel = String(message.channel ?? '').replace(/\s+/g, ' ').trim().slice(0, 100);
      if (!channel) return { ok: false, error: 'Invalid channel name' };
      const channelKey = normalizeChannelKey(channel);

      let limitError = false;
      const updated = await storage.updateSettings((current) => {
        const exists = current.youtubeChannels.some(
          c => normalizeChannelKey(c) === channelKey
        );
        if (exists) return current;
        if (current.youtubeChannels.length >= 200) {
          limitError = true;
          return current;
        }
        return {
          ...current,
          youtubeChannels: [...current.youtubeChannels, channel],
          blockedYoutubeChannels: current.blockedYoutubeChannels.filter(
            c => normalizeChannelKey(c) !== channelKey
          ),
        };
      });
      _settings = updated;
      bumpSettingsEpoch();
      _trackingEnabled = _settings.trackingEnabled;
      _settingsLoaded = true;
      if (limitError) {
        return { ok: false, error: 'Too many channels' };
      }
      // An allowed channel must never be snoozed — otherwise the creation-time
      // filter would keep suppressing tracking prompts even though the user opted in.
      await ytSnoozeGate();
      if (ytSnoozeMap.delete(channelKey)) {
        void persistYtSnooze();
      }
      deleteYoutubeSuggestionsForChannel(channelKey);
      return { ok: true, channel };
    }

    case MessageType.BlockYoutubeChannel: {
      const channel = String(message.channel ?? '').replace(/\s+/g, ' ').trim().slice(0, 100);
      if (!channel) return { ok: false, error: 'Invalid channel name' };
      const channelKey = normalizeChannelKey(channel);

      let limitError = false;
      const updated = await storage.updateSettings((current) => {
        const exists = current.blockedYoutubeChannels.some(
          c => normalizeChannelKey(c) === channelKey
        );
        if (exists) return current;
        if (current.blockedYoutubeChannels.length >= 200) {
          limitError = true;
          return current;
        }
        return {
          ...current,
          youtubeChannels: current.youtubeChannels.filter(
            c => normalizeChannelKey(c) !== channelKey
          ),
          blockedYoutubeChannels: [...current.blockedYoutubeChannels, channel],
        };
      });
      _settings = updated;
      bumpSettingsEpoch();
      _trackingEnabled = _settings.trackingEnabled;
      _settingsLoaded = true;
      if (limitError) {
        return { ok: false, error: 'Too many blocked channels' };
      }
      deleteYoutubeSuggestionsForChannel(channelKey);
      return { ok: true, channel };
    }

    case MessageType.DismissYoutubeChannel: {
      const channel = String(message.channel ?? '').replace(/\s+/g, ' ').trim().slice(0, 100);
      if (!channel) return { ok: false, error: 'Invalid channel name' };
      const channelKey = normalizeChannelKey(channel);

      // Memory first — subsequent media updates must see the snooze even if the
      // storage write below fails or is still in flight.
      await ytSnoozeGate();
      ytSnoozeMap.set(channelKey, Date.now());
      deleteYoutubeSuggestionsForChannel(channelKey);
      await persistYtSnooze();
      return { ok: true };
    }

    case MessageType.GetStats:
      return { stats: await storage.getStats() };

    case MessageType.ClearQueue: {
      const cleared = await storage.clearQueue();
      scheduleBadgeUpdate();
      void adjustSyncInterval().catch(() => {});
      return { cleared };
    }

    case MessageType.DeletePlay: {
      const id = message.id;
      if (typeof id !== 'number' || !Number.isInteger(id) || id < 1) {
        return { ok: false, error: 'Invalid play id' };
      }
      await storage.deletePlay(id);
      scheduleBadgeUpdate();
      void adjustSyncInterval().catch(() => {});
      return { ok: true };
    }

    case MessageType.RetryFailedPlays: {
      const retried = await storage.retryFailedPlays();
      void adjustSyncInterval().catch(() => {});
      return { ok: true, retried };
    }

    case MessageType.ExportPlays: {
      const limit = Math.min(Math.max(1, Number(message.limit) || 5000), 5000);
      return { plays: await storage.getAllPlays(limit) };
    }

    case MessageType.RequestHostPermission: {
      console.error('[Tempo] RequestHostPermission must not be sent to the service worker.');
      return { error: 'Permissions must be requested from the popup UI, not the service worker.' };
    }

    case MessageType.PingPhone: {
      const { ip, port, token } = message;
      if (typeof ip !== 'string' || typeof port !== 'number' || port < 1 || port > 65535) {
        return { ok: false, outcome: 'unreachable', error: 'Invalid ip/port' };
      }

      const origin = hostOriginPattern(ip, port);
      const probe = await probePhoneEndpoint(ip, port, typeof token === 'string' ? token : undefined, {
        timeoutMs: 5_000,
        allowClockSkewRetry: true,
      });

      if (probe.outcome === 'ok') {
        const battery = probe.batteryLevel !== undefined
          ? {
              level: probe.batteryLevel,
              critical: Boolean(probe.batteryCritical),
              low: probe.batteryLevel <= 30,
            }
          : await fetchPhoneBatteryInfo(
              ip,
              port,
              typeof token === 'string' ? token : undefined,
              1_500,
            );
        return {
          ok: true,
          outcome: 'ok',
          device: probe.deviceName ?? '',
          latencyMs: probe.latencyMs,
          clockSkewSec: probe.clockSkewSec,
          battery,
        };
      }

      const hasPerm = await hasHostPermission(origin);
      if (probe.outcome === 'permission_denied' || !hasPerm) {
        return {
          ok: false,
          outcome: 'permission_denied',
          needsPermission: true,
          origin,
          latencyMs: probe.latencyMs,
          error: 'Network permission required for this address',
        };
      }

      return {
        ok: false,
        outcome: probe.outcome,
        httpStatus: probe.httpStatus,
        latencyMs: probe.latencyMs,
        error: probe.errorDetail ?? (probe.outcome === 'timeout' ? 'Timed out' : 'Unreachable'),
      };
    }

    case MessageType.StartPairingDiscovery: {
      return discoveryController.startPairingDiscovery({
        localIpHints: message.localIpHints,
        boosted: message.boosted === true,
        forceNew: message.forceNew === true,
      });
    }

    case MessageType.StopPairingDiscovery: {
      await discoveryController.stop('cancelled');
      return { ok: true };
    }

    case MessageType.StartRebuildConnection: {
      const state = await discoveryController.startRebuildConnection({
        localIpHints: message.localIpHints,
      });
      return { state };
    }

    case MessageType.GetDiscoveryState: {
      const [state, qrSession] = await Promise.all([
        discoveryController.getState(),
        discoveryController.getPendingQrSession(),
      ]);
      return { state, qrSession };
    }

    case MessageType.SwitchEndpoint: {
      const pairing = await storage.getPairing();
      if (!pairing) {
        return { ok: false, outcome: 'unreachable', error: 'Not paired with any device' };
      }
      const parsed = parsePhoneAddress(message.ip, message.port ?? pairing.phonePort);
      if (!parsed) {
        return { ok: false, outcome: 'unreachable', error: 'Invalid address' };
      }
      const port = message.port ?? parsed.port;
      const probe = await probePhoneEndpoint(parsed.ip, port, pairing.authToken, {
        timeoutMs: 3_500,
        allowClockSkewRetry: true,
      });
      if (probe.outcome !== 'ok') {
        return {
          ok: false,
          outcome: probe.outcome,
          httpStatus: probe.httpStatus,
          error: probe.errorDetail ?? 'Endpoint unreachable',
        };
      }
      await storage.updatePairing((curr) =>
        curr
          ? {
              ...curr,
              phoneIp: parsed.ip,
              phonePort: port,
              deviceName: probe.deviceName || curr.deviceName,
            }
          : null,
      );
      await storage.recordConnectionSuccess(parsed.ip, port, 'switch');
      await storage.recordHealthPing(true);
      resetRecoveryCooldown();
      if (!_settings.offlineMode) {
        await phoneSocket.reconnect();
      }
      return {
        ok: true,
        ip: parsed.ip,
        port,
        device: probe.deviceName ?? pairing.deviceName,
        latencyMs: probe.latencyMs,
      };
    }

    case MessageType.GetPhoneBattery: {
      const pairing = await storage.getPairing();
      const targetIp = typeof message.ip === 'string' && message.ip ? message.ip : pairing?.phoneIp;
      const targetPort = typeof message.port === 'number' ? message.port : (pairing?.phonePort ?? 8765);
      const targetToken = typeof message.token === 'string' && message.token ? message.token : pairing?.authToken;
      if (!targetIp) return { battery: null };
      const battery = await fetchPhoneBatteryInfo(targetIp, targetPort, targetToken, 2_500);
      return { battery };
    }

    case MessageType.ConnectQuickCode: {
      const result = await connectViaQuickCode(message.code);
      if (!result.ok || !result.ip || !result.port || !result.token) {
        return {
          ok: false,
          outcome: result.outcome ?? 'unreachable',
          error: result.error ?? 'Could not connect using Quick Connect code',
        };
      }

      const pairing: PairingInfo = {
        phoneIp: result.ip,
        phonePort: result.port,
        authToken: result.token,
        deviceName: result.deviceName || 'Phone',
        pairedAt: new Date().toISOString(),
      };
      await discoveryController.stop('idle');
      await discoveryController.clearQrSession();
      await removePreviousPairingPermission(pairing);
      await storage.savePairing(pairing);
      await storage.clearConnectionHealth();
      await resetSyncState();
      await storage.recordConnectionSuccess(result.ip, result.port, 'quick-code');
      for (const altIp of result.addresses ?? []) {
        if (altIp && altIp !== result.ip) {
          await storage.recordConnectionSuccess(altIp, result.port, 'quick-code-alt').catch(() => {});
        }
      }
      await storage.recordHealthPing(true);
      await chrome.alarms.clear(RETRY_ALARM_NAME);
      await initAutoSync();
      await initHeartbeat();
      await initTokenRefresh();
      if (!_settings.offlineMode) {
        await phoneSocket.reconnect();
      }
      flashPairingSuccessBadge();
      return {
        ok: true,
        ip: result.ip,
        port: result.port,
        device: pairing.deviceName,
        latencyMs: result.latencyMs ?? 0,
      };
    }

    case MessageType.AutoHealEndpoint: {
      await ensureSettingsLoaded();
      if (_settings.offlineMode) return { ok: false };
      const pairing = await storage.getPairing();
      if (!pairing) return { ok: false };
      if (phoneSocket.state === SocketState.Connected) {
        return { ok: true, ip: pairing.phoneIp, port: pairing.phonePort, changed: false };
      }
      const healed = await quickHealPhoneAddress(pairing, {
        localIpHints: message.localIpHints,
        forceLocalProbe: false,
      });
      if (!healed) return { ok: false };
      const changed = healed.ip !== pairing.phoneIp || healed.port !== pairing.phonePort;
      resetRecoveryCooldown();
      if (changed) {
        await phoneSocket.reconnect();
      } else {
        phoneSocket.ensureConnected();
      }
      const queueCount = await storage.getQueueCount();
      if (queueCount > 0) {
        void getActiveTransport().sync().then(() => {
          scheduleBadgeUpdate();
          return adjustSyncInterval();
        }).catch(() => {});
      }
      return { ok: true, ip: healed.ip, port: healed.port, changed };
    }

    case MessageType.GetConnectionHealth:
      return { health: await storage.getConnectionHealth() };

    case MessageType.GetConnectionHistory:
      return { history: await storage.getConnectionHistory() };

    case MessageType.GetSocketState:
      return { state: phoneSocket.state };

    default:
      return { error: 'Unknown message type' };
  }
}

// Media Update Processing

async function handleMediaUpdate(data: any, sender: chrome.runtime.MessageSender): Promise<any> {
  const tabId = sender.tab?.id ?? -1;
  await trackerRestoreGate();
  await ensureSettingsLoaded();

  // Fast path: check cached tracking flag before hitting storage
  if (!_trackingEnabled) {
    return { tracked: false, reason: 'tracking_disabled' };
  }

  const raw: RawMediaState = {
    url: typeof data?.url === 'string' ? data.url : '',
    title: typeof data?.title === 'string' ? data.title : '',
    artist: typeof data?.artist === 'string' ? data.artist : '',
    album: typeof data?.album === 'string' ? data.album : '',
    duration: typeof data?.duration === 'number' ? data.duration : NaN,
    position: typeof data?.position === 'number' ? data.position : NaN,
    isPlaying: data?.isPlaying === true,
    volume: typeof data?.volume === 'number' ? data.volume : -1,
    isMuted: data?.isMuted === true || sender.tab?.mutedInfo?.muted === true,
    playbackRate: typeof data?.playbackRate === 'number' ? data.playbackRate : 1.0,
    tabId,
    timestamp: typeof data?.timestamp === 'number' ? data.timestamp : Date.now(),
    mediaId: typeof data?.mediaId === 'string' && data.mediaId.length > 0 && data.mediaId.length <= 128
      ? data.mediaId
      : undefined,
    isAd: data?.isAd === true,
    isBuffering: data?.isBuffering === true,
    isMetadataRefinement: data?.isMetadataRefinement === true,
    ytDescriptionMetadata: data?.ytDescriptionMetadata,
    ytMusicTagMetadata: data?.ytMusicTagMetadata,
  };

  // Handle ad playback BEFORE YouTube parsing, shouldTrack, or channel suggestions
  if (raw.isAd) {
    if (tracker.hasTab(tabId)) {
      tracker.process(raw, null);
      persistTrackerState();
      return { tracked: true, logged: false, reason: 'ad_break' };
    }
    return { tracked: false, reason: 'ad_break' };
  }

  // Parse the URL once per update; the hostname is threaded through every
  // classification call below instead of re-running `new URL()` per check.
  let host: string | null = null;
  try {
    host = new URL(raw.url).hostname.toLowerCase();
  } catch { /* invalid URL — treated as unknown site */ }

  const plainYouTube = isPlainYouTubeHost(host);
  if (plainYouTube) {
    // Cache the original channel name for authorization checks and suggestions.
    // Whitespace is collapsed once here so every downstream comparison
    // (shouldTrack, snooze, allow/block) keys the channel identically —
    // otherwise a stylized name like "LOFI  GIRL" could be allowed yet never
    // match, re-prompting forever.
    (raw as any).channelName = typeof raw.artist === 'string' ? raw.artist.replace(/\s+/g, ' ').trim() : raw.artist;
    // Cache the pre-parse video title — the channel prompt must show the title
    // as the user sees it on YouTube, not the music-parser projection.
    (raw as any).originalTitle = raw.title;

    try {
      const parsed = parseYoutubeVideoCached(
        raw.title,
        raw.artist,
        (raw as any).channelName,
        raw.ytMusicTagMetadata,
        raw.ytDescriptionMetadata
      );
      raw.title = parsed.title;
      raw.artist = parsed.artist;
      if (parsed.album) {
        raw.album = parsed.album;
      }
    } catch (e) {
      console.warn('[Tempo] Error parsing YouTube video title/artist:', e);
      // Fallback: use raw/original metadata as-is so tracking is not blocked
    }
  }

  if (!shouldTrack(raw, _settings.youtubeChannels, _settings.knownArtists, _settings.blockedYoutubeChannels, host ?? undefined)) {
    if (tracker.hasTab(tabId)) {
      const prevUrl = tracker.getTabUrl(tabId);
      const stoppedEvent = tracker.onPlaybackStopped(tabId);
      if (stoppedEvent.type === TrackEventType.ReadyToLog) {
        await finalizeReadyPlay(stoppedEvent.nowPlaying, prevUrl, 'Finalized on untrackable', stoppedEvent.endedAtMs);
      }
      tabNowPlaying.delete(tabId);
      await persistTrackerStateNow();
    }

    if (plainYouTube && raw.isPlaying) {
      const channel = (raw as any).channelName || raw.artist;
      if (channel && typeof channel === 'string' && channel.trim()) {
        const cleanChan = channel.replace(/\s+/g, ' ').trim().slice(0, 100);
        const channelKey = normalizeChannelKey(cleanChan);
        const blockedChannels = Array.isArray(_settings.blockedYoutubeChannels)
          ? _settings.blockedYoutubeChannels.filter((x): x is string => typeof x === 'string')
          : [];
        const isBlockedChannel = blockedChannels.some(
          c => normalizeChannelKey(c) === channelKey
        );
        if (isBlockedChannel) {
          tabYoutubeSuggestions.delete(tabId);
          return { tracked: false, reason: 'youtube_channel_blocked' };
        }
        // Snoozed channels ("Not now", 24h) get neither the in-page prompt nor
        // the popup card. The distinct reason lets an already-visible prompt
        // hide promptly when the dismissal came from the other surface.
        await ytSnoozeGate();
        if (isYtChannelSnoozed(channelKey)) {
          tabYoutubeSuggestions.delete(tabId);
          return { tracked: false, reason: 'youtube_channel_snoozed' };
        }
        setTabYoutubeSuggestion(tabId, {
          channel: cleanChan,
          title: ((raw as any).originalTitle || raw.title).trim(),
          url: raw.url,
          tabId,
          timestamp: Date.now(),
        });
        return {
          tracked: false,
          reason: 'youtube_channel_not_allowed',
          channel: cleanChan,
          title: ((raw as any).originalTitle || raw.title).trim(),
        };
      }
    }
    return { tracked: false, reason: 'site_blocked' };
  }

  tabYoutubeSuggestions.delete(tabId);

  const site = extractSiteHost(host);
  const prevUrl = tracker.getTabUrl(tabId);
  const event = tracker.process(raw, site);

  const snapshot = tracker.buildLiveSnapshotForTab(tabId);
  if (snapshot) {
    formatSnapshotForTab(snapshot, raw.url || null, site);
    if (!raw.url) snapshot.sourceApp = getSourceAppHost(host);
    tabNowPlaying.set(tabId, snapshot);

    // Push dedup: only broadcast from the active/best tab when track or play
    // state actually changes. Unchanged playback ticks only refresh socket activity.
    if (!_settings.offlineMode && tabId === tracker.getBestTabId()) {
      const pushKey = `${snapshot.title}|${snapshot.artist}|${snapshot.album}|${snapshot.site ?? snapshot.sourceApp}|${snapshot.isPlaying}`;
      if (pushKey !== lastPushedNowPlayingKey) {
        phoneSocket.sendNowPlaying(snapshot);
        lastPushedNowPlayingKey = pushKey;
        if (snapshot.isPlaying) {
          phoneSocket.ensureConnected();
        }
      } else if (snapshot.isPlaying) {
        phoneSocket.notePlaybackActivity();
        phoneSocket.ensureConnected();
      }
    }
    void ensureSweepAlarm();
  }

  persistTrackerState();

  switch (event.type) {
    case TrackEventType.ReadyToLog: {
      const result = await finalizeReadyPlay(event.nowPlaying, prevUrl || raw.url, 'Logged', event.endedAtMs);
      if (result.logged) {
        // Flush immediately — a hibernation before the debounce fires would
        // restore the pre-finalization state and re-count this session.
        await persistTrackerStateNow();
      }
      return { tracked: true, logged: result.logged, ...(result.logged ? {} : { reason: result.reason }) };
    }

    case TrackEventType.TrackEnded:
      return { tracked: true, logged: false, reason: 'track_ended_below_threshold' };

    case TrackEventType.StillPlaying:
      return { tracked: true, logged: false, reason: 'still_playing' };

    case TrackEventType.NoAction:
    default:
      return { tracked: true, logged: false };
  }
}

async function handleMediaStopped(sender: chrome.runtime.MessageSender): Promise<any> {
  const tabId = sender.tab?.id ?? -1;
  await trackerRestoreGate();
  const prevUrl = tracker.getTabUrl(tabId);
  const event = tracker.onPlaybackStopped(tabId);
  if (event.type === TrackEventType.ReadyToLog) {
    await finalizeReadyPlay(event.nowPlaying, prevUrl, 'Finalized on stop', event.endedAtMs);
  }

  tabNowPlaying.delete(tabId);
  tabYoutubeSuggestions.delete(tabId);
  await persistTrackerStateNow();

  return { ok: true };
}

async function handleManualSync(): Promise<{ ok: boolean; synced?: number; error?: string }> {
  try {
    const settings = await storage.getSettings();
    if (settings.offlineMode) {
      return { ok: false, error: 'Offline mode is enabled' };
    }

    const pairing = await storage.getPairing();
    if (!pairing) {
      return { ok: false, error: 'Pair with the Tempo app first' };
    }

    const synced = await getActiveTransport().sync({ forceDiscovery: true });
    scheduleBadgeUpdate();
    await adjustSyncInterval();
    phoneSocket.ensureConnected();
    return { ok: true, synced };
  } catch (error) {
    return {
      ok: false,
      error: error instanceof Error ? error.message : String(error),
    };
  }
}

function getBestYoutubeSuggestion(): YoutubeChannelSuggestion | null {
  let best: YoutubeChannelSuggestion | null = null;
  for (const suggestion of tabYoutubeSuggestions.values()) {
    if (!best || suggestion.timestamp > best.timestamp) {
      best = suggestion;
    }
  }
  return best;
}

// Unified play finalization & queuing

const MAX_PLAY_FIELD_LEN = 250;

async function finalizeReadyPlay(
  np: NowPlaying,
  urlHint?: string | null,
  logTag = 'Finalized',
  endedAtMs?: number,
): Promise<{ logged: boolean; reason: string }> {
  if (urlHint) {
    np.sourceApp = getSourceApp(urlHint);
  } else if (np.site && (!np.sourceApp || np.sourceApp === 'Browser Extension')) {
    np.sourceApp = `${np.site} (Browser)`;
  }

  const normalized = normalize(np);
  if (!normalized) {
    return { logged: false, reason: 'filtered' };
  }

  if (recentPlayKeys.size > 100) {
    cleanupDedupMap();
  }

  const dedupKey = `${normalized.title.normalize('NFC').toLowerCase()}|${normalized.artist.normalize('NFC').toLowerCase()}`;
  const now = Date.now();
  const lastSeen = recentPlayKeys.get(dedupKey);
  if (lastSeen && (now - lastSeen) < DEDUP_WINDOW_MS) {
    return { logged: false, reason: 'duplicate' };
  }
  // Claim dedup slot synchronously before awaiting IndexedDB insert so concurrent
  // finalizations for the same track cannot race past the window.
  recentPlayKeys.set(dedupKey, now);

  let inserted = false;
  try {
    inserted = await queuePlay(normalized, endedAtMs);
  } catch (err) {
    if (recentPlayKeys.get(dedupKey) === now) {
      recentPlayKeys.delete(dedupKey);
    }
    throw err;
  }
  if (!inserted) {
    return { logged: false, reason: 'duplicate' };
  }
  console.log(`[Tempo] ▶ ${logTag}: "${normalized.title}" by ${normalized.artist} (${Math.round(normalized.listenedMs / 1000)}s listened)`);
  return { logged: true, reason: 'logged' };
}

async function queuePlay(np: NowPlaying, endedAtMs?: number): Promise<boolean> {
  const play: Omit<Play, 'id'> = {
    title: cleanTitle(np.title).slice(0, MAX_PLAY_FIELD_LEN),
    artist: cleanArtist(np.artist).slice(0, MAX_PLAY_FIELD_LEN),
    album: np.album.slice(0, MAX_PLAY_FIELD_LEN),
    durationMs: np.durationMs,
    timestampUtc: endedAtMs ?? Date.now(),
    sourceApp: np.sourceApp.slice(0, MAX_PLAY_FIELD_LEN),
    status: 'queued',
    listenedMs: np.listenedMs,
    skipped: np.skipped,
    replayCount: np.replayCount,
    isMuted: np.isMuted,
    completionPercentage: np.completionPercentage,
    pauseCount: np.pauseCount,
    seekCount: np.seekCount,
    sessionId: np.sessionId,
    site: np.site ?? '',
    contentType: np.contentType,
    volumeLevel: np.volumeLevel,
    anomalies: np.anomalies ?? [],
    totalPauseDurationMs: np.totalPauseDurationMs ?? 0,
    positionUpdatesCount: np.positionUpdatesCount ?? 0,
  };

  const result = await storage.insertPlayIfNotRecent(play, DEDUP_WINDOW_MS);
  if (!result.inserted) {
    console.log(`[Tempo] Skipped duplicate in DB: "${play.title}"`);
    return false;
  }

  scheduleBadgeUpdate();
  void adjustSyncInterval().catch(() => {});
  return true;
}

// Badge update (debounced)

function scheduleBadgeUpdate(): void {
  if (Date.now() < _badgeSuccessUntil) return;
  if (_badgeTimer) return; // Already scheduled
  _badgeTimer = setTimeout(async () => {
    _badgeTimer = null;
    if (Date.now() < _badgeSuccessUntil) return;
    try {
      const count = await storage.getQueueCount();
      if (count > 0) {
        chrome.action.setBadgeText({ text: String(count) });
        chrome.action.setBadgeBackgroundColor({ color: '#7c5cff' });
      } else {
        chrome.action.setBadgeText({ text: '' });
      }
    } catch { /* Service worker context may be invalid */ }
  }, 1000);
}

async function removePreviousPairingPermission(nextPairing: { phoneIp?: string; phonePort?: number }): Promise<void> {
  try {
    const previous = await storage.getPairing();
    if (!previous) return;

    const previousOrigin = hostOriginPattern(previous.phoneIp, previous.phonePort);
    const nextOrigin = hostOriginPattern(nextPairing.phoneIp ?? '', nextPairing.phonePort ?? 0);
    if (previousOrigin !== nextOrigin) {
      await removeHostPermission(previousOrigin);
    }
  } catch {
    /* Non-critical */
  }
}

// Persist tracker state (debounced)

let persistTimer: ReturnType<typeof setTimeout> | null = null;
let lastPersistSignature = '';
let lastPersistAt = 0;
const TRACKER_PERSIST_DEBOUNCE_MS = 3_000;
const TRACKER_PERSIST_MAX_DELAY_MS = 15_000;

function buildPersistSignature(states: TabTrackState[]): string {
  return states.map(state => [
    state.tabId,
    state.trackKey,
    state.mediaId ?? '',
    Math.floor(state.accumulatedListenMs / 10_000),
    Math.floor(state.lastPositionMs / 10_000),
    state.wasPlaying ? 1 : 0,
    state.isMuted ? 1 : 0,
    state.eligible ? 1 : 0,
    state.pausedSince ? 1 : 0,
    state.awaitingMediaReset ? 1 : 0,
    state.hasAdvancingPosition ? 1 : 0,
    state.pauseCount,
    state.seekCount,
    state.replayCount,
  ].join(':')).join('|');
}

function writeTrackerStateNow(
  preSerializedStates?: TabTrackState[],
  preComputedSignature?: string,
): Promise<void> {
  const states = preSerializedStates ?? tracker.serializeAll();
  // Micro-opt: skip signature string building entirely when nothing to persist.
  const signature = preComputedSignature ?? (states.length > 0 ? buildPersistSignature(states) : '');
  lastPersistSignature = signature;
  lastPersistAt = Date.now();
  return storage.saveSessionState(states).catch(err => {
    console.warn('[Tempo] Failed to persist tracker state:', err);
  });
}

function persistTrackerState(): void {
  if (persistTimer) return; // Already scheduled — coalesce writes
  persistTimer = setTimeout(() => {
    persistTimer = null;
    const states = tracker.serializeAll();
    const signature = states.length > 0 ? buildPersistSignature(states) : '';
    if (signature === lastPersistSignature && (Date.now() - lastPersistAt) < TRACKER_PERSIST_MAX_DELAY_MS) {
      return;
    }
    void writeTrackerStateNow(states, signature);
  }, TRACKER_PERSIST_DEBOUNCE_MS);
}

/**
 * Flush tracker state to session storage immediately, bypassing the debounce.
 * Used at finalization points (track logged, tab closed, stale sweep) where a
 * service-worker hibernation before the debounce timer fires would otherwise
 * lose the finalized state and let a stale session be restored and re-counted.
 */
function persistTrackerStateNow(): Promise<void> {
  if (persistTimer) {
    clearTimeout(persistTimer);
    persistTimer = null;
  }
  return writeTrackerStateNow();
}

// Clean up dedup map

function cleanupDedupMap(): void {
  const now = Date.now();
  for (const [key, ts] of recentPlayKeys) {
    if (now - ts > DEDUP_WINDOW_MS * 2) {
      recentPlayKeys.delete(key);
    }
  }
}

// Stale-session sweep
//
// Finalizes tracking sessions that went silent while marked as playing. This is
// the safety net that makes plays register WITHOUT the popup being open: when a
// tab is killed, the laptop lid closes, or the service worker hibernates and
// misses the track-end message, the accrued listen time would otherwise be lost
// until the user happened to open the popup.
//
// Hidden playing tabs heartbeat every 60s (HIDDEN_HEARTBEAT_MS), so a session
// silent for longer than 150s is genuinely dead, not just throttled.

const SWEEP_STALE_ALARM_NAME = 'tempo-sweep-stale';
const SWEEP_STALE_AFTER_MS = 150_000;

async function runStaleSweep(): Promise<void> {
  await trackerRestoreGate();
  // Dedup-map cleanup was previously the 'tempo-dedup-cleanup' alarm job;
  // it now rides along with the sweep cadence.
  cleanupDedupMap();

  const candidates = tracker.listStaleSessionTabIds(SWEEP_STALE_AFTER_MS);
  if (candidates.length === 0) {
    await armSweepAlarm();
    return;
  }

  // A session being silent does NOT prove the tab is dead: Firefox/Zen can
  // clamp background timers hard enough that a live playing tab misses the
  // 150s window. chrome.tabs.audible is the ground truth — if the tab is
  // still making sound, leave the session alone and let it keep accruing.
  const alive = new Set<number>();
  await Promise.all(candidates.map(async (tabId) => {
    try {
      const tab = await chrome.tabs.get(tabId);
      if (tab.audible) alive.add(tabId);
    } catch {
      // Tab no longer exists — safe to sweep.
    }
  }));

  const prevUrls = new Map<number, string | null>();
  for (const tabId of candidates) {
    if (!alive.has(tabId)) {
      prevUrls.set(tabId, tracker.getTabUrl(tabId));
    }
  }

  const swept = tracker.sweepStaleSessions(SWEEP_STALE_AFTER_MS, alive);

  for (const { tabId, event } of swept) {
    if (event.type === TrackEventType.ReadyToLog) {
      await finalizeReadyPlay(event.nowPlaying, prevUrls.get(tabId), `Finalized stale session (tab ${tabId})`, event.endedAtMs);
    }
    tabNowPlaying.delete(tabId);
    tabYoutubeSuggestions.delete(tabId);
  }

  if (swept.length > 0) {
    await persistTrackerStateNow();
    scheduleBadgeUpdate();
  }
  await armSweepAlarm();
}

/**
 * Earliest moment a PLAYING session could need sweeping, or null when none
 * exists. Drives the one-shot sweep alarm. Paused / already-finalizable
 * sessions deliberately yield no deadline: sweepStaleSessions skips them, so
 * keeping an alarm alive for them only burns wakeups.
 */
function nextSweepDeadlineMs(): number | null {
  const earliestPollTime = tracker.getEarliestPlayingLastPollTime();
  return earliestPollTime === null ? null : earliestPollTime + SWEEP_STALE_AFTER_MS;
}

/**
 * Re-arm the stale-session sweep alarm from current tracker state.
 *
 * One-shot instead of periodic: it fires exactly when the oldest
 * silent-but-marked-playing session crosses SWEEP_STALE_AFTER_MS, then
 * re-arms from fresh state. An early fire (session resumed ticking meanwhile)
 * is a cheap no-op that reschedules — self-correcting. Between listens the
 * alarm retires entirely instead of waking the worker every minute.
 */
async function armSweepAlarm(): Promise<void> {
  const deadline = nextSweepDeadlineMs();
  if (deadline === null) {
    if (_sweepAlarmActive) {
      await chrome.alarms.clear(SWEEP_STALE_ALARM_NAME);
      _sweepAlarmActive = false;
    }
    return;
  }
  const delayMin = Math.max((deadline - Date.now()) / 60_000, 0.5);
  chrome.alarms.create(SWEEP_STALE_ALARM_NAME, { delayInMinutes: delayMin });
  _sweepAlarmActive = true;
}

/** Lazily arm the sweep alarm; no-op while already armed. */
async function ensureSweepAlarm(): Promise<void> {
  if (_sweepAlarmActive) return;
  await armSweepAlarm();
}

// Alarm handlers (consolidated)

chrome.alarms.onAlarm.addListener(async (alarm) => {
  switch (alarm.name) {
    case SYNC_ALARM_NAME: {
      console.log('[Tempo] Auto-sync triggered');
      try {
        const settings = await storage.getSettings();
        if (settings.offlineMode) return;

        const pairing = await storage.getPairing();
        if (!pairing) return;

        await syncToPhone();
        scheduleBadgeUpdate();
        await adjustSyncInterval();
        if (tracker.hasActivePlayback()) {
          phoneSocket.ensureConnected();
        }
      } catch (err) {
        console.warn('[Tempo] Auto-sync failed:', err);
      }
      break;
    }

    case RETRY_ALARM_NAME: {
      console.log('[Tempo] Retry sync triggered');
      try {
        await syncToPhone();
        scheduleBadgeUpdate();
        await adjustSyncInterval();
        if (tracker.hasActivePlayback()) {
          phoneSocket.ensureConnected();
        }
      } catch (err) {
        // syncToPhone's catch already classified the error and scheduled the
        // next retry with exponential backoff — do NOT override it here.
        console.warn('[Tempo] Retry sync failed:', err);
      }
      break;
    }

    case HEARTBEAT_ALARM_NAME: {
      // An established WebSocket already proves reachability+auth via its 25s
      // signed pings — skip the redundant HTTP round-trip in that state.
      const result = await executeHeartbeat(phoneSocket.state === SocketState.Connected);
      if (result.invalidated) {
        phoneSocket.disconnect();
        chrome.runtime.sendMessage({ type: MessageType.PairingInvalidated }).catch(() => {});
      }
      break;
    }

    case TOKEN_REFRESH_ALARM_NAME: {
      await refreshToken();
      break;
    }

    case RECONNECT_ALARM_NAME:
    case KEEPALIVE_ALARM_NAME: {
      phoneSocket.handleAlarm(alarm.name);
      break;
    }

    case 'tempo-dedup-cleanup': {
      // Legacy alarm — dedup cleanup now runs inside runStaleSweep. Clear any
      // leftover registration from upgraded installs.
      chrome.alarms.clear('tempo-dedup-cleanup').catch(() => {});
      break;
    }

    case SWEEP_STALE_ALARM_NAME: {
      await runStaleSweep();
      break;
    }

    case PAIRING_DISCOVERY_ALARM_NAME: {
      await discoveryController.handleAlarm(alarm.name);
      break;
    }
  }
});

// Network-change & wake recovery (debounced so rapid WiFi transitions coalesce)
let _networkRecoveryTimer: ReturnType<typeof setTimeout> | null = null;

function scheduleNetworkRecovery(): void {
  if (_networkRecoveryTimer) clearTimeout(_networkRecoveryTimer);
  _networkRecoveryTimer = setTimeout(async () => {
    _networkRecoveryTimer = null;
    try {
      await ensureSettingsLoaded();
      if (_settings.offlineMode) return;

      resetRecoveryCooldown();
      await discoveryController.onNetworkChanged();

      const pairing = await storage.getPairing();
      if (!pairing) return;

      const hasPlayback = tracker.hasActivePlayback();
      const queueCount = await storage.getQueueCount();
      if (!hasPlayback && queueCount === 0) return;

      // Fast probe of saved IP first; only spin up ephemeral offscreen/WebRTC sniper if unreachable
      let needsSyncRecovery = false;
      const directProbe = await probePhoneEndpoint(pairing.phoneIp, pairing.phonePort, pairing.authToken, {
        timeoutMs: 1_500,
      });
      if (directProbe.outcome === 'ok') {
        if (hasPlayback) phoneSocket.ensureConnected();
      } else if (directProbe.outcome !== 'battery_critical' && directProbe.outcome !== 'auth_mismatch') {
        const healed = await quickHealPhoneAddress(pairing, { forceLocalProbe: true });
        if (healed) {
          if (hasPlayback) {
            if (healed.ip !== pairing.phoneIp || healed.port !== pairing.phonePort) {
              await phoneSocket.reconnect();
            } else {
              phoneSocket.ensureConnected();
            }
          }
        } else {
          needsSyncRecovery = true;
        }
      }

      if (queueCount > 0) {
        await syncToPhone();
        scheduleBadgeUpdate();
        await adjustSyncInterval();
      } else if (needsSyncRecovery) {
        console.log('[Tempo] Network changed while idle with queued=0; skipping sync');
      }
    } catch {
      /* transient network transitions may fail silently */
    }
  }, 2_500);
}

try {
  self.addEventListener('online', () => {
    scheduleNetworkRecovery();
  });
  const navConn = (navigator as unknown as { connection?: { addEventListener?: (t: string, fn: () => void) => void } }).connection;
  navConn?.addEventListener?.('change', () => {
    scheduleNetworkRecovery();
  });
} catch { /* non-critical */ }

// Tab lifecycle

chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (changeInfo.mutedInfo?.muted === undefined && !changeInfo.url) return;
  if (changeInfo.url && tabYoutubeSuggestions.has(tabId)) {
    const existingSuggestion = tabYoutubeSuggestions.get(tabId);
    if (existingSuggestion && existingSuggestion.url !== changeInfo.url) {
      try {
        const nextUrl = new URL(changeInfo.url);
        const prevUrl = new URL(existingSuggestion.url);
        if (nextUrl.hostname !== prevUrl.hostname || nextUrl.pathname + nextUrl.search !== prevUrl.pathname + prevUrl.search) {
          tabYoutubeSuggestions.delete(tabId);
        }
      } catch {
        tabYoutubeSuggestions.delete(tabId);
      }
    }
  }
  if (_trackerRestored && !tracker.hasTab(tabId)) return;

  void withTabLock(tabId, async () => {
    await trackerRestoreGate();
    if (!tracker.hasTab(tabId)) return;

    if (changeInfo.url) {
      const prevUrl = tracker.getTabUrl(tabId);
      let hostChanged = false;
      try {
        const nextHost = new URL(changeInfo.url).hostname.toLowerCase();
        const prevHost = prevUrl ? new URL(prevUrl).hostname.toLowerCase() : null;
        if (prevHost && nextHost !== prevHost) {
          hostChanged = true;
        }
      } catch {
        hostChanged = true;
      }

      if (hostChanged) {
        const event = tracker.onPlaybackStopped(tabId);
        if (event.type === TrackEventType.ReadyToLog) {
          await finalizeReadyPlay(event.nowPlaying, prevUrl, 'Finalized on navigation', event.endedAtMs);
        }
        tabNowPlaying.delete(tabId);
        tabYoutubeSuggestions.delete(tabId);
        await persistTrackerStateNow();
        return;
      }
    }

    if (changeInfo.mutedInfo?.muted !== undefined) {
      tracker.setTabMuted(tabId, changeInfo.mutedInfo.muted);
      const snapshot = tracker.buildLiveSnapshotForTab(tabId);
      if (snapshot) {
        const urlForHost = tab.url || tracker.getTabUrl(tabId);
        let siteForSnap: string | null | undefined;
        if (urlForHost) {
          try {
            const host = new URL(urlForHost).hostname.toLowerCase();
            siteForSnap = extractSiteHost(host);
          } catch { /* keep existing */ }
        }
        formatSnapshotForTab(snapshot, urlForHost, siteForSnap);
        tabNowPlaying.set(tabId, snapshot);
      }
      persistTrackerState();
    }
  });
});

chrome.tabs.onRemoved.addListener((tabId) => {
  tabNowPlaying.delete(tabId);
  tabYoutubeSuggestions.delete(tabId);
  if (_trackerRestored && !tracker.hasTab(tabId)) return;
  void withTabLock(tabId, async () => {
    await trackerRestoreGate();
    const prevUrl = tracker.getTabUrl(tabId);
    const event = tracker.onPlaybackStopped(tabId);
    if (event.type === TrackEventType.ReadyToLog) {
      await finalizeReadyPlay(event.nowPlaying, prevUrl, 'Finalized on tab close', event.endedAtMs);
    }
    tabNowPlaying.delete(tabId);
    tabYoutubeSuggestions.delete(tabId);
    await persistTrackerStateNow();
  });
});

