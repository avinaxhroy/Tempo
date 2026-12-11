/**
 * Sync engine for transmitting queued plays to the Tempo Android app.
 * Handles HMAC signing, payload encryption, exponential backoff,
 * rate-limit cooldowns, and alarm-based retries across worker hibernations.
 */

import type { Play, SyncPayload, SyncPlay, SyncResponse, PairingInfo, ConnectionHistoryEntry, ProbeOutcome } from '../shared/types';
import * as storage from './storage';
import {
  signRequest,
  encryptBody,
  decryptBody,
  clearKeyCaches,
  resetClockOffset,
  setClockOffsetSec,
  parseHttpDateToEpochSec,
} from '../shared/security';
import {
  probePhoneEndpoint,
  scanCandidates,
  buildPrioritySubnetHosts,
  buildSubnetSniperCandidates,
  getPrivateIpv4Subnet,
  sanitizeLocalIpHints,
  hostOriginPattern,
  HOTSPOT_GATEWAY_IPS,
  MDNS_HOSTNAME,
} from './discovery';
import { getBackgroundLocalIps, resetBackgroundLocalIpsCache } from './subnet-probe';

const IS_FIREFOX = typeof navigator !== 'undefined' && navigator.userAgent.includes('Firefox');

// Constants (match desktop/src-tauri/src/network/mod.rs)

const MAX_RETRIES = 3;
const INITIAL_RETRY_DELAY_MS = 1_000;
const REQUEST_TIMEOUT_MS = 10_000;
const MAX_BATCH_SIZE = 50;
const DISCOVERY_PING_TIMEOUT_MS = 900;
const SUBNET_SCAN_BATCH_SIZE = 48;
const SUBNET_RESCAN_COOLDOWN_MS = 30 * 60 * 1000;
/** Minimum spacing between full phone-address recovery attempts. */
const FULL_RECOVERY_COOLDOWN_MS = 5 * 60 * 1000;

const SYNC_ALARM_NAME = 'tempo-stats-auto-sync';
const RETRY_ALARM_NAME = 'tempo-stats-retry-sync';
const HEARTBEAT_ALARM_NAME = 'tempo-pairing-heartbeat';
const HEARTBEAT_INTERVAL_MINUTES = 30;
const HEARTBEAT_UNREACHABLE_BACKOFF_MS = 2 * 60 * 60_000;
const TOKEN_REFRESH_ALARM_NAME = 'tempo-token-refresh';
const TOKEN_REFRESH_INTERVAL_MINUTES = 360;
const AUTH_FAILURE_THRESHOLD = 3;

/** Default cooldown when the phone rate-limits us and gives no Retry-After. */
const DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60_000;
/** Never cool down for less than this, even with a tiny Retry-After. */
const MIN_RATE_LIMIT_COOLDOWN_MS = 30_000;
/** Exponential retry-alarm cap. */
const MAX_RETRY_DELAY_MINUTES = 60;

// Error taxonomy
//
// User-reported failure modes (401, 502, "Phone Unreachable", RateLimited)
// need different reactions:
//   • rate_limited / server / network / unreachable / battery are TRANSIENT —
//     plays stay queued and we back off exponentially instead of hammering.
//   • auth / rejected are FATAL for the current batch — plays are marked
//     failed so the user sees them and can retry deliberately.

export type SyncErrorKind =
  | 'rate_limited'
  | 'auth'
  | 'rejected'
  | 'server'
  | 'network'
  | 'unreachable'
  | 'battery'
  | 'unknown';

export class SyncError extends Error {
  constructor(
    message: string,
    readonly kind: SyncErrorKind,
    readonly httpStatus?: number,
    readonly retryAfterMs?: number,
  ) {
    super(message);
    this.name = 'SyncError';
  }
}

/** Transient errors keep plays queued; fatal errors mark them failed. */
export function isTransientSyncError(kind: SyncErrorKind): boolean {
  return kind === 'rate_limited' || kind === 'server' || kind === 'network' ||
         kind === 'unreachable' || kind === 'battery';
}

/** Exponential backoff for the retry alarm: 0.5, 1, 2, 4, 8, … capped at 60 min. */
export function backoffDelayMinutes(consecutiveFailures: number): number {
  const exp = Math.max(consecutiveFailures - 1, 0);
  return Math.min(0.5 * Math.pow(2, exp), MAX_RETRY_DELAY_MINUTES);
}

/** Parse a Retry-After header (delta-seconds or HTTP-date) into milliseconds. */
function parseRetryAfterMs(headerValue: string | null): number | undefined {
  if (!headerValue) return undefined;
  const seconds = Number(headerValue);
  if (Number.isFinite(seconds) && seconds >= 0) return seconds * 1000;
  const dateMs = Date.parse(headerValue);
  if (!Number.isNaN(dateMs)) return Math.max(dateMs - Date.now(), 0);
  return undefined;
}

// Adaptive sync

function getAdaptiveSyncInterval(queueSize: number, baseIntervalMinutes: number): number {
  if (queueSize === 0) return baseIntervalMinutes;
  if (queueSize < 5) return Math.max(5, Math.floor(baseIntervalMinutes / 2));
  if (queueSize < 20) return Math.max(2, Math.floor(baseIntervalMinutes / 4));
  return 2;
}

function getAdaptiveBatchSize(): number {
  const conn = (navigator as any).connection;
  if (!conn) return MAX_BATCH_SIZE;

  if (conn.effectiveType === '4g' && conn.downlink > 5) return 100;
  if (conn.effectiveType === '4g') return MAX_BATCH_SIZE;
  if (conn.effectiveType === '3g') return 20;
  return 10;
}

function getNetworkFingerprint(): string {
  const conn = (navigator as any).connection;
  if (!conn) return 'unknown';
  return `${conn.effectiveType || 'unknown'}-${conn.type || 'unknown'}`;
}


// Token lock (prevents concurrent token read/write races)

let _tokenLockPromise: Promise<void> | null = null;

async function withTokenLock<T>(fn: () => Promise<T>): Promise<T> {
  while (_tokenLockPromise) {
    await _tokenLockPromise;
  }
  let release!: () => void;
  _tokenLockPromise = new Promise<void>(r => { release = r; });
  try {
    return await fn();
  } finally {
    _tokenLockPromise = null;
    release();
  }
}

// Sync Status

export interface SyncStatus {
  lastSyncTime: string | null;
  lastSyncResult: string | null;
  isSyncing: boolean;
  queueCount: number;
  /** Classified kind of the last failure, if any. */
  lastErrorKind: SyncErrorKind | null;
  /** HTTP status of the last failure, if any. */
  lastErrorStatus: number | null;
  /** Consecutive failed sync attempts (resets on success). */
  consecutiveFailures: number;
  /** Epoch ms until which we are cooling down after a rate limit, if any. */
  rateLimitedUntil: number | null;
  /** Epoch ms of the next scheduled retry, if one is pending. */
  nextRetryAt: number | null;
}

let _isSyncing = false;
let _lastSyncTime: string | null = null;
let _lastSyncResult: string | null = null;
let _lastSubnetScanAt = 0;
/** Epoch ms of the last full multi-path recovery attempt (history/gateway/subnet/mDNS). */
let _lastFullRecoveryAt = 0;
let _lastErrorKind: SyncErrorKind | null = null;
let _lastErrorStatus: number | null = null;
let _consecutiveFailures = 0;
let _rateLimitedUntil: number | null = null;
let _nextRetryAt: number | null = null;

/** Persist backoff state so a service-worker restart doesn't reset cooldowns. */
async function persistBackoffState(): Promise<void> {
  try {
    await storage.saveSyncBackoff({
      lastErrorKind: _lastErrorKind,
      lastErrorStatus: _lastErrorStatus,
      consecutiveFailures: _consecutiveFailures,
      rateLimitedUntil: _rateLimitedUntil,
      nextRetryAt: _nextRetryAt,
      lastSyncTime: _lastSyncTime,
      lastSyncResult: _lastSyncResult,
    });
  } catch { /* best-effort */ }
}

/**
 * Restore backoff state after service-worker hibernation. Called once at
 * startup; without it a worker restart would forget an active rate-limit
 * cooldown and immediately hammer the phone again.
 */
export async function restoreBackoffState(): Promise<void> {
  try {
    const saved = await storage.getSyncBackoff();
    if (!saved) return;
    _lastErrorKind = (saved.lastErrorKind as SyncErrorKind | null) ?? null;
    _lastErrorStatus = saved.lastErrorStatus ?? null;
    _consecutiveFailures = saved.consecutiveFailures ?? 0;
    _rateLimitedUntil = saved.rateLimitedUntil ?? null;
    _nextRetryAt = saved.nextRetryAt ?? null;
    _lastSyncTime = saved.lastSyncTime ?? null;
    _lastSyncResult = saved.lastSyncResult ?? null;
    console.log(
      `[Tempo] Restored sync backoff state (failures=${_consecutiveFailures}, ` +
      `rateLimited=${_rateLimitedUntil ? 'yes' : 'no'})`,
    );
  } catch { /* best-effort */ }
}

const REFRESH_UNSUPPORTED_KEY = 'tempoRefreshEndpointUnsupported';
const REFRESH_UNSUPPORTED_TTL_MS = 24 * 60 * 60 * 1000;

/** Reset in-memory and persisted sync backoff/checkpoint state (e.g., on unpair or pairing change). */
export async function resetSyncState(): Promise<void> {
  _lastErrorKind = null;
  _lastErrorStatus = null;
  _consecutiveFailures = 0;
  _rateLimitedUntil = null;
  _nextRetryAt = null;
  _lastSyncTime = null;
  _lastSyncResult = null;
  clearKeyCaches();
  resetClockOffset();
  resetRecoveryCooldown();
  try {
    await chrome?.storage?.session?.remove(REFRESH_UNSUPPORTED_KEY);
  } catch { /* best-effort */ }
  try {
    await storage.clearSyncBackoff();
  } catch { /* best-effort */ }
  try {
    await storage.clearSyncCheckpoint();
  } catch { /* best-effort */ }
}

export function resetRecoveryCooldown(): void {
  _lastFullRecoveryAt = 0;
  _lastSubnetScanAt = 0;
  resetBackgroundLocalIpsCache();
}

export interface SyncOptions {
  forceDiscovery?: boolean;
  localIpHints?: string[];
}

export function getSyncStatus(queueCount: number): SyncStatus {
  return {
    lastSyncTime: _lastSyncTime,
    lastSyncResult: _lastSyncResult,
    isSyncing: _isSyncing,
    queueCount,
    lastErrorKind: _lastErrorKind,
    lastErrorStatus: _lastErrorStatus,
    consecutiveFailures: _consecutiveFailures,
    rateLimitedUntil: _rateLimitedUntil,
    nextRetryAt: _nextRetryAt,
  };
}

// Host permission helpers.
//
// chrome.permissions.request() only works from a foreground context (popup or options page) and
// only inside a user gesture. Called from the service worker it hangs the browser on a permission
// dialog with no way to click Allow or Deny. The worker can only check permissions.contains().
//

/**
 * Check whether the extension already has host permission for `origin`.
 * Safe to call from the service worker.
 */
export async function hasHostPermission(origin: string): Promise<boolean> {
  try {
    // Firefox doesn't support port numbers in match patterns (e.g. :8765), so
    // permissions.contains() for ip:port origins is skipped there.
    if (IS_FIREFOX) {
      return true;
    }
    return await chrome.permissions.contains({
      origins: [origin]
    });
  } catch {
    return false;
  }
}

/**
 * Remove a previously-granted host permission.
 * Safe to call from the service worker.
 */
export async function removeHostPermission(origin: string): Promise<void> {
  try {
    await chrome.permissions.remove({
      origins: [origin]
    });
  } catch { /* Non-critical */ }
}

/**
 * @deprecated Do NOT call from the service worker.
 * Use chrome.permissions.request() directly in the popup/options page
 * in response to a user gesture. This stub is kept only so that any
 * remaining import sites produce a compile-time reminder.
 */
export async function requestHostPermission(_origin: string): Promise<boolean> {
  console.error(
    '[Tempo] requestHostPermission() must not be called from the service worker. '
    + 'Call chrome.permissions.request() from the popup instead.'
  );
  return false;
}

// Phone discovery helpers

async function pingPhone(
  ip: string,
  port: number,
  authToken?: string,
  timeoutMs = 3_000,
): Promise<{
  ok: boolean;
  authFailed: boolean;
  batteryCritical: boolean;
  outcome: ProbeOutcome;
  addresses?: string[];
  batteryKnownOk?: boolean;
}> {
  const result = await probePhoneEndpoint(ip, port, authToken, { timeoutMs });
  return {
    ok: result.outcome === 'ok',
    authFailed: result.outcome === 'auth_mismatch',
    batteryCritical: result.outcome === 'battery_critical' || result.batteryCritical === true,
    outcome: result.outcome,
    addresses: result.addresses,
    batteryKnownOk: result.outcome === 'ok' && result.batteryCritical === false,
  };
}

async function findPhoneOnStoredSubnet(
  pairing: PairingInfo,
  forceDiscovery = false,
  localIpHints: string[] = [],
): Promise<string | null> {
  const now = Date.now();
  if (!forceDiscovery && now - _lastSubnetScanAt < SUBNET_RESCAN_COOLDOWN_MS) {
    console.log('[Tempo] Skipping same-subnet phone scan; recent recovery scan already ran');
    return null;
  }
  _lastSubnetScanAt = now;

  const subnets: string[] = [];
  const seenSubnets = new Set<string>();
  const addSubnet = (ip: string | undefined) => {
    if (!ip) return;
    const sub = getPrivateIpv4Subnet(ip);
    if (sub && !seenSubnets.has(sub)) {
      seenSubnets.add(sub);
      subnets.push(sub);
    }
  };

  for (const ip of localIpHints) addSubnet(ip);
  addSubnet(pairing.phoneIp);

  if (forceDiscovery) {
    try {
      const history = await storage.getConnectionHistory();
      for (const entry of history) {
        addSubnet(entry.ip);
      }
    } catch { /* best-effort */ }
  }

  if (subnets.length === 0) return null;

  const sniperChecked = buildSubnetSniperCandidates(localIpHints);
  const excludeIps = new Set<string>([
    ...(pairing.phoneIp ? [pairing.phoneIp] : []),
    ...localIpHints,
    ...sniperChecked,
  ]);
  const candidates: string[] = [];
  for (const subnet of subnets) {
    const localOnSubnet = localIpHints.find(ip => getPrivateIpv4Subnet(ip) === subnet);
    const nearOctet = localOnSubnet ? Number(localOnSubnet.split('.')[3]) : undefined;
    candidates.push(...buildPrioritySubnetHosts(subnet, { excludeIps, nearHostOctet: nearOctet }));
  }

  console.log(`[Tempo] Scanning ${subnets.join(', ')}.x for phone after fast recovery missed (priority-ordered)`);

  const scan = await scanCandidates(candidates, pairing.authToken, {
    port: pairing.phonePort,
    concurrency: SUBNET_SCAN_BATCH_SIZE,
    timeoutMs: DISCOVERY_PING_TIMEOUT_MS,
  });

  return scan.winner ? scan.winner.ip : null;
}


async function checkPhoneBattery(ip: string, port: number, authToken?: string): Promise<boolean> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 3_000);
  try {
    const headers: Record<string, string> = authToken
      ? await signRequest(authToken)
      : {};
    const response = await fetch(`http://${ip}:${port}/api/battery`, {
      signal: controller.signal,
      headers,
    });

    if (!response.ok) {
      void response.body?.cancel?.().catch(() => {});
      return true;
    }

    const data = await response.json();
    if (data.critical) {
      console.warn('[Tempo] Phone battery is critical, skipping sync');
      return false;
    }
    return true;
  } catch {
    return true;
  } finally {
    clearTimeout(timeout);
  }
}

/**
 * Try to reach the phone via its best-effort mDNS hostname.
 * Returns the hostname if reachable.
 */
async function pingPhoneViaMdns(port: number, authToken?: string): Promise<string | null> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 4_000);
  try {
    const headers: Record<string, string> = authToken
      ? await signRequest(authToken)
      : {};
    const response = await fetch(`http://${MDNS_HOSTNAME}:${port}/api/ping`, {
      signal: controller.signal,
      headers,
    });
    void response.body?.cancel?.().catch(() => {});
    if (!response.ok) return null;

    // Chrome resolves the hostname transparently — we can't get the resolved IP
    // from the response itself, but returning the hostname is enough for callers
    // to verify reachability. The stored IP will be updated to the hostname so
    // subsequent attempts also try mDNS first.
    return MDNS_HOSTNAME;
  } catch {
    return null;
  } finally {
    clearTimeout(timeout);
  }
}

/**
 * Probe the top connection-history IPs concurrently (≤5 pings in parallel).
 * Returns the highest-priority reachable IP plus every miss entry so the
 * failure bookkeeping can be coalesced into a single batched history rewrite.
 */
async function probeConnectionHistory(pairing: PairingInfo): Promise<{ winner: string | null; misses: Array<{ ip: string; port: number }> }> {
  const history = await storage.getConnectionHistory();
  if (history.length === 0) return { winner: null, misses: [] };

  const sorted = [...history].sort((a, b) => b.successCount - a.successCount || b.lastSeen - a.lastSeen);
  const candidates = sorted.slice(0, 5).filter(entry => entry.ip !== pairing.phoneIp);
  if (candidates.length === 0) return { winner: null, misses: [] };

  console.log(`[Tempo] Trying ${candidates.length} IPs from connection history`);

  const results = await Promise.all(
    candidates.map(async entry => ({
      ip: entry.ip,
      port: entry.port || pairing.phonePort,
      reachable: (await pingPhone(entry.ip, entry.port || pairing.phonePort, pairing.authToken, 2_000)).ok,
    })),
  );

  const winner = results.find(result => result.reachable) ?? null;
  if (winner) {
    console.log(`[Tempo] Found phone via connection history: ${winner.ip}`);
  }
  return { winner: winner ? winner.ip : null, misses: results.filter(r => !r.reachable) };
}

/** Probe the well-known hotspot gateway IPs concurrently, priority order preserved. */
async function findPhoneViaHotspotGateway(pairing: PairingInfo): Promise<string | null> {
  const candidates = HOTSPOT_GATEWAY_IPS.filter(ip => ip !== pairing.phoneIp);

  const results = await Promise.all(
    candidates.map(async ip => ({
      ip,
      reachable: (await pingPhone(ip, pairing.phonePort, pairing.authToken)).ok,
    })),
  );

  const found = results.find(result => result.reachable);
  if (found) {
    console.log(`[Tempo] Found phone at hotspot gateway ${found.ip}`);
  }
  return found ? found.ip : null;
}

async function recordAllAdvertisedAddresses(
  primaryIp: string,
  port: number,
  addresses: string[] | undefined,
  fingerprint: string,
): Promise<void> {
  await storage.recordConnectionSuccess(primaryIp, port, fingerprint);
  if (!addresses || addresses.length === 0) return;
  for (const altIp of addresses) {
    if (altIp && altIp !== primaryIp) {
      await storage.recordConnectionSuccess(altIp, port, `${fingerprint}-alt`).catch(() => {});
    }
  }
}

/**
 * 2-IP sniper check against current local subnets (`.1` gateway / hotspot + `.129` USB tether).
 */
async function findPhoneViaSniperCheck(
  pairing: PairingInfo,
  localIps: string[],
): Promise<{
  ip: string | null;
  addresses?: string[];
  batteryKnownOk?: boolean;
  batteryCritical?: boolean;
  authFailed?: boolean;
}> {
  const candidates = buildSubnetSniperCandidates(
    localIps,
    new Set(pairing.phoneIp ? [pairing.phoneIp] : []),
  );
  if (candidates.length === 0) return { ip: null };

  const results = await Promise.all(
    candidates.map(async ip => ({
      ip,
      probe: await pingPhone(ip, pairing.phonePort, pairing.authToken, 2_000),
    })),
  );

  const ok = results.find(r => r.probe.ok);
  if (ok) {
    console.log(`[Tempo] Sniper check found phone on ${ok.ip}`);
    return {
      ip: ok.ip,
      addresses: ok.probe.addresses,
      batteryKnownOk: ok.probe.batteryKnownOk,
    };
  }
  const batteryHit = results.find(r => r.probe.batteryCritical);
  if (batteryHit) return { ip: null, batteryCritical: true };
  const authHit = results.find(r => r.probe.authFailed);
  if (authHit) return { ip: null, authFailed: true };
  return { ip: null };
}

/**
 * Lightweight zero-scan connection heal for network transitions or popup open.
 * Checks history, current subnet `.1`/`.129` (via ephemeral offscreen/WebRTC),
 * static hotspot seeds, and mDNS in ~250-500ms without scanning 254 hosts.
 */
export async function quickHealPhoneAddress(
  pairing: PairingInfo,
  options?: { localIpHints?: string[]; forceLocalProbe?: boolean },
): Promise<{ ip: string; port: number; addresses?: string[]; batteryKnownOk?: boolean } | null> {
  if (!pairing.authToken) return null;

  const cleanHints = sanitizeLocalIpHints(options?.localIpHints ?? []);
  const localIpsPromise = cleanHints.length > 0
    ? Promise.resolve(cleanHints)
    : getBackgroundLocalIps({ forceRefresh: options?.forceLocalProbe !== false });

  const [historyProbe, sniperResult, gatewayIp, mdnsResult] = await Promise.all([
    probeConnectionHistory(pairing),
    localIpsPromise.then(ips => findPhoneViaSniperCheck(pairing, ips)),
    findPhoneViaHotspotGateway(pairing),
    pingPhoneViaMdns(pairing.phonePort, pairing.authToken),
  ]);

  if (historyProbe.misses.length > 0) {
    await storage.recordConnectionFailures(historyProbe.misses).catch(() => {});
  }

  const chosen =
    historyProbe.winner
      ? { ip: historyProbe.winner, addresses: undefined as string[] | undefined, batteryKnownOk: undefined as boolean | undefined }
      : sniperResult.ip
        ? { ip: sniperResult.ip, addresses: sniperResult.addresses, batteryKnownOk: sniperResult.batteryKnownOk }
        : gatewayIp
          ? { ip: gatewayIp, addresses: undefined, batteryKnownOk: undefined }
          : mdnsResult
            ? { ip: MDNS_HOSTNAME, addresses: undefined, batteryKnownOk: undefined }
            : null;

  if (!chosen) return null;

  const fingerprint = getNetworkFingerprint();
  if (chosen.ip !== pairing.phoneIp) {
    await storage.updatePairing(curr => curr ? { ...curr, phoneIp: chosen.ip } : null);
  }
  await recordAllAdvertisedAddresses(chosen.ip, pairing.phonePort, chosen.addresses, fingerprint);
  storage.recordHealthPing(true).catch(() => {});
  return { ip: chosen.ip, port: pairing.phonePort, addresses: chosen.addresses, batteryKnownOk: chosen.batteryKnownOk };
}

async function resolvePhoneAddress(
  pairing: PairingInfo,
  options: SyncOptions = {},
): Promise<{ ip: string; port: number; batteryKnownOk?: boolean } | null> {
  const fingerprint = getNetworkFingerprint();

  // Fast path — stored address stays first and unchanged.
  if (pairing.phoneIp) {
    const ping = await pingPhone(pairing.phoneIp, pairing.phonePort, pairing.authToken);
    if (ping.ok) {
      await recordAllAdvertisedAddresses(pairing.phoneIp, pairing.phonePort, ping.addresses, fingerprint);
      storage.recordHealthPing(true).catch(() => {});
      return { ip: pairing.phoneIp, port: pairing.phonePort, batteryKnownOk: ping.batteryKnownOk };
    }
    if (ping.batteryCritical) {
      throw new SyncError('Phone battery is critically low, sync postponed', 'battery', 503);
    }
    if (ping.authFailed) {
      throw new SyncError('Phone rejected auth (HTTP 401) — token may be stale', 'auth', 401);
    }
    await storage.recordConnectionFailure(pairing.phoneIp, pairing.phonePort);
    console.log(`[Tempo] Stored address ${pairing.phoneIp} unreachable, trying recovery paths...`);
  }

  // Gate full recovery to once per cooldown window; manual sync paths pass
  // forceDiscovery:true to bypass it. The subnet scan keeps its own separate
  // cooldown inside findPhoneOnStoredSubnet().
  const forceDiscovery = options.forceDiscovery === true;
  if (!forceDiscovery && Date.now() - _lastFullRecoveryAt < FULL_RECOVERY_COOLDOWN_MS) {
    console.log('[Tempo] Skipping full address recovery; recent attempt already ran');
    return null;
  }
  _lastFullRecoveryAt = Date.now();

  const providedHints = sanitizeLocalIpHints(options.localIpHints ?? []);
  const localIps = providedHints.length > 0
    ? providedHints
    : await getBackgroundLocalIps({ forceRefresh: forceDiscovery });

  // Phase A: Fast, battery-safe probes first (history, 2-IP sniper on current subnet, gateways, mDNS)
  const [historyProbe, sniperResult, gatewayIp, mdnsResult] = await Promise.all([
    probeConnectionHistory(pairing),
    findPhoneViaSniperCheck(pairing, localIps),
    findPhoneViaHotspotGateway(pairing),
    pingPhoneViaMdns(pairing.phonePort, pairing.authToken),
  ]);

  // Coalesce miss-side history bookkeeping into ONE array rewrite.
  if (historyProbe.misses.length > 0) {
    await storage.recordConnectionFailures(historyProbe.misses);
  }

  const fastWinner =
    historyProbe.winner
      ? { ip: historyProbe.winner, addresses: undefined as string[] | undefined, batteryKnownOk: undefined as boolean | undefined }
      : sniperResult.ip
        ? { ip: sniperResult.ip, addresses: sniperResult.addresses, batteryKnownOk: sniperResult.batteryKnownOk }
        : gatewayIp
          ? { ip: gatewayIp, addresses: undefined, batteryKnownOk: undefined }
          : mdnsResult
            ? { ip: MDNS_HOSTNAME, addresses: undefined, batteryKnownOk: undefined }
            : null;

  if (fastWinner) {
    await storage.updatePairing(curr => curr ? { ...curr, phoneIp: fastWinner.ip } : null);
    await recordAllAdvertisedAddresses(fastWinner.ip, pairing.phonePort, fastWinner.addresses, fingerprint);
    storage.recordHealthPing(true).catch(() => {});
    return { ip: fastWinner.ip, port: pairing.phonePort, batteryKnownOk: fastWinner.batteryKnownOk };
  }

  if (sniperResult.batteryCritical) {
    throw new SyncError('Phone battery is critically low, sync postponed', 'battery', 503);
  }
  if (sniperResult.authFailed) {
    throw new SyncError('Phone rejected auth (HTTP 401) — token may be stale', 'auth', 401);
  }

  // Phase B: One-shot smart subnet scan fallback (only if fast probes missed, e.g. brand-new Wi-Fi router)
  const subnetIp = await findPhoneOnStoredSubnet(pairing, forceDiscovery, localIps);
  if (subnetIp) {
    console.log(`[Tempo] Found phone at new subnet address ${subnetIp}`);
    await storage.updatePairing(curr => curr ? { ...curr, phoneIp: subnetIp } : null);
    await storage.recordConnectionSuccess(subnetIp, pairing.phonePort, fingerprint);
    storage.recordHealthPing(true).catch(() => {});
    return { ip: subnetIp, port: pairing.phonePort };
  }

  console.warn('[Tempo] Phone not reachable via stored IP, connection history, mDNS, hotspot/USB sniper, or subnet scan.');
  return null;
}


// Sync engine

/**
 * Sync queued plays to the paired phone.
 * Also retries previously failed plays.
 * Returns the number of plays synced, or throws on error.
 */
export async function syncToPhone(options: SyncOptions = {}): Promise<number> {
  if (_isSyncing) {
    console.log('[Tempo] Sync already in progress, skipping');
    return 0;
  }

  _isSyncing = true;

  // Snapshot of queued play ids taken right after the initial fetch. Reused by
  // the fatal-error path so a third full getQueuedPlays() collection read is
  // not needed; ids of batches that complete successfully are removed as we
  // go so already-synced plays are never marked failed.
  let queuedIdsForFailure: number[] = [];

  try {
    // 0. Hard gates — offline mode or no pairing means ZERO phone traffic.
    //    One choke point covers every entry path (auto-sync/retry alarms,
    //    socket requests, manual sync) so callers can't leak network work.
    const gateSettings = await storage.getSettings();
    if (gateSettings.offlineMode) {
      console.log('[Tempo] Sync skipped — offline mode');
      _lastSyncResult = 'Offline mode';
      _lastSyncTime = new Date().toISOString();
      return 0;
    }

    let pairing = await storage.getPairing();
    if (!pairing) {
      throw new SyncError('Not paired with any device', 'unknown');
    }

    // Rate-limit cooldown — if the phone recently told us to slow down,
    // don't even try. Hammering during cooldown is what causes repeated
    // RateLimited errors.
    if (_rateLimitedUntil && Date.now() < _rateLimitedUntil) {
      const waitS = Math.ceil((_rateLimitedUntil - Date.now()) / 1000);
      console.log(`[Tempo] Sync skipped — rate-limit cooldown active (${waitS}s remaining)`);
      _lastSyncResult = `Waiting ${waitS}s before retrying (phone rate limit)`;
      _lastSyncTime = new Date().toISOString();
      return 0;
    }

    if (!pairing.authToken) {
      throw new SyncError('Auth token not available — please re-pair from the popup (session may have expired)', 'auth');
    }

    // 2. Retry any previously failed plays first
    const retried = await storage.retryFailedPlays();
    if (retried > 0) {
      console.log(`[Tempo] Retrying ${retried} previously failed plays`);
    }

    // 3. Check queued play count without loading all plays into memory
    const initialQueueCount = await storage.getQueueCount();
    if (initialQueueCount === 0) {
      _lastSyncResult = 'No plays to sync';
      _lastSyncTime = new Date().toISOString();
      return 0;
    }

    // 4. Resolve phone address
    const address = await resolvePhoneAddress(pairing, options);
    if (!address) {
      throw new SyncError(
        `Cannot reach phone at ${pairing.phoneIp}:${pairing.phonePort}`,
        'unreachable',
      );
    }

    // 4a. Sync resolved address back into local pairing so any subsequent
    //     next_token write doesn't overwrite a gateway-resolved IP with the old one.
    if (address.ip !== pairing.phoneIp || address.port !== pairing.phonePort) {
      pairing = { ...pairing, phoneIp: address.ip, phonePort: address.port };
    }

    // 4b. Verify host permission exists for this origin
    const origin = hostOriginPattern(address.ip, address.port);
    const hasPermission = await hasHostPermission(origin);
    if (!hasPermission) {
      console.warn(`[Tempo] Missing host permission for ${origin} — re-pair from popup to grant it`);
      throw new SyncError(
        `Missing network permission for ${address.ip}. Open the extension popup and re-pair to grant access.`,
        'unknown',
      );
    }

    // 5. Check phone battery (skip redundant round-trip when enriched /api/ping already confirmed OK)
    if (!address.batteryKnownOk) {
      const batteryOk = await checkPhoneBattery(address.ip, address.port, pairing.authToken);
      if (!batteryOk) {
        throw new SyncError('Phone battery is critically low, sync postponed', 'battery');
      }
    }

    // 6. Check for stale checkpoint from previous hibernation
    const checkpoint = await storage.getSyncCheckpoint();
    if (checkpoint) {
      if (Date.now() - checkpoint.lastAttempt < 120_000) {
        console.warn(
          `[Tempo] Resuming from sync checkpoint (batch ${checkpoint.batchIndex + 1}/${checkpoint.totalBatches}). ` +
          `${checkpoint.batchIds.length} plays from previous batch may duplicate — phone dedup handles this.`,
        );
      }
      await storage.clearSyncCheckpoint();
    }

    // 7. Streaming batch sync — keeps peak RAM O(batchSize) instead of loading up to 5000 plays
    const batchSize = getAdaptiveBatchSize();
    const hasStreamingBatch = typeof storage.getQueuedPlaysBatch === 'function';
    let fallbackPlays: Play[] | null = null;
    let fallbackOffset = 0;
    const estimatedBatches = Math.max(1, Math.ceil(initialQueueCount / batchSize));
    const maxBatches = Math.ceil(5000 / batchSize) + 2;
    let totalSynced = 0;
    let prevBatchSignature = '';

    for (let i = 0; i < maxBatches; i++) {
      let batch: Play[];
      if (hasStreamingBatch) {
        batch = await storage.getQueuedPlaysBatch(batchSize);
      } else {
        if (fallbackPlays === null) {
          fallbackPlays = await storage.getQueuedPlays();
        }
        batch = fallbackPlays.slice(fallbackOffset, fallbackOffset + batchSize);
        fallbackOffset += batch.length;
      }
      if (batch.length === 0) break;

      const batchIds = batch.filter(p => p.id != null).map(p => p.id!);
      queuedIdsForFailure = batchIds;
      const batchSignature = batchIds.length > 0 ? `${batchIds[0]}:${batchIds[batchIds.length - 1]}:${batch.length}` : `len:${batch.length}`;
      if (batchSignature === prevBatchSignature && i > 0) break;
      prevBatchSignature = batchSignature;

      const deviceName = 'Tempo Stats (Browser)';
      const payload: SyncPayload = {
        auth_token: pairing.authToken,
        device_name: deviceName,
        plays: batch.map(p => ({
          title: p.title,
          artist: p.artist,
          album: p.album,
          timestamp_utc: p.timestampUtc,
          duration_ms: p.durationMs,
          source_app: p.sourceApp,
          listened_ms: p.listenedMs,
          skipped: p.skipped,
          replay_count: p.replayCount,
          is_muted: p.isMuted,
          completion_percentage: p.completionPercentage,
          pause_count: p.pauseCount,
          seek_count: p.seekCount,
          session_id: p.sessionId,
          site: p.site,
          content_type: p.contentType,
          volume_level: p.volumeLevel,
          // Anomaly detection data
          anomalies: p.anomalies ?? [],
          total_pause_duration_ms: p.totalPauseDurationMs ?? 0,
          position_updates_count: p.positionUpdatesCount ?? 0,
        })),
      };

      const url = `http://${address.ip}:${address.port}/api/plays`;
      const displayBatches = Math.max(estimatedBatches, i + 1);
      console.log(`[Tempo] Syncing batch ${i + 1}/${displayBatches} (${batch.length} plays) to ${url}`);

      await storage.saveSyncCheckpoint({
        batchIds,
        batchIndex: i,
        totalBatches: displayBatches,
        lastAttempt: Date.now(),
        retryCount: 0,
      });

      const response = await sendWithRetry(url, payload, pairing.authToken);

      // Token rotation: if the phone sent a next_token, update stored pairing
      // Uses token lock + serialized updatePairing to prevent race with concurrent refreshToken()
      const nextToken = response?.next_token;
      if (nextToken && pairing) {
        await withTokenLock(async () => {
          console.log('[Tempo] Auth token rotated by phone');
          const updated = await storage.updatePairing(curr => curr ? { ...curr, authToken: nextToken } : null);
          if (updated) {
            pairing = updated;
          }
        });
      }

      if (response && response.ok !== false) {
        await storage.clearSyncCheckpoint();
        await storage.markPlaysSynced(batchIds);
        queuedIdsForFailure = [];
        totalSynced += batch.length;
      } else {
        throw new SyncError(`Phone rejected batch ${i + 1}: server returned ok=false`, 'rejected');
      }
    }

    await storage.clearSyncCheckpoint();

    // 7. Record success — reset all backoff state
    await storage.recordSync(totalSynced, 'success', null);
    _lastSyncResult = `Synced ${totalSynced} plays`;
    _lastSyncTime = new Date().toISOString();
    _lastErrorKind = null;
    _lastErrorStatus = null;
    _consecutiveFailures = 0;
    _rateLimitedUntil = null;
    _nextRetryAt = null;
    await chrome.alarms.clear(RETRY_ALARM_NAME);
    await persistBackoffState();

    // 8. Cleanup old records
    await storage.cleanupOldRecords();
    await storage.enforceMaxRecords();

    console.log(`[Tempo] Sync successful: ${totalSynced} plays`);
    return totalSynced;

  } catch (error) {
    const msg = error instanceof Error ? error.message : String(error);
    const kind: SyncErrorKind = error instanceof SyncError ? error.kind : 'unknown';
    const httpStatus = error instanceof SyncError ? error.httpStatus : undefined;
    const transient = isTransientSyncError(kind);

    _lastSyncResult = `Failed: ${msg}`;
    _lastSyncTime = new Date().toISOString();
    _lastErrorKind = kind;
    _lastErrorStatus = httpStatus ?? null;
    _consecutiveFailures++;

    try {
      if (kind === 'rate_limited') {
        // Honor Retry-After; default to 60s. Plays stay queued — this is a
        // "slow down" signal, not a failure.
        const cooldownMs = Math.max(
          (error instanceof SyncError ? error.retryAfterMs : undefined) ?? DEFAULT_RATE_LIMIT_COOLDOWN_MS,
          MIN_RATE_LIMIT_COOLDOWN_MS,
        );
        _rateLimitedUntil = Date.now() + cooldownMs;
        const delayMin = Math.max(cooldownMs / 60_000, 0.5);
        await scheduleRetryAlarm(delayMin);
        console.warn(`[Tempo] Rate limited — cooling down ${Math.round(cooldownMs / 1000)}s, plays stay queued`);
      } else if (kind === 'auth') {
        // Stale token: try refreshing once, then retry soon. Plays stay queued.
        await refreshToken(true);
        await scheduleRetryAlarm(2);
        console.warn('[Tempo] Auth failure — token refreshed, retry scheduled');
      } else if (transient) {
        // Network/server/unreachable/battery: plays stay queued, exponential backoff.
        const delayMin = backoffDelayMinutes(_consecutiveFailures);
        await scheduleRetryAlarm(delayMin);
        console.warn(`[Tempo] Transient sync failure (${kind}) — retry in ${delayMin} min, plays stay queued`);
      } else {
        // Fatal (rejected/unknown): mark remaining queued plays failed so the user can act.
        if (typeof storage.markAllQueuedPlaysFailed === 'function') {
          await storage.markAllQueuedPlaysFailed();
        } else {
          const ids = queuedIdsForFailure.length > 0
            ? queuedIdsForFailure
            : (await storage.getQueuedPlays()).filter(p => p.id != null).map(p => p.id!);
          await storage.markPlaysFailed(ids);
        }
        await scheduleRetryAlarm(10);
      }
    } catch { /* ignore — status already recorded */ }

    await persistBackoffState();

    try {
      await storage.recordSync(0, 'failed', msg);
    } catch { /* non-critical — preserve original sync error */ }
    console.error(`[Tempo] Sync failed (${kind}): ${msg}`);
    throw error;
  } finally {
    _isSyncing = false;
  }
}

async function sendWithRetry(url: string, payload: SyncPayload, authToken: string): Promise<SyncResponse | null> {
  const payloadJson = JSON.stringify(payload);
  const encryptedBody = await encryptBody(payloadJson, authToken);

  let delayMs = INITIAL_RETRY_DELAY_MS;
  let lastError: SyncError | null = null;

  for (let attempt = 1; attempt <= MAX_RETRIES; attempt++) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
    try {
      const signatureHeaders = await signRequest(authToken, encryptedBody);

      const headers: Record<string, string> = {
        'Content-Type': 'application/json',
        ...signatureHeaders,
        'X-Tempo-Encrypted': '1',
        'X-Tempo-Compressed': '1',
      };

      const response = await fetch(url, {
        method: 'POST',
        headers,
        body: encryptedBody,
        signal: controller.signal,
      });

      if (response.ok) {
        try {
          const isEncrypted = response.headers.get('X-Tempo-Encrypted') === '1';
          const responseText = await response.text();
          const decryptedText = isEncrypted
            ? await decryptBody(responseText, authToken)
            : responseText;
          const data: SyncResponse = JSON.parse(decryptedText);
          return data;
        } catch {
          return { ok: true };
        }
      }

      const body = await response.text();
      const bodyLower = body.toLowerCase();

      // Classify the failure

      if (bodyLower.includes('battery_critical')) {
        throw new SyncError('Phone battery is critically low', 'battery', response.status);
      }

      // Rate limiting (HTTP 429 or RateLimited in body). Transient — honor
      // Retry-After and back off at the sync level; do NOT retry immediately,
      // that is exactly what triggers repeated rate limiting.
      if (response.status === 429 || bodyLower.includes('ratelimited') || bodyLower.includes('rate_limited')) {
        const retryAfterMs = parseRetryAfterMs(response.headers.get('Retry-After'));
        throw new SyncError(
          `Rate limited by phone (HTTP ${response.status})`,
          'rate_limited',
          response.status,
          retryAfterMs,
        );
      }

      // Auth failure — token is stale/rotated. Retrying with the same token is
      // pointless; the sync layer refreshes the token and reschedules.
      if (response.status === 401 || response.status === 403) {
        throw new SyncError(
          `Phone rejected auth (HTTP ${response.status}) — token may be stale`,
          'auth',
          response.status,
        );
      }

      // Other 4xx — the phone actively rejected the payload. Fatal for this batch.
      if (response.status >= 400 && response.status < 500) {
        throw new SyncError(
          `Phone rejected payload: HTTP ${response.status} - ${body.slice(0, 200)}`,
          'rejected',
          response.status,
        );
      }

      // 5xx — transient server-side failure (e.g. 502 Bad Gateway). Retry.
      lastError = new SyncError(`HTTP ${response.status}: ${body.slice(0, 200)}`, 'server', response.status);
    } catch (e) {
      // Classified errors propagate immediately (no point retrying the same way).
      if (e instanceof SyncError) throw e;

      const msg = e instanceof Error ? e.message : String(e);
      const isAbort = msg.includes('abort') || msg.includes('TimeoutError');
      lastError = new SyncError(
        isAbort ? 'Request timed out' : msg,
        isAbort ? 'unreachable' : 'network',
      );
    } finally {
      clearTimeout(timeout);
    }

    if (attempt < MAX_RETRIES) {
      console.log(`[Tempo] Attempt ${attempt}/${MAX_RETRIES} failed (${lastError?.kind}), retrying in ${delayMs}ms...`);
      await new Promise(resolve => setTimeout(resolve, delayMs));
      delayMs *= 2;
    }
  }

  throw new SyncError(
    `All ${MAX_RETRIES} attempts failed: ${lastError?.message ?? 'unknown error'}`,
    lastError?.kind ?? 'unknown',
    lastError?.httpStatus,
  );
}

// Alarm-based retry scheduling (hibernation-safe)

/**
 * Schedule a retry sync alarm. Uses chrome.alarms which survive
 * service worker hibernation instead of setTimeout.
 */
export async function scheduleRetryAlarm(delayMinutes: number): Promise<void> {
  // Clear any existing retry alarm
  await chrome.alarms.clear(RETRY_ALARM_NAME);

  const clamped = Math.max(delayMinutes, 0.5); // Minimum 30 seconds
  chrome.alarms.create(RETRY_ALARM_NAME, {
    delayInMinutes: clamped,
  });
  _nextRetryAt = Date.now() + clamped * 60_000;
  console.log(`[Tempo] Retry sync alarm scheduled in ${clamped} minutes`);
}

/**
 * Recreate a periodic alarm only when its period actually changed. The old
 * clear+create churn reset the alarm on every sync; an unchanged period is a
 * no-op.
 */
async function ensurePeriodicAlarm(alarmName: string, intervalMinutes: number): Promise<void> {
  const existing = await chrome.alarms.get(alarmName);
  if (
    existing &&
    typeof existing.periodInMinutes === 'number' &&
    Math.abs(existing.periodInMinutes - intervalMinutes) < 0.01
  ) {
    return;
  }

  await chrome.alarms.clear(alarmName);
  chrome.alarms.create(alarmName, { periodInMinutes: intervalMinutes });
}

/**
 * Set up the auto-sync alarm with adaptive interval. Skipped entirely when
 * offline or unpaired — an unpaired install must never arm phone-contacting
 * alarms that wake the service worker just to no-op.
 */
export async function initAutoSync(): Promise<void> {
  const settings = await storage.getSettings();

  if (settings.offlineMode) {
    await chrome.alarms.clear(SYNC_ALARM_NAME);
    console.log('[Tempo] Offline mode enabled, auto-sync disabled');
    return;
  }

  if (!(await storage.getPairing())) {
    await chrome.alarms.clear(SYNC_ALARM_NAME);
    console.log('[Tempo] Auto-sync disabled — no paired device');
    return;
  }


  const queueCount = await storage.getQueueCount();
  if (queueCount === 0) {
    await chrome.alarms.clear(SYNC_ALARM_NAME);
    console.log('[Tempo] Auto-sync idle — queue empty');
    return;
  }

  const interval = getAdaptiveSyncInterval(queueCount, settings.syncIntervalMinutes);

  await ensurePeriodicAlarm(SYNC_ALARM_NAME, interval);

  console.log(`[Tempo] Auto-sync alarm set: every ${interval} minutes (queue=${queueCount}, base=${settings.syncIntervalMinutes})`);
}

/**
 * Re-adjust the sync alarm interval based on current queue size.
 * Called after each sync or queue mutation to arm/retire auto-sync lazily.
 */
export async function adjustSyncInterval(): Promise<void> {
  const settings = await storage.getSettings();
  if (settings.offlineMode || !(await storage.getPairing())) {
    await chrome.alarms.clear(SYNC_ALARM_NAME);
    return;
  }
  const queueCount = await storage.getQueueCount();
  if (queueCount === 0) {
    await chrome.alarms.clear(SYNC_ALARM_NAME);
    return;
  }
  const interval = getAdaptiveSyncInterval(queueCount, settings.syncIntervalMinutes);

  await ensurePeriodicAlarm(SYNC_ALARM_NAME, interval);
}

/**
 * Set up the pairing heartbeat alarm.
 */
export async function initHeartbeat(): Promise<void> {
  const settings = await storage.getSettings();
  if (settings.offlineMode) {
    await chrome.alarms.clear(HEARTBEAT_ALARM_NAME);
    console.log('[Tempo] Pairing heartbeat disabled — offline mode');
    return;
  }

  const pairing = await storage.getPairing();
  if (!pairing) {
    await chrome.alarms.clear(HEARTBEAT_ALARM_NAME);
    return;
  }

  await ensurePeriodicAlarm(HEARTBEAT_ALARM_NAME, HEARTBEAT_INTERVAL_MINUTES);
  console.log(`[Tempo] Pairing heartbeat alarm set: every ${HEARTBEAT_INTERVAL_MINUTES} minutes`);
}

/**
 * Set up the token refresh alarm.
 */
export async function initTokenRefresh(): Promise<void> {
  const settings = await storage.getSettings();
  if (settings.offlineMode) {
    await chrome.alarms.clear(TOKEN_REFRESH_ALARM_NAME);
    console.log('[Tempo] Token refresh disabled — offline mode');
    return;
  }

  const pairing = await storage.getPairing();
  if (!pairing) {
    await chrome.alarms.clear(TOKEN_REFRESH_ALARM_NAME);
    return;
  }

  await ensurePeriodicAlarm(TOKEN_REFRESH_ALARM_NAME, TOKEN_REFRESH_INTERVAL_MINUTES);

  console.log(`[Tempo] Token refresh alarm set: every ${TOKEN_REFRESH_INTERVAL_MINUTES} minutes`);
}

/**
 * Execute a pairing heartbeat — lightweight ping independent of sync.
 *
 * When the WebSocket is Connected, its 25s signed pings already prove both
 * reachability and auth (the phone rejects bad tokens at the handshake), so
 * the HTTP round-trip — a full service-worker radio wakeup — is
 * skipped and only health bookkeeping runs. Disconnected states (Firefox,
 * suspended idle socket) keep the classic HTTP ping, backing off to 2h when
 * the phone is repeatedly unreachable unless `force` is set.
 */
export async function executeHeartbeat(socketConnected = false, force = false): Promise<{ invalidated: boolean }> {
  const pairing = await storage.getPairing();
  if (!pairing || !pairing.phoneIp) return { invalidated: false };

  if ((await storage.getSettings()).offlineMode) return { invalidated: false };

  if (socketConnected) {
    await storage.recordHealthPing(true);
    return { invalidated: false };
  }

  if (!force) {
    const currentHealth = await storage.getConnectionHealth();
    if (
      currentHealth.consecutiveFailures >= 2 &&
      currentHealth.lastPing > 0 &&
      (Date.now() - currentHealth.lastPing) < HEARTBEAT_UNREACHABLE_BACKOFF_MS
    ) {
      return { invalidated: false };
    }
  }

  const result = await pingPhone(pairing.phoneIp, pairing.phonePort, pairing.authToken, 3_000);

  if (result.batteryCritical) {
    console.log('[Tempo] Heartbeat paused — phone battery is critically low');
    return { invalidated: false };
  }

  if (result.authFailed) {
    const health = await storage.recordAuthFailure();
    console.warn(`[Tempo] Heartbeat auth failure (${health.consecutiveAuthFailures} consecutive)`);

    if (health.consecutiveAuthFailures >= AUTH_FAILURE_THRESHOLD) {
      console.error('[Tempo] Repeated auth failures — pairing invalidated');
      await storage.removePairing();
      await storage.clearConnectionHistory();
      await storage.clearConnectionHealth();
      await resetSyncState();
      return { invalidated: true };
    }
    return { invalidated: false };
  }

  const health = await storage.recordHealthPing(result.ok);

  if (!result.ok) {
    console.warn(`[Tempo] Heartbeat failed (${health.consecutiveFailures} consecutive)`);
  }

  return { invalidated: false };
}

/**
 * Refresh the auth token independent of sync.
 * Uses token lock to prevent race with concurrent sync token rotation.
 */
export async function refreshToken(force = false): Promise<void> {
  return withTokenLock(async () => {
    const pairing = await storage.getPairing();
    if (!pairing || !pairing.phoneIp || !pairing.authToken) return;
    if ((await storage.getSettings()).offlineMode) return;
    if (!force) {
      const health = await storage.getConnectionHealth();
      if (health.consecutiveFailures >= 2) return;
    }

    try {
      const endpoint = `${pairing.phoneIp}:${pairing.phonePort}`;
      try {
        const cached = await chrome?.storage?.session?.get(REFRESH_UNSUPPORTED_KEY);
        const entry = cached?.[REFRESH_UNSUPPORTED_KEY] as { endpoint?: string; at?: number } | undefined;
        if (entry?.endpoint === endpoint && typeof entry.at === 'number' && (Date.now() - entry.at) < REFRESH_UNSUPPORTED_TTL_MS) {
          return;
        }
      } catch { /* session storage unavailable */ }

      const sendRefresh = async (): Promise<Response> => {
        const controller = new AbortController();
        const timeout = setTimeout(() => controller.abort(), 5_000);
        try {
          const headers = await signRequest(pairing.authToken);
          return await fetch(`http://${pairing.phoneIp}:${pairing.phonePort}/api/auth/refresh`, {
            method: 'POST',
            headers,
            signal: controller.signal,
          });
        } finally {
          clearTimeout(timeout);
        }
      };

      let response = await sendRefresh();
      if (response.status === 401 || response.status === 403) {
        const text = await response.text().catch(() => '');
        let serverTimeSec = parseHttpDateToEpochSec(response.headers?.get?.('Date') ?? null) ?? undefined;
        try {
          const errJson = JSON.parse(text) as Record<string, unknown>;
          if (typeof errJson?.server_time === 'number' && Number.isFinite(errJson.server_time)) {
            serverTimeSec = Math.floor(errJson.server_time);
          }
        } catch { /* non-json */ }
        if (serverTimeSec !== undefined) {
          const skewSec = serverTimeSec - Math.floor(Date.now() / 1000);
          if (Math.abs(skewSec) > 45) {
            setClockOffsetSec(skewSec);
            response = await sendRefresh();
          }
        }
      }

      if (response.status === 404) {
        void response.body?.cancel?.().catch(() => {});
        try {
          await chrome?.storage?.session?.set({
            [REFRESH_UNSUPPORTED_KEY]: { endpoint, at: Date.now() },
          });
        } catch { /* non-critical */ }
        return;
      }

      if (response.ok) {
        const data = await response.json();
        if (data.next_token) {
          console.log('[Tempo] Auth token refreshed via dedicated endpoint');
          await storage.updatePairing(curr => curr ? { ...curr, authToken: data.next_token } : null);
        }
      } else {
        void response.body?.cancel?.().catch(() => {});
      }
    } catch {
      console.warn('[Tempo] Token refresh failed — will retry on next alarm');
    }
  });
}

// Export alarm names for service worker listener setup

export { SYNC_ALARM_NAME, RETRY_ALARM_NAME, HEARTBEAT_ALARM_NAME, TOKEN_REFRESH_ALARM_NAME };
