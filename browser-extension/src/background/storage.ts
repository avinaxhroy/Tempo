/**
 * Storage layer combining IndexedDB (for play queues and sync history)
 * with chrome.storage (for pairing, settings, and session state).
 * Keeps an open IndexedDB connection cached to minimize disk I/O overhead.
 */

import type {
  Play,
  PairingInfo,
  Settings,
  SyncRecord,
  TabTrackState,
  ConnectionHistoryEntry,
  ConnectionHealth,
  SyncCheckpoint,
  SyncBackoffState,
} from '../shared/types';
import { DEFAULT_SETTINGS } from '../shared/types';

const DB_NAME = 'TempoStatsDB';
const DB_VERSION = 2;

// Store names
const PLAYS_STORE = 'plays';
const SYNC_HISTORY_STORE = 'syncHistory';

// Maximum age for synced/failed records before auto-cleanup (7 days)
const MAX_RECORD_AGE_MS = 7 * 24 * 60 * 60 * 1000;
// Maximum number of play records to keep
const MAX_PLAY_RECORDS = 5000;
// Maximum number of tab tracker states persisted to session storage
const MAX_TRACKER_STATES = 50;
// Maximum number of string items in settings arrays
const MAX_SETTINGS_LIST_ITEMS = 200;
const MAX_SETTINGS_ITEM_LEN = 100;
const MAX_PLAY_FIELD_LEN = 250;
const MAX_SESSION_ID_LEN = 128;
const MAX_ANOMALY_ITEMS = 50;
const MAX_ANOMALY_LEN = 100;
const IDB_BLOCKED_TIMEOUT_MS = 5_000;

// Cheap in-memory lower-bound-ish estimate of total plays, used by
// enforceMaxRecords() to skip the store.count() + cursor scan entirely while
// the collection is far below the cap. Starts unknown (+Inf) so the first
// run measures the real value.
let _playCountEstimate = Number.POSITIVE_INFINITY;

// Fallback in-memory session store used only if chrome.storage.session is unavailable
const _sessionFallback = new Map<string, unknown>();

// Per-key FIFO async mutex to prevent read-modify-write races across async boundaries
const _storageLocks = new Map<string, Promise<void>>();

async function withStorageLock<T>(key: string, fn: () => Promise<T>): Promise<T> {
  const prev = _storageLocks.get(key) ?? Promise.resolve();
  let release!: () => void;
  const gate = new Promise<void>((r) => {
    release = r;
  });
  const tail = prev.then(
    () => gate,
    () => gate,
  );
  _storageLocks.set(key, tail);
  await prev.catch(() => {});
  try {
    return await fn();
  } finally {
    release();
    if (_storageLocks.get(key) === tail) {
      _storageLocks.delete(key);
    }
  }
}

// Monotonic cache generations to prevent stale async reads from overwriting newer writes
let _pairingGeneration = 0;
let _settingsGeneration = 0;
let _queueCountGeneration = 0;
let _statsGeneration = 0;

// Safe chrome.storage helpers (supports both MV3 Promises and callback-style mocks, checks lastError)

type StorageAreaName = 'local' | 'session';

function getStorageArea(area: StorageAreaName): chrome.storage.StorageArea | null {
  if (typeof chrome === 'undefined' || !chrome.storage) return null;
  return area === 'local' ? chrome.storage.local ?? null : chrome.storage.session ?? null;
}

async function storageGet(
  area: StorageAreaName,
  keys: string | string[] | null,
): Promise<Record<string, unknown>> {
  if (area === 'session' && !getStorageArea('session')) {
    if (keys === null) {
      return Object.fromEntries(_sessionFallback.entries());
    }
    const keyList = Array.isArray(keys) ? keys : [keys];
    const out: Record<string, unknown> = {};
    for (const k of keyList) {
      if (_sessionFallback.has(k)) out[k] = _sessionFallback.get(k);
    }
    return out;
  }

  const storageArea = getStorageArea(area);
  if (!storageArea) {
    throw new Error(`chrome.storage.${area} is unavailable`);
  }

  return new Promise<Record<string, unknown>>((resolve, reject) => {
    let settled = false;
    const finish = (res: Record<string, unknown> | undefined) => {
      if (settled) return;
      settled = true;
      const err = chrome.runtime?.lastError;
      if (err) {
        reject(new Error(err.message || `chrome.storage.${area}.get failed`));
        return;
      }
      resolve(res && typeof res === 'object' ? res : {});
    };

    try {
      const maybePromise = (storageArea.get as unknown as (
        k: string | string[] | null,
        cb: (items: Record<string, unknown>) => void,
      ) => Promise<Record<string, unknown>> | void)(keys, finish);

      if (maybePromise && typeof (maybePromise as Promise<unknown>).then === 'function') {
        (maybePromise as Promise<Record<string, unknown>>).then(finish, (err) => {
          if (settled) return;
          settled = true;
          reject(err instanceof Error ? err : new Error(String(err)));
        });
      }
    } catch (err) {
      if (!settled) {
        settled = true;
        reject(err instanceof Error ? err : new Error(String(err)));
      }
    }
  });
}

async function storageSet(
  area: StorageAreaName,
  items: Record<string, unknown>,
): Promise<void> {
  if (area === 'session' && !getStorageArea('session')) {
    for (const [k, v] of Object.entries(items)) {
      _sessionFallback.set(k, v);
    }
    return;
  }

  const storageArea = getStorageArea(area);
  if (!storageArea) {
    throw new Error(`chrome.storage.${area} is unavailable`);
  }

  return new Promise<void>((resolve, reject) => {
    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      const err = chrome.runtime?.lastError;
      if (err) {
        reject(new Error(err.message || `chrome.storage.${area}.set failed`));
        return;
      }
      resolve();
    };

    try {
      const maybePromise = (storageArea.set as unknown as (
        data: Record<string, unknown>,
        cb: () => void,
      ) => Promise<void> | void)(items, finish);

      if (maybePromise && typeof (maybePromise as Promise<unknown>).then === 'function') {
        (maybePromise as Promise<void>).then(finish, (err) => {
          if (settled) return;
          settled = true;
          reject(err instanceof Error ? err : new Error(String(err)));
        });
      }
    } catch (err) {
      if (!settled) {
        settled = true;
        reject(err instanceof Error ? err : new Error(String(err)));
      }
    }
  });
}

async function storageRemove(
  area: StorageAreaName,
  keys: string | string[],
): Promise<void> {
  if (area === 'session' && !getStorageArea('session')) {
    const keyList = Array.isArray(keys) ? keys : [keys];
    for (const k of keyList) {
      _sessionFallback.delete(k);
    }
    return;
  }

  const storageArea = getStorageArea(area);
  if (!storageArea) {
    throw new Error(`chrome.storage.${area} is unavailable`);
  }

  return new Promise<void>((resolve, reject) => {
    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      const err = chrome.runtime?.lastError;
      if (err) {
        reject(new Error(err.message || `chrome.storage.${area}.remove failed`));
        return;
      }
      resolve();
    };

    try {
      const maybePromise = (storageArea.remove as unknown as (
        k: string | string[],
        cb: () => void,
      ) => Promise<void> | void)(keys, finish);

      if (maybePromise && typeof (maybePromise as Promise<unknown>).then === 'function') {
        (maybePromise as Promise<void>).then(finish, (err) => {
          if (settled) return;
          settled = true;
          reject(err instanceof Error ? err : new Error(String(err)));
        });
      }
    } catch (err) {
      if (!settled) {
        settled = true;
        reject(err instanceof Error ? err : new Error(String(err)));
      }
    }
  });
}

// Validation & Sanitization Helpers

function isPlainObject(val: unknown): val is Record<string, unknown> {
  return typeof val === 'object' && val !== null && !Array.isArray(val);
}

function clampFiniteInt(val: unknown, fallback: number, min: number, max: number): number {
  if (typeof val !== 'number' || !Number.isFinite(val)) return fallback;
  const rounded = Math.round(val);
  if (rounded < min) return min;
  if (rounded > max) return max;
  return rounded;
}

function clampFiniteNumber(val: unknown, fallback: number, min: number, max: number): number {
  if (typeof val !== 'number' || !Number.isFinite(val)) return fallback;
  if (val < min) return min;
  if (val > max) return max;
  return val;
}

function sanitizeStringList(val: unknown, maxItems = MAX_SETTINGS_LIST_ITEMS, maxLen = MAX_SETTINGS_ITEM_LEN): string[] {
  if (!Array.isArray(val)) return [];
  const out: string[] = [];
  for (const item of val) {
    if (typeof item !== 'string') continue;
    const trimmed = item.trim().slice(0, maxLen);
    if (!trimmed) continue;
    out.push(trimmed);
    if (out.length >= maxItems) break;
  }
  return out;
}

export function sanitizeSettings(raw: unknown): Settings {
  const obj = isPlainObject(raw) ? raw : {};
  return {
    syncIntervalMinutes: clampFiniteInt(obj.syncIntervalMinutes, DEFAULT_SETTINGS.syncIntervalMinutes, 1, 1440),
    pollingIntervalSeconds: clampFiniteInt(obj.pollingIntervalSeconds, DEFAULT_SETTINGS.pollingIntervalSeconds, 1, 300),
    trackingEnabled: typeof obj.trackingEnabled === 'boolean' ? obj.trackingEnabled : DEFAULT_SETTINGS.trackingEnabled,
    offlineMode: typeof obj.offlineMode === 'boolean' ? obj.offlineMode : DEFAULT_SETTINGS.offlineMode,
    knownArtists: sanitizeStringList(obj.knownArtists),
    youtubeChannels: sanitizeStringList(obj.youtubeChannels),
    blockedYoutubeChannels: sanitizeStringList(obj.blockedYoutubeChannels),
  };
}

function cloneSettings(settings: Settings): Settings {
  return {
    ...settings,
    knownArtists: [...settings.knownArtists],
    youtubeChannels: [...settings.youtubeChannels],
    blockedYoutubeChannels: [...settings.blockedYoutubeChannels],
  };
}

export function sanitizePairing(raw: unknown, fallbackToken?: string): PairingInfo | null {
  if (!isPlainObject(raw)) return null;
  const phoneIp = typeof raw.phoneIp === 'string' ? raw.phoneIp.trim().slice(0, 253) : '';
  const rawToken = typeof raw.authToken === 'string'
    ? raw.authToken
    : typeof fallbackToken === 'string'
      ? fallbackToken
      : '';
  const authToken = rawToken.trim();
  if (!authToken) return null;

  const phonePort = clampFiniteInt(raw.phonePort, 8765, 1, 65535);
  const deviceName = typeof raw.deviceName === 'string' && raw.deviceName.trim()
    ? raw.deviceName.trim().slice(0, 128)
    : 'Phone';
  const pairedAt = typeof raw.pairedAt === 'string' ? raw.pairedAt : null;

  return {
    phoneIp,
    phonePort,
    authToken,
    deviceName,
    pairedAt,
  };
}

function clonePairing(pairing: PairingInfo | null): PairingInfo | null {
  return pairing ? { ...pairing } : null;
}

function sanitizePlayForStorage(play: Omit<Play, 'id'>): Omit<Play, 'id'> {
  const boundStr = (val: unknown, fallback = '', max = MAX_PLAY_FIELD_LEN): string => {
    if (typeof val !== 'string') return fallback;
    return val.slice(0, max);
  };

  const timestampUtc =
    typeof play.timestampUtc === 'number' && Number.isFinite(play.timestampUtc) && play.timestampUtc > 0
      ? Math.round(play.timestampUtc)
      : Date.now();

  const status: Play['status'] =
    play.status === 'queued' || play.status === 'synced' || play.status === 'failed'
      ? play.status
      : 'queued';

  const volumeLevel =
    typeof play.volumeLevel === 'number' && Number.isFinite(play.volumeLevel)
      ? play.volumeLevel < 0
        ? -1
        : Math.min(1, play.volumeLevel)
      : -1;

  return {
    title: boundStr(play.title),
    artist: boundStr(play.artist),
    album: boundStr(play.album),
    durationMs: clampFiniteNumber(play.durationMs, 0, 0, Number.MAX_SAFE_INTEGER),
    timestampUtc,
    sourceApp: boundStr(play.sourceApp),
    status,
    listenedMs: clampFiniteNumber(play.listenedMs, 0, 0, Number.MAX_SAFE_INTEGER),
    skipped: Boolean(play.skipped),
    replayCount: clampFiniteInt(play.replayCount, 0, 0, Number.MAX_SAFE_INTEGER),
    isMuted: Boolean(play.isMuted),
    completionPercentage: clampFiniteNumber(play.completionPercentage, 0, 0, 100),
    pauseCount: clampFiniteInt(play.pauseCount, 0, 0, Number.MAX_SAFE_INTEGER),
    seekCount: clampFiniteInt(play.seekCount, 0, 0, Number.MAX_SAFE_INTEGER),
    sessionId: boundStr(play.sessionId, '', MAX_SESSION_ID_LEN),
    site: boundStr(play.site),
    contentType: boundStr(play.contentType),
    volumeLevel,
    anomalies: sanitizeStringList(play.anomalies, MAX_ANOMALY_ITEMS, MAX_ANOMALY_LEN),
    totalPauseDurationMs: clampFiniteNumber(play.totalPauseDurationMs, 0, 0, Number.MAX_SAFE_INTEGER),
    positionUpdatesCount: clampFiniteInt(play.positionUpdatesCount, 0, 0, Number.MAX_SAFE_INTEGER),
  };
}

export function sanitizeConnectionHistory(raw: unknown): ConnectionHistoryEntry[] {
  if (!Array.isArray(raw)) return [];
  const entries: ConnectionHistoryEntry[] = [];
  for (const item of raw) {
    if (!isPlainObject(item)) continue;
    const ip = typeof item.ip === 'string' ? item.ip.trim().slice(0, 253) : '';
    if (!ip) continue;
    entries.push({
      ip,
      port: clampFiniteInt(item.port, 8765, 1, 65535),
      lastSeen: clampFiniteNumber(item.lastSeen, 0, 0, Number.MAX_SAFE_INTEGER),
      successCount: clampFiniteInt(item.successCount, 0, 0, Number.MAX_SAFE_INTEGER),
      failCount: clampFiniteInt(item.failCount, 0, 0, Number.MAX_SAFE_INTEGER),
      networkFingerprint: typeof item.networkFingerprint === 'string'
        ? item.networkFingerprint.slice(0, 64)
        : 'unknown',
    });
  }
  entries.sort((a, b) => b.successCount - a.successCount || b.lastSeen - a.lastSeen);
  if (entries.length > MAX_CONNECTION_HISTORY) {
    entries.length = MAX_CONNECTION_HISTORY;
  }
  return entries;
}

const DEFAULT_CONNECTION_HEALTH: ConnectionHealth = {
  lastPing: 0,
  healthy: false,
  consecutiveFailures: 0,
  consecutiveAuthFailures: 0,
  lastSuccessAt: null,
};

export function sanitizeConnectionHealth(raw: unknown): ConnectionHealth {
  if (!isPlainObject(raw)) return { ...DEFAULT_CONNECTION_HEALTH };
  return {
    lastPing: clampFiniteNumber(raw.lastPing, 0, 0, Number.MAX_SAFE_INTEGER),
    healthy: typeof raw.healthy === 'boolean' ? raw.healthy : false,
    consecutiveFailures: clampFiniteInt(raw.consecutiveFailures, 0, 0, Number.MAX_SAFE_INTEGER),
    consecutiveAuthFailures: clampFiniteInt(raw.consecutiveAuthFailures, 0, 0, Number.MAX_SAFE_INTEGER),
    lastSuccessAt:
      typeof raw.lastSuccessAt === 'number' && Number.isFinite(raw.lastSuccessAt) && raw.lastSuccessAt >= 0
        ? raw.lastSuccessAt
        : null,
  };
}

export function sanitizeSyncCheckpoint(raw: unknown): SyncCheckpoint | null {
  if (!isPlainObject(raw)) return null;
  if (!Array.isArray(raw.batchIds)) return null;
  const batchIds = raw.batchIds.filter(
    (id): id is number => typeof id === 'number' && Number.isInteger(id) && id > 0,
  );
  return {
    batchIds,
    batchIndex: clampFiniteInt(raw.batchIndex, 0, 0, Number.MAX_SAFE_INTEGER),
    totalBatches: clampFiniteInt(raw.totalBatches, 0, 0, Number.MAX_SAFE_INTEGER),
    lastAttempt: clampFiniteNumber(raw.lastAttempt, 0, 0, Number.MAX_SAFE_INTEGER),
    retryCount: clampFiniteInt(raw.retryCount, 0, 0, Number.MAX_SAFE_INTEGER),
  };
}

export function sanitizeSyncBackoff(raw: unknown): SyncBackoffState | null {
  if (!isPlainObject(raw)) return null;
  return {
    lastErrorKind: typeof raw.lastErrorKind === 'string' ? raw.lastErrorKind.slice(0, 64) : null,
    lastErrorStatus:
      typeof raw.lastErrorStatus === 'number' && Number.isFinite(raw.lastErrorStatus)
        ? Math.round(raw.lastErrorStatus)
        : null,
    consecutiveFailures: clampFiniteInt(raw.consecutiveFailures, 0, 0, Number.MAX_SAFE_INTEGER),
    rateLimitedUntil:
      typeof raw.rateLimitedUntil === 'number' && Number.isFinite(raw.rateLimitedUntil)
        ? raw.rateLimitedUntil
        : null,
    nextRetryAt:
      typeof raw.nextRetryAt === 'number' && Number.isFinite(raw.nextRetryAt)
        ? raw.nextRetryAt
        : null,
    lastSyncTime: typeof raw.lastSyncTime === 'string' ? raw.lastSyncTime.slice(0, 64) : null,
    lastSyncResult: typeof raw.lastSyncResult === 'string' ? raw.lastSyncResult.slice(0, 500) : null,
  };
}

export function sanitizeTabTrackStates(raw: unknown): TabTrackState[] {
  if (!Array.isArray(raw)) return [];
  const valid: TabTrackState[] = [];
  for (const item of raw) {
    if (!isPlainObject(item)) continue;
    if (typeof item.tabId !== 'number' || !Number.isFinite(item.tabId)) continue;
    if (typeof item.trackKey !== 'string') continue;
    if (typeof item.lastPollTime !== 'number' || !Number.isFinite(item.lastPollTime)) continue;
    if (typeof item.accumulatedListenMs !== 'number' || !Number.isFinite(item.accumulatedListenMs)) continue;
    valid.push({ ...(item as unknown as TabTrackState) });
  }
  if (valid.length > MAX_TRACKER_STATES) {
    valid.sort((a, b) => b.lastPollTime - a.lastPollTime);
    valid.length = MAX_TRACKER_STATES;
  }
  return valid;
}

// Cached IndexedDB Connection
//
// Opening IndexedDB is expensive (disk I/O). We keep a single connection alive
// and reuse it. If the connection is closed (e.g., after quota eviction or
// version change), we transparently reopen.

let _db: IDBDatabase | null = null;
let _dbPromise: Promise<IDBDatabase> | null = null;
let _closingIdleDb: IDBDatabase | null = null;
let _activeTxCount = 0;
let _dbIdleTimer: ReturnType<typeof setTimeout> | null = null;
let _dbIdleCloseMs = 60_000;

function cancelDbIdleClose(): void {
  if (_dbIdleTimer !== null) {
    clearTimeout(_dbIdleTimer);
    _dbIdleTimer = null;
  }
}

function scheduleDbIdleClose(): void {
  if (_dbIdleTimer !== null || _dbIdleCloseMs <= 0 || !_db || _activeTxCount > 0) return;
  _dbIdleTimer = setTimeout(() => {
    _dbIdleTimer = null;
    if (_activeTxCount > 0 || !_db) return;
    const dbToClose = _db;
    _closingIdleDb = dbToClose;
    _db = null;
    try {
      dbToClose.close();
    } catch { /* ignore */ }
  }, _dbIdleCloseMs);
}

/** Test-only helper to configure the IndexedDB idle-close timeout. */
export function __setDbIdleCloseMsForTests(ms: number): void {
  _dbIdleCloseMs = ms;
}

function openDb(): Promise<IDBDatabase> {
  cancelDbIdleClose();
  if (_db) {
    return Promise.resolve(_db);
  }

  // Dedup concurrent open requests
  if (_dbPromise) return _dbPromise;

  _dbPromise = new Promise<IDBDatabase>((resolve, reject) => {
    let settled = false;
    let blockedTimer: ReturnType<typeof setTimeout> | null = null;

    const clearBlockedTimer = () => {
      if (blockedTimer !== null) {
        clearTimeout(blockedTimer);
        blockedTimer = null;
      }
    };

    const request = indexedDB.open(DB_NAME, DB_VERSION);

    request.onupgradeneeded = () => {
      const db = request.result;
      const tx = request.transaction;

      let playsStore: IDBObjectStore;
      if (!db.objectStoreNames.contains(PLAYS_STORE)) {
        playsStore = db.createObjectStore(PLAYS_STORE, { keyPath: 'id', autoIncrement: true });
      } else {
        playsStore = tx!.objectStore(PLAYS_STORE);
      }
      if (!playsStore.indexNames.contains('status')) {
        playsStore.createIndex('status', 'status', { unique: false });
      }
      if (!playsStore.indexNames.contains('timestampUtc')) {
        playsStore.createIndex('timestampUtc', 'timestampUtc', { unique: false });
      }

      let syncStore: IDBObjectStore;
      if (!db.objectStoreNames.contains(SYNC_HISTORY_STORE)) {
        syncStore = db.createObjectStore(SYNC_HISTORY_STORE, { keyPath: 'id', autoIncrement: true });
      } else {
        syncStore = tx!.objectStore(SYNC_HISTORY_STORE);
      }
      if (!syncStore.indexNames.contains('syncedAt')) {
        syncStore.createIndex('syncedAt', 'syncedAt', { unique: false });
      }
    };

    request.onsuccess = () => {
      clearBlockedTimer();
      if (settled) {
        try {
          request.result.close();
        } catch { /* ignore */ }
        return;
      }
      settled = true;
      const db = request.result;
      db.onversionchange = () => {
        try {
          db.close();
        } catch { /* ignore */ }
        if (_db === db) _db = null;
      };
      db.onclose = () => {
        if (_closingIdleDb === db) {
          _closingIdleDb = null;
          if (_db === db) _db = null;
          return;
        }
        if (_db === db) _db = null;
        _playCountEstimate = Number.POSITIVE_INFINITY;
        invalidateQueueCountCache();
        invalidateStatsCache();
      };
      _db = db;
      _dbPromise = null;
      resolve(db);
    };

    request.onerror = () => {
      clearBlockedTimer();
      if (settled) return;
      settled = true;
      _dbPromise = null;
      reject(request.error ?? new Error('IndexedDB open failed'));
    };

    request.onblocked = () => {
      console.warn('[Tempo] IndexedDB upgrade blocked — waiting for other contexts to close');
      if (blockedTimer === null) {
        blockedTimer = setTimeout(() => {
          blockedTimer = null;
          if (settled) return;
          settled = true;
          _dbPromise = null;
          reject(new Error('IndexedDB upgrade blocked'));
        }, IDB_BLOCKED_TIMEOUT_MS);
      }
    };
  });

  return _dbPromise;
}

function isInvalidStateError(err: unknown): boolean {
  if (!err || typeof err !== 'object') return false;
  const name = (err as { name?: unknown }).name;
  const message = (err as { message?: unknown }).message;
  return (
    name === 'InvalidStateError' ||
    (typeof message === 'string' && message.toLowerCase().includes('closing'))
  );
}

function isQuotaExceededError(err: unknown): boolean {
  if (!err || typeof err !== 'object') return false;
  const name = (err as { name?: unknown }).name;
  const message = (err as { message?: unknown }).message;
  return (
    name === 'QuotaExceededError' ||
    (typeof message === 'string' && message.toLowerCase().includes('quota'))
  );
}

/**
 * Execute an IndexedDB transaction safely:
 * - Always listens to oncomplete, onerror, and onabort so promises never hang.
 * - Retries once if the cached connection closed externally (InvalidStateError).
 */
async function withDbTransaction<T>(
  storeNames: string | string[],
  mode: IDBTransactionMode,
  fn: (tx: IDBTransaction, setResult: (value: T) => void) => void,
): Promise<T> {
  cancelDbIdleClose();
  _activeTxCount++;
  try {
    for (let attempt = 0; attempt < 2; attempt++) {
      const db = await openDb();
      try {
        return await new Promise<T>((resolve, reject) => {
          const tx = db.transaction(storeNames, mode);
          let hasResult = false;
          let result!: T;

          const setResult = (value: T) => {
            hasResult = true;
            result = value;
          };

          tx.oncomplete = () => {
            resolve(hasResult ? result : (undefined as unknown as T));
          };
          tx.onerror = () => {
            reject(tx.error ?? new Error('IndexedDB transaction failed'));
          };
          tx.onabort = () => {
            reject(tx.error ?? new Error('IndexedDB transaction aborted'));
          };

          try {
            fn(tx, setResult);
          } catch (innerErr) {
            try {
              tx.abort();
            } catch { /* ignore */ }
            reject(innerErr);
          }
        });
      } catch (err) {
        if (attempt === 0 && isInvalidStateError(err)) {
          _db = null;
          continue;
        }
        throw err;
      }
    }
    throw new Error('IndexedDB transaction failed after reconnect');
  } finally {
    _activeTxCount = Math.max(0, _activeTxCount - 1);
    if (_activeTxCount === 0 && _db) {
      scheduleDbIdleClose();
    }
  }
}

// In-memory queue count cache (avoids DB read on every badge update)

let _cachedQueueCount: number | null = null;
let _queueCountCacheTime = 0;
const QUEUE_COUNT_CACHE_TTL_MS = 2_000;

function invalidateQueueCountCache(): void {
  _queueCountGeneration++;
  _cachedQueueCount = null;
}

// In-memory stats cache — getStats() scans up to 5000 plays; the popup only
// needs fresh-ish numbers, so we memoize the result briefly and clear it on
// every mutation of the underlying stores.

let _statsCache: ExtensionStats | null = null;
let _statsCacheTime = 0;
const STATS_CACHE_TTL_MS = 30_000;

function invalidateStatsCache(): void {
  _statsGeneration++;
  _statsCache = null;
}

/**
 * Emergency storage reclamation invoked when an IndexedDB write hits
 * QuotaExceededError: prunes sync history, then deletes oldest synced plays
 * (and failed plays only if no synced plays remain). Never deletes queued plays.
 */
async function emergencyPruneForQuota(): Promise<void> {
  await withDbTransaction([PLAYS_STORE, SYNC_HISTORY_STORE], 'readwrite', (tx) => {
    const syncStore = tx.objectStore(SYNC_HISTORY_STORE);
    const syncIndex = syncStore.index('syncedAt');
    let syncKept = 0;
    const syncCursorReq = syncIndex.openCursor(null, 'prev');
    syncCursorReq.onsuccess = () => {
      const cursor = syncCursorReq.result;
      if (!cursor) return;
      if (syncKept < 50) {
        syncKept++;
      } else {
        cursor.delete();
      }
      cursor.continue();
    };

    const playsStore = tx.objectStore(PLAYS_STORE);
    const tsIndex = playsStore.index('timestampUtc');
    const syncedToDelete: number[] = [];
    const failedToDelete: number[] = [];
    const targetDeleteCount = 500;

    const playsCursorReq = tsIndex.openCursor();
    playsCursorReq.onsuccess = () => {
      const cursor = playsCursorReq.result;
      if (cursor) {
        const play = cursor.value as Partial<Play>;
        if (typeof play.id === 'number') {
          if (play.status === 'synced' && syncedToDelete.length < targetDeleteCount) {
            syncedToDelete.push(play.id);
          } else if (play.status === 'failed' && failedToDelete.length < targetDeleteCount) {
            failedToDelete.push(play.id);
          }
        }
        if (syncedToDelete.length < targetDeleteCount) {
          cursor.continue();
          return;
        }
      }

      const idsToDelete = syncedToDelete.slice(0, targetDeleteCount);
      if (idsToDelete.length < targetDeleteCount) {
        for (const fid of failedToDelete) {
          idsToDelete.push(fid);
          if (idsToDelete.length >= targetDeleteCount) break;
        }
      }
      for (const id of idsToDelete) {
        playsStore.delete(id);
      }
    };
  });

  _playCountEstimate = Number.POSITIVE_INFINITY;
  invalidateQueueCountCache();
  invalidateStatsCache();
}

function scheduleCapEnforcementIfNeeded(): void {
  if (_playCountEstimate >= MAX_PLAY_RECORDS) {
    void enforceMaxRecords().catch(() => {});
  }
}

export async function insertPlay(play: Omit<Play, 'id'>): Promise<number> {
  const sanitized = sanitizePlayForStorage(play);
  const runInsert = () =>
    withDbTransaction<number>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
      const store = tx.objectStore(PLAYS_STORE);
      const req = store.add(sanitized);
      req.onsuccess = () => {
        setResult(req.result as number);
      };
    });

  let id: number;
  try {
    id = await runInsert();
  } catch (err) {
    if (!isQuotaExceededError(err)) throw err;
    await emergencyPruneForQuota();
    id = await runInsert();
  }

  invalidateQueueCountCache();
  invalidateStatsCache();
  _playCountEstimate++;
  scheduleCapEnforcementIfNeeded();
  return id;
}

/**
 * Atomically check for a duplicate play in [timestampUtc - windowMs, timestampUtc + windowMs]
 * and insert the sanitized play within ONE readwrite transaction.
 */
export async function insertPlayIfNotRecent(
  play: Omit<Play, 'id'>,
  windowMs = 60_000,
): Promise<{ inserted: boolean; id?: number }> {
  const sanitized = sanitizePlayForStorage(play);
  const lowerTitle = sanitized.title.toLowerCase();
  const lowerArtist = sanitized.artist.toLowerCase();
  const safeWindow = clampFiniteNumber(windowMs, 60_000, 0, 3_600_000);
  const windowStart = sanitized.timestampUtc - safeWindow;
  const windowEnd = sanitized.timestampUtc + safeWindow;

  const runAtomic = () =>
    withDbTransaction<{ inserted: boolean; id?: number }>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
      const store = tx.objectStore(PLAYS_STORE);
      const index = store.index('timestampUtc');
      const range = IDBKeyRange.bound(windowStart, windowEnd);
      const cursorReq = index.openCursor(range);
      let found = false;

      cursorReq.onsuccess = () => {
        const cursor = cursorReq.result;
        if (cursor && !found) {
          const existing = cursor.value as Partial<Play> | undefined;
          const existingTitle = typeof existing?.title === 'string' ? existing.title.toLowerCase() : '';
          const existingArtist = typeof existing?.artist === 'string' ? existing.artist.toLowerCase() : '';
          if (existingTitle === lowerTitle && existingArtist === lowerArtist) {
            found = true;
            setResult({ inserted: false });
          } else {
            cursor.continue();
          }
          return;
        }
        if (!found) {
          const addReq = store.add(sanitized);
          addReq.onsuccess = () => {
            setResult({ inserted: true, id: addReq.result as number });
          };
        }
      };
    });

  let outcome: { inserted: boolean; id?: number };
  try {
    outcome = await runAtomic();
  } catch (err) {
    if (!isQuotaExceededError(err)) throw err;
    await emergencyPruneForQuota();
    outcome = await runAtomic();
  }

  if (outcome.inserted) {
    invalidateQueueCountCache();
    invalidateStatsCache();
    _playCountEstimate++;
    scheduleCapEnforcementIfNeeded();
  }
  return outcome;
}

export async function insertPlaysBatch(plays: Array<Omit<Play, 'id'>>): Promise<number[]> {
  if (plays.length === 0) return [];
  const sanitizedPlays = plays.map(sanitizePlayForStorage);

  const runBatch = () =>
    withDbTransaction<number[]>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
      const store = tx.objectStore(PLAYS_STORE);
      const ids: number[] = [];
      setResult(ids);
      for (const play of sanitizedPlays) {
        const req = store.add(play);
        req.onsuccess = () => {
          ids.push(req.result as number);
        };
      }
    });

  let ids: number[];
  try {
    ids = await runBatch();
  } catch (err) {
    if (!isQuotaExceededError(err)) throw err;
    await emergencyPruneForQuota();
    ids = await runBatch();
  }

  invalidateQueueCountCache();
  invalidateStatsCache();
  _playCountEstimate += ids.length;
  scheduleCapEnforcementIfNeeded();
  return ids;
}

export async function getQueuedPlays(): Promise<Play[]> {
  return withDbTransaction<Play[]>(PLAYS_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const req = index.getAll('queued');
    req.onsuccess = () => setResult(req.result as Play[]);
  });
}

/**
 * Fetch up to `limit` queued plays via an IndexedDB cursor so sync batches
 * keep peak memory O(batchSize) instead of loading up to 5,000 plays at once.
 */
export async function getQueuedPlaysBatch(limit: number): Promise<Play[]> {
  const safeLimit = typeof limit === 'number' && Number.isFinite(limit) ? Math.max(1, Math.floor(limit)) : 50;
  return withDbTransaction<Play[]>(PLAYS_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const plays: Play[] = [];
    setResult(plays);
    const req = index.openCursor('queued');
    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor && plays.length < safeLimit) {
        plays.push(cursor.value as Play);
        if (plays.length < safeLimit) {
          cursor.continue();
        }
      }
    };
  });
}

/**
 * Mark all remaining queued plays as `failed` in a single cursor pass without
 * loading all Play objects into memory.
 */
export async function markAllQueuedPlaysFailed(): Promise<number> {
  const updated = await withDbTransaction<number>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const req = index.openCursor('queued');
    let count = 0;
    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor) {
        const play = cursor.value as Play;
        play.status = 'failed';
        cursor.update(play);
        count++;
        cursor.continue();
      } else {
        setResult(count);
      }
    };
  });
  if (updated > 0) {
    invalidateQueueCountCache();
    invalidateStatsCache();
  }
  return updated;
}

export async function getFailedPlays(): Promise<Play[]> {
  return withDbTransaction<Play[]>(PLAYS_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const req = index.getAll('failed');
    req.onsuccess = () => setResult(req.result as Play[]);
  });
}

export async function getAllPlays(limit = 100): Promise<Play[]> {
  const safeLimit = typeof limit === 'number' && Number.isFinite(limit) ? Math.floor(limit) : 100;
  if (safeLimit <= 0) return [];

  return withDbTransaction<Play[]>(PLAYS_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('timestampUtc');
    const plays: Play[] = [];
    setResult(plays);
    const req = index.openCursor(null, 'prev');

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor && plays.length < safeLimit) {
        plays.push(cursor.value as Play);
        cursor.continue();
      }
    };
  });
}

export async function getQueueCount(): Promise<number> {
  if (_cachedQueueCount !== null && Date.now() - _queueCountCacheTime < QUEUE_COUNT_CACHE_TTL_MS) {
    return _cachedQueueCount;
  }

  const gen = _queueCountGeneration;
  const count = await withDbTransaction<number>(PLAYS_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const req = index.count('queued');
    req.onsuccess = () => setResult(req.result);
  });

  if (gen === _queueCountGeneration) {
    _cachedQueueCount = count;
    _queueCountCacheTime = Date.now();
  }
  return count;
}

/**
 * Flip the status of a set of play records in ONE readwrite transaction.
 * Uses a bounded cursor scan for dense ID sets and direct get/put lookups for sparse ID sets.
 */
async function setPlaysStatus(ids: number[], status: Play['status']): Promise<void> {
  const validSet = new Set<number>();
  let minId = Infinity;
  let maxId = -Infinity;
  for (const id of ids) {
    if (typeof id === 'number' && Number.isInteger(id) && id > 0) {
      validSet.add(id);
      if (id < minId) minId = id;
      if (id > maxId) maxId = id;
    }
  }
  if (validSet.size === 0) return;

  const isDense = maxId - minId <= validSet.size * 4;

  await withDbTransaction<void>(PLAYS_STORE, 'readwrite', (tx) => {
    const store = tx.objectStore(PLAYS_STORE);
    if (isDense) {
      const req = store.openCursor(IDBKeyRange.bound(minId, maxId));
      req.onsuccess = () => {
        const cursor = req.result;
        if (!cursor) return;
        if (validSet.has(cursor.key as number)) {
          const play = cursor.value as Play;
          play.status = status;
          cursor.update(play);
        }
        cursor.continue();
      };
    } else {
      for (const id of validSet) {
        const getReq = store.get(id);
        getReq.onsuccess = () => {
          const play = getReq.result as Play | undefined;
          if (!play) return;
          play.status = status;
          store.put(play);
        };
      }
    }
  });

  invalidateQueueCountCache();
  invalidateStatsCache();
}

export function markPlaysSynced(ids: number[]): Promise<void> {
  return setPlaysStatus(ids, 'synced');
}

export function markPlaysFailed(ids: number[]): Promise<void> {
  return setPlaysStatus(ids, 'failed');
}

/** Reset failed plays back to queued inside a single readwrite transaction. */
export async function retryFailedPlays(): Promise<number> {
  const retried = await withDbTransaction<number>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const req = index.openCursor('failed');
    let count = 0;

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor) {
        const play = cursor.value as Play;
        cursor.update({ ...play, status: 'queued' });
        count++;
        cursor.continue();
      } else {
        setResult(count);
      }
    };
  });

  if (retried > 0) {
    invalidateQueueCountCache();
    invalidateStatsCache();
  }
  return retried;
}

/** Delete all currently queued plays inside a single readwrite transaction. */
export async function clearQueue(): Promise<number> {
  const deleted = await withDbTransaction<number>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('status');
    const req = index.openCursor('queued');
    let count = 0;

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor) {
        cursor.delete();
        count++;
        cursor.continue();
      } else {
        setResult(count);
      }
    };
  });

  if (deleted > 0) {
    invalidateQueueCountCache();
    invalidateStatsCache();
    if (Number.isFinite(_playCountEstimate)) {
      _playCountEstimate = Math.max(0, _playCountEstimate - deleted);
    }
  }
  return deleted;
}

/** Hard-delete a single play record (any status) by its IndexedDB id. */
export async function deletePlay(id: number): Promise<void> {
  if (typeof id !== 'number' || !Number.isInteger(id) || id < 1) return;

  const existed = await withDbTransaction<boolean>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const keyReq = store.getKey(id);
    keyReq.onsuccess = () => {
      if (keyReq.result !== undefined) {
        store.delete(id);
        setResult(true);
      } else {
        setResult(false);
      }
    };
  });

  if (existed) {
    invalidateQueueCountCache();
    invalidateStatsCache();
    if (Number.isFinite(_playCountEstimate)) {
      _playCountEstimate = Math.max(0, _playCountEstimate - 1);
    }
  }
}

/**
 * Check if a recent play exists with same title+artist within ±60s window.
 * Optimized: uses a bounded cursor range on the timestampUtc index.
 */
export async function hasRecentPlay(title: string, artist: string, timestampUtc: number): Promise<boolean> {
  if (typeof title !== 'string' || typeof artist !== 'string') return false;
  if (typeof timestampUtc !== 'number' || !Number.isFinite(timestampUtc)) return false;

  const lowerTitle = title.toLowerCase();
  const lowerArtist = artist.toLowerCase();
  const windowStart = timestampUtc - 60_000;
  const windowEnd = timestampUtc + 60_000;

  return withDbTransaction<boolean>(PLAYS_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('timestampUtc');
    const req = index.openCursor(IDBKeyRange.bound(windowStart, windowEnd));
    let found = false;

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor && !found) {
        const play = cursor.value as Partial<Play> | undefined;
        const pTitle = typeof play?.title === 'string' ? play.title.toLowerCase() : '';
        const pArtist = typeof play?.artist === 'string' ? play.artist.toLowerCase() : '';
        if (pTitle === lowerTitle && pArtist === lowerArtist) {
          found = true;
          setResult(true);
        } else {
          cursor.continue();
        }
      } else if (!found) {
        setResult(false);
      }
    };
  });
}

/**
 * Clean up old synced/failed records and enforce max record count.
 * Called periodically to prevent unbounded DB growth.
 * Optimized: uses the timestampUtc index to skip non-matching records.
 */
export async function cleanupOldRecords(): Promise<number> {
  const cutoff = Date.now() - MAX_RECORD_AGE_MS;

  const deleted = await withDbTransaction<number>(PLAYS_STORE, 'readwrite', (tx, setResult) => {
    const store = tx.objectStore(PLAYS_STORE);
    const index = store.index('timestampUtc');
    const req = index.openCursor(IDBKeyRange.upperBound(cutoff));
    let count = 0;

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor) {
        const play = cursor.value as Partial<Play> | undefined;
        if (play?.status === 'synced' || play?.status === 'failed') {
          cursor.delete();
          count++;
        }
        cursor.continue();
      } else {
        setResult(count);
      }
    };
  });

  if (deleted > 0) {
    console.log(`[Tempo] Cleaned up ${deleted} old play records`);
    invalidateQueueCountCache();
    invalidateStatsCache();
    if (Number.isFinite(_playCountEstimate)) {
      _playCountEstimate = Math.max(0, _playCountEstimate - deleted);
    }
  }

  // Same housekeeping pass also prunes sync history (age + hard cap).
  await pruneSyncHistory();
  return deleted;
}

/**
 * Enforce maximum record count inside a single readwrite transaction,
 * prioritizing eviction of oldest `synced` plays, then `failed` plays,
 * and only evicting `queued` plays as a last resort if queued alone exceeds the cap.
 */
export async function enforceMaxRecords(): Promise<void> {
  if (_playCountEstimate <= MAX_PLAY_RECORDS) return;

  return withStorageLock('enforceMaxRecords', async () => {
    if (_playCountEstimate <= MAX_PLAY_RECORDS) return;

    const result = await withDbTransaction<{ totalCount: number; deleted: number; evictedQueued: number }>(
      PLAYS_STORE,
      'readwrite',
      (tx, setResult) => {
        const store = tx.objectStore(PLAYS_STORE);
        const countReq = store.count();

        countReq.onsuccess = () => {
          const totalCount = countReq.result;
          if (totalCount <= MAX_PLAY_RECORDS) {
            setResult({ totalCount, deleted: 0, evictedQueued: 0 });
            return;
          }

          const excess = totalCount - MAX_PLAY_RECORDS;
          const syncedIds: number[] = [];
          const failedIds: number[] = [];
          const queuedIds: number[] = [];
          const index = store.index('timestampUtc');
          const cursorReq = index.openCursor();

          cursorReq.onsuccess = () => {
            const cursor = cursorReq.result;
            if (cursor) {
              const play = cursor.value as Partial<Play> | undefined;
              const id = typeof play?.id === 'number' ? play.id : (cursor.primaryKey as number);
              if (typeof id === 'number') {
                if (play?.status === 'synced') {
                  if (syncedIds.length < excess) syncedIds.push(id);
                } else if (play?.status === 'failed') {
                  if (failedIds.length < excess) failedIds.push(id);
                } else {
                  if (queuedIds.length < excess) queuedIds.push(id);
                }
              }
              if (syncedIds.length < excess) {
                cursor.continue();
                return;
              }
            }

            let remaining = excess;
            let deleted = 0;
            let evictedQueued = 0;

            for (const id of syncedIds) {
              if (remaining <= 0) break;
              store.delete(id);
              remaining--;
              deleted++;
            }
            for (const id of failedIds) {
              if (remaining <= 0) break;
              store.delete(id);
              remaining--;
              deleted++;
            }
            for (const id of queuedIds) {
              if (remaining <= 0) break;
              store.delete(id);
              remaining--;
              deleted++;
              evictedQueued++;
            }

            setResult({ totalCount, deleted, evictedQueued });
          };
        };
      },
    );

    _playCountEstimate = Math.max(0, result.totalCount - result.deleted);
    if (result.deleted > 0) {
      invalidateQueueCountCache();
      invalidateStatsCache();
      if (result.evictedQueued > 0) {
        console.warn(
          `[Tempo] Evicted ${result.evictedQueued} queued play records after exceeding ${MAX_PLAY_RECORDS} queued plays`,
        );
      }
      console.log(`[Tempo] Pruned ${result.deleted} excess play records`);
    }
  });
}

// Sync History

export async function recordSync(count: number, status: string, errorMessage: string | null): Promise<void> {
  const safeCount = clampFiniteInt(count, 0, 0, Number.MAX_SAFE_INTEGER);
  const safeStatus: SyncRecord['status'] = status === 'success' ? 'success' : 'failed';
  const safeError = typeof errorMessage === 'string' ? errorMessage.slice(0, 500) : null;
  const record: Omit<SyncRecord, 'id'> = {
    syncedCount: safeCount,
    status: safeStatus,
    errorMessage: safeError,
    syncedAt: new Date().toISOString(),
  };

  const runAdd = () =>
    withDbTransaction<void>(SYNC_HISTORY_STORE, 'readwrite', (tx) => {
      tx.objectStore(SYNC_HISTORY_STORE).add(record);
    });

  try {
    await runAdd();
  } catch (err) {
    if (!isQuotaExceededError(err)) throw err;
    await emergencyPruneForQuota();
    await runAdd();
  }
  invalidateStatsCache();
}

export async function getSyncHistory(limit = 10): Promise<SyncRecord[]> {
  const safeLimit = typeof limit === 'number' && Number.isFinite(limit) ? Math.floor(limit) : 10;
  if (safeLimit <= 0) return [];

  return withDbTransaction<SyncRecord[]>(SYNC_HISTORY_STORE, 'readonly', (tx, setResult) => {
    const store = tx.objectStore(SYNC_HISTORY_STORE);
    const index = store.index('syncedAt');
    const records: SyncRecord[] = [];
    setResult(records);
    const req = index.openCursor(null, 'prev');

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor && records.length < safeLimit) {
        records.push(cursor.value as SyncRecord);
        cursor.continue();
      }
    };
  });
}

// Sync-history pruning bounds: drop records older than 30 days and keep at
// most 500 records regardless of age.

const MAX_SYNC_RECORD_AGE_MS = 30 * 24 * 60 * 60 * 1000;
const MAX_SYNC_HISTORY_RECORDS = 500;

/**
 * Prune sync history: delete records older than 30 days via a syncedAt-index
 * cursor, then enforce the hard cap with a reverse cursor (newest kept).
 * Runs in the same housekeeping pass as cleanupOldRecords().
 */
export async function pruneSyncHistory(): Promise<void> {
  const cutoffIso = new Date(Date.now() - MAX_SYNC_RECORD_AGE_MS).toISOString();

  // Age-based deletion — only scans records older than the cutoff.
  const agedDeleted = await withDbTransaction<number>(SYNC_HISTORY_STORE, 'readwrite', (tx, setResult) => {
    const index = tx.objectStore(SYNC_HISTORY_STORE).index('syncedAt');
    const req = index.openCursor(IDBKeyRange.upperBound(cutoffIso));
    let count = 0;

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor) {
        cursor.delete();
        count++;
        cursor.continue();
      } else {
        setResult(count);
      }
    };
  });

  // Hard cap — walk newest-first and delete everything past record 500.
  const pruned = await withDbTransaction<number>(SYNC_HISTORY_STORE, 'readwrite', (tx, setResult) => {
    const index = tx.objectStore(SYNC_HISTORY_STORE).index('syncedAt');
    const req = index.openCursor(null, 'prev');
    let kept = 0;
    let count = 0;

    req.onsuccess = () => {
      const cursor = req.result;
      if (cursor) {
        if (kept < MAX_SYNC_HISTORY_RECORDS) {
          kept++;
        } else {
          cursor.delete();
          count++;
        }
        cursor.continue();
      } else {
        setResult(count);
      }
    };
  });

  if (pruned > 0) {
    console.log(`[Tempo] Pruned ${pruned} excess sync history records`);
  }
  if (agedDeleted > 0 || pruned > 0) {
    invalidateStatsCache();
  }
}

// Settings (chrome.storage.local)

// In-memory settings cache — chrome.storage.local reads are async and relatively
// slow (~1-5ms). Most hot paths only need the settings object, so we cache it
// and invalidate on write.
let _settingsCache: Settings | null = null;
let _settingsCacheTime = 0;
const SETTINGS_CACHE_TTL_MS = 5_000;

export async function getSettings(): Promise<Settings> {
  ensureStorageInvalidationListeners();
  if (_settingsCache && Date.now() - _settingsCacheTime < SETTINGS_CACHE_TTL_MS) {
    return cloneSettings(_settingsCache);
  }

  const gen = _settingsGeneration;
  const result = await storageGet('local', 'settings');
  const sanitized = sanitizeSettings(result.settings);
  if (gen === _settingsGeneration) {
    _settingsCache = sanitized;
    _settingsCacheTime = Date.now();
  }
  return cloneSettings(sanitized);
}

export async function saveSettings(settings: Settings): Promise<void> {
  return withStorageLock('settings', async () => {
    ensureStorageInvalidationListeners();
    const sanitized = sanitizeSettings(settings);
    _settingsGeneration++;
    await storageSet('local', { settings: sanitized });
    _settingsCache = sanitized;
    _settingsCacheTime = Date.now();
  });
}

export async function updateSettings(updater: (current: Settings) => Settings): Promise<Settings> {
  return withStorageLock('settings', async () => {
    ensureStorageInvalidationListeners();
    const result = await storageGet('local', 'settings');
    const current = sanitizeSettings(result.settings);
    const next = sanitizeSettings(updater(cloneSettings(current)));
    _settingsGeneration++;
    await storageSet('local', { settings: next });
    _settingsCache = next;
    _settingsCacheTime = Date.now();
    return cloneSettings(next);
  });
}

// Pairing (chrome.storage.local with best-effort session mirroring)

let _pairingCache: PairingInfo | null | undefined; // undefined = uncached
let _storageListenersRegistered = false;

function ensureStorageInvalidationListeners(): void {
  if (_storageListenersRegistered) return;
  _storageListenersRegistered = true;
  try {
    chrome.storage.onChanged.addListener((changes, area) => {
      if (area === 'local' && changes['pairing']) {
        _pairingGeneration++;
        _pairingCache = undefined;
      } else if (area === 'session' && changes['authToken']) {
        _pairingGeneration++;
        _pairingCache = undefined;
      }
      if (area === 'local' && changes['settings']) {
        _settingsGeneration++;
        _settingsCache = null;
      }
    });
  } catch {
    /* non-critical */
  }
}

async function readPairingFromStorage(): Promise<PairingInfo | null> {
  const localResult = await storageGet('local', 'pairing');
  const localPairing = localResult.pairing;
  if (!isPlainObject(localPairing)) {
    return null;
  }

  let fallbackToken: string | undefined;
  const hasLocalToken = typeof localPairing.authToken === 'string' && localPairing.authToken.trim().length > 0;
  if (!hasLocalToken) {
    try {
      const sessionResult = await storageGet('session', 'authToken');
      if (typeof sessionResult.authToken === 'string' && sessionResult.authToken.trim().length > 0) {
        fallbackToken = sessionResult.authToken.trim();
      }
    } catch {
      /* session fallback unavailable */
    }
  }

  const sanitized = sanitizePairing(localPairing, fallbackToken);
  if (!sanitized) return null;

  if (!hasLocalToken && fallbackToken) {
    try {
      await storageSet('local', { pairing: sanitized });
    } catch {
      /* best-effort legacy migration */
    }
  }

  return sanitized;
}

async function writePairingToStorage(pairing: PairingInfo): Promise<PairingInfo> {
  const sanitized = sanitizePairing(pairing);
  if (!sanitized) {
    throw new Error('Cannot save invalid pairing without authToken');
  }
  _pairingGeneration++;
  await storageSet('local', { pairing: sanitized });
  try {
    await storageSet('session', { authToken: sanitized.authToken });
  } catch {
    /* session mirror is best-effort */
  }
  _pairingCache = sanitized;
  return sanitized;
}

async function removePairingFromStorage(): Promise<void> {
  _pairingGeneration++;
  await storageRemove('local', 'pairing');
  try {
    await storageRemove('session', 'authToken');
  } catch {
    /* session mirror is best-effort */
  }
  _pairingCache = null;
}

export async function getPairing(): Promise<PairingInfo | null> {
  ensureStorageInvalidationListeners();
  if (_pairingCache !== undefined) return clonePairing(_pairingCache);

  const gen = _pairingGeneration;
  const resolved = await readPairingFromStorage();
  if (gen === _pairingGeneration) {
    _pairingCache = resolved;
  }
  return clonePairing(resolved);
}

export async function savePairing(pairing: PairingInfo): Promise<void> {
  await withStorageLock('pairing', async () => {
    ensureStorageInvalidationListeners();
    await writePairingToStorage(pairing);
  });
}

export async function updatePairing(
  updater: (current: PairingInfo | null) => PairingInfo | null,
): Promise<PairingInfo | null> {
  return withStorageLock('pairing', async () => {
    ensureStorageInvalidationListeners();
    const current = await readPairingFromStorage();
    const updated = updater(clonePairing(current));
    if (updated === null) {
      await removePairingFromStorage();
      return null;
    }
    const saved = await writePairingToStorage(updated);
    return clonePairing(saved);
  });
}

export async function removePairing(): Promise<void> {
  await withStorageLock('pairing', async () => {
    ensureStorageInvalidationListeners();
    await removePairingFromStorage();
  });
}

// Session State (chrome.storage.session — survives hibernation)

export async function saveSessionState(states: TabTrackState[]): Promise<void> {
  return withStorageLock('trackerStates', async () => {
    const sanitized = sanitizeTabTrackStates(states);
    await storageSet('session', { trackerStates: sanitized });
  });
}

export async function loadSessionState(): Promise<TabTrackState[]> {
  const result = await storageGet('session', 'trackerStates');
  return sanitizeTabTrackStates(result.trackerStates);
}

// Connection History (chrome.storage.local)

const MAX_CONNECTION_HISTORY = 20;

export async function getConnectionHistory(): Promise<ConnectionHistoryEntry[]> {
  const result = await storageGet('local', 'connectionHistory');
  return sanitizeConnectionHistory(result.connectionHistory);
}

export async function recordConnectionSuccess(
  ip: string,
  port: number,
  networkFingerprint: string,
): Promise<void> {
  const cleanIp = typeof ip === 'string' ? ip.trim().slice(0, 253) : '';
  if (!cleanIp) return;
  const cleanPort = clampFiniteInt(port, 8765, 1, 65535);
  const cleanFp = typeof networkFingerprint === 'string' ? networkFingerprint.slice(0, 64) : 'unknown';

  return withStorageLock('connectionHistory', async () => {
    const entries = await getConnectionHistory();
    const now = Date.now();

    const existing = entries.find((e) => e.ip === cleanIp && e.port === cleanPort);
    if (existing) {
      existing.lastSeen = now;
      existing.successCount++;
      existing.failCount = 0;
      existing.networkFingerprint = cleanFp;
    } else {
      entries.push({
        ip: cleanIp,
        port: cleanPort,
        lastSeen: now,
        successCount: 1,
        failCount: 0,
        networkFingerprint: cleanFp,
      });
    }

    entries.sort((a, b) => b.successCount - a.successCount || b.lastSeen - a.lastSeen);
    if (entries.length > MAX_CONNECTION_HISTORY) entries.length = MAX_CONNECTION_HISTORY;

    await storageSet('local', { connectionHistory: entries });
  });
}

export async function recordConnectionFailure(ip: string, port: number): Promise<void> {
  const cleanIp = typeof ip === 'string' ? ip.trim().slice(0, 253) : '';
  if (!cleanIp) return;
  const cleanPort = clampFiniteInt(port, 8765, 1, 65535);

  return withStorageLock('connectionHistory', async () => {
    const entries = await getConnectionHistory();
    const existing = entries.find((e) => e.ip === cleanIp && e.port === cleanPort);
    if (!existing) return;

    existing.failCount++;
    if (existing.failCount > 10 && existing.successCount === 0) {
      entries.splice(entries.indexOf(existing), 1);
    }

    await storageSet('local', { connectionHistory: entries });
  });
}

/**
 * Batch variant of recordConnectionFailure(): applies the same failCount
 * increments (and eviction of dead never-succeeded entries) for many IPs but
 * performs exactly ONE connectionHistory array rewrite.
 */
export async function recordConnectionFailures(
  failures: Array<{ ip: string; port: number }>,
): Promise<void> {
  const pending = failures.filter((f) => typeof f.ip === 'string' && f.ip.trim().length > 0);
  if (pending.length === 0) return;

  return withStorageLock('connectionHistory', async () => {
    const entries = await getConnectionHistory();
    let changed = false;

    for (const failure of pending) {
      const cleanIp = failure.ip.trim().slice(0, 253);
      const cleanPort = clampFiniteInt(failure.port, 8765, 1, 65535);
      const existing = entries.find((e) => e.ip === cleanIp && e.port === cleanPort);
      if (!existing) continue;

      existing.failCount++;
      if (existing.failCount > 10 && existing.successCount === 0) {
        entries.splice(entries.indexOf(existing), 1);
      }
      changed = true;
    }

    if (!changed) return;
    await storageSet('local', { connectionHistory: entries });
  });
}

export async function clearConnectionHistory(): Promise<void> {
  return withStorageLock('connectionHistory', async () => {
    await storageRemove('local', 'connectionHistory');
  });
}

// Connection Health (chrome.storage.local)

export async function getConnectionHealth(): Promise<ConnectionHealth> {
  const result = await storageGet('local', 'connectionHealth');
  return sanitizeConnectionHealth(result.connectionHealth);
}

export async function saveConnectionHealth(health: ConnectionHealth): Promise<void> {
  return withStorageLock('connectionHealth', async () => {
    await storageSet('local', { connectionHealth: sanitizeConnectionHealth(health) });
  });
}

export async function clearConnectionHealth(): Promise<void> {
  return withStorageLock('connectionHealth', async () => {
    await storageRemove('local', 'connectionHealth');
  });
}

export async function recordHealthPing(success: boolean): Promise<ConnectionHealth> {
  return withStorageLock('connectionHealth', async () => {
    const health = await getConnectionHealth();
    const now = Date.now();
    health.lastPing = now;

    if (success) {
      health.healthy = true;
      health.consecutiveFailures = 0;
      health.consecutiveAuthFailures = 0;
      health.lastSuccessAt = now;
    } else {
      health.consecutiveFailures++;
      if (health.consecutiveFailures >= 3) {
        health.healthy = false;
      }
    }

    await storageSet('local', { connectionHealth: health });
    return health;
  });
}

export async function recordAuthFailure(): Promise<ConnectionHealth> {
  return withStorageLock('connectionHealth', async () => {
    const health = await getConnectionHealth();
    health.consecutiveAuthFailures++;
    await storageSet('local', { connectionHealth: health });
    return health;
  });
}

// Sync Checkpoint (chrome.storage.session — survives hibernation)

export async function getSyncCheckpoint(): Promise<SyncCheckpoint | null> {
  const result = await storageGet('session', 'syncCheckpoint');
  return sanitizeSyncCheckpoint(result.syncCheckpoint);
}

export async function saveSyncCheckpoint(checkpoint: SyncCheckpoint): Promise<void> {
  const sanitized = sanitizeSyncCheckpoint(checkpoint);
  if (!sanitized) return;
  await storageSet('session', { syncCheckpoint: sanitized });
}

export async function clearSyncCheckpoint(): Promise<void> {
  await storageRemove('session', 'syncCheckpoint');
}

// Sync Backoff State (chrome.storage.session — survives hibernation)

export async function getSyncBackoff(): Promise<SyncBackoffState | null> {
  const result = await storageGet('session', 'syncBackoff');
  return sanitizeSyncBackoff(result.syncBackoff);
}

export async function saveSyncBackoff(backoff: SyncBackoffState): Promise<void> {
  const sanitized = sanitizeSyncBackoff(backoff);
  if (!sanitized) return;
  await storageSet('session', { syncBackoff: sanitized });
}

export async function clearSyncBackoff(): Promise<void> {
  await storageRemove('session', 'syncBackoff');
}

// Stats

export interface ExtensionStats {
  totalPlays: number;
  queuedCount: number;
  syncedCount: number;
  totalSyncs: number;
  topArtist: string | null;
  topTrack: string | null;
}

/**
 * Compute extension stats in ONE multi-store readonly transaction so all
 * counts and frequency maps come from a single consistent snapshot.
 */
export async function getStats(): Promise<ExtensionStats> {
  if (_statsCache && Date.now() - _statsCacheTime < STATS_CACHE_TTL_MS) {
    return { ..._statsCache };
  }

  const gen = _statsGeneration;
  const STATS_PLAY_SCAN_LIMIT = 5000;

  const stats = await withDbTransaction<ExtensionStats>(
    [PLAYS_STORE, SYNC_HISTORY_STORE],
    'readonly',
    (tx, setResult) => {
      const playsStore = tx.objectStore(PLAYS_STORE);
      const syncStore = tx.objectStore(SYNC_HISTORY_STORE);
      const statusIdx = playsStore.index('status');

      let queuedCount = 0;
      let syncedCount = 0;
      let totalPlays = 0;
      let totalSyncs = 0;
      const artistCounts = new Map<string, number>();
      const trackCounts = new Map<string, number>();

      const publish = () => {
        let topArtist: string | null = null;
        let topArtistCount = 0;
        for (const [artist, count] of artistCounts) {
          if (count > topArtistCount) {
            topArtist = artist;
            topArtistCount = count;
          }
        }

        let topTrack: string | null = null;
        let topTrackCount = 0;
        for (const [track, count] of trackCounts) {
          if (count > topTrackCount) {
            topTrack = track;
            topTrackCount = count;
          }
        }

        setResult({
          totalPlays,
          queuedCount,
          syncedCount,
          totalSyncs,
          topArtist,
          topTrack,
        });
      };

      const queuedReq = statusIdx.count('queued');
      queuedReq.onsuccess = () => {
        queuedCount = queuedReq.result;
      };

      const syncedReq = statusIdx.count('synced');
      syncedReq.onsuccess = () => {
        syncedCount = syncedReq.result;
      };

      const totalReq = playsStore.count();
      totalReq.onsuccess = () => {
        totalPlays = totalReq.result;
      };

      const syncsReq = syncStore.count();
      syncsReq.onsuccess = () => {
        totalSyncs = syncsReq.result;
      };

      const tsIndex = playsStore.index('timestampUtc');
      let seen = 0;
      const cursorReq = tsIndex.openCursor(null, 'prev');
      cursorReq.onsuccess = () => {
        const cursor = cursorReq.result;
        if (cursor && seen < STATS_PLAY_SCAN_LIMIT) {
          const play = cursor.value as Partial<Play> | undefined;
          const artist = typeof play?.artist === 'string' ? play.artist : '';
          const title = typeof play?.title === 'string' ? play.title : '';
          if (artist) {
            artistCounts.set(artist, (artistCounts.get(artist) ?? 0) + 1);
          }
          if (title || artist) {
            const key = `${title} - ${artist}`;
            trackCounts.set(key, (trackCounts.get(key) ?? 0) + 1);
          }
          seen++;
          cursor.continue();
        } else {
          publish();
        }
      };
    },
  );

  if (gen === _statsGeneration) {
    _statsCache = stats;
    _statsCacheTime = Date.now();
  }
  return { ...stats };
}

/** Test-only helper to clear module caches, DB handle, and fallback maps. */
export function __resetStorageCachesForTests(): void {
  cancelDbIdleClose();
  _closingIdleDb = null;
  _activeTxCount = 0;
  _dbIdleCloseMs = 60_000;
  if (_db) {
    try {
      _db.close();
    } catch { /* ignore */ }
  }
  _db = null;
  _dbPromise = null;
  _playCountEstimate = Number.POSITIVE_INFINITY;
  _cachedQueueCount = null;
  _queueCountCacheTime = 0;
  _statsCache = null;
  _statsCacheTime = 0;
  _settingsCache = null;
  _settingsCacheTime = 0;
  _pairingCache = undefined;
  _pairingGeneration = 0;
  _settingsGeneration = 0;
  _queueCountGeneration = 0;
  _statsGeneration = 0;
  _storageLocks.clear();
  _sessionFallback.clear();
  _storageListenersRegistered = false;
}
