/**
 * Popup UI logic for Tempo Stats extension.
 * Manages QR-based pairing, network auto-discovery, live playback state,
 * play queue inspection, and artist filtering.
 */


import { MessageType } from '../shared/types';
import type {
  NowPlaying,
  Play,
  Settings,
  PairingInfo,
  YoutubeChannelSuggestion,
  ConnectionHealth,
  ConnectionHistoryEntry,
  DiscoverySessionState,
  PendingQrSession,
  PhoneBatteryInfo,
  ProbeOutcome,
} from '../shared/types';
import type { SocketState } from '../shared/types';
import { pairingAgeDays } from '../shared/security';
import { normalizeChannelKey } from '../shared/yt-prompt';
import { probeLocalIpsViaWebRTC } from '../shared/local-ip-probe';
import type { SyncStatus } from '../background/sync';
import {
  decodeShortPairCode,
  parsePhoneAddress,
  parseQuickConnectCode,
  hostOriginPattern,
  MDNS_HOSTNAME,
  SERVER_PORT,
} from '../background/discovery';
import { getSiteSymbolId, resolveSiteThemeKey } from './site-theme';

const MANUAL_FALLBACK_AFTER_SECONDS = 30;
const TROUBLESHOOT_REVEAL_AFTER_SECONDS = 15;
const IS_FIREFOX = navigator.userAgent.includes('Firefox');

// Consistent 2px stroke SVG icon templates (Lucide/Feather style)
const ICON_SYNC = '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polyline points="23 4 23 10 17 10"></polyline><polyline points="1 20 1 14 7 14"></polyline><path d="M3.51 9a9 9 0 0 1 14.85-3.36L23 10M1 14l4.64 4.36A9 9 0 0 0 20.49 15"></path></svg>';
const ICON_RETRY = '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21.5 2v6h-6"></path><path d="M21.34 15.57a10 10 0 1 1-.57-8.38l.56-1.19"></path></svg>';
const ICON_WIFI = '<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12.55a11 11 0 0 1 14.08 0"></path><path d="M1.42 9a16 16 0 0 1 21.16 0"></path><path d="M8.53 16.11a6 6 0 0 1 6.95 0"></path><line x1="12" y1="20" x2="12.01" y2="20"></line></svg>';
const ICON_SCAN_CHECK = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polyline points="20 6 9 17 4 12"></polyline></svg>';
const ICON_X = '<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><line x1="18" y1="6" x2="6" y2="18"></line><line x1="6" y1="6" x2="18" y2="18"></line></svg>';

// WebRTC local IP discovery
//
// RTCPeerConnection exposes the machine's actual LAN IP via ICE candidates.
// This works in Chrome & Firefox extensions with no extra permissions and takes
// <800ms with empty iceServers (purely local host candidates, no STUN).
//
async function getLocalIPsViaWebRTC(): Promise<string[]> {
  return probeLocalIpsViaWebRTC(350);
}

let cachedLocalIpHints: string[] | null = null;
let cachedLocalIpHintsAt = 0;
const LOCAL_IP_HINTS_TTL_MS = 5_000;

async function getLocalIpHintsCached(forceRefresh = false): Promise<string[]> {
  if (!forceRefresh && cachedLocalIpHints !== null && Date.now() - cachedLocalIpHintsAt < LOCAL_IP_HINTS_TTL_MS) {
    return cachedLocalIpHints;
  }
  const ips = await getLocalIPsViaWebRTC();
  cachedLocalIpHints = ips;
  cachedLocalIpHintsAt = Date.now();
  return ips;
}


type DiscoveryState = 'qr' | 'scanning' | 'manual' | 'success';

let currentNowPlaying: NowPlaying | null = null;
let lastNpIdentity = '';     // identity gate for now-playing DOM writes
let currentYoutubeSuggestion: YoutubeChannelSuggestion | null = null;
let currentPairing: PairingInfo | null = null;
let currentQueueCount = 0;
let currentQueuePlays: Play[] = [];
let queueFilter: 'all' | 'queued' | 'failed' = 'all';
let lastSyncStatusSnapshot: SyncStatus | null = null;
let currentTrackingEnabled = true;
let currentOfflineMode = false;
let idleStatsSummary = '';
let idleStatsTotal = 0;
let idleStatsSecondLabel = 'Top artist';
let idleStatsSecondValue = '—';
let currentPairingToken: string | null = null;
let qrExpiryCache = 0;       // mirror of the stored QR expiry so the countdown tick needs no storage reads
let lastRenderedQrToken = '';
let manualAutoShownForStart = 0;
let currentHistoryEntries: ConnectionHistoryEntry[] = [];
// Channels the user dismissed/blocked from this popup session. The service
// worker is the authority for snoozing — this set only shields against an
// in-flight poll response that was generated before the click landed.
const locallyResolvedYtKeys = new Set<string>();

function filterResolvedSuggestion(suggestion: YoutubeChannelSuggestion | null): YoutubeChannelSuggestion | null {
  if (!suggestion) return null;
  return locallyResolvedYtKeys.has(normalizeChannelKey(suggestion.channel)) ? null : suggestion;
}

// Tracks the current discovery UI screen so tab switches don't reset it.
// Only reset to 'qr' when explicitly starting fresh (unpair / refresh QR).
let discoveryUIState: DiscoveryState = 'qr';

let npPollTimer: ReturnType<typeof setInterval> | null = null;
let npPollInFlight = false;
let qrCountdownTimer: ReturnType<typeof setInterval> | null = null;
let pairingElapsedTimer: ReturnType<typeof setInterval> | null = null;
let lastHomeStateKey = '';

function isNowPlayingTabActive(): boolean {
  return document.querySelector('.tab-btn[data-tab="now-playing"]')?.classList.contains('active') ?? false;
}

// Tab Switching

const tabBtns   = document.querySelectorAll<HTMLButtonElement>('.tab-btn');
const tabPanels = document.querySelectorAll<HTMLElement>('.tab-panel');

function isPairingTabActive(): boolean {
  return document.querySelector('.tab-btn[data-tab="pairing"]')?.classList.contains('active') ?? false;
}

function switchTab(tabId: string) {
  tabBtns.forEach(b => {
    b.classList.remove('active');
    b.setAttribute('aria-selected', 'false');
    b.setAttribute('tabindex', '-1');
  });
  tabPanels.forEach(p => {
    p.classList.remove('active');
    p.hidden = true;
  });
  const btn = document.querySelector<HTMLButtonElement>(`.tab-btn[data-tab="${tabId}"]`);
  if (btn) {
    btn.classList.add('active');
    btn.setAttribute('aria-selected', 'true');
    btn.setAttribute('tabindex', '0');
  }
  const tabOrder = ['now-playing', 'queue', 'pairing', 'artists', 'settings'];
  const tabIndex = tabOrder.indexOf(tabId);
  const tabNav = document.getElementById('tab-nav');
  if (tabNav && tabIndex >= 0) {
    tabNav.style.setProperty('--active-tab', String(tabIndex));
  }
  const panel = document.getElementById(`tab-${tabId}`);
  if (panel) {
    panel.classList.add('active');
    panel.hidden = false;
  }
  switch (tabId) {
    case 'now-playing': refreshNowPlaying(); break;
    case 'queue':       refreshQueue();      break;
    case 'pairing':     refreshPairing();    break;
    case 'artists':     refreshArtists();    break;
    case 'settings':    refreshSettings();   break;
  }
}

// Permission to reach http://*:8765/* is declared as a required host_permission
// in manifest.json — granted at install, no runtime request needed.
tabBtns.forEach(btn => btn.addEventListener('click', () => switchTab(btn.dataset.tab!)));

document.getElementById('socket-indicator')?.addEventListener('click', () => switchTab('pairing'));

// WAI-ARIA Tabs keyboard navigation (ArrowLeft, ArrowRight, Home, End).
document.querySelector('.tab-nav')?.addEventListener('keydown', (e) => {
  const key = (e as KeyboardEvent).key;
  if (key !== 'ArrowLeft' && key !== 'ArrowRight' && key !== 'Home' && key !== 'End') return;
  e.preventDefault();
  const btns = Array.from(tabBtns);
  const idx  = btns.findIndex(b => b.classList.contains('active'));
  let next: HTMLButtonElement;
  if (key === 'Home') {
    next = btns[0];
  } else if (key === 'End') {
    next = btns[btns.length - 1];
  } else {
    next = key === 'ArrowRight'
      ? btns[(idx + 1) % btns.length]
      : btns[(idx - 1 + btns.length) % btns.length];
  }
  switchTab(next.dataset.tab!);
  next.focus();
});

// Utility

function send(type: string, data?: any): Promise<any> {
  return chrome.runtime.sendMessage({ type, ...data });
}

// Toast feedback

let toastTimer: number | undefined;

function toast(message: string, kind: 'success' | 'error' | 'info' = 'info'): void {
  const el = document.getElementById('toast');
  if (!el) return;
  el.textContent = message;
  el.classList.remove('toast-success', 'toast-error');
  if (kind === 'success') el.classList.add('toast-success');
  if (kind === 'error')   el.classList.add('toast-error');
  el.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove('show'), 2600);
}

// Two-step inline confirm: first click arms the button, second click fires.
// Replaces native confirm() which is unavailable in MV3 popups.
const armTimers = new WeakMap<HTMLButtonElement, ReturnType<typeof setTimeout>>();

function restoreArmedButton(btn: HTMLButtonElement): void {
  const prevTimer = armTimers.get(btn);
  if (prevTimer !== undefined) {
    clearTimeout(prevTimer);
    armTimers.delete(btn);
  }
  btn.classList.remove('armed');
  if (btn.dataset.origHtml !== undefined) {
    btn.innerHTML = btn.dataset.origHtml;
    delete btn.dataset.origHtml;
  }
  if (btn.dataset.origAriaLabel !== undefined) {
    btn.setAttribute('aria-label', btn.dataset.origAriaLabel);
    delete btn.dataset.origAriaLabel;
  } else {
    btn.removeAttribute('aria-label');
  }
}

function armToConfirm(btn: HTMLButtonElement, armedLabel: string, onConfirm: () => void): void {
  if (btn.classList.contains('armed')) {
    restoreArmedButton(btn);
    onConfirm();
    return;
  }
  const prevTimer = armTimers.get(btn);
  if (prevTimer !== undefined) clearTimeout(prevTimer);

  const original = btn.innerHTML;
  const origAria = btn.getAttribute('aria-label');
  btn.dataset.origHtml = original;
  if (origAria !== null) btn.dataset.origAriaLabel = origAria;
  else delete btn.dataset.origAriaLabel;

  btn.classList.add('armed');
  btn.textContent = armedLabel;
  btn.setAttribute('aria-label', `${armedLabel} — press again to confirm`);

  const timer = setTimeout(() => {
    if (btn.classList.contains('armed')) {
      restoreArmedButton(btn);
    }
  }, 3000);
  armTimers.set(btn, timer);
}

function formatDuration(ms: number): string {
  if (ms <= 0) return '0s';
  const s = Math.floor(ms / 1000);
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60), rs = s % 60;
  if (m < 60) return `${m}m ${rs}s`;
  return `${Math.floor(m / 60)}h ${m % 60}m`;
}

function timeAgo(dateStr: string): string {
  const diff = Date.now() - new Date(dateStr).getTime();
  const m = Math.floor(diff / 60_000);
  if (m < 1)  return 'Just now';
  if (m < 60) return `${m}m ago`;
  const h = Math.floor(m / 60);
  if (h < 24) return `${h}h ago`;
  return `${Math.floor(h / 24)}d ago`;
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

const VALID_STATUSES = new Set(['queued', 'synced', 'failed']);
function sanitizeStatus(s: string): string {
  return VALID_STATUSES.has(s) && /^[a-z]+$/.test(s) ? s : 'unknown';
}

// Home State

function syncNowModeBanner(): void {
  const banner = document.getElementById('now-mode-banner');
  const titleEl = document.getElementById('now-mode-banner-title');
  const copyEl = document.getElementById('now-mode-banner-copy');
  const actionBtn = document.getElementById('now-mode-banner-action') as HTMLButtonElement | null;
  if (!banner || !titleEl || !copyEl || !actionBtn) return;

  if (!currentTrackingEnabled) {
    banner.hidden = false;
    banner.className = 'inline-banner mode-banner mode-banner-error';
    titleEl.textContent = 'Tracking is paused';
    copyEl.textContent = 'Browser music playback will not be recorded.';
    actionBtn.textContent = 'Resume';
    actionBtn.dataset.modeAction = 'enable-tracking';
  } else if (currentOfflineMode) {
    banner.hidden = false;
    banner.className = 'inline-banner mode-banner';
    titleEl.textContent = 'Offline mode active';
    copyEl.textContent = 'Plays queue locally until you turn offline mode off.';
    actionBtn.textContent = 'Go online';
    actionBtn.dataset.modeAction = 'disable-offline';
  } else {
    banner.hidden = true;
    delete actionBtn.dataset.modeAction;
  }
}

function refreshHomeState() {
  syncNowModeBanner();

  const nextHomeKey = [
    currentPairing ? 1 : 0,
    currentNowPlaying?.title ?? '',
    currentYoutubeSuggestion?.channel ?? '',
    currentQueueCount,
    currentTrackingEnabled ? 1 : 0,
    currentOfflineMode ? 1 : 0,
    idleStatsSummary,
    idleStatsTotal,
    idleStatsSecondLabel,
    idleStatsSecondValue,
  ].join('|');
  if (nextHomeKey === lastHomeStateKey) return;
  lastHomeStateKey = nextHomeKey;

  const pill     = document.getElementById('home-status-pill')!;
  const title    = document.getElementById('home-title')!;
  const copy     = document.getElementById('home-copy')!;
  const primary  = document.getElementById('home-primary-action') as HTMLButtonElement;
  const second   = document.getElementById('home-secondary-action') as HTMLButtonElement;
  const emTitle  = document.getElementById('np-empty-title')!;
  const emCopy   = document.getElementById('np-empty-copy')!;
  const banner   = document.getElementById('queue-banner')!;
  const heroCard = document.getElementById('home-hero-card')!;
  const emptyEl  = document.getElementById('np-empty')!;
  const idleStatsStrip = document.getElementById('idle-stats-strip');
  const idleStatsText  = document.getElementById('idle-stats-text');
  const idleQueueBtn   = document.getElementById('idle-open-queue') as HTMLButtonElement | null;

  banner.style.display = currentPairing ? 'none' : '';

  if (!currentPairing) {
    heroCard.hidden = false;
    emptyEl.hidden = true;
    pill.textContent  = 'Setup required';
    title.textContent = 'Connect your Tempo app';
    copy.textContent  = 'Pair your phone by scanning the QR code in the Pair tab.';
    primary.textContent = 'Scan to connect';
    second.textContent  = currentQueueCount > 0 ? `View queue (${currentQueueCount})` : 'View queue';
    return;
  }

  // Paired: never show the unpaired setup hero alongside playback or idle state.
  heroCard.hidden = true;

  if (currentNowPlaying?.title || currentYoutubeSuggestion) {
    emptyEl.hidden = true;
    return;
  }

  emptyEl.hidden = false;
  const statusPill = document.getElementById('np-empty-status-pill');
  const statusPillText = document.getElementById('np-empty-status-text');
  if (statusPill && statusPillText) {
    statusPill.classList.remove('is-active', 'is-warning', 'is-paused');
    if (!currentTrackingEnabled) {
      statusPill.classList.add('is-paused');
      statusPillText.textContent = 'Tracking paused';
    } else if (currentOfflineMode) {
      statusPill.classList.add('is-warning');
      statusPillText.textContent = 'Offline mode';
    } else {
      statusPill.classList.add('is-active');
      statusPillText.textContent = 'Tracking active';
    }
  }

  if (currentQueueCount > 0) {
    emTitle.textContent = `${currentQueueCount} play${currentQueueCount === 1 ? '' : 's'} waiting to sync`;
    emCopy.textContent = currentOfflineMode
      ? 'Queued locally while offline mode is active.'
      : 'Start another track or open Queue to sync now.';
  } else {
    emTitle.textContent = currentTrackingEnabled ? 'Ready to track' : 'Tracking paused';
    emCopy.textContent = currentTrackingEnabled
      ? 'Play music on YouTube Music, Spotify Web, SoundCloud, Apple Music, Tidal, or 8 other sites.'
      : 'Resume tracking above to log music from supported browser tabs.';
  }

  const idlePlaysEl = document.getElementById('idle-stat-plays');
  const idleSecondLabelEl = document.getElementById('idle-stat-second-label');
  const idleSecondEl = document.getElementById('idle-stat-second');
  if (idleStatsStrip && idleStatsText) {
    if (idleStatsSummary) {
      idleStatsStrip.hidden = false;
      idleStatsText.textContent = idleStatsSummary;
      if (idlePlaysEl) idlePlaysEl.textContent = String(idleStatsTotal);
      if (idleSecondLabelEl) idleSecondLabelEl.textContent = idleStatsSecondLabel;
      if (idleSecondEl) idleSecondEl.textContent = idleStatsSecondValue;
    } else {
      idleStatsStrip.hidden = true;
    }
  }
  if (idleQueueBtn) {
    idleQueueBtn.hidden = currentQueueCount === 0;
    if (currentQueueCount > 0) {
      idleQueueBtn.textContent = `View queue (${currentQueueCount})`;
    }
  }
}

// Now Playing

async function refreshNowPlaying() {
  if (npPollInFlight) return;
  npPollInFlight = true;
  try {
    // GetNowPlaying now carries `suggestion` too — one message instead of two.
    const resp = await send(MessageType.GetNowPlaying);
    const np: NowPlaying | null = resp?.nowPlaying ?? null;
    // The service worker filters snoozed/dismissed channels at the source, so
    // whatever arrives here is safe to offer as-is.
    const suggestion: YoutubeChannelSuggestion | null = resp?.suggestion ?? null;
    currentNowPlaying = np;
    currentYoutubeSuggestion = filterResolvedSuggestion(suggestion);
    renderNowPlaying(np, currentYoutubeSuggestion);
  } catch (err) {
    console.warn('[Tempo] refreshNowPlaying failed:', err);
  } finally {
    npPollInFlight = false;
  }
}

/**
 * Apply the YouTube channel suggestion card to the DOM. Identity-gated: the
 * text writes only run when the channel/title pair actually changes, and the
 * display toggle only flips on visibility transitions — a 2s poll tick that
 * changes nothing costs zero DOM work. The card renders independently of the
 * now-playing card so a suggestion never silently disappears just because
 * music is tracked in another tab.
 */
let lastYtSuggestionKey = '';

function renderYoutubeSuggestion(suggestion: YoutubeChannelSuggestion | null) {
  const youtubeEl = document.getElementById('youtube-suggestion')!;
  const key = suggestion ? `${suggestion.channel}|${suggestion.title}` : '';
  if (key === lastYtSuggestionKey) return;
  lastYtSuggestionKey = key;

  if (!suggestion) {
    youtubeEl.style.display = 'none';
    return;
  }
  youtubeEl.style.display = '';
  document.getElementById('youtube-suggestion-channel')!.textContent = suggestion.channel;
  document.getElementById('youtube-suggestion-track')!.textContent = suggestion.title
    ? suggestion.title
    : 'Allow this YouTube channel to log music plays automatically.';
}

/**
 * Apply now-playing + suggestion state to the DOM. Identity-gated: the heavy
 * card writes (class, title/artist/album/source, playing-state classes) run
 * only when `${title}|${artist}|${album}|${isPlaying}|${site}` changes; cheap
 * scalars that move continuously (progress, counts, mute badge) update every
 * tick regardless.
 */
function renderNowPlaying(np: NowPlaying | null, suggestion: YoutubeChannelSuggestion | null) {
  const emptyEl   = document.getElementById('np-empty')!;
  const contentEl = document.getElementById('np-content')!;

  renderYoutubeSuggestion(suggestion);

  if (!np?.title) {
    lastNpIdentity = '';
    if (suggestion) {
      emptyEl.hidden = true;
    }
    contentEl.style.display = 'none';
    refreshHomeState();
    return;
  }

  const sourceName = np.site || np.sourceApp || '';
  const siteKey = resolveSiteThemeKey(np.site, np.sourceApp);
  const identity = `${np.title}|${np.artist}|${np.album}|${np.isPlaying}|${sourceName}|${siteKey}`;

  // Always-on scalars — these change every tick even for the same track
  document.getElementById('np-listened')!.textContent    = formatDuration(np.listenedMs);
  document.getElementById('np-duration')!.textContent    = np.durationMs > 0 ? `/ ${formatDuration(np.durationMs)}` : '';
  document.getElementById('np-completion')!.textContent  = `${Math.round(np.completionPercentage)}%`;
  (document.getElementById('np-progress') as HTMLElement).style.width = `${Math.min(np.completionPercentage, 100)}%`;

  const pauseEl = document.getElementById('np-pause-count');
  const seekEl = document.getElementById('np-seek-count');
  const replayEl = document.getElementById('np-replay-count');
  if (pauseEl) {
    const span = pauseEl.querySelector('span');
    if (span) span.textContent = String(np.pauseCount);
    pauseEl.setAttribute('aria-label', `${np.pauseCount} pause${np.pauseCount === 1 ? '' : 's'}`);
  }
  if (seekEl) {
    const span = seekEl.querySelector('span');
    if (span) span.textContent = String(np.seekCount);
    seekEl.setAttribute('aria-label', `${np.seekCount} seek${np.seekCount === 1 ? '' : 's'}`);
  }
  if (replayEl) {
    const span = replayEl.querySelector('span');
    if (span) span.textContent = String(np.replayCount);
    replayEl.setAttribute('aria-label', `${np.replayCount} replay${np.replayCount === 1 ? '' : 's'}`);
  }
  document.getElementById('np-mute-badge')!.style.display  = np.isMuted ? '' : 'none';

  if (identity !== lastNpIdentity) {
    lastNpIdentity = identity;

    emptyEl.hidden          = true;
    contentEl.style.display = '';

    contentEl.className = `np-card surface-obsidian src-${siteKey}`;

    document.getElementById('np-title')!.textContent       = np.title;
    document.getElementById('np-artist')!.textContent      = np.artist || 'Unknown Artist';
    document.getElementById('np-album')!.textContent       = np.album || '';
    document.getElementById('np-source')!.textContent      = sourceName || 'Web Browser';

    const diskIconUse = document.getElementById('np-disk-icon-use');
    if (diskIconUse) {
      diskIconUse.setAttribute('href', getSiteSymbolId(siteKey));
    }

    // Toggle disk rotation & artist glow based on playback state
    const diskEl = document.getElementById('np-disk');
    const artistEl = document.getElementById('np-artist');
    if (diskEl) {
      if (sourceName) {
        diskEl.setAttribute('title', sourceName);
      } else {
        diskEl.removeAttribute('title');
      }
      if (np.isPlaying) {
        diskEl.classList.add('playing');
      } else {
        diskEl.classList.remove('playing');
      }
    }
    if (artistEl) {
      if (np.isPlaying) {
        artistEl.classList.add('np-artist-glowing');
      } else {
        artistEl.classList.remove('np-artist-glowing');
      }
    }
  }

  refreshHomeState();
}

function startNpPolling() {
  if (npPollTimer) return;
  // First paint comes from the bootstrap payload (see init()); the poll then
  // keeps state fresh every 2 s while the Now Playing tab is visible.
  npPollTimer = setInterval(() => {
    if (document.hidden || !isNowPlayingTabActive() || npPollInFlight) return;
    void refreshNowPlaying();
  }, 2000);
}

// Queue

const MAX_INPUT_LEN = 100;

// Human-readable labels for classified sync errors (mirrors SyncErrorKind).
const SYNC_ERROR_LABELS: Record<string, string> = {
  rate_limited: 'Phone asked us to slow down',
  auth: 'Phone rejected the connection (auth)',
  rejected: 'Phone rejected the data',
  server: 'Phone server error',
  network: 'Network error',
  unreachable: 'Phone unreachable',
  battery: 'Phone battery critically low',
  unknown: 'Sync failed',
};

function formatCountdown(ms: number): string {
  const s = Math.max(1, Math.ceil(ms / 1000));
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  return `${m}m ${s % 60}s`;
}

/**
 * Render the sync status line with classified error detail, rate-limit
 * countdown, and next-retry time — instead of a raw error string.
 */
function renderSyncStatus(el: HTMLElement, status: SyncStatus | null | undefined): void {
  lastSyncStatusSnapshot = status ?? null;
  const now = Date.now();

  if (status?.isSyncing) {
    el.textContent = 'Syncing…';
    el.className = 'sync-status syncing';
    return;
  }

  const rateLimitedUntil = typeof status?.rateLimitedUntil === 'number' ? status.rateLimitedUntil : null;
  if (rateLimitedUntil !== null && rateLimitedUntil > now) {
    el.textContent = `Rate limited — retrying in ${formatCountdown(rateLimitedUntil - now)} (plays stay queued)`;
    el.className = 'sync-status warning';
    return;
  }

  const kind: string | null = status?.lastErrorKind ?? null;
  if (kind && status?.lastSyncResult?.startsWith('Failed')) {
    const label = SYNC_ERROR_LABELS[kind] ?? 'Sync failed';
    const http = typeof status.lastErrorStatus === 'number' ? ` (HTTP ${status.lastErrorStatus})` : '';
    const retry = typeof status.nextRetryAt === 'number' && status.nextRetryAt > now
      ? ` — retry in ${formatCountdown(status.nextRetryAt - now)}`
      : '';
    const tone = kind === 'rate_limited' || kind === 'battery' ? 'warning' : 'error';
    el.textContent = `${label}${http}${retry}`;
    el.className = `sync-status ${tone}`;
    return;
  }

  el.textContent = status?.lastSyncTime
    ? `Last sync: ${timeAgo(status.lastSyncTime)} — ${status.lastSyncResult ?? ''}`
    : (currentPairing ? 'Not synced yet' : 'Pair your phone to start syncing');
  el.className = 'sync-status';
}

function applyQueueCount(count: number) {
  currentQueueCount = count;
  document.getElementById('queue-count')!.textContent = String(currentQueueCount);
  const badge = document.getElementById('queue-tab-badge');
  if (badge) {
    if (count > 0) {
      badge.hidden = false;
      badge.textContent = count > 99 ? '99+' : String(count);
    } else {
      badge.hidden = true;
    }
  }
}

function updateQueueToolbar(plays: Play[]) {
  const syncBtn = document.getElementById('btn-sync-now') as HTMLButtonElement | null;
  const retryBtn = document.getElementById('btn-retry-failed') as HTMLButtonElement | null;
  const clearBtn = document.getElementById('btn-clear-queue') as HTMLButtonElement | null;
  const countLabel = document.getElementById('queue-count-label');

  const failedCount = plays.filter(p => p.status === 'failed').length;
  const queuedCount = plays.filter(p => p.status === 'queued').length;

  if (countLabel) {
    const noun = currentQueueCount === 1 ? 'play' : 'plays';
    countLabel.textContent = failedCount > 0
      ? `${noun} queued (${failedCount} failed)`
      : `${noun} queued`;
  }

  if (syncBtn && !syncBtn.dataset.busy) {
    syncBtn.disabled = queuedCount === 0 || !currentPairing;
  }
  if (retryBtn && !retryBtn.dataset.busy) {
    retryBtn.disabled = failedCount === 0;
  }
  if (clearBtn && !clearBtn.classList.contains('armed')) {
    clearBtn.disabled = queuedCount === 0;
  }
}

function renderQueueItems(plays: Play[]) {
  currentQueuePlays = plays;
  updateQueueToolbar(plays);

  const filtersEl = document.getElementById('queue-filters');
  if (filtersEl) {
    filtersEl.hidden = plays.length === 0;
    filtersEl.querySelectorAll<HTMLButtonElement>('.filter-chip').forEach(chip => {
      const isActive = chip.dataset.filter === queueFilter;
      chip.classList.toggle('active', isActive);
      chip.setAttribute('aria-pressed', String(isActive));
    });
  }

  const filtered = queueFilter === 'all'
    ? plays
    : plays.filter(p => p.status === queueFilter);

  const failedReason = lastSyncStatusSnapshot?.lastErrorKind
    ? (SYNC_ERROR_LABELS[lastSyncStatusSnapshot.lastErrorKind] ?? 'Sync failed')
    : 'Sync failed — tap Retry';

  const listEl = document.getElementById('queue-list')!;
  if (plays.length === 0) {
    listEl.innerHTML = '<div class="empty-state"><p class="text-muted">No plays in queue</p></div>';
    return;
  }
  if (filtered.length === 0) {
    listEl.innerHTML = `<div class="empty-state"><p class="text-muted">No ${escapeHtml(queueFilter)} plays</p></div>`;
    return;
  }

  listEl.innerHTML = filtered.map(p => {
    const status = sanitizeStatus(p.status);
    const title = escapeHtml(p.title);
    const errorHtml = status === 'failed'
      ? `<div class="queue-item-error">${escapeHtml(failedReason)}</div>`
      : '';
    return `
      <div class="queue-item" data-id="${p.id ?? ''}">
        <div class="queue-item-info">
          <div class="queue-item-title">${title}</div>
          <div class="queue-item-artist">${escapeHtml(p.artist || 'Unknown')} · ${formatDuration(p.listenedMs)}</div>
          ${errorHtml}
        </div>
        <span class="queue-item-status ${status}">${status}</span>
        <button type="button" class="queue-item-delete" data-id="${p.id ?? ''}" title="Remove from queue" aria-label="Remove ${title} from queue">
          ${ICON_X}
        </button>
      </div>`;
  }).join('');
}

document.getElementById('queue-filters')?.addEventListener('click', (e) => {
  const chip = (e.target as HTMLElement).closest('.filter-chip') as HTMLButtonElement | null;
  if (!chip) return;
  const f = chip.dataset.filter as 'all' | 'queued' | 'failed' | undefined;
  if (!f) return;
  queueFilter = f;
  renderQueueItems(currentQueuePlays);
});

/** Full list fetch — only needed when the Queue tab is actually open. */
async function refreshQueueItems() {
  try {
    const itemsR = await send(MessageType.GetQueueItems);
    renderQueueItems(itemsR?.plays ?? []);
  } catch (err) {
    console.warn('[Tempo] refreshQueueItems failed:', err);
  }
}

async function refreshQueue() {
  try {
    const [countR, itemsR, statusR] = await Promise.all([
      send(MessageType.GetQueueCount),
      send(MessageType.GetQueueItems),
      send(MessageType.GetSyncStatus),
    ]);

    applyQueueCount(countR?.count ?? 0);

    const statusEl = document.getElementById('sync-status')!;
    renderSyncStatus(statusEl, statusR);

    renderQueueItems(itemsR?.plays ?? []);

    refreshHomeState();
  } catch (err) {
    console.warn('[Tempo] refreshQueue failed:', err);
  }
}

// Event delegation — ONE listener on the list handles every delete button,
// no matter how many times the list re-renders.
let queueListDelegationBound = false;
const queueListEl = document.getElementById('queue-list');
if (queueListEl && !queueListDelegationBound) {
  queueListDelegationBound = true;
  queueListEl.addEventListener('click', async (e) => {
    const btn = (e.target as HTMLElement).closest('.queue-item-delete') as HTMLButtonElement | null;
    if (!btn) return;
    e.stopPropagation();
    const id = parseInt(btn.dataset.id ?? '', 10);
    if (!id) return;
    btn.disabled = true;
    try {
      await send(MessageType.DeletePlay, { id });
    } catch {
      toast('Could not delete play', 'error');
    } finally {
      btn.disabled = false;
      void refreshQueue();
    }
  });
}

document.getElementById('btn-retry-failed')?.addEventListener('click', async () => {
  const btn = document.getElementById('btn-retry-failed') as HTMLButtonElement;
  btn.dataset.busy = '1';
  btn.disabled = true;
  btn.textContent = 'Retrying…';
  try {
    const r = await send(MessageType.RetryFailedPlays);
    btn.textContent = (r?.retried > 0) ? `${r.retried} re-queued` : 'Nothing to retry';
  } catch { btn.textContent = 'Error'; }
  setTimeout(() => {
    delete btn.dataset.busy;
    btn.innerHTML = `${ICON_RETRY}<span>Retry</span>`;
    void refreshQueue();
  }, 1800);
});

document.getElementById('btn-sync-now')?.addEventListener('click', async () => {
  const btn = document.getElementById('btn-sync-now') as HTMLButtonElement;
  btn.dataset.busy = '1';
  btn.disabled = true;
  btn.textContent = 'Syncing…';
  try {
    const r = await send(MessageType.SyncNow);
    btn.textContent = r?.ok ? `Synced ${r.synced ?? 0}` : 'Sync failed';
    if (!r?.ok && r?.error) toast(r.error, 'error');
  } catch { btn.textContent = 'Error'; }
  setTimeout(() => {
    delete btn.dataset.busy;
    btn.innerHTML = `${ICON_SYNC}<span>Sync Now</span>`;
    void refreshQueue();
  }, 2200);
});

document.getElementById('btn-clear-queue')?.addEventListener('click', (e) => {
  const btn = e.currentTarget as HTMLButtonElement;
  armToConfirm(btn, 'Sure?', async () => {
    await send(MessageType.ClearQueue);
    toast('Queue cleared', 'success');
    refreshQueue();
  });
});


// Pairing flow: delegates QR session & discovery to the background Service Worker
// so closing the popup or hibernating does not abort pairing or rebuilds.

function stopPairingElapsedTicker() {
  if (pairingElapsedTimer) {
    clearInterval(pairingElapsedTimer);
    pairingElapsedTimer = null;
  }
}

function startPairingElapsedTicker(startedAt: number) {
  stopPairingElapsedTicker();
  if (!startedAt) return;
  const update = () => {
    const elapsedEl = document.getElementById('qr-status-elapsed');
    const sec = Math.max(0, Math.floor((Date.now() - startedAt) / 1000));
    if (elapsedEl) {
      elapsedEl.textContent = `${sec}s`;
      elapsedEl.style.display = '';
    }
    if (sec >= TROUBLESHOOT_REVEAL_AFTER_SECONDS && !currentPairing) {
      const checklistEl = document.getElementById('pairing-checklist');
      if (checklistEl) checklistEl.hidden = false;
    }
    if (
      sec >= MANUAL_FALLBACK_AFTER_SECONDS &&
      manualAutoShownForStart !== startedAt &&
      !currentPairing &&
      discoveryUIState !== 'manual'
    ) {
      manualAutoShownForStart = startedAt;
      setDiscoveryState('manual');
    }
  };
  update();
  pairingElapsedTimer = setInterval(update, 1000);
}

// Status bar helpers

function setQrStatus(
  mode: 'idle' | 'searching' | 'ready' | 'found' | 'error',
  text: string,
  elapsed?: string
) {
  const dot      = document.getElementById('qr-status-dot')!;
  const textEl   = document.getElementById('qr-status-text')!;
  const elapsedEl = document.getElementById('qr-status-elapsed')!;

  dot.className = `qr-status-dot ${mode}`;
  textEl.textContent = text;

  if (elapsed !== undefined) {
    elapsedEl.textContent = elapsed;
    elapsedEl.style.display = '';
  } else {
    elapsedEl.style.display = 'none';
  }
}

function renderQrDiagnostic(state: DiscoverySessionState | null) {
  const diagEl = document.getElementById('qr-diagnostic');
  if (!diagEl) return;
  if (
    !state ||
    state.diagnosticKind === 'not_paired' ||
    (state.phase !== 'auth_mismatch' && state.phase !== 'battery_critical')
  ) {
    diagEl.style.display = 'none';
    diagEl.textContent = '';
    return;
  }
  diagEl.className = `qr-diagnostic ${state.phase === 'battery_critical' ? 'error' : 'warning'}`;
  diagEl.textContent = state.detailText || state.statusText;
  diagEl.style.display = '';
}

function renderQrImageFromSession(session: PendingQrSession): Promise<void> {
  const loading = document.getElementById('qr-loading')!;
  const display = document.getElementById('qr-display')!;
  const img     = document.getElementById('qr-image') as HTMLImageElement;

  currentPairingToken = session.token;
  qrExpiryCache = session.expiresAt;

  if (lastRenderedQrToken === session.token && img.src) {
    loading.style.display = 'none';
    display.style.display = 'block';
    startQrCountdown();
    return Promise.resolve();
  }

  loading.style.display = 'flex';
  display.style.display = 'none';

  return (async () => {
    try {
      // Static import intentionally avoided: ./qr is code-split into its own lazy
      // chunk so it never lands in the popup's critical path (build.mjs enables
      // esbuild splitting for this exact dynamic import).
      const { generateQrDataUrl } = await import('./qr');
      const payload = JSON.stringify({ token: session.token, device_name: 'Tempo Extension', v: 2 });
      img.src = generateQrDataUrl(payload, 220);
      lastRenderedQrToken = session.token;
      loading.style.display = 'none';
      display.style.display = 'block';
      startQrCountdown();
    } catch (err) {
      console.warn('[Tempo] QR generation failed:', err);
      loading.innerHTML =
        '<span style="color:var(--danger);font-size:11px;">QR failed. <button type="button" class="btn-link" id="qr-retry">Retry</button></span>';
      document.getElementById('qr-retry')?.addEventListener('click', () => startBackgroundPairing(false));
    }
  })();
}

function resetPairingWizardOverlays(): void {
  const checklistEl = document.getElementById('pairing-checklist');
  if (checklistEl) checklistEl.hidden = true;
  const cancelBtn = document.getElementById('btn-cancel-scan') as HTMLButtonElement | null;
  if (cancelBtn) cancelBtn.hidden = true;
  const shortInput = document.getElementById('short-code-input') as HTMLInputElement | null;
  if (shortInput) shortInput.value = '';
  const shortErr = document.getElementById('short-code-error');
  if (shortErr) {
    shortErr.textContent = '';
    shortErr.hidden = true;
  }
}

function applyDiscoveryStateToPairingUi(state: DiscoverySessionState | null) {
  if (!state) return;

  if (state.phase === 'cancelled' && (state.mode === 'idle' || state.mode === 'pairing')) {
    const scanBtn = document.getElementById('btn-start-scan') as HTMLButtonElement | null;
    const cancelBtn = document.getElementById('btn-cancel-scan') as HTMLButtonElement | null;
    stopPairingElapsedTicker();
    setQrStatus('idle', 'Search paused — tap Search faster or enter IP below');
    renderQrDiagnostic(null);
    if (cancelBtn) cancelBtn.hidden = true;
    if (scanBtn) {
      scanBtn.disabled = false;
      scanBtn.innerHTML = `${ICON_SCAN_CHECK}<span>I've scanned — Search faster</span>`;
    }
    return;
  }

  if (state.mode === 'pairing') {
    const scanBtn = document.getElementById('btn-start-scan') as HTMLButtonElement | null;
    const cancelBtn = document.getElementById('btn-cancel-scan') as HTMLButtonElement | null;
    const checklistEl = document.getElementById('pairing-checklist');

    if (state.phase === 'found') {
      stopPairingElapsedTicker();
      setQrStatus('found', state.statusText || 'Connected!');
      renderQrDiagnostic(null);
      if (cancelBtn) cancelBtn.hidden = true;
      if (checklistEl) checklistEl.hidden = true;
      if (scanBtn) {
        scanBtn.disabled = false;
        scanBtn.innerHTML = `${ICON_SCAN_CHECK}<span>I've scanned — Search faster</span>`;
      }
      return;
    }

    if (state.startedAt) {
      startPairingElapsedTicker(state.startedAt);
    }

    const elapsedSec = state.startedAt ? Math.max(0, Math.floor((Date.now() - state.startedAt) / 1000)) : undefined;
    const elapsedStr = elapsedSec !== undefined ? `${elapsedSec}s` : undefined;
    const isPreLockedReady = state.diagnosticKind === 'not_paired';
    const isActivelyScanning = state.phase === 'probing_fast' || state.phase === 'scanning_subnet' || state.phase === 'waiting_next_pass';

    if (isPreLockedReady) {
      setQrStatus('ready', state.statusText || 'Phone found — scan the QR code', elapsedStr);
    } else if (state.phase === 'auth_mismatch' || state.phase === 'battery_critical' || state.phase === 'failed') {
      setQrStatus('error', state.statusText || 'Connection issue detected', elapsedStr);
    } else if (isActivelyScanning) {
      setQrStatus('searching', state.statusText || 'Scanning network…', elapsedStr);
    } else {
      setQrStatus('idle', 'Scan the QR with Tempo on your phone…');
    }

    if (cancelBtn) {
      cancelBtn.hidden = !isActivelyScanning;
    }

    if (checklistEl && !isPreLockedReady && (
      state.phase === 'waiting_next_pass' ||
      state.phase === 'auth_mismatch' ||
      state.phase === 'battery_critical' ||
      state.phase === 'failed' ||
      (elapsedSec !== undefined && elapsedSec >= TROUBLESHOOT_REVEAL_AFTER_SECONDS)
    )) {
      checklistEl.hidden = false;
    } else if (checklistEl && isPreLockedReady) {
      checklistEl.hidden = true;
    }

    renderQrDiagnostic(state);

    if (scanBtn) {
      const searchingNow = state.boosted && (state.phase === 'probing_fast' || state.phase === 'scanning_subnet');
      scanBtn.disabled = Boolean(searchingNow);
      scanBtn.innerHTML = searchingNow
        ? 'Searching faster…'
        : `${ICON_SCAN_CHECK}<span>I've scanned — Search faster</span>`;
    }
    return;
  }

  if (state.mode === 'rebuild') {
    applyRebuildStateToUi(state);
  }
}

async function startBackgroundPairing(boosted = false, forceNew = false) {
  try {
    setQrStatus('searching', boosted ? 'Searching network faster…' : 'Starting background discovery…');
    if (!forceNew && currentPairingToken && qrExpiryCache > Date.now()) {
      void renderQrImageFromSession({
        token: currentPairingToken,
        expiresAt: qrExpiryCache,
        createdAt: 0,
      });
    }
    const localIpHints = await getLocalIpHintsCached(boosted || forceNew);
    const resp = await send(MessageType.StartPairingDiscovery, {
      localIpHints,
      boosted,
      forceNew,
    });
    if (resp?.qrSession) {
      await renderQrImageFromSession(resp.qrSession);
    }
    if (resp?.state) {
      applyDiscoveryStateToPairingUi(resp.state);
    }
  } catch (err) {
    console.warn('[Tempo] startBackgroundPairing failed:', err);
    setQrStatus('error', 'Could not start background discovery — enter IP manually');
  }
}

function startQrCountdown() {
  if (qrCountdownTimer) clearInterval(qrCountdownTimer);
  const expiryEl = document.getElementById('qr-expiry')!;

  const tick = async () => {
    const remaining = Math.max(0, qrExpiryCache - Date.now());
    const m = Math.floor(remaining / 60000);
    const s = Math.floor((remaining % 60000) / 1000);

    if (remaining <= 0) {
      clearInterval(qrCountdownTimer!);
      qrCountdownTimer = null;
      qrExpiryCache = 0;
      if (expiryEl) {
        expiryEl.textContent = 'QR expired — refreshing…';
        expiryEl.style.color = 'var(--danger)';
      }
      if (!currentPairing && isPairingTabActive()) {
        discoveryUIState = 'qr';
        await startBackgroundPairing(false, true);
      }
    } else {
      if (expiryEl) {
        expiryEl.textContent = `Expires ${m}:${String(s).padStart(2, '0')}`;
        expiryEl.style.color = remaining < 60000 ? 'var(--warning)' : 'var(--text-muted)';
      }
    }
  };

  void tick();
  qrCountdownTimer = setInterval(() => { void tick(); }, 1000);
}

// "New QR" — reset and restart everything
document.getElementById('btn-refresh-qr')?.addEventListener('click', async () => {
  discoveryUIState = 'qr';
  hideManualSection();
  resetPairingWizardOverlays();
  lastRenderedQrToken = '';
  manualAutoShownForStart = 0;
  await startBackgroundPairing(false, true);
});

// "I've scanned — Search faster" — boost background discovery immediately
document.getElementById('btn-start-scan')?.addEventListener('click', async () => {
  await startBackgroundPairing(true, false);
});

document.getElementById('btn-cancel-scan')?.addEventListener('click', async () => {
  await send(MessageType.StopPairingDiscovery).catch(() => {});
  stopPairingElapsedTicker();
  setQrStatus('idle', 'Search paused — tap Search faster or enter IP below');
  const cancelBtn = document.getElementById('btn-cancel-scan') as HTMLButtonElement | null;
  if (cancelBtn) cancelBtn.hidden = true;
  const scanBtn = document.getElementById('btn-start-scan') as HTMLButtonElement | null;
  if (scanBtn) {
    scanBtn.disabled = false;
    scanBtn.innerHTML = `${ICON_SCAN_CHECK}<span>I've scanned — Search faster</span>`;
  }
});

// Keep discoveryUIState synced when the user opens or collapses Quick Connect manually
document.getElementById('manual-section-wrapper')?.addEventListener('toggle', (e) => {
  const details = e.currentTarget as HTMLDetailsElement;
  discoveryUIState = details.open ? 'manual' : 'qr';
});

// Discovery state helpers

function setDiscoveryState(state: DiscoveryState, _detail?: string) {
  discoveryUIState = state;
  const manWrapper = document.getElementById('manual-section-wrapper') as HTMLDetailsElement | null;
  if (manWrapper) {
    manWrapper.open = (state === 'manual');
  }
}

function hideManualSection() {
  const manWrapper = document.getElementById('manual-section-wrapper') as HTMLDetailsElement | null;
  if (manWrapper) manWrapper.open = false;
}

function formatPingError(res: { outcome?: ProbeOutcome; error?: string; httpStatus?: number } | null | undefined): string {
  switch (res?.outcome) {
    case 'auth_mismatch':
      return 'Auth token rejected by phone — scan the current QR code and retry.';
    case 'battery_critical':
      return 'Phone battery is critically low (<= 20%) — charge phone above 20% to connect.';
    case 'rate_limited':
      return 'Phone is rate limiting requests — wait a moment and try again.';
    case 'permission_denied':
      return 'Network permission denied for this address.';
    case 'timeout':
      return 'Connection timed out — check WiFi and keep Tempo open on your phone.';
    default:
      return res?.error || 'Could not reach your phone. Make sure both devices are on the same WiFi and Tempo is open.';
  }
}

interface PingOutcomeUi {
  ok: boolean;
  outcome?: ProbeOutcome;
  device?: string;
  latencyMs?: number;
  clockSkewSec?: number;
  battery?: PhoneBatteryInfo | null;
  error?: string;
}

/** Ping a single IP:port via the service worker (does NOT call permissions.request). */
async function tryPing(ip: string, port: number, token: string): Promise<PingOutcomeUi> {
  try {
    const result = await send(MessageType.PingPhone, { ip, port, token });
    return {
      ok: Boolean(result?.ok),
      outcome: result?.outcome,
      device: result?.device ?? ip,
      latencyMs: result?.latencyMs ?? 0,
      clockSkewSec: result?.clockSkewSec,
      battery: result?.battery ?? null,
      error: result?.error,
    };
  } catch {
    return { ok: false, outcome: 'unreachable', error: 'Extension worker unavailable' };
  }
}

async function completePairing(ip: string, port: number, token: string, deviceName: string) {
  const pairing: PairingInfo = {
    phoneIp: ip,
    phonePort: port,
    authToken: token,
    deviceName,
    pairedAt: new Date().toISOString(),
  };

  try {
    await send(MessageType.SetPairing, { pairing });
    qrExpiryCache = 0;
    currentPairingToken = null;
    lastRenderedQrToken = '';
    stopPairingElapsedTicker();
    hideManualSection();
    resetPairingWizardOverlays();
    discoveryUIState = 'success';
    await refreshPairing();
  } catch (err) {
    console.warn('[Tempo] completePairing failed:', err);
    setQrStatus('error', 'Connection failed — try entering IP manually');
    setDiscoveryState('manual');
  }
}

/**
 * Request Chrome host permission for non-default ports synchronously inside a
 * user gesture (before any `await`). Returns null when no request is needed.
 */
function requestCustomPortPermission(ips: string[], port: number): Promise<boolean> | null {
  if (IS_FIREFOX || port === SERVER_PORT || ips.length === 0) return null;
  try {
    return chrome.permissions.request({
      origins: ips.map(ip => hostOriginPattern(ip, port)),
    });
  } catch {
    return null;
  }
}

// Inline Short Pair Code form
document.getElementById('short-code-form')?.addEventListener('submit', async (e) => {
  e.preventDefault();
  const input = document.getElementById('short-code-input') as HTMLInputElement;
  const errEl = document.getElementById('short-code-error')!;
  const btn   = document.getElementById('btn-short-code-connect') as HTMLButtonElement;
  const raw   = input.value.trim();

  errEl.hidden = true;
  errEl.textContent = '';

  const decodedIp = decodeShortPairCode(raw);
  if (!decodedIp) {
    errEl.textContent = 'Invalid Pair Code — check the code shown on your phone (e.g. 02-AMV).';
    errEl.hidden = false;
    return;
  }

  let token = currentPairingToken;
  if (!token) {
    const ds = await send(MessageType.GetDiscoveryState).catch(() => null);
    token = ds?.qrSession?.token ?? null;
  }
  if (!token) {
    errEl.textContent = 'QR session expired — click "New QR" and scan again.';
    errEl.hidden = false;
    return;
  }

  btn.disabled = true;
  btn.textContent = 'Linking…';
  try {
    const pingRes = await tryPing(decodedIp, SERVER_PORT, token);
    if (pingRes.ok) {
      await completePairing(decodedIp, SERVER_PORT, token, pingRes.device || 'Phone');
      toast(`Connected to ${pingRes.device || decodedIp}`, 'success');
    } else {
      errEl.textContent = formatPingError(pingRes);
      errEl.hidden = false;
    }
  } finally {
    btn.disabled = false;
    btn.textContent = 'Link';
  }
});

// Manual / Quick Connect fallback form
document.getElementById('manual-form')?.addEventListener('submit', async (e) => {
  e.preventDefault();
  const rawInput = (document.getElementById('manual-ip') as HTMLInputElement).value.trim();
  const errEl    = document.getElementById('manual-error')!;
  const btn      = document.getElementById('btn-manual-connect') as HTMLButtonElement;

  const quickCode = parseQuickConnectCode(rawInput);
  if (quickCode) {
    // Request custom-port permissions BEFORE any await so the user gesture is preserved on Chrome.
    const permissionPromise = requestCustomPortPermission(quickCode.ips, quickCode.port);

    btn.disabled = true;
    btn.textContent = 'Connecting…';
    errEl.textContent = '';

    if (permissionPromise) {
      const granted = await permissionPromise.catch(() => false);
      if (!granted) {
        errEl.textContent = `Permission required to connect on port ${quickCode.port}.`;
        btn.disabled = false;
        btn.textContent = 'Connect';
        return;
      }
    }

    const res = await send(MessageType.ConnectQuickCode, { code: rawInput }).catch(() => null);
    if (res?.ok) {
      qrExpiryCache = 0;
      currentPairingToken = null;
      lastRenderedQrToken = '';
      stopPairingElapsedTicker();
      hideManualSection();
      resetPairingWizardOverlays();
      discoveryUIState = 'success';
      (document.getElementById('manual-ip') as HTMLInputElement).value = '';
      await refreshPairing();
      toast(`Connected to ${res.device || res.ip || 'Phone'}`, 'success');
    } else {
      errEl.textContent = formatPingError(res);
    }
    btn.disabled = false;
    btn.textContent = 'Connect';
    return;
  }

  const decodedShortIp = decodeShortPairCode(rawInput);
  const parsed = decodedShortIp
    ? { ip: decodedShortIp, port: SERVER_PORT }
    : parsePhoneAddress(rawInput, SERVER_PORT);
  if (!parsed) {
    errEl.textContent = 'Enter a Pair Code (02-AMV), Quick Connect code (tempo-v3:...), IP, or IP:port.';
    return;
  }

  // Request custom-port permission BEFORE any await so the user gesture is preserved on Chrome.
  const permissionPromise = requestCustomPortPermission([parsed.ip], parsed.port);

  btn.disabled = true;
  btn.textContent = 'Connecting…';
  errEl.textContent = '';

  if (permissionPromise) {
    const granted = await permissionPromise.catch(() => false);
    if (!granted) {
      errEl.textContent = `Permission required to connect on port ${parsed.port}.`;
      btn.disabled = false;
      btn.textContent = 'Connect';
      return;
    }
  }

  let token = currentPairingToken;
  if (!token) {
    const ds = await send(MessageType.GetDiscoveryState).catch(() => null);
    token = ds?.qrSession?.token ?? null;
  }
  if (!token) {
    errEl.textContent = 'QR session expired — click "New QR" and try again.';
    btn.disabled = false;
    btn.textContent = 'Connect';
    return;
  }

  const pingRes = await tryPing(parsed.ip, parsed.port, token);
  if (pingRes.ok) {
    await completePairing(parsed.ip, parsed.port, token, pingRes.device || 'Phone');
    toast(`Connected to ${pingRes.device || parsed.ip}`, 'success');
  } else {
    errEl.textContent = formatPingError(pingRes);
  }
  btn.disabled = false;
  btn.textContent = 'Connect';
});


// "Back to QR" in manual section
document.getElementById('btn-back-to-qr')?.addEventListener('click', async () => {
  discoveryUIState = 'qr';
  hideManualSection();
  resetPairingWizardOverlays();
  lastRenderedQrToken = '';
  manualAutoShownForStart = 0;
  await startBackgroundPairing(false, true);
});

// Saved Endpoints switcher

function renderSavedEndpoints(history: ConnectionHistoryEntry[], activePairing: PairingInfo | null) {
  const container = document.getElementById('saved-endpoints');
  const listEl = document.getElementById('saved-endpoints-list');
  if (!container || !listEl) return;

  if (!activePairing) {
    container.style.display = 'none';
    listEl.innerHTML = '';
    return;
  }

  const alternatives = history.filter(
    h => !(h.ip === activePairing.phoneIp && (h.port || SERVER_PORT) === activePairing.phonePort),
  ).slice(0, 4);

  if (alternatives.length === 0) {
    container.style.display = 'none';
    listEl.innerHTML = '';
    return;
  }

  container.style.display = '';
  listEl.innerHTML = alternatives.map(entry => {
    const port = entry.port || SERVER_PORT;
    const seen = entry.lastSeen ? timeAgo(new Date(entry.lastSeen).toISOString()) : 'recent';
    const netLabel = entry.networkFingerprint ? `${escapeHtml(entry.networkFingerprint)} · ` : '';
    return `
      <div class="saved-endpoint-row">
        <div class="saved-endpoint-info">
          <div class="saved-endpoint-ip">${escapeHtml(entry.ip)}:${port}</div>
          <div class="saved-endpoint-meta">${netLabel}${entry.successCount} syncs · ${escapeHtml(seen)}</div>
        </div>
        <button type="button" class="btn btn-ghost btn-sm btn-switch-endpoint" data-ip="${escapeHtml(entry.ip)}" data-port="${port}" aria-label="Switch to ${escapeHtml(entry.ip)}:${port}">Use</button>
      </div>`;
  }).join('');
}

document.getElementById('saved-endpoints-list')?.addEventListener('click', async (e) => {
  const btn = (e.target as HTMLElement).closest('.btn-switch-endpoint') as HTMLButtonElement | null;
  if (!btn) return;
  const ip = btn.dataset.ip ?? '';
  const port = parseInt(btn.dataset.port ?? String(SERVER_PORT), 10) || SERVER_PORT;
  if (!ip) return;

  const permissionPromise = requestCustomPortPermission([ip], port);
  btn.disabled = true;
  btn.textContent = 'Testing…';
  try {
    if (permissionPromise) {
      const granted = await permissionPromise.catch(() => false);
      if (!granted) {
        toast(`Permission required to connect on port ${port}.`, 'error');
        btn.disabled = false;
        btn.textContent = 'Use';
        return;
      }
    }
    const res = await send(MessageType.SwitchEndpoint, { ip, port });
    if (res?.ok) {
      toast(`Switched to ${ip}:${port} (${res.latencyMs ?? 0}ms)`, 'success');
      await refreshPairing();
    } else {
      toast(formatPingError(res), 'error');
      btn.disabled = false;
      btn.textContent = 'Use';
    }
  } catch {
    toast('Failed to switch endpoint', 'error');
    btn.disabled = false;
    btn.textContent = 'Use';
  }
});

// Pairing refresh

async function refreshPairing(prefetched?: PairingInfo | null) {
  try {
    // Bootstrap passes the already-fetched pairing; other callers still fetch.
    const pairing: PairingInfo | null = prefetched !== undefined
      ? prefetched
      : (await send(MessageType.GetPairing))?.pairing ?? null;
    currentPairing = pairing;

    const connectedEl = document.getElementById('pairing-connected')!;
    const setupEl     = document.getElementById('pairing-setup')!;

    if (pairing) {
      stopPairingElapsedTicker();
      if (qrCountdownTimer) { clearInterval(qrCountdownTimer); qrCountdownTimer = null; }
      connectedEl.style.display = '';
      setupEl.style.display     = 'none';
      const nameEl = document.getElementById('paired-device-name');
      if (nameEl) nameEl.textContent = pairing.deviceName || 'Phone';
      document.getElementById('paired-ip')!.textContent          = pairing.phoneIp;
      document.getElementById('paired-port')!.textContent        = String(pairing.phonePort);
      document.getElementById('paired-at')!.textContent          =
        pairing.pairedAt ? timeAgo(pairing.pairedAt) : 'Unknown';

      // Token age warning: after 30 days, suggest re-verifying the connection
      const ageDays = pairingAgeDays(pairing.pairedAt);
      const statusEl = document.getElementById('paired-status')!;
      if (ageDays !== null && ageDays >= 30) {
        statusEl.textContent  = `Paired ${ageDays}d ago — verify connection`;
        statusEl.style.color  = 'var(--warning)';
        statusEl.title        = 'This pairing is over 30 days old. Click Test Connection to verify it still works.';
      } else {
        statusEl.textContent = 'Ready';
        statusEl.style.color = 'var(--success)';
        statusEl.title       = '';
      }

      if (prefetched === undefined) {
        const histResp = await send(MessageType.GetConnectionHistory).catch(() => null);
        currentHistoryEntries = histResp?.history ?? [];
      }
      renderSavedEndpoints(currentHistoryEntries, pairing);
      syncPairedHeroState();
    } else {
      connectedEl.style.display = 'none';
      setupEl.style.display     = '';
      lastConnectionHealth      = null;
      const firefoxNotice = document.getElementById('firefox-notice');
      if (firefoxNotice) firefoxNotice.style.display = IS_FIREFOX ? '' : 'none';
      renderSavedEndpoints([], null);
      updateSocketIndicator('disconnected');

      if (!isPairingTabActive()) {
        return;
      }

      if (discoveryUIState === 'success') {
        discoveryUIState = 'qr';
      }
      await startBackgroundPairing(false, false);
      if (discoveryUIState === 'manual') {
        setDiscoveryState('manual');
      }
    }
    refreshHomeState();
    refreshConnectionHealth();
    if (currentQueuePlays.length > 0) updateQueueToolbar(currentQueuePlays);
  } catch (err) {
    console.warn('[Tempo] refreshPairing failed:', err);
  }
}

// Test connection (already paired)
document.getElementById('btn-test-connected')?.addEventListener('click', async () => {
  if (!currentPairing) return;
  const permissionPromise = requestCustomPortPermission([currentPairing.phoneIp], currentPairing.phonePort);
  const btn = document.getElementById('btn-test-connected') as HTMLButtonElement;
  const resultEl = document.getElementById('test-result')!;
  btn.disabled = true;
  btn.textContent = 'Testing…';
  resultEl.style.display = 'none';

  if (permissionPromise) {
    const granted = await permissionPromise.catch(() => false);
    if (!granted) {
      resultEl.style.display = '';
      resultEl.className = 'test-result error';
      resultEl.textContent = `Permission required to connect on port ${currentPairing.phonePort}.`;
      btn.disabled = false;
      btn.innerHTML = `${ICON_WIFI}<span>Test Connection</span>`;
      return;
    }
  }

  let pingRes = await tryPing(currentPairing.phoneIp, currentPairing.phonePort, currentPairing.authToken);
  const statusEl = document.getElementById('paired-status')!;

  // If stored address fails as unreachable/timeout, silently try mDNS — the phone may have a new IP
  if (!pingRes.ok && pingRes.outcome !== 'auth_mismatch' && pingRes.outcome !== 'battery_critical' && currentPairing.phoneIp !== MDNS_HOSTNAME) {
    const mdnsRes = await tryPing(MDNS_HOSTNAME, currentPairing.phonePort, currentPairing.authToken);
    if (mdnsRes.ok) {
      pingRes = mdnsRes;
      const updated = { ...currentPairing, phoneIp: MDNS_HOSTNAME };
      await send(MessageType.SetPairing, { pairing: updated });
      currentPairing = updated;
      document.getElementById('paired-ip')!.textContent = MDNS_HOSTNAME;
    }
  }

  resultEl.style.display = '';
  if (pingRes.ok) {
    const latency = pingRes.latencyMs ?? 0;
    const latencyColor = latency < 100 ? 'var(--success)' : latency < 500 ? 'var(--warning)' : 'var(--danger)';
    const batteryPart = pingRes.battery ? ` · Battery ${pingRes.battery.level}%` : '';
    const skewPart = pingRes.clockSkewSec ? ` · Clock offset ${pingRes.clockSkewSec > 0 ? '+' : ''}${pingRes.clockSkewSec}s` : '';
    resultEl.className  = 'test-result success';
    resultEl.textContent = `Phone reachable${pingRes.device && pingRes.device !== currentPairing.phoneIp ? ` — ${pingRes.device}` : ''} (${latency}ms${batteryPart}${skewPart})`;
    statusEl.textContent = 'Reachable';
    statusEl.style.color = latencyColor;
    lastConnectionHealth = {
      lastPing: Date.now(),
      healthy: true,
      consecutiveFailures: 0,
      consecutiveAuthFailures: 0,
      lastSuccessAt: Date.now(),
    };
  } else if (pingRes.outcome === 'auth_mismatch') {
    resultEl.className   = 'test-result warning';
    resultEl.textContent = 'Phone reached, but auth token was rejected. Unpair and scan a fresh QR code.';
    statusEl.textContent = 'Auth mismatch';
    statusEl.style.color = 'var(--warning)';
    lastConnectionHealth = {
      lastPing: Date.now(),
      healthy: false,
      consecutiveFailures: (lastConnectionHealth?.consecutiveFailures ?? 0) + 1,
      consecutiveAuthFailures: (lastConnectionHealth?.consecutiveAuthFailures ?? 0) + 1,
      lastSuccessAt: lastConnectionHealth?.lastSuccessAt ?? null,
    };
  } else if (pingRes.outcome === 'battery_critical') {
    resultEl.className   = 'test-result warning';
    resultEl.textContent = 'Phone battery is critically low (<= 20%). Sync resumes automatically when charged.';
    statusEl.textContent = 'Battery low';
    statusEl.style.color = 'var(--warning)';
  } else {
    resultEl.className   = 'test-result error';
    resultEl.textContent = formatPingError(pingRes);
    statusEl.textContent = 'Unreachable';
    statusEl.style.color = 'var(--danger)';
    lastConnectionHealth = {
      lastPing: Date.now(),
      healthy: false,
      consecutiveFailures: (lastConnectionHealth?.consecutiveFailures ?? 0) + 1,
      consecutiveAuthFailures: lastConnectionHealth?.consecutiveAuthFailures ?? 0,
      lastSuccessAt: lastConnectionHealth?.lastSuccessAt ?? null,
    };
  }
  syncPairedHeroState();
  updateSocketIndicator(String(lastSocketState ?? 'disconnected'));

  btn.disabled = false;
  btn.innerHTML = `${ICON_WIFI}<span>Test Connection</span>`;
});

// Rebuild Connection: delegated to background DiscoveryController so closing the
// popup never aborts an in-flight rebuild.

let rebuildAutoHideTimer: ReturnType<typeof setTimeout> | null = null;

function resetRebuildButton() {
  const rebuildBtn = document.getElementById('btn-rebuild-connection') as HTMLButtonElement | null;
  const testBtn    = document.getElementById('btn-test-connected') as HTMLButtonElement | null;
  if (testBtn) testBtn.disabled = false;
  if (rebuildBtn) {
    rebuildBtn.disabled = false;
    rebuildBtn.innerHTML = `${ICON_SYNC}<span>Find Phone</span>`;
  }
}

function stepIconForState(state: string): string {
  switch (state) {
    case 'success':
      return '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polyline points="20 6 9 17 4 12"></polyline></svg>';
    case 'warning':
      return '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="10"></circle><line x1="12" y1="8" x2="12" y2="12"></line><line x1="12" y1="16" x2="12.01" y2="16"></line></svg>';
    case 'failed':
      return ICON_X;
    case 'active':
      return '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><line x1="21" y1="21" x2="16.65" y2="16.65"></line></svg>';
    default:
      return '<svg width="10" height="10" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" aria-hidden="true"><circle cx="12" cy="12" r="4"></circle></svg>';
  }
}

function applyRebuildStateToUi(state: DiscoverySessionState) {
  const panel      = document.getElementById('rebuild-panel');
  const spinner    = document.getElementById('rebuild-spinner');
  const statusText = document.getElementById('rebuild-status-text');
  const stepsEl    = document.getElementById('rebuild-steps');
  const cancelBtn  = document.getElementById('btn-cancel-rebuild') as HTMLButtonElement | null;
  if (!panel || !spinner || !statusText || !stepsEl) return;

  if (rebuildAutoHideTimer) {
    clearTimeout(rebuildAutoHideTimer);
    rebuildAutoHideTimer = null;
  }

  const isRunning = state.phase === 'probing_fast' || state.phase === 'scanning_subnet';
  panel.style.display = '';
  if (cancelBtn) cancelBtn.style.display = isRunning ? '' : 'none';

  stepsEl.innerHTML = state.steps.map(s =>
    `<div class="rebuild-step ${escapeHtml(s.state)}"><span class="rebuild-step-icon">${stepIconForState(s.state)}</span><span>${escapeHtml(s.label)}</span></div>`
  ).join('');

  if (isRunning) {
    spinner.className = 'rebuild-spinner';
    statusText.textContent = state.statusText || 'Searching for your phone…';
    statusText.style.color = '';
    const rebuildBtn = document.getElementById('btn-rebuild-connection') as HTMLButtonElement | null;
    const testBtn    = document.getElementById('btn-test-connected') as HTMLButtonElement | null;
    if (rebuildBtn) rebuildBtn.disabled = true;
    if (testBtn) testBtn.disabled = true;
    return;
  }

  resetRebuildButton();

  if (state.phase === 'found') {
    spinner.className = 'rebuild-spinner done';
    statusText.textContent = state.statusText || 'Reconnected';
    statusText.style.color = 'var(--success)';

    if (currentPairing && state.foundIp) {
      currentPairing = {
        ...currentPairing,
        phoneIp: state.foundIp,
        phonePort: state.foundPort ?? currentPairing.phonePort,
      };
      document.getElementById('paired-ip')!.textContent = currentPairing.phoneIp;
      document.getElementById('paired-port')!.textContent = String(currentPairing.phonePort);
    }
    const statusEl = document.getElementById('paired-status');
    if (statusEl) {
      statusEl.textContent = 'Reconnected';
      statusEl.style.color = 'var(--success)';
    }

    rebuildAutoHideTimer = setTimeout(() => {
      panel.style.display = 'none';
      statusText.style.color = '';
    }, 4000);
  } else if (state.phase === 'cancelled') {
    panel.style.display = 'none';
  } else {
    spinner.className = 'rebuild-spinner failed';
    statusText.textContent = state.statusText || 'Phone not found on this network';
    statusText.style.color = state.phase === 'auth_mismatch' || state.phase === 'battery_critical'
      ? 'var(--warning)'
      : 'var(--danger)';
  }
}

document.getElementById('btn-rebuild-connection')?.addEventListener('click', async () => {
  if (!currentPairing) return;

  const rebuildBtn  = document.getElementById('btn-rebuild-connection') as HTMLButtonElement;
  const testBtn     = document.getElementById('btn-test-connected') as HTMLButtonElement;
  const testResultEl = document.getElementById('test-result')!;

  rebuildBtn.disabled = true;
  testBtn.disabled    = true;
  testResultEl.style.display = 'none';

  const localIpHints = await getLocalIpHintsCached(true);
  const resp = await send(MessageType.StartRebuildConnection, { localIpHints }).catch(() => null);
  if (resp?.state) {
    applyRebuildStateToUi(resp.state);
  } else {
    resetRebuildButton();
  }
});

document.getElementById('btn-cancel-rebuild')?.addEventListener('click', async () => {
  await send(MessageType.StopPairingDiscovery).catch(() => {});
  const panel = document.getElementById('rebuild-panel');
  if (panel) panel.style.display = 'none';
  resetRebuildButton();
});

// Unpair
document.getElementById('btn-unpair')?.addEventListener('click', (e) => {
  const btn = e.currentTarget as HTMLButtonElement;
  armToConfirm(btn, 'Confirm unpair?', async () => {
    await send(MessageType.RemovePairing);
    qrExpiryCache = 0;
    currentPairingToken = null;
    lastRenderedQrToken = '';
    manualAutoShownForStart = 0;
    discoveryUIState = 'qr';
    hideManualSection();
    resetPairingWizardOverlays();
    toast('Unpaired from device', 'success');
    refreshPairing();
  });
});

// Nav helpers

document.getElementById('home-primary-action')?.addEventListener('click', () => {
  if (!currentPairing) { switchTab('pairing'); return; }
  if (currentYoutubeSuggestion) { allowCurrentYoutubeChannel(); return; }
  switchTab(currentQueueCount > 0 || currentNowPlaying?.title ? 'queue' : 'pairing');
});
document.getElementById('home-secondary-action')?.addEventListener('click', () => {
  if (!currentPairing) { switchTab('queue'); return; }
  if (currentYoutubeSuggestion) { blockCurrentYoutubeChannel(); return; }
  switchTab(currentQueueCount > 0 || currentNowPlaying?.title ? 'pairing' : 'queue');
});
document.getElementById('idle-open-queue')?.addEventListener('click', () => switchTab('queue'));
document.getElementById('idle-open-pairing')?.addEventListener('click', () => switchTab('pairing'));
document.getElementById('queue-open-pairing')?.addEventListener('click', () => switchTab('pairing'));

document.getElementById('now-mode-banner-action')?.addEventListener('click', async (e) => {
  const action = (e.currentTarget as HTMLButtonElement).dataset.modeAction;
  if (action === 'enable-tracking') {
    await saveField('trackingEnabled', true);
    const cb = document.getElementById('setting-tracking') as HTMLInputElement | null;
    if (cb) cb.checked = true;
    toast('Tracking resumed', 'success');
  } else if (action === 'disable-offline') {
    await saveField('offlineMode', false);
    const cb = document.getElementById('setting-offline') as HTMLInputElement | null;
    if (cb) cb.checked = false;
    toast('Online auto-sync restored', 'success');
  }
});

// Serializes allow/block clicks so a double-click can't fire duplicate writes.
let ytChannelActionInFlight = false;

function setYoutubeActionButtonsDisabled(disabled: boolean): void {
  for (const id of ['btn-youtube-allow', 'btn-youtube-not-now', 'btn-youtube-never']) {
    const btn = document.getElementById(id) as HTMLButtonElement | null;
    if (btn) btn.disabled = disabled;
  }
}

async function allowCurrentYoutubeChannel() {
  if (!currentYoutubeSuggestion || ytChannelActionInFlight) return;
  const channel = currentYoutubeSuggestion.channel;
  ytChannelActionInFlight = true;
  setYoutubeActionButtonsDisabled(true);
  try {
    const resp = await send(MessageType.AddYoutubeChannel, { channel });
    if (resp?.ok !== true) {
      toast(resp?.error ? String(resp.error) : 'Could not add channel', 'error');
      return;
    }
    locallyResolvedYtKeys.add(normalizeChannelKey(channel));
    currentYoutubeSuggestion = null;
    toast(`Added ${channel} to YouTube tracking`, 'success');
    await refreshNowPlaying();
    await refreshArtists();
  } catch (err) {
    console.warn('[Tempo] allowCurrentYoutubeChannel failed:', err);
    toast('Could not add channel — try again', 'error');
  } finally {
    ytChannelActionInFlight = false;
    setYoutubeActionButtonsDisabled(false);
  }
}

function dismissCurrentYoutubeSuggestion() {
  if (!currentYoutubeSuggestion || ytChannelActionInFlight) return;
  const channel = currentYoutubeSuggestion.channel;
  locallyResolvedYtKeys.add(normalizeChannelKey(channel));
  currentYoutubeSuggestion = null;
  // The service worker owns the 24h snooze — same semantics as the in-page
  // prompt's "Not now", so the two surfaces never re-ask independently.
  void send(MessageType.DismissYoutubeChannel, { channel }).catch((err) => {
    console.warn('[Tempo] DismissYoutubeChannel failed:', err);
  });
  renderYoutubeSuggestion(null);
  refreshHomeState();
}

async function blockCurrentYoutubeChannel() {
  if (!currentYoutubeSuggestion || ytChannelActionInFlight) return;
  const channel = currentYoutubeSuggestion.channel;
  ytChannelActionInFlight = true;
  setYoutubeActionButtonsDisabled(true);
  try {
    const resp = await send(MessageType.BlockYoutubeChannel, { channel });
    if (resp?.ok !== true) {
      toast(resp?.error ? String(resp.error) : 'Could not block channel', 'error');
      return;
    }
    locallyResolvedYtKeys.add(normalizeChannelKey(channel));
    currentYoutubeSuggestion = null;
    toast(`Blocked ${channel}`, 'info');
    await refreshNowPlaying();
    await refreshArtists();
  } catch (err) {
    console.warn('[Tempo] blockCurrentYoutubeChannel failed:', err);
    toast('Could not block channel — try again', 'error');
  } finally {
    ytChannelActionInFlight = false;
    setYoutubeActionButtonsDisabled(false);
  }
}

document.getElementById('btn-youtube-allow')?.addEventListener('click', allowCurrentYoutubeChannel);
document.getElementById('btn-youtube-not-now')?.addEventListener('click', dismissCurrentYoutubeSuggestion);
document.getElementById('btn-youtube-never')?.addEventListener('click', blockCurrentYoutubeChannel);

// Known Artists

async function refreshArtists() {
  try {
    const resp     = await send(MessageType.GetSettings);
    const settings: Settings = resp?.settings ?? { ...DEFAULT_SETTINGS };
    renderTagList('artist-list', settings.knownArtists, async removed => {
      const latestResp = await send(MessageType.GetSettings);
      const latest: Settings = latestResp?.settings ?? { ...DEFAULT_SETTINGS };
      latest.knownArtists = latest.knownArtists.filter(a => a !== removed);
      const saveResp = await send(MessageType.SetSettings, { settings: latest });
      if (saveResp?.error) {
        toast(saveResp.error, 'error');
        return;
      }
      toast(`Removed ${removed}`, 'success');
      refreshArtists();
    });
    renderTagList('channel-list', settings.youtubeChannels, async removed => {
      const latestResp = await send(MessageType.GetSettings);
      const latest: Settings = latestResp?.settings ?? { ...DEFAULT_SETTINGS };
      latest.youtubeChannels = latest.youtubeChannels.filter(c => c !== removed);
      const saveResp = await send(MessageType.SetSettings, { settings: latest });
      if (saveResp?.error) {
        toast(saveResp.error, 'error');
        return;
      }
      toast(`Removed ${removed}`, 'success');
      refreshArtists();
    });
    renderTagList('blocked-channel-list', settings.blockedYoutubeChannels, async removed => {
      const latestResp = await send(MessageType.GetSettings);
      const latest: Settings = latestResp?.settings ?? { ...DEFAULT_SETTINGS };
      latest.blockedYoutubeChannels = latest.blockedYoutubeChannels.filter(c => c !== removed);
      const saveResp = await send(MessageType.SetSettings, { settings: latest });
      if (saveResp?.error) {
        toast(saveResp.error, 'error');
        return;
      }
      toast(`Removed ${removed}`, 'success');
      refreshArtists();
    });
  } catch (err) { console.warn('[Tempo] refreshArtists failed:', err); }
}

// One delegated click listener per tag-list container, bound once; renderTagList
// swaps the active onRemove handler per container instead of rebinding every row.
const tagRemoveHandlers = new Map<string, (item: string) => void>();

function bindTagListDelegation(cid: string) {
  const c = document.getElementById(cid);
  if (!c || tagRemoveHandlers.has(cid)) return;
  tagRemoveHandlers.set(cid, () => {});
  c.addEventListener('click', (e) => {
    const target = (e.target as HTMLElement).closest('.tag-remove') as HTMLElement | null;
    if (!target) return;
    const item = target.dataset.item;
    if (item == null) return;
    tagRemoveHandlers.get(cid)?.(item);
  });
}

function renderTagList(cid: string, items: string[], onRemove: (item: string) => void) {
  bindTagListDelegation(cid);
  tagRemoveHandlers.set(cid, onRemove);
  const c = document.getElementById(cid)!;
  if (items.length === 0) {
    c.innerHTML = '<span class="text-muted">None added yet</span>';
    return;
  }
  c.innerHTML = items.map(item =>
    `<span class="tag">${escapeHtml(item)}<button type="button" class="tag-remove" data-item="${escapeHtml(item)}" aria-label="Remove ${escapeHtml(item)}">${ICON_X}</button></span>`
  ).join('');
}

['btn-add-artist', 'btn-add-channel'].forEach(btnId => {
  document.getElementById(btnId)?.addEventListener('click', async () => {
    const isArtist = btnId === 'btn-add-artist';
    const input    = document.getElementById(isArtist ? 'new-artist' : 'new-channel') as HTMLInputElement;
    const entries  = input.value
      .split(/[\r\n]+/)
      .map(v => v.trim().slice(0, MAX_INPUT_LEN))
      .filter(Boolean);
    if (entries.length === 0) return;

    const resp     = await send(MessageType.GetSettings);
    const settings: Settings = resp?.settings ?? { ...DEFAULT_SETTINGS };
    const list     = isArtist ? settings.knownArtists : settings.youtubeChannels;
    let addedCount = 0;
    for (const entry of entries) {
      if (!list.includes(entry)) {
        list.push(entry);
        addedCount++;
      }
    }
    if (addedCount === 0) {
      toast(entries.length === 1 ? `${entries[0]} is already added` : 'All entries already added', 'info');
    } else {
      const saveResp = await send(MessageType.SetSettings, { settings });
      if (saveResp?.error) {
        toast(saveResp.error, 'error');
        return;
      }
      toast(addedCount === 1 ? `Added ${entries[0]}` : `Added ${addedCount} entries`, 'success');
    }
    input.value = '';
    refreshArtists();
  });
});

['new-artist', 'new-channel'].forEach(id => {
  document.getElementById(id)?.addEventListener('keydown', e => {
    if ((e as KeyboardEvent).key === 'Enter') {
      e.preventDefault();
      document.getElementById(id === 'new-artist' ? 'btn-add-artist' : 'btn-add-channel')?.click();
    }
  });
});

// Settings

const DEFAULT_SETTINGS: Settings = {
  trackingEnabled: true,
  offlineMode: false,
  syncIntervalMinutes: 30,
  pollingIntervalSeconds: 2,
  knownArtists: [],
  youtubeChannels: [],
  blockedYoutubeChannels: [],
};

function syncSettingsDependencies() {
  const syncRow = document.getElementById('sync-interval-row');
  const syncSelect = document.getElementById('setting-sync-interval') as HTMLSelectElement | null;
  const syncDesc = document.getElementById('sync-interval-desc');
  if (syncRow) syncRow.classList.toggle('is-disabled', currentOfflineMode);
  if (syncSelect) syncSelect.disabled = currentOfflineMode;
  if (syncDesc) {
    syncDesc.textContent = currentOfflineMode
      ? 'Paused while offline mode is on'
      : 'Auto-sync cadence when paired';
  }
}

function applySettingsSnapshot(settings: Settings) {
  currentTrackingEnabled = settings.trackingEnabled ?? true;
  currentOfflineMode = settings.offlineMode ?? false;
  (document.getElementById('setting-tracking') as HTMLInputElement).checked    = currentTrackingEnabled;
  (document.getElementById('setting-offline') as HTMLInputElement).checked     = currentOfflineMode;
  (document.getElementById('setting-sync-interval') as HTMLSelectElement).value = String(settings.syncIntervalMinutes ?? 30);
  (document.getElementById('setting-polling-interval') as HTMLSelectElement).value = String(settings.pollingIntervalSeconds ?? 2);
  syncSettingsDependencies();
  syncNowModeBanner();
  syncPairedHeroState();
  updateSocketIndicator(String(lastSocketState ?? 'disconnected'));
}

function applyIdleStatsData(stats: any): void {
  const total = Number(stats?.totalPlays ?? 0);
  idleStatsTotal = total;
  if (stats?.topArtist) {
    idleStatsSecondLabel = 'Top artist';
    idleStatsSecondValue = String(stats.topArtist);
  } else if (stats?.topTrack) {
    idleStatsSecondLabel = 'Top track';
    idleStatsSecondValue = String(stats.topTrack);
  } else {
    idleStatsSecondLabel = 'Synced';
    idleStatsSecondValue = String(stats?.syncedCount ?? 0);
  }
  idleStatsSummary = formatIdleStatsSummary(stats);
}

function formatIdleStatsSummary(stats: any): string {
  const total = Number(stats?.totalPlays ?? 0);
  if (!total) return '';
  const parts = [`${total} play${total === 1 ? '' : 's'} logged`];
  if (stats?.topArtist) parts.push(`Top: ${stats.topArtist}`);
  return parts.join(' · ');
}

async function refreshSettings() {
  try {
    const resp     = await send(MessageType.GetSettings);
    const settings: Settings = resp?.settings ?? { ...DEFAULT_SETTINGS };
    applySettingsSnapshot(settings);

    const statsR = await send(MessageType.GetStats);
    const stats  = statsR?.stats ?? {};
    document.getElementById('stat-total')!.textContent  = String(stats.totalPlays ?? 0);
    document.getElementById('stat-queued')!.textContent = String(stats.queuedCount ?? 0);
    document.getElementById('stat-synced')!.textContent = String(stats.syncedCount ?? 0);
    applyIdleStatsData(stats);

    const parts: string[] = [];
    if (stats.topArtist) parts.push(`Top artist: ${stats.topArtist}`);
    if (stats.topTrack)  parts.push(`Top track: ${stats.topTrack}`);
    document.getElementById('stats-detail')!.textContent = parts.join(' · ') || '';
    refreshHomeState();
  } catch (err) { console.warn('[Tempo] refreshSettings failed:', err); }
}

async function saveField(field: string, value: any) {
  if (field === 'trackingEnabled') currentTrackingEnabled = Boolean(value);
  if (field === 'offlineMode') currentOfflineMode = Boolean(value);
  syncSettingsDependencies();
  refreshHomeState();
  syncPairedHeroState();
  updateSocketIndicator(String(lastSocketState ?? 'disconnected'));

  const resp     = await send(MessageType.GetSettings);
  const settings: Settings = resp?.settings ?? { ...DEFAULT_SETTINGS };
  (settings as any)[field] = value;
  await send(MessageType.SetSettings, { settings });
}

document.getElementById('setting-tracking')?.addEventListener('change', e =>
  saveField('trackingEnabled', (e.target as HTMLInputElement).checked));
document.getElementById('setting-offline')?.addEventListener('change', e =>
  saveField('offlineMode', (e.target as HTMLInputElement).checked));
document.getElementById('setting-sync-interval')?.addEventListener('change', e =>
  saveField('syncIntervalMinutes', parseInt((e.target as HTMLSelectElement).value)));
document.getElementById('setting-polling-interval')?.addEventListener('change', e =>
  saveField('pollingIntervalSeconds', parseInt((e.target as HTMLSelectElement).value)));

document.getElementById('btn-export')?.addEventListener('click', async () => {
  try {
    const r = await send(MessageType.ExportPlays);
    const plays = r?.plays ?? [];
    if (!plays.length) { toast('No plays to export', 'info'); return; }
    const url = URL.createObjectURL(new Blob([JSON.stringify(plays)], { type: 'application/json' }));
    Object.assign(document.createElement('a'), {
      href: url,
      download: `tempo-plays-${new Date().toISOString().slice(0, 10)}.json`,
    }).click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  } catch { toast('Export failed', 'error'); }
});

// Background message listener

let lastConnectionHealth: ConnectionHealth | null = null;
let lastSocketState: SocketState | string = 'disconnected';

chrome.runtime.onMessage.addListener((message) => {
  if (message?.type === MessageType.PairingInvalidated) {
    currentPairing = null;
    lastConnectionHealth = null;
    discoveryUIState = 'qr';
    hideManualSection();
    resetPairingWizardOverlays();
    if (isPairingTabActive()) {
      void refreshPairing();
    } else {
      switchTab('pairing');
    }
  }

  if (message?.type === MessageType.SocketStateChanged) {
    if ('health' in message) {
      applyConnectionHealth(message.health, message.state);
    } else {
      applyConnectionHealth(lastConnectionHealth, message.state);
    }
  }

  if (message?.type === MessageType.DiscoveryStateChanged && message.state) {
    const ds = message.state as DiscoverySessionState;
    applyDiscoveryStateToPairingUi(ds);
    if (ds.mode === 'pairing' && ds.phase === 'found') {
      toast(`Connected to ${ds.foundDevice || ds.foundIp || 'Phone'}`, 'success');
      void refreshPairing();
    } else if (ds.mode === 'rebuild' && ds.phase === 'found') {
      lastConnectionHealth = {
        lastPing: Date.now(),
        healthy: true,
        consecutiveFailures: 0,
        consecutiveAuthFailures: 0,
        lastSuccessAt: Date.now(),
      };
      syncPairedHeroState();
      updateSocketIndicator(String(lastSocketState ?? 'disconnected'));
      void refreshConnectionHealth();
      void send(MessageType.GetConnectionHistory)
        .then(r => {
          currentHistoryEntries = r?.history ?? [];
          renderSavedEndpoints(currentHistoryEntries, currentPairing);
        })
        .catch(() => {});
    }
  }
});

function syncPairedHeroState(): void {
  const hero = document.getElementById('paired-hero');
  const titleEl = document.getElementById('paired-hero-title');
  const subEl = document.getElementById('paired-hero-sub');
  if (!hero || !titleEl || !subEl || !currentPairing) return;

  const deviceName = escapeHtml(currentPairing.deviceName || 'Phone');
  hero.classList.remove('is-healthy', 'is-warning', 'is-error', 'is-offline');

  if (currentOfflineMode) {
    hero.classList.add('is-offline');
    titleEl.innerHTML = `Offline mode · <strong id="paired-device-name">${deviceName}</strong>`;
    subEl.textContent = 'Plays queue locally until offline mode is turned off';
    return;
  }

  if ((lastConnectionHealth?.consecutiveAuthFailures ?? 0) > 0) {
    hero.classList.add('is-error');
    titleEl.innerHTML = `Auth rejected by <strong id="paired-device-name">${deviceName}</strong>`;
    subEl.textContent = 'Unpair and scan a fresh QR code to reconnect';
    return;
  }

  const hasFailures = (lastConnectionHealth?.consecutiveFailures ?? 0) > 0;
  if (lastSocketState === 'reconnecting' || hasFailures || (lastSocketState === 'disconnected' && lastConnectionHealth && !lastConnectionHealth.healthy)) {
    hero.classList.add('is-warning');
    titleEl.innerHTML = `Connection interrupted · <strong id="paired-device-name">${deviceName}</strong>`;
    subEl.textContent = 'Plays stay queued — tap Test Connection or Find Phone';
    return;
  }

  hero.classList.add('is-healthy');
  titleEl.innerHTML = `Connected to <strong id="paired-device-name">${deviceName}</strong>`;
  subEl.textContent = 'Browser plays sync automatically';
}

function updateSocketIndicator(state: string): void {
  const el = document.getElementById('socket-indicator');
  if (!el) return;

  if (!currentPairing) {
    el.style.display = 'none';
    return;
  }

  if (currentOfflineMode) {
    el.textContent = 'Offline';
    el.className = 'socket-indicator socket-idle';
    el.title = 'Offline mode active — open Pair tab';
    el.style.display = '';
    return;
  }

  if (state === 'disconnected') {
    if ((lastConnectionHealth?.consecutiveAuthFailures ?? 0) > 0) {
      el.textContent = 'Auth issue';
      el.className = 'socket-indicator socket-disconnected';
      el.title = 'Auth rejected — open Pair tab';
    } else if ((lastConnectionHealth?.consecutiveFailures ?? 0) > 0) {
      el.textContent = 'Phone offline';
      el.className = 'socket-indicator socket-disconnected';
      el.title = 'Recent ping failed — open Pair tab';
    } else if (lastConnectionHealth?.healthy) {
      el.textContent = 'Connected';
      el.className = 'socket-indicator socket-connected';
      el.title = 'Phone reachable — open Pair tab';
    } else {
      el.textContent = 'Phone offline';
      el.className = 'socket-indicator socket-disconnected';
      el.title = 'Phone unreachable — open Pair tab';
    }
    el.style.display = '';
    return;
  }

  const labels: Record<string, string> = {
    connected: 'Live',
    connecting: 'Connecting…',
    reconnecting: 'Reconnecting…',
    disconnected: 'Phone offline',
    idle: 'Standby',
  };

  el.textContent = labels[state] ?? state;
  el.className = `socket-indicator socket-${state}`;
  el.title = state === 'idle'
    ? 'Connected on demand when music plays — open Pair tab'
    : 'Open connection details';
  el.style.display = '';
}

/**
 * Paint connection health + socket state. Split from refreshConnectionHealth so
 * the bootstrap payload can feed the same renderer without extra messages.
 */
function applyConnectionHealth(health: ConnectionHealth | null | undefined, socketState: SocketState | string | null | undefined): void {
  if (health !== undefined) lastConnectionHealth = health;
  if (socketState != null) lastSocketState = socketState;

  const statusEl = document.getElementById('paired-status');
  if (statusEl && currentPairing) {
    if (currentOfflineMode) {
      statusEl.textContent = 'Offline mode';
      statusEl.style.color = 'var(--text-muted)';
    } else if ((lastConnectionHealth?.consecutiveAuthFailures ?? 0) > 0) {
      statusEl.textContent = 'Auth mismatch';
      statusEl.style.color = 'var(--danger)';
    } else if ((lastConnectionHealth?.consecutiveFailures ?? 0) > 0) {
      statusEl.textContent = `${lastConnectionHealth!.consecutiveFailures} failed ping${lastConnectionHealth!.consecutiveFailures === 1 ? '' : 's'}`;
      statusEl.style.color = 'var(--warning)';
    } else if (lastSocketState === 'connected') {
      statusEl.textContent = 'Live connection';
      statusEl.style.color = 'var(--success)';
    } else if (lastConnectionHealth?.healthy) {
      statusEl.textContent = 'Reachable';
      statusEl.style.color = 'var(--success)';
    }
  }

  syncPairedHeroState();
  updateSocketIndicator(String(lastSocketState ?? 'disconnected'));
}

async function refreshConnectionHealth(): Promise<void> {
  try {
    const [healthResp, socketResp] = await Promise.all([
      send(MessageType.GetConnectionHealth),
      send(MessageType.GetSocketState),
    ]);
    applyConnectionHealth(healthResp?.health, socketResp?.state);
  } catch {}
}

// Init

/** Shape of the GET_POPUP_STATE bootstrap response (see background/service-worker). */
interface PopupBootstrapState {
  pairing: PairingInfo | null;
  nowPlaying: NowPlaying | null;
  ytSuggestion: YoutubeChannelSuggestion | null;
  queueCount: number;
  syncStatus: SyncStatus | null;
  connectionHealth: ConnectionHealth | null;
  socketState: SocketState | null;
  discoveryState?: DiscoverySessionState | null;
  pendingQrSession?: PendingQrSession | null;
  connectionHistory?: ConnectionHistoryEntry[];
}

/**
 * Single-round-trip bootstrap: one GET_POPUP_STATE message returns everything
 * the popup needs for its first paint. Per-tab detail (queue items, settings,
 * artists) stays lazy until its tab is actually opened.
 */
async function init(): Promise<void> {
  const [stateResp, settingsResp, statsResp] = await Promise.all([
    send(MessageType.GetPopupState).catch((err) => {
      console.warn('[Tempo] popup bootstrap failed:', err);
      return null;
    }),
    send(MessageType.GetSettings).catch(() => null),
    send(MessageType.GetStats).catch(() => null),
  ]);
  const state: PopupBootstrapState | null = stateResp;
  if (settingsResp?.settings) {
    applySettingsSnapshot(settingsResp.settings);
  }
  if (statsResp?.stats) {
    applyIdleStatsData(statsResp.stats);
  }

  applyQueueCount(state?.queueCount ?? 0);
  renderSyncStatus(document.getElementById('sync-status')!, state?.syncStatus ?? null);
  currentHistoryEntries = state?.connectionHistory ?? [];

  // Seed now-playing so the first paint needs no extra round trip; the 2 s poll
  // takes over from here.
  currentNowPlaying = state?.nowPlaying ?? null;
  currentYoutubeSuggestion = filterResolvedSuggestion(state?.ytSuggestion ?? null);

  if (state?.pendingQrSession) {
    currentPairingToken = state.pendingQrSession.token;
    qrExpiryCache = state.pendingQrSession.expiresAt;
  }

  // On bootstrap failure pass undefined so refreshPairing still fetches
  // (null would wrongly render the unpaired state).
  await refreshPairing(state ? state.pairing : undefined);
  applyConnectionHealth(state?.connectionHealth, state?.socketState);
  if (state?.discoveryState && (state.discoveryState.mode === 'rebuild' || (!state.pairing && state.discoveryState.mode === 'pairing'))) {
    applyDiscoveryStateToPairingUi(state.discoveryState);
  }
  renderNowPlaying(currentNowPlaying, currentYoutubeSuggestion);
  startNpPolling();

  // If already paired but currently disconnected (e.g. switched to a brand-new hotspot subnet),
  // silently run a fast 2-IP sniper heal using fresh local subnet hints without forcing user clicks.
  if (
    state?.pairing &&
    state.socketState !== 'connected' &&
    !state.connectionHealth?.healthy &&
    state.discoveryState?.mode !== 'rebuild'
  ) {
    void (async () => {
      const localIpHints = await getLocalIpHintsCached(true);
      const res = await send(MessageType.AutoHealEndpoint, { localIpHints }).catch(() => null);
      if (res?.ok && res.changed) {
        await refreshPairing();
        toast(`Reconnected on ${res.ip}`, 'success');
      }
    })();
  }

  if (!state) await refreshNowPlaying(); // bootstrap failed — fall back to the per-message path
  // Show the real manifest version instead of a hardcoded string.
  const versionEl = document.getElementById('version-info');
  if (versionEl) {
    versionEl.textContent = `Tempo Stats v${chrome.runtime.getManifest().version}`;
  }
}

function cleanupPopupResources(): void {
  if (npPollTimer) { clearInterval(npPollTimer); npPollTimer = null; }
  if (qrCountdownTimer) { clearInterval(qrCountdownTimer); qrCountdownTimer = null; }
  stopPairingElapsedTicker();
  if (toastTimer !== undefined) { clearTimeout(toastTimer); toastTimer = undefined; }
  if (rebuildAutoHideTimer) { clearTimeout(rebuildAutoHideTimer); rebuildAutoHideTimer = null; }
}

window.addEventListener('pagehide', cleanupPopupResources);
window.addEventListener('unload', cleanupPopupResources);

void init();
