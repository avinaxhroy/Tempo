/**
 * Shared data structures and message types for Tempo Stats extension.
 */

/** Raw media state extracted by the content script from a music tab. */
export interface RawMediaState {
  /** Tab URL (always available — major advantage over desktop app). */
  url: string;
  /** Track title from MediaSession metadata or page title. */
  title: string;
  /** Artist from MediaSession metadata or meta tags. */
  artist: string;
  /** Album from MediaSession metadata. */
  album: string;
  /** Track duration in seconds (from <audio>/<video>.duration). NaN/Infinity = unknown. */
  duration: number;
  /** Current playback position in seconds (from <audio>/<video>.currentTime). */
  position: number;
  /** Whether audio is currently playing (not paused/ended). */
  isPlaying: boolean;
  /** Volume level 0.0–1.0 (from <audio>/<video>.volume). */
  volume: number;
  /** Whether audio is muted (from <audio>/<video>.muted or volume==0). */
  isMuted: boolean;
  /** Playback rate (1.0 = normal). */
  playbackRate: number;
  /** Tab ID where this media is playing. */
  tabId: number;
  /** Timestamp when this sample was taken (Date.now()). */
  timestamp: number;
  /** Opaque per-item media identifier (e.g. YouTube/YTMusic videoId), session-only. */
  mediaId?: string;
  /** True when content script re-polls because delayed plain-YouTube tag metadata resolved. */
  isMetadataRefinement?: boolean;
  /** Extracted structured YouTube description metadata (optional). */
  ytDescriptionMetadata?: { title?: string; artist?: string; album?: string; label?: string };
  /** Extracted official YouTube Music tag metadata (optional). */
  ytMusicTagMetadata?: { title?: string; artist?: string; album?: string; label?: string };
  /** True when content script detects active ad playback. */
  isAd?: boolean;
  /** True when active media element is stalled/waiting for data. */
  isBuffering?: boolean;
}

/** Classified now-playing info after normalization. */
export interface NowPlaying {
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  sourceApp: string;
  isPlaying: boolean;
  listenedMs: number;
  site: string | null;
  skipped: boolean;
  replayCount: number;
  isMuted: boolean;
  completionPercentage: number;
  pauseCount: number;
  seekCount: number;
  contentType: string;
  sessionId: string;
  volumeLevel: number;
  // Anomaly detection fields
  anomalies: string[];
  totalPauseDurationMs: number;
  positionUpdatesCount: number;
}

/** A YouTube.com channel that can be opted into tracking from the popup. */
export interface YoutubeChannelSuggestion {
  channel: string;
  title: string;
  url: string;
  tabId: number;
  timestamp: number;
}

/** A queued play (stored in IndexedDB, synced to phone). */
export interface Play {
  id?: number;
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  timestampUtc: number;
  sourceApp: string;
  status: 'queued' | 'synced' | 'failed';
  listenedMs: number;
  skipped: boolean;
  replayCount: number;
  isMuted: boolean;
  completionPercentage: number;
  pauseCount: number;
  seekCount: number;
  sessionId: string;
  site: string;
  contentType: string;
  volumeLevel: number;
  // Anomaly detection data (stored locally, synced to phone)
  anomalies: string[];
  totalPauseDurationMs: number;
  positionUpdatesCount: number;
}

/** Payload sent to the phone's /api/plays endpoint. */
export interface SyncPayload {
  auth_token: string;
  device_name: string;
  plays: SyncPlay[];
}

/** Response from the phone's /api/plays endpoint. */
export interface SyncResponse {
  ok: boolean;
  accepted?: number;
  duplicates?: number;
  next_token?: string;
  error?: string;
}

/** Individual play within a sync payload (snake_case to match Rust/phone API). */
export interface SyncPlay {
  title: string;
  artist: string;
  album: string;
  timestamp_utc: number;
  duration_ms: number;
  source_app: string;
  listened_ms: number;
  skipped: boolean;
  replay_count: number;
  is_muted: boolean;
  completion_percentage: number;
  pause_count: number;
  seek_count: number;
  session_id: string;
  site: string;
  content_type: string;
  volume_level: number;
  // Anomaly detection fields (synced to phone)
  anomalies: string[];
  total_pause_duration_ms: number;
  position_updates_count: number;
}

/** Extension settings. */
export interface Settings {
  /** Sync interval in minutes (default 30). */
  syncIntervalMinutes: number;
  /** How often content script polls media state (seconds, default 2). */
  pollingIntervalSeconds: number;
  /** Whether tracking is enabled. */
  trackingEnabled: boolean;
  /** Offline mode — disables auto-sync, queues plays locally. */
  offlineMode: boolean;
  /** User-defined known artist names for better matching. */
  knownArtists: string[];
  /** User-defined YouTube channel names to opt-in YouTube.com tracking. */
  youtubeChannels: string[];
  /** User-defined YouTube channel names to never prompt or track. */
  blockedYoutubeChannels: string[];
}

export const DEFAULT_SETTINGS: Settings = {
  syncIntervalMinutes: 30,
  pollingIntervalSeconds: 2,
  trackingEnabled: true,
  offlineMode: false,
  knownArtists: [],
  youtubeChannels: [],
  blockedYoutubeChannels: [],
};

/** Pairing info for connecting to the Tempo Android app. */
export interface PairingInfo {
  phoneIp: string;
  phonePort: number;
  authToken: string;
  deviceName: string;
  pairedAt: string | null;
}

/** Sync history record. */
export interface SyncRecord {
  id?: number;
  syncedCount: number;
  status: 'success' | 'failed';
  errorMessage: string | null;
  syncedAt: string;
}

/** Events emitted by the PlaybackTracker. */
export enum TrackEventType {
  /** Track accumulated enough listen time — ready to log as a play. */
  ReadyToLog = 'ReadyToLog',
  /** Previous track ended/changed with its final stats. */
  TrackEnded = 'TrackEnded',
  /** Same track still playing, not ready to log yet. */
  StillPlaying = 'StillPlaying',
  /** No previous track / already logged — nothing to do. */
  NoAction = 'NoAction',
}

export interface TrackEventReadyToLog {
  type: TrackEventType.ReadyToLog;
  nowPlaying: NowPlaying;
  /** Actual playback-end epoch ms when finalized via stale sweep (defaults to Date.now() when omitted). */
  endedAtMs?: number;
}

export interface TrackEventEnded {
  type: TrackEventType.TrackEnded;
  listenedMs: number;
  skipped: boolean;
  replayCount: number;
  completionPercentage: number;
  pauseCount: number;
  seekCount: number;
  sessionId: string;
}

export interface TrackEventStillPlaying {
  type: TrackEventType.StillPlaying;
}

export interface TrackEventNoAction {
  type: TrackEventType.NoAction;
}

export type TrackEvent =
  | TrackEventReadyToLog
  | TrackEventEnded
  | TrackEventStillPlaying
  | TrackEventNoAction;

/** Message types for communication between content script ↔ background. */
export enum MessageType {
  /** Content script → Background: media state update. */
  MediaStateUpdate = 'MEDIA_STATE_UPDATE',
  /** Content script → Background: tab unloading / media stopped. */
  MediaStopped = 'MEDIA_STOPPED',
  /** Popup → Background: request current now-playing. */
  GetNowPlaying = 'GET_NOW_PLAYING',
  /** Popup → Background: request current blocked YouTube channel suggestion. */
  GetYoutubeChannelSuggestion = 'GET_YOUTUBE_CHANNEL_SUGGESTION',
  /** Popup → Background: request queue count. */
  GetQueueCount = 'GET_QUEUE_COUNT',
  /** Popup → Background: request queue items. */
  GetQueueItems = 'GET_QUEUE_ITEMS',
  /** Popup → Background: trigger manual sync. */
  SyncNow = 'SYNC_NOW',
  /** Popup → Background: get sync status. */
  GetSyncStatus = 'GET_SYNC_STATUS',
  /** Popup → Background: get/set pairing info. */
  GetPairing = 'GET_PAIRING',
  SetPairing = 'SET_PAIRING',
  RemovePairing = 'REMOVE_PAIRING',
  /** Popup → Background: get/set settings. */
  GetSettings = 'GET_SETTINGS',
  SetSettings = 'SET_SETTINGS',
  /** Content script → Background: opt in a YouTube channel while playing. */
  AddYoutubeChannel = 'ADD_YOUTUBE_CHANNEL',
  /** Content script / Popup → Background: permanently reject a YouTube channel. */
  BlockYoutubeChannel = 'BLOCK_YOUTUBE_CHANNEL',
  /** Content script / Popup → Background: snooze a YouTube channel prompt ("Not now", 24h). */
  DismissYoutubeChannel = 'DISMISS_YOUTUBE_CHANNEL',
  /** Popup → Background: get stats. */
  GetStats = 'GET_STATS',
  /** Popup → Background: clear queue. */
  ClearQueue = 'CLEAR_QUEUE',
  /** Popup → Background: delete a single play by id. */
  DeletePlay = 'DELETE_PLAY',
  /** Popup → Background: retry all failed plays (reset to queued). */
  RetryFailedPlays = 'RETRY_FAILED_PLAYS',
  /** Popup → Background: get now-playing for a specific tab. */
  GetNowPlayingForTab = 'GET_NOW_PLAYING_FOR_TAB',
  /** Popup → Background: single round-trip bootstrap state (pairing, now-playing, suggestion, queue count, sync status, connection health, socket state). */
  GetPopupState = 'GET_POPUP_STATE',
  /** Popup → Background: export plays data. */
  ExportPlays = 'EXPORT_PLAYS',
  /** Content script → Background: request polling interval setting. */
  GetPollingInterval = 'GET_POLLING_INTERVAL',
  /** Popup → Background: request host permission for a pairing origin. */
  RequestHostPermission = 'REQUEST_HOST_PERMISSION',
  /** Popup → Background: test phone connectivity (ping). */
  PingPhone = 'PING_PHONE',
  /** Popup → Background: get connection health info. */
  GetConnectionHealth = 'GET_CONNECTION_HEALTH',
  /** Popup → Background: get connection history entries. */
  GetConnectionHistory = 'GET_CONNECTION_HISTORY',
  /** Background → Popup: pairing was invalidated due to repeated auth failures. */
  PairingInvalidated = 'PAIRING_INVALIDATED',
  /** Background → Popup: WebSocket state changed. */
  SocketStateChanged = 'SOCKET_STATE_CHANGED',
  /** Popup → Background: get current WebSocket state. */
  GetSocketState = 'GET_SOCKET_STATE',
  /** Popup → Background: start background pairing discovery. */
  StartPairingDiscovery = 'START_PAIRING_DISCOVERY',
  /** Popup → Background: stop active pairing or rebuild discovery. */
  StopPairingDiscovery = 'STOP_PAIRING_DISCOVERY',
  /** Popup → Background: start background connection rebuild. */
  StartRebuildConnection = 'START_REBUILD_CONNECTION',
  /** Popup → Background: get current discovery state + pending QR session. */
  GetDiscoveryState = 'GET_DISCOVERY_STATE',
  /** Background → Popup: discovery state changed. */
  DiscoveryStateChanged = 'DISCOVERY_STATE_CHANGED',
  /** Popup → Background: probe and switch active pairing to a saved endpoint. */
  SwitchEndpoint = 'SWITCH_ENDPOINT',
  /** Popup → Background: fetch current phone battery info. */
  GetPhoneBattery = 'GET_PHONE_BATTERY',
  /** Popup → Background: pair/connect using a multi-IP Quick Connect code. */
  ConnectQuickCode = 'CONNECT_QUICK_CODE',
  /** Popup → Background: silently heal paired endpoint using fresh local subnet hints. */
  AutoHealEndpoint = 'AUTO_HEAL_ENDPOINT',
}

export type QuickConnectPayload =
  | { v: 3; ips: string[]; port: number; pub: string; name?: string }
  | { v: 2; ips: string[]; port: number; token: string; name?: string };

export type ProbeOutcome =
  | 'ok'
  | 'auth_mismatch'
  | 'battery_critical'
  | 'rate_limited'
  | 'server_error'
  | 'permission_denied'
  | 'timeout'
  | 'unreachable';

export interface ProbeResult {
  outcome: ProbeOutcome;
  notPaired?: boolean;
  ip: string;
  port: number;
  deviceName?: string;
  latencyMs: number;
  httpStatus?: number;
  retryAfterMs?: number;
  serverTimeSec?: number;
  clockSkewSec?: number;
  addresses?: string[];
  wsSupported?: boolean;
  protocolVersion?: number;
  batteryLevel?: number;
  batteryCritical?: boolean;
  errorDetail?: string;
}

export interface PhoneBatteryInfo {
  level: number;
  critical: boolean;
  low: boolean;
}

export type DiscoveryMode = 'idle' | 'pairing' | 'rebuild';

export type DiscoveryPhase =
  | 'idle'
  | 'probing_fast'
  | 'scanning_subnet'
  | 'waiting_next_pass'
  | 'found'
  | 'auth_mismatch'
  | 'battery_critical'
  | 'failed'
  | 'cancelled';

export interface DiscoveryStep {
  id: string;
  label: string;
  state: 'pending' | 'active' | 'success' | 'warning' | 'failed';
}

export interface PendingQrSession {
  token: string;
  expiresAt: number;
  createdAt: number;
}

export interface DiscoverySessionState {
  mode: DiscoveryMode;
  phase: DiscoveryPhase;
  startedAt: number;
  updatedAt: number;
  pass: number;
  checkedCount: number;
  totalCandidates: number;
  statusText: string;
  detailText?: string;
  foundIp?: string;
  foundPort?: number;
  foundDevice?: string;
  foundLatencyMs?: number;
  diagnosticKind?: 'auth_mismatch' | 'not_paired' | 'battery_critical' | 'clock_skew' | 'permission_needed' | 'not_found';
  diagnosticIp?: string;
  steps: DiscoveryStep[];
  tokenExpiresAt?: number;
  boosted?: boolean;
}

/** Connection history entry — remembers successful IPs across networks. */
export interface ConnectionHistoryEntry {
  ip: string;
  port: number;
  lastSeen: number;
  successCount: number;
  failCount: number;
  networkFingerprint: string;
}

/** Connection health tracking — lightweight heartbeat independent of sync. */
export interface ConnectionHealth {
  lastPing: number;
  healthy: boolean;
  consecutiveFailures: number;
  consecutiveAuthFailures: number;
  lastSuccessAt: number | null;
}

/** Sync checkpoint — survives service worker hibernation. */
export interface SyncCheckpoint {
  batchIds: number[];
  batchIndex: number;
  totalBatches: number;
  lastAttempt: number;
  retryCount: number;
}

/** Sync backoff state — survives service worker hibernation so rate-limit
 *  cooldowns and exponential backoff aren't reset by a worker restart. */
export interface SyncBackoffState {
  lastErrorKind: string | null;
  lastErrorStatus: number | null;
  consecutiveFailures: number;
  rateLimitedUntil: number | null;
  nextRetryAt: number | null;
  /** Last sync timestamp/result so the popup status line survives hibernation. */
  lastSyncTime: string | null;
  lastSyncResult: string | null;
}

/** WebSocket message types for phone ↔ extension communication. */
export type PhoneSocketMessage =
  | { type: 'ping'; ts: number }
  | { type: 'pong'; ts: number }
  | { type: 'sync_now' }
  | { type: 'ip_changed'; newIp: string; addresses?: string[] }
  | { type: 'now_playing'; data: NowPlaying }
  | { type: 'token_refresh'; next_token: string }
  | { type: 'pairing_invalidated' };

/** Signed WebSocket message envelope — wraps any message with HMAC + timestamp. */
export interface SignedWsMessage {
  payload: PhoneSocketMessage;
  sig: string;
  ts: number;
}

/** WebSocket auth message sent immediately after connection (token not in URL). */
export interface WsAuthMessage {
  type: 'auth';
  token: string;
  device_id: string;
  sig: string;
  ts: number;
}

/** WebSocket connection state. */
export enum SocketState {
  Disconnected = 'disconnected',
  Connecting = 'connecting',
  Connected = 'connected',
  Reconnecting = 'reconnecting',
  /** Deliberately parked after inactivity — revived on the next media event. */
  IdleSuspended = 'idle',
}

/** Per-tab tracking state persisted to session storage to survive hibernation. */
export interface TabTrackState {
  tabId: number;
  trackKey: string;
  accumulatedListenMs: number;
  lastPositionMs: number;
  lastPollTime: number;
  logged: boolean;
  replayCount: number;
  isMuted: boolean;
  trackDurationMs: number;
  site: string | null;
  pauseCount: number;
  seekCount: number;
  wasPlaying: boolean;
  sessionId: string;
  lastVolume: number;
  hasPositionData: boolean;
  consecutiveStuckPolls: number;
  sourceApp: string;
  title: string;
  artist: string;
  album: string;
  // Anomaly detection tracking
  totalPauseDurationMs: number;
  positionUpdatesCount: number;
  lastStateChangeTime: number;
  /** Whether the track has accumulated enough listen time to be eligible for logging. */
  eligible: boolean;
  /** Opaque per-item media identifier (e.g. YouTube/YTMusic videoId). */
  mediaId?: string;
  /** True while waiting for <video> position to reset after an early metadata switch. */
  awaitingMediaReset?: boolean;
  /** Timestamp when awaitingMediaReset started. */
  awaitingMediaResetSince?: number;
  /** Canonical sanitized URL (backward-compatible with legacy sourceApp storing URL). */
  url?: string;
  /** Epoch ms when current pause started, 0 when not paused. */
  pausedSince?: number;
  /** True once advancing playback position (posDelta > 0) has been observed in this session. */
  hasAdvancingPosition?: boolean;
  /** Epoch ms when this tracking session started. */
  startedAt?: number;
}
