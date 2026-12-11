/**
 * Background discovery & smart probing engine for Tempo Stats.
 *
 * Runs in the service worker (with chrome.storage.session persistence and
 * chrome.alarms continuation) so closing the popup or service-worker hibernation
 * does not abort pairing or connection rebuilds.
 */

import type {
  ConnectionHistoryEntry,
  DiscoveryMode,
  DiscoveryPhase,
  DiscoverySessionState,
  DiscoveryStep,
  PairingInfo,
  PendingQrSession,
  PhoneBatteryInfo,
  ProbeOutcome,
  ProbeResult,
  QuickConnectPayload,
} from '../shared/types';
import {
  deriveEcdhAuthToken,
  exportPublicKeySec1Base64Url,
  generateEcdhKeyPair,
  getClockOffsetSec,
  parseHttpDateToEpochSec,
  setClockOffsetSec,
  signRequest,
  validatePingResponse,
} from '../shared/security';

export const SERVER_PORT = 8765;
export const MDNS_HOSTNAME = 'tempo-phone.local';
export const HOTSPOT_GATEWAY_IPS = [
  '192.168.43.1',  // Android hotspot (legacy)
  '172.20.10.1',   // iOS hotspot
  '192.168.42.129', // Android USB RNDIS tethering
  '192.168.49.1',  // Android WiFi Direct
  '192.168.137.1', // Windows / tethered hotspot
  '127.0.0.1',     // USB ADB port-forwarding fallback
];
export const FALLBACK_SUBNETS = [
  '192.168.1',
  '192.168.0',
  '192.168.29',
  '192.168.31',
  '192.168.50',
  '192.168.2',
  '192.168.10',
  '192.168.100',
  '192.168.43',
  '10.0.0',
  '10.0.1',
  '172.20.10',
  '192.168.68',
  '192.168.86',
  '192.168.4',
  '10.0.10',
  '172.16.0',
];

export const PAIRING_DISCOVERY_ALARM_NAME = 'tempo-pairing-discovery';
export const QR_TOKEN_TTL_MS = 10 * 60 * 1000;

const PENDING_QR_STORAGE_KEY = 'tempoPendingQrSession';
const DISCOVERY_STATE_STORAGE_KEY = 'tempoDiscoveryState';
const DISCOVERY_META_STORAGE_KEY = 'tempoDiscoveryMeta';

const MAX_LOCAL_IP_HINTS = 8;
const DEFAULT_SCAN_CONCURRENCY = 64;
const DEFAULT_SCAN_TIMEOUT_MS = 350;
const FALLBACK_SCAN_TIMEOUT_MS = 750;
const DEFAULT_FAST_PROBE_TIMEOUT_MS = 1_200;
const MDNS_PROBE_TIMEOUT_MS = 500;
const GATEWAY_FINGERPRINT_TIMEOUT_MS = 350;
const PRELOCK_POLL_INTERVAL_MS = 600;
const CLOCK_SKEW_THRESHOLD_SEC = 45;
const _textDecoder = new TextDecoder();

function cancelResponseBody(res: Response): void {
  try {
    void res?.body?.cancel?.().catch?.(() => {});
  } catch { /* ignore */ }
}

async function readBoundedText(res: Response, maxBytes = 16_384): Promise<string> {
  const contentLen = Number(res.headers?.get?.('Content-Length') ?? '');
  if (Number.isFinite(contentLen) && contentLen > maxBytes) {
    cancelResponseBody(res);
    return '';
  }
  if (res.body && typeof res.body.getReader === 'function') {
    const reader = res.body.getReader();
    const chunks: Uint8Array[] = [];
    let total = 0;
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        if (!value || value.byteLength === 0) continue;
        const remaining = maxBytes - total;
        if (remaining <= 0) {
          await reader.cancel().catch(() => {});
          break;
        }
        if (value.byteLength > remaining) {
          chunks.push(value.subarray(0, remaining));
          total += remaining;
          await reader.cancel().catch(() => {});
          break;
        }
        chunks.push(value);
        total += value.byteLength;
      }
    } finally {
      try { reader.releaseLock(); } catch { /* ignore */ }
    }
    const merged = new Uint8Array(total);
    let offset = 0;
    for (const c of chunks) {
      merged.set(c, offset);
      offset += c.byteLength;
    }
    return _textDecoder.decode(merged);
  }
  if (typeof res.text === 'function') {
    const text = await res.text().catch(() => '');
    return text.length > maxBytes ? text.slice(0, maxBytes) : text;
  }
  return '';
}

async function readBoundedJson(res: Response, maxBytes = 32_768): Promise<Record<string, unknown>> {
  if (res.body && typeof res.body.getReader === 'function') {
    const text = await readBoundedText(res, maxBytes);
    if (!text) return {};
    return JSON.parse(text) as Record<string, unknown>;
  }
  if (typeof res.json === 'function') {
    return (await res.json()) as Record<string, unknown>;
  }
  if (typeof res.text === 'function') {
    const text = await readBoundedText(res, maxBytes);
    if (!text) return {};
    return JSON.parse(text) as Record<string, unknown>;
  }
  return {};
}

interface DiscoveryMeta {
  localIpHints: string[];
  diagnosticIp?: string;
  diagnosticNotPaired?: boolean;
  diagnosticMisses?: number;
  boosted: boolean;
  startedAt: number;
  pass: number;
}

// ---------------------------------------------------------------------------
// Session / local storage helpers (works in SW, popup, and Node smoke mocks)
// ---------------------------------------------------------------------------

const _memorySessionFallback = new Map<string, unknown>();

async function sessionGet(keys: string[]): Promise<Record<string, unknown>> {
  try {
    const area = chrome?.storage?.session ?? chrome?.storage?.local;
    if (area) {
      return (await area.get(keys)) ?? {};
    }
  } catch { /* fall back to memory */ }
  const out: Record<string, unknown> = {};
  for (const k of keys) {
    if (_memorySessionFallback.has(k)) out[k] = _memorySessionFallback.get(k);
  }
  return out;
}

async function sessionSet(items: Record<string, unknown>): Promise<void> {
  try {
    const area = chrome?.storage?.session ?? chrome?.storage?.local;
    if (area) {
      await area.set(items);
      return;
    }
  } catch { /* fall back to memory */ }
  for (const [k, v] of Object.entries(items)) {
    _memorySessionFallback.set(k, v);
  }
}

async function sessionRemove(keys: string[]): Promise<void> {
  try {
    await chrome?.storage?.session?.remove(keys);
  } catch { /* non-critical */ }
  try {
    await chrome?.storage?.local?.remove(keys);
  } catch { /* non-critical */ }
  for (const k of keys) _memorySessionFallback.delete(k);
}

// ---------------------------------------------------------------------------
// Pure address & subnet helpers
// ---------------------------------------------------------------------------

function isValidIpv4(ip: string): boolean {
  const parts = ip.split('.');
  if (parts.length !== 4) return false;
  for (const part of parts) {
    if (!/^\d{1,3}$/.test(part)) return false;
    const n = Number(part);
    if (!Number.isInteger(n) || n < 0 || n > 255) return false;
  }
  return true;
}

function isValidHostname(host: string): boolean {
  if (!host || host.length > 253) return false;
  if (host === 'localhost') return true;
  if (isValidIpv4(host)) return true;
  // Require at least one dot for LAN/mDNS hostnames like tempo-phone.local
  if (!host.includes('.')) return false;
  const labels = host.split('.');
  // Reject malformed IPv4 like 192.168.1.256 or all-numeric TLDs
  if (/^\d+$/.test(labels[labels.length - 1])) return false;
  return labels.every(
    label =>
      label.length >= 1 &&
      label.length <= 63 &&
      /^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$/i.test(label),
  );
}

/**
 * Parse a user-entered phone address into `{ ip, port }`.
 * Supports:
 * - `192.168.1.42`
 * - `192.168.1.42:8765`
 * - `http://192.168.1.42:8765/`
 * - `tempo-phone.local` or `tempo-phone.local:9000`
 * Rejects URL injection (`@`), paths/queries, whitespace, invalid ports, or bad octets.
 */
export function parsePhoneAddress(
  rawInput: string,
  defaultPort = SERVER_PORT,
): { ip: string; port: number } | null {
  if (typeof rawInput !== 'string') return null;
  const trimmed = rawInput.trim();
  if (!trimmed || /\s/.test(trimmed) || trimmed.includes('@')) return null;

  let candidate = trimmed;
  const lower = candidate.toLowerCase();
  if (lower.startsWith('http://')) {
    candidate = candidate.slice(7);
  } else if (lower.startsWith('https://')) {
    return null;
  } else if (candidate.includes('://')) {
    return null;
  }

  // Strip optional single trailing slash, reject any other path, query, or hash.
  if (candidate.endsWith('/')) {
    candidate = candidate.slice(0, -1);
  }
  if (!candidate || /[/?#\\]/.test(candidate)) return null;

  let host = candidate;
  let port = defaultPort;

  const colonIdx = candidate.lastIndexOf(':');
  if (colonIdx !== -1) {
    // Reject multiple colons (e.g. IPv6 or malformed input)
    if (candidate.indexOf(':') !== colonIdx) return null;
    const portStr = candidate.slice(colonIdx + 1);
    if (!/^\d+$/.test(portStr)) return null;
    const parsedPort = Number(portStr);
    if (!Number.isInteger(parsedPort) || parsedPort < 1 || parsedPort > 65535) return null;
    host = candidate.slice(0, colonIdx);
    port = parsedPort;
  }

  host = host.toLowerCase();
  if (!isValidHostname(host)) return null;

  return { ip: host, port };
}

/** Format an HTTP origin match pattern (`/*` covers all API endpoints). */
export function hostOriginPattern(ip: string, port: number): string {
  return `http://${ip}:${port}/*`;
}

export function getPrivateIpv4Subnet(ip: string): string | null {
  if (!isValidIpv4(ip)) return null;
  const parts = ip.split('.').map(Number);
  const isLocal =
    parts[0] === 10 ||
    (parts[0] === 172 && parts[1] >= 16 && parts[1] <= 31) ||
    (parts[0] === 192 && parts[1] === 168) ||
    (parts[0] === 100 && parts[1] >= 64 && parts[1] <= 127);
  return isLocal ? `${parts[0]}.${parts[1]}.${parts[2]}` : null;
}

const SHORT_CODE_ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';

function shortCodeChecksum(a: number, b: number, c: number, d: number): number {
  return (a * 73 + b * 37 + c * 19 + d * 7 + 0x5a) & 0xff;
}

/**
 * Encode a private/CGNAT IPv4 into a compact Crockford Base32 pair code:
 * - `192.168.c.d` -> `XX-XXX` (5 chars, e.g. `192.168.1.42` -> `02-AMV`)
 * - Other private/CGNAT IPs -> `XXXX-XXXX` (8 chars)
 */
export function encodeShortPairCode(ip: string): string | null {
  if (typeof ip !== 'string') return null;
  const trimmed = ip.trim();
  if (!getPrivateIpv4Subnet(trimmed)) return null;
  const [a, b, c, d] = trimmed.split('.').map(Number);
  const chk = shortCodeChecksum(a, b, c, d);

  if (a === 192 && b === 168) {
    const packed = ((c << 16) | (d << 8) | chk) >>> 0;
    let out = '';
    for (let i = 0; i < 5; i++) {
      const shift = (4 - i) * 5;
      out += SHORT_CODE_ALPHABET[(packed >>> shift) & 0x1f];
    }
    return `${out.slice(0, 2)}-${out.slice(2, 5)}`;
  }

  const packed =
    (BigInt(a) << 32n) |
    (BigInt(b) << 24n) |
    (BigInt(c) << 16n) |
    (BigInt(d) << 8n) |
    BigInt(chk);
  let out = '';
  for (let i = 0; i < 8; i++) {
    const shift = BigInt((7 - i) * 5);
    out += SHORT_CODE_ALPHABET[Number((packed >> shift) & 0x1fn)];
  }
  return `${out.slice(0, 4)}-${out.slice(4, 8)}`;
}

/**
 * Decode a compact Crockford Base32 pair code (`XX-XXX` or `XXXX-XXXX`)
 * back into a validated local IPv4 address, or `null` if invalid/checksum mismatch.
 */
export function decodeShortPairCode(raw: string): string | null {
  if (typeof raw !== 'string') return null;
  let normalized = '';
  for (const ch of raw.toUpperCase()) {
    if (ch === ' ' || ch === '\t' || ch === '\n' || ch === '\r' || ch === '-') continue;
    if (ch === 'O') normalized += '0';
    else if (ch === 'I' || ch === 'L') normalized += '1';
    else normalized += ch;
  }

  if (normalized.length === 5) {
    let value = 0;
    for (const ch of normalized) {
      const idx = SHORT_CODE_ALPHABET.indexOf(ch);
      if (idx < 0) return null;
      value = ((value << 5) | idx) >>> 0;
    }
    if ((value >>> 24) !== 0) return null;
    const c = (value >>> 16) & 0xff;
    const d = (value >>> 8) & 0xff;
    const chk = value & 0xff;
    if (shortCodeChecksum(192, 168, c, d) !== chk) return null;
    return `192.168.${c}.${d}`;
  }

  if (normalized.length === 8) {
    let value = 0n;
    for (const ch of normalized) {
      const idx = SHORT_CODE_ALPHABET.indexOf(ch);
      if (idx < 0) return null;
      value = (value << 5n) | BigInt(idx);
    }
    const a = Number((value >> 32n) & 0xffn);
    const b = Number((value >> 24n) & 0xffn);
    const c = Number((value >> 16n) & 0xffn);
    const d = Number((value >> 8n) & 0xffn);
    const chk = Number(value & 0xffn);
    if (shortCodeChecksum(a, b, c, d) !== chk) return null;
    const ip = `${a}.${b}.${c}.${d}`;
    if (!getPrivateIpv4Subnet(ip)) return null;
    return ip;
  }

  return null;
}

export function sanitizeLocalIpHints(hints: unknown): string[] {
  if (!Array.isArray(hints)) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const item of hints) {
    if (typeof item !== 'string') continue;
    const trimmed = item.trim();
    if (!getPrivateIpv4Subnet(trimmed)) continue;
    if (seen.has(trimmed)) continue;
    seen.add(trimmed);
    out.push(trimmed);
    if (out.length >= MAX_LOCAL_IP_HINTS) break;
  }
  return out;
}

/**
 * Build priority-ordered host IPs in `subnet` (strictly `.1`..`.254`, never `.0` or `.255`):
 * 1. Gateway `.1` (instant hit for Android 11+ randomized Personal Hotspots & iOS hotspots)
 * 2. `.129` (common USB RNDIS tethering IP on Android)
 * 3. Neighbors around `nearHostOctet` (±1..±15 interleaved) if provided
 * 4. DHCP sweet spot `100..200`
 * 5. Low pool `2..99`
 * 6. High pool `201..254`
 */
export function buildPrioritySubnetHosts(
  subnet: string,
  options?: { excludeIps?: Set<string>; nearHostOctet?: number },
): string[] {
  const exclude = options?.excludeIps;
  const near = options?.nearHostOctet;
  const candidates: string[] = [];
  const seen = new Set<string>();

  const pushOctet = (octet: number) => {
    if (!Number.isInteger(octet) || octet < 1 || octet > 254) return;
    const ip = `${subnet}.${octet}`;
    if (exclude?.has(ip) || seen.has(ip)) return;
    seen.add(ip);
    candidates.push(ip);
  };

  pushOctet(1);
  pushOctet(129);

  if (typeof near === 'number' && Number.isInteger(near) && near >= 1 && near <= 254) {
    for (let delta = 1; delta <= 15; delta++) {
      pushOctet(near + delta);
      pushOctet(near - delta);
    }
  }

  for (let i = 100; i <= 200; i++) pushOctet(i);
  for (let i = 2; i <= 99; i++) pushOctet(i);
  for (let i = 201; i <= 254; i++) pushOctet(i);

  return candidates;
}

/**
 * Minimal 2-IP "sniper check" per active local subnet:
 * - `.1` (Android 11+ randomized Personal Hotspot & iOS hotspot gateway)
 * - `.129` (Android USB RNDIS tethering)
 */
export function buildSubnetSniperCandidates(
  localIps: string[],
  excludeIps?: Set<string>,
): string[] {
  const localSet = new Set(localIps);
  const candidates: string[] = [];
  const seen = new Set<string>();

  for (const localIp of localIps) {
    const subnet = getPrivateIpv4Subnet(localIp);
    if (!subnet) continue;
    for (const hostOctet of [1, 129]) {
      const candidate = `${subnet}.${hostOctet}`;
      if (localSet.has(candidate) || excludeIps?.has(candidate) || seen.has(candidate)) continue;
      seen.add(candidate);
      candidates.push(candidate);
    }
  }

  return candidates;
}

export function parseQuickConnectCode(rawInput: string): QuickConnectPayload | null {
  if (typeof rawInput !== 'string') return null;
  const trimmed = rawInput.trim();
  const isV3 = trimmed.startsWith('tempo-v3:');
  const isV2 = trimmed.startsWith('tempo-v2:');
  if (!isV3 && !isV2) return null;

  const encoded = trimmed.slice(9).trim();
  if (!encoded || encoded.length > 4096) return null;

  try {
    const base64 = encoded.replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
    const jsonText = _textDecoder.decode(
      Uint8Array.from(atob(padded), c => c.charCodeAt(0)),
    );
    const obj = JSON.parse(jsonText) as Record<string, unknown>;
    if (!obj || typeof obj !== 'object') return null;

    const port = typeof obj.port === 'number' && Number.isInteger(obj.port) && obj.port >= 1 && obj.port <= 65535
      ? obj.port
      : SERVER_PORT;

    const rawIps = Array.isArray(obj.ips) ? obj.ips : [];
    const ips: string[] = [];
    const seen = new Set<string>();
    for (const item of rawIps) {
      if (typeof item !== 'string') continue;
      const parsed = parsePhoneAddress(item, port);
      if (parsed && !seen.has(parsed.ip)) {
        seen.add(parsed.ip);
        ips.push(parsed.ip);
      }
      if (ips.length >= 8) break;
    }
    if (ips.length === 0) return null;

    const name = typeof obj.name === 'string' ? obj.name.trim().slice(0, 128) : undefined;

    if (isV3 && obj.v === 3 && typeof obj.pub === 'string' && obj.pub.trim().length >= 32) {
      return { v: 3, ips, port, pub: obj.pub.trim(), ...(name ? { name } : {}) };
    }
    if (isV2 && obj.v === 2 && typeof obj.token === 'string' && obj.token.trim().length >= 16) {
      return { v: 2, ips, port, token: obj.token.trim(), ...(name ? { name } : {}) };
    }
    return null;
  } catch {
    return null;
  }
}

export interface QuickConnectOutcome {
  ok: boolean;
  ip?: string;
  port?: number;
  token?: string;
  deviceName?: string;
  addresses?: string[];
  latencyMs?: number;
  outcome?: ProbeOutcome;
  error?: string;
}

export async function connectViaQuickCode(rawCode: string, timeoutMs = 4_000): Promise<QuickConnectOutcome> {
  const payload = parseQuickConnectCode(rawCode);
  if (!payload) {
    return { ok: false, outcome: 'unreachable', error: 'Invalid Quick Connect code' };
  }

  if (payload.v === 2) {
    const controller = new AbortController();
    let winner: ProbeResult | null = null;
    let diag: ProbeResult | null = null;

    await Promise.all(
      payload.ips.map(async (ip) => {
        const res = await probePhoneEndpoint(ip, payload.port, payload.token, {
          timeoutMs,
          signal: controller.signal,
        });
        if (res.outcome === 'ok' && !winner) {
          winner = res;
          controller.abort();
        } else if (!diag && res.outcome !== 'unreachable') {
          diag = res;
        }
      }),
    );

    const w = winner as ProbeResult | null;
    if (w) {
      return {
        ok: true,
        ip: w.ip,
        port: w.port,
        token: payload.token,
        deviceName: w.deviceName || payload.name || 'Phone',
        addresses: w.addresses,
        latencyMs: w.latencyMs,
        outcome: 'ok',
      };
    }

    const d = diag as ProbeResult | null;
    return {
      ok: false,
      outcome: d?.outcome ?? 'unreachable',
      error: d?.errorDetail ?? 'Could not reach phone on any advertised address',
    };
  }

  // v3 ECDH Quick Connect: derive shared secret locally and confirm with POST /api/pair/confirm
  let authToken: string;
  let clientPubB64: string;
  try {
    const keyPair = await generateEcdhKeyPair();
    clientPubB64 = await exportPublicKeySec1Base64Url(keyPair.publicKey);
    authToken = await deriveEcdhAuthToken(keyPair.privateKey, payload.pub);
  } catch {
    return { ok: false, outcome: 'unreachable', error: 'Invalid ECDH public key in connect code' };
  }

  const body = JSON.stringify({
    client_pub_key: clientPubB64,
    device_name: 'Tempo Stats (Browser)',
  });

  const winnerController = new AbortController();
  let winner: {
    ip: string;
    port: number;
    deviceName?: string;
    addresses?: string[];
    latencyMs: number;
  } | null = null;
  let lastError: string | undefined;
  let lastOutcome: ProbeOutcome = 'unreachable';

  await Promise.all(
    payload.ips.map(async (ip) => {
      const sendConfirm = async (): Promise<Response> => {
        const branchController = new AbortController();
        const onWinnerAbort = () => branchController.abort();
        winnerController.signal.addEventListener('abort', onWinnerAbort, { once: true });
        const timer = setTimeout(() => branchController.abort(), timeoutMs);
        try {
          const headers = {
            'Content-Type': 'application/json',
            ...(await signRequest(authToken, body)),
          };
          if (branchController.signal.aborted || winnerController.signal.aborted) {
            throw new DOMException('Aborted', 'AbortError');
          }
          return await fetch(`http://${ip}:${payload.port}/api/pair/confirm`, {
            method: 'POST',
            headers,
            body,
            signal: branchController.signal,
          });
        } finally {
          clearTimeout(timer);
          winnerController.signal.removeEventListener('abort', onWinnerAbort);
        }
      };

      const started = Date.now();
      try {
        let res = await sendConfirm();
        if ((res.status === 401 || res.status === 403) && !winnerController.signal.aborted) {
          const text = await readBoundedText(res, 8_192).catch(() => '');
          let serverTimeSec = parseHttpDateToEpochSec(res.headers?.get?.('Date') ?? null) ?? undefined;
          try {
            const errJson = JSON.parse(text) as Record<string, unknown>;
            if (typeof errJson?.server_time === 'number' && Number.isFinite(errJson.server_time)) {
              serverTimeSec = Math.floor(errJson.server_time);
            }
          } catch { /* non-json */ }
          if (serverTimeSec !== undefined) {
            const skewSec = serverTimeSec - Math.floor(Date.now() / 1000);
            if (Math.abs(skewSec) > CLOCK_SKEW_THRESHOLD_SEC) {
              setClockOffsetSec(skewSec);
              res = await sendConfirm();
            }
          } else {
            const bodyLower = text.toLowerCase();
            if (!res.ok) {
              lastOutcome = 'auth_mismatch';
              lastError = bodyLower.includes('expired')
                ? 'Quick Connect code expired — generate a new code on your phone'
                : 'Quick Connect code rejected — generate a new code on your phone';
              return;
            }
          }
        }
        const latencyMs = Math.max(0, Date.now() - started);
        if (res.ok) {
          const data = await readBoundedJson(res, 32_768).catch(() => ({} as Record<string, unknown>));
          if (!winner) {
            winner = {
              ip,
              port: payload.port,
              deviceName: typeof data.device_name === 'string' && data.device_name ? data.device_name : payload.name,
              addresses: sanitizeLocalIpHints(data.addresses),
              latencyMs,
            };
            winnerController.abort();
          }
          return;
        }
        const text = await readBoundedText(res, 8_192).catch(() => '');
        if (res.status === 503 && text.toLowerCase().includes('battery_critical')) {
          lastOutcome = 'battery_critical';
          lastError = 'Phone battery is critically low (<= 20%)';
        } else if (res.status === 401 || res.status === 403) {
          lastOutcome = 'auth_mismatch';
          lastError = 'Quick Connect code rejected or expired — generate a new code on your phone';
        }
      } catch {
        // unreachable or aborted by another winning race branch
      }
    }),
  );

  const w = winner as {
    ip: string;
    port: number;
    deviceName?: string;
    addresses?: string[];
    latencyMs: number;
  } | null;

  if (w) {
    return {
      ok: true,
      ip: w.ip,
      port: w.port,
      token: authToken,
      deviceName: w.deviceName || payload.name || 'Phone',
      addresses: w.addresses,
      latencyMs: w.latencyMs,
      outcome: 'ok',
    };
  }

  return {
    ok: false,
    outcome: lastOutcome,
    error: lastError ?? 'Could not reach phone on Wi-Fi, Hotspot, or USB LAN',
  };
}

export function buildOrderedSubnets(options: {
  localIpHints?: string[];
  storedIp?: string;
  historyIps?: string[];
  includeFallbacks?: boolean;
}): { primary: string[]; fallback: string[] } {
  const primary: string[] = [];
  const seen = new Set<string>();

  const addIpSubnet = (ip: string | undefined) => {
    if (!ip) return;
    const subnet = getPrivateIpv4Subnet(ip);
    if (subnet && !seen.has(subnet)) {
      seen.add(subnet);
      primary.push(subnet);
    }
  };

  for (const ip of options.localIpHints ?? []) addIpSubnet(ip);
  addIpSubnet(options.storedIp);
  for (const ip of options.historyIps ?? []) addIpSubnet(ip);

  const fallback: string[] = [];
  if (options.includeFallbacks) {
    for (const sub of FALLBACK_SUBNETS) {
      if (!seen.has(sub)) {
        seen.add(sub);
        fallback.push(sub);
      }
    }
  }

  return { primary, fallback };
}

function parseRetryAfterMs(headerValue: string | null): number | undefined {
  if (!headerValue) return undefined;
  const seconds = Number(headerValue);
  if (Number.isFinite(seconds) && seconds >= 0) return seconds * 1000;
  const dateMs = Date.parse(headerValue);
  if (!Number.isNaN(dateMs)) return Math.max(dateMs - Date.now(), 0);
  return undefined;
}

function createRandomToken(): string {
  const bytes = new Uint8Array(32);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
}

// ---------------------------------------------------------------------------
// Probing & worker-pool scanning
// ---------------------------------------------------------------------------

export async function probePhoneEndpoint(
  ip: string,
  port: number,
  authToken?: string,
  options?: {
    timeoutMs?: number;
    signal?: AbortSignal;
    allowClockSkewRetry?: boolean;
  },
): Promise<ProbeResult> {
  const timeoutMs = options?.timeoutMs ?? DEFAULT_FAST_PROBE_TIMEOUT_MS;
  const externalSignal = options?.signal;
  const allowClockSkewRetry = options?.allowClockSkewRetry !== false;

  if (externalSignal?.aborted) {
    return { outcome: 'unreachable', ip, port, latencyMs: 0, errorDetail: 'Aborted' };
  }

  const controller = new AbortController();
  let timedOut = false;
  const onExternalAbort = () => controller.abort();
  externalSignal?.addEventListener('abort', onExternalAbort, { once: true });
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);

  const startedAt = Date.now();
  try {
    const headers: Record<string, string> = authToken
      ? await signRequest(authToken).catch(() => ({} as Record<string, string>))
      : {};

    if (controller.signal.aborted || externalSignal?.aborted) {
      return {
        outcome: timedOut ? 'timeout' : 'unreachable',
        ip,
        port,
        latencyMs: Math.max(0, Date.now() - startedAt),
        errorDetail: timedOut ? 'Timed out' : 'Aborted',
      };
    }

    const res = await fetch(`http://${ip}:${port}/api/ping`, {
      signal: controller.signal,
      headers,
    });
    const latencyMs = Math.max(0, Date.now() - startedAt);
    const serverTimeSec = parseHttpDateToEpochSec(res.headers?.get?.('Date') ?? null) ?? undefined;

    if (res.ok) {
      const data = await readBoundedJson(res, 32_768).catch(() => ({} as Record<string, unknown>));
      const deviceName = validatePingResponse(data) ?? (typeof data?.device_name === 'string' && data.device_name ? data.device_name : undefined);
      const addresses = sanitizeLocalIpHints(data?.addresses);
      const jsonServerTime = typeof data?.server_time === 'number' && Number.isFinite(data.server_time)
        ? Math.floor(data.server_time)
        : undefined;
      return {
        outcome: 'ok',
        ip,
        port,
        deviceName,
        latencyMs,
        httpStatus: res.status,
        serverTimeSec: jsonServerTime ?? serverTimeSec,
        ...(addresses.length > 0 ? { addresses } : {}),
        ...(typeof data?.ws === 'boolean' ? { wsSupported: data.ws } : {}),
        ...(typeof data?.protocol_version === 'number' ? { protocolVersion: data.protocol_version } : {}),
        ...(typeof data?.battery_level === 'number' ? { batteryLevel: data.battery_level } : {}),
        ...(typeof data?.battery_critical === 'boolean' ? { batteryCritical: data.battery_critical } : {}),
      };
    }

    const bodyText = await readBoundedText(res, 8_192).catch(() => '');
    const bodyLower = bodyText.toLowerCase();

    if (res.status === 503 && bodyLower.includes('battery_critical')) {
      return {
        outcome: 'battery_critical',
        ip,
        port,
        latencyMs,
        httpStatus: res.status,
        serverTimeSec,
        errorDetail: 'Phone battery is critically low (<= 20%)',
      };
    }

    if (res.status === 429 || bodyLower.includes('rate_limited') || bodyLower.includes('ratelimited')) {
      return {
        outcome: 'rate_limited',
        ip,
        port,
        latencyMs,
        httpStatus: res.status,
        retryAfterMs: parseRetryAfterMs(res.headers?.get?.('Retry-After') ?? null),
        serverTimeSec,
        errorDetail: 'Phone rate limited requests',
      };
    }

    if (res.status === 401 || res.status === 403) {
      let jsonServerTime: number | undefined;
      try {
        const errJson = JSON.parse(bodyText) as Record<string, unknown>;
        if (typeof errJson?.server_time === 'number' && Number.isFinite(errJson.server_time)) {
          jsonServerTime = Math.floor(errJson.server_time);
        }
      } catch { /* non-json error body */ }
      const effectiveServerTime = jsonServerTime ?? serverTimeSec;

      if (bodyLower.includes('not_paired')) {
        return {
          outcome: 'auth_mismatch',
          notPaired: true,
          ip,
          port,
          latencyMs,
          httpStatus: res.status,
          serverTimeSec: effectiveServerTime,
          errorDetail: 'Phone is not paired yet — scan the QR code or use Quick Connect',
        };
      }

      const isTempoAuthBody =
        bodyLower.includes('unauthorized') || bodyLower.includes('invalid_token');

      if (allowClockSkewRetry && authToken && effectiveServerTime !== undefined && isTempoAuthBody) {
        const localEpochSec = Math.floor(Date.now() / 1000);
        const skewSec = effectiveServerTime - localEpochSec;
        if (Math.abs(skewSec) > CLOCK_SKEW_THRESHOLD_SEC) {
          const prevOffset = getClockOffsetSec();
          setClockOffsetSec(skewSec);
          const retried = await probePhoneEndpoint(ip, port, authToken, {
            timeoutMs,
            signal: externalSignal,
            allowClockSkewRetry: false,
          });
          if (retried.outcome === 'ok') {
            return { ...retried, clockSkewSec: skewSec };
          }
          setClockOffsetSec(prevOffset);
        }
      }

      return {
        outcome: 'auth_mismatch',
        ip,
        port,
        latencyMs,
        httpStatus: res.status,
        serverTimeSec: effectiveServerTime,
        errorDetail: bodyLower.includes('invalid_token')
          ? 'Auth token mismatch — scan the current QR code'
          : 'Phone rejected auth signature or token',
      };
    }

    if (res.status >= 500) {
      return {
        outcome: 'server_error',
        ip,
        port,
        latencyMs,
        httpStatus: res.status,
        serverTimeSec,
        errorDetail: `HTTP ${res.status}`,
      };
    }

    return {
      outcome: 'unreachable',
      ip,
      port,
      latencyMs,
      httpStatus: res.status,
      serverTimeSec,
      errorDetail: `HTTP ${res.status}`,
    };
  } catch (err) {
    const latencyMs = Math.max(0, Date.now() - startedAt);
    const msg = err instanceof Error ? err.message : String(err);

    if (timedOut) {
      return { outcome: 'timeout', ip, port, latencyMs, errorDetail: 'Timed out' };
    }
    if (externalSignal?.aborted) {
      return { outcome: 'unreachable', ip, port, latencyMs, errorDetail: 'Aborted' };
    }

    // Only flag explicit client/access blocks as permission_denied.
    // Generic TypeError ("Failed to fetch") on LAN probes means host unreachable.
    if (msg.includes('ERR_BLOCKED_BY_CLIENT') || msg.includes('ERR_ACCESS_DENIED')) {
      return { outcome: 'permission_denied', ip, port, latencyMs, errorDetail: msg };
    }

    return { outcome: 'unreachable', ip, port, latencyMs, errorDetail: msg };
  } finally {
    clearTimeout(timer);
    externalSignal?.removeEventListener('abort', onExternalAbort);
  }
}

export async function scanCandidates(
  candidates: string[],
  authToken: string,
  options?: {
    port?: number;
    concurrency?: number;
    timeoutMs?: number;
    signal?: AbortSignal;
    onProgress?: (checked: number, total: number) => void;
  },
): Promise<{ winner: ProbeResult | null; diagnostic: ProbeResult | null; checked: number }> {
  const port = options?.port ?? SERVER_PORT;
  const total = candidates.length;
  if (total === 0) {
    return { winner: null, diagnostic: null, checked: 0 };
  }

  const concurrency = Math.min(options?.concurrency ?? DEFAULT_SCAN_CONCURRENCY, total);
  const timeoutMs = options?.timeoutMs ?? DEFAULT_SCAN_TIMEOUT_MS;
  const externalSignal = options?.signal;

  const internalController = new AbortController();
  const onExternalAbort = () => internalController.abort();
  if (externalSignal?.aborted) {
    return { winner: null, diagnostic: null, checked: 0 };
  }
  externalSignal?.addEventListener('abort', onExternalAbort, { once: true });

  let nextIdx = 0;
  let checked = 0;
  let winner: ProbeResult | null = null;
  let diagnostic: ProbeResult | null = null;
  let lastReported = 0;

  const isDiagnosticOutcome = (outcome: ProbeOutcome): boolean =>
    outcome === 'auth_mismatch' || outcome === 'battery_critical';

  const worker = async () => {
    while (!internalController.signal.aborted) {
      const idx = nextIdx++;
      if (idx >= total) break;
      const ip = candidates[idx];
      const result = await probePhoneEndpoint(ip, port, authToken, {
        timeoutMs,
        signal: internalController.signal,
      });

      checked++;

      if (result.outcome === 'ok' && !winner) {
        winner = result;
        internalController.abort();
        break;
      }

      if (!diagnostic && isDiagnosticOutcome(result.outcome)) {
        diagnostic = result;
      }

      if (options?.onProgress && (checked - lastReported >= 16 || checked === total)) {
        lastReported = checked;
        options.onProgress(checked, total);
      }
    }
  };

  try {
    await Promise.all(Array.from({ length: concurrency }, () => worker()));
    if (options?.onProgress && checked > lastReported) {
      options.onProgress(checked, total);
    }
  } finally {
    externalSignal?.removeEventListener('abort', onExternalAbort);
  }

  return { winner, diagnostic, checked };
}

/**
 * Probe `.1` across candidate subnets in a single 350ms burst to fingerprint
 * the active router/LAN subnet (TCP RST arrives in <150ms vs 350ms timeout)
 * and catch hotspot gateways in one shot.
 */
export async function detectActiveSubnetsViaGatewayProbe(
  subnets: string[],
  authToken: string,
  signal?: AbortSignal,
): Promise<{
  winner: ProbeResult | null;
  diagnostic: ProbeResult | null;
  activeSubnets: string[];
}> {
  if (subnets.length === 0 || signal?.aborted) {
    return { winner: null, diagnostic: null, activeSubnets: [] };
  }

  const inner = new AbortController();
  const onOuterAbort = () => inner.abort();
  signal?.addEventListener('abort', onOuterAbort, { once: true });

  let winner: ProbeResult | null = null;
  let diagnostic: ProbeResult | null = null;
  const fastSubnets: Array<{ subnet: string; latencyMs: number }> = [];

  try {
    await Promise.all(
      subnets.map(async (subnet) => {
        const ip = `${subnet}.1`;
        const res = await probePhoneEndpoint(ip, SERVER_PORT, authToken, {
          timeoutMs: GATEWAY_FINGERPRINT_TIMEOUT_MS,
          signal: inner.signal,
        });
        if (res.outcome === 'ok' && !winner) {
          winner = res;
          inner.abort();
          return;
        }
        if (
          !diagnostic &&
          (res.outcome === 'auth_mismatch' || res.outcome === 'battery_critical')
        ) {
          diagnostic = res;
        }
        if (res.outcome === 'unreachable' && res.latencyMs < 150) {
          fastSubnets.push({ subnet, latencyMs: res.latencyMs });
        }
      }),
    );
  } finally {
    signal?.removeEventListener('abort', onOuterAbort);
  }

  if (winner) {
    return { winner, diagnostic: null, activeSubnets: [] };
  }
  if (diagnostic) {
    return { winner: null, diagnostic, activeSubnets: [] };
  }

  const activeSubnets =
    fastSubnets.length > 0 && fastSubnets.length < subnets.length
      ? fastSubnets.sort((a, b) => a.latencyMs - b.latencyMs).map(entry => entry.subnet)
      : [];

  return { winner: null, diagnostic: null, activeSubnets };
}

export async function fetchPhoneBatteryInfo(
  ip: string,
  port: number,
  authToken?: string,
  timeoutMs = 2_500,
): Promise<PhoneBatteryInfo | null> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const headers: Record<string, string> = authToken
      ? await signRequest(authToken).catch(() => ({} as Record<string, string>))
      : {};
    const res = await fetch(`http://${ip}:${port}/api/battery`, {
      signal: controller.signal,
      headers,
    });
    if (!res.ok) {
      cancelResponseBody(res);
      return null;
    }
    const data = await readBoundedJson(res, 8_192).catch(() => null) as Record<string, unknown> | null;
    if (!data || typeof data.level !== 'number') return null;
    return {
      level: data.level,
      critical: Boolean(data.critical),
      low: Boolean(data.low),
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

// ---------------------------------------------------------------------------
// Background Discovery Controller
// ---------------------------------------------------------------------------

export interface DiscoveryControllerDeps {
  getPairing: () => Promise<PairingInfo | null>;
  getConnectionHistory: () => Promise<ConnectionHistoryEntry[]>;
  canRunNetwork: () => Promise<boolean>;
  onPairingFound: (probe: ProbeResult, token: string) => Promise<void>;
  onRebuildFound: (probe: ProbeResult) => Promise<void>;
  onStateChange: (state: DiscoverySessionState) => void;
}

async function probeHostsConcurrently(
  targets: Array<{ ip: string; port: number }>,
  authToken: string,
  timeoutMs: number,
  outerSignal: AbortSignal,
): Promise<{ winner: ProbeResult | null; diagnostic: ProbeResult | null }> {
  if (targets.length === 0 || outerSignal.aborted) {
    return { winner: null, diagnostic: null };
  }
  let winner: ProbeResult | null = null;
  let diagnostic: ProbeResult | null = null;
  const inner = new AbortController();
  const onOuterAbort = () => inner.abort();
  outerSignal.addEventListener('abort', onOuterAbort, { once: true });
  try {
    await Promise.all(
      targets.map(async (target) => {
        const res = await probePhoneEndpoint(target.ip, target.port, authToken, {
          timeoutMs,
          signal: inner.signal,
        });
        if (res.outcome === 'ok' && !winner) {
          winner = res;
          inner.abort();
        } else if (
          !diagnostic &&
          (res.outcome === 'auth_mismatch' || res.outcome === 'battery_critical')
        ) {
          diagnostic = res;
        }
      }),
    );
  } finally {
    outerSignal.removeEventListener('abort', onOuterAbort);
  }
  return { winner, diagnostic };
}

function makeIdleState(): DiscoverySessionState {
  return {
    mode: 'idle',
    phase: 'idle',
    startedAt: 0,
    updatedAt: Date.now(),
    pass: 0,
    checkedCount: 0,
    totalCandidates: 0,
    statusText: '',
    steps: [],
  };
}

export class DiscoveryController {
  private state: DiscoverySessionState = makeIdleState();
  private stateLoaded = false;
  private activeController: AbortController | null = null;
  private nextPassTimer: ReturnType<typeof setTimeout> | null = null;
  private passInFlight = false;
  private meta: DiscoveryMeta = {
    localIpHints: [],
    diagnosticNotPaired: false,
    diagnosticMisses: 0,
    boosted: false,
    startedAt: 0,
    pass: 0,
  };

  constructor(private deps: DiscoveryControllerDeps) {}

  private async ensureLoaded(): Promise<void> {
    if (this.stateLoaded) return;
    this.stateLoaded = true;
    try {
      const data = await sessionGet([DISCOVERY_STATE_STORAGE_KEY, DISCOVERY_META_STORAGE_KEY]);
      const savedState = data[DISCOVERY_STATE_STORAGE_KEY] as DiscoverySessionState | undefined;
      if (savedState && typeof savedState.mode === 'string') {
        this.state = savedState;
      }
      const savedMeta = data[DISCOVERY_META_STORAGE_KEY] as DiscoveryMeta | undefined;
      if (savedMeta && typeof savedMeta === 'object') {
        this.meta = {
          localIpHints: sanitizeLocalIpHints(savedMeta.localIpHints),
          diagnosticIp: typeof savedMeta.diagnosticIp === 'string' ? savedMeta.diagnosticIp : undefined,
          diagnosticNotPaired: Boolean(savedMeta.diagnosticNotPaired),
          diagnosticMisses: typeof savedMeta.diagnosticMisses === 'number' ? savedMeta.diagnosticMisses : 0,
          boosted: Boolean(savedMeta.boosted),
          startedAt: typeof savedMeta.startedAt === 'number' ? savedMeta.startedAt : 0,
          pass: typeof savedMeta.pass === 'number' ? savedMeta.pass : 0,
        };
      }
    } catch { /* non-critical */ }
  }

  private async persistState(state: DiscoverySessionState): Promise<void> {
    this.state = { ...state, updatedAt: Date.now() };
    await sessionSet({
      [DISCOVERY_STATE_STORAGE_KEY]: this.state,
      [DISCOVERY_META_STORAGE_KEY]: this.meta,
    });
    this.deps.onStateChange(this.state);
  }

  async getState(): Promise<DiscoverySessionState> {
    await this.ensureLoaded();
    return { ...this.state, steps: this.state.steps.map(s => ({ ...s })) };
  }

  async getPendingQrSession(): Promise<PendingQrSession | null> {
    const data = await sessionGet([PENDING_QR_STORAGE_KEY]);
    const raw = data[PENDING_QR_STORAGE_KEY] as Partial<PendingQrSession> | undefined;
    if (
      raw &&
      typeof raw.token === 'string' &&
      raw.token.length >= 16 &&
      typeof raw.expiresAt === 'number' &&
      raw.expiresAt > Date.now()
    ) {
      return {
        token: raw.token,
        expiresAt: raw.expiresAt,
        createdAt: typeof raw.createdAt === 'number' ? raw.createdAt : Date.now(),
      };
    }
    return null;
  }

  async getOrCreateQrSession(forceNew = false): Promise<PendingQrSession> {
    if (!forceNew) {
      const existing = await this.getPendingQrSession();
      if (existing) return existing;
    }
    const now = Date.now();
    const session: PendingQrSession = {
      token: createRandomToken(),
      createdAt: now,
      expiresAt: now + QR_TOKEN_TTL_MS,
    };
    await sessionSet({ [PENDING_QR_STORAGE_KEY]: session });
    return session;
  }

  async clearQrSession(): Promise<void> {
    await sessionRemove([PENDING_QR_STORAGE_KEY]);
  }

  private clearTimersAndAbort(): void {
    if (this.nextPassTimer) {
      clearTimeout(this.nextPassTimer);
      this.nextPassTimer = null;
    }
    if (this.activeController) {
      this.activeController.abort();
      this.activeController = null;
    }
  }

  private async armDiscoveryAlarm(): Promise<void> {
    try {
      const existing = await chrome?.alarms?.get?.(PAIRING_DISCOVERY_ALARM_NAME);
      if (existing) return;
      chrome?.alarms?.create?.(PAIRING_DISCOVERY_ALARM_NAME, { periodInMinutes: 1 });
    } catch { /* non-critical */ }
  }

  private async clearDiscoveryAlarm(): Promise<void> {
    try {
      await chrome?.alarms?.clear?.(PAIRING_DISCOVERY_ALARM_NAME);
    } catch { /* non-critical */ }
  }

  async stop(reason: 'idle' | 'cancelled' = 'cancelled'): Promise<void> {
    await this.ensureLoaded();
    this.clearTimersAndAbort();
    await this.clearDiscoveryAlarm();
    this.passInFlight = false;
    this.meta = {
      localIpHints: [],
      diagnosticNotPaired: false,
      diagnosticMisses: 0,
      boosted: false,
      startedAt: 0,
      pass: 0,
    };
    const next: DiscoverySessionState = {
      ...makeIdleState(),
      phase: reason === 'cancelled' ? 'cancelled' : 'idle',
      statusText: reason === 'cancelled' ? 'Discovery stopped' : '',
    };
    await this.persistState(next);
  }

  private mergeLocalIpHints(hints: unknown): void {
    const clean = sanitizeLocalIpHints(hints);
    if (clean.length === 0) return;
    const merged = new Set([...clean, ...this.meta.localIpHints]);
    this.meta.localIpHints = Array.from(merged).slice(0, MAX_LOCAL_IP_HINTS);
  }

  async startPairingDiscovery(options?: {
    localIpHints?: unknown;
    boosted?: boolean;
    forceNew?: boolean;
  }): Promise<{ state: DiscoverySessionState; qrSession: PendingQrSession }> {
    await this.ensureLoaded();
    const existingPairing = await this.deps.getPairing();
    if (existingPairing) {
      await this.stop('idle');
      const qrSession = await this.getOrCreateQrSession(false);
      return { state: await this.getState(), qrSession };
    }

    const forceNew = options?.forceNew === true;
    const qrSession = await this.getOrCreateQrSession(forceNew);

    if (forceNew) {
      this.clearTimersAndAbort();
      this.passInFlight = false;
      this.meta = {
        localIpHints: sanitizeLocalIpHints(options?.localIpHints),
        diagnosticNotPaired: false,
        diagnosticMisses: 0,
        boosted: Boolean(options?.boosted),
        startedAt: Date.now(),
        pass: 0,
      };
    } else {
      this.mergeLocalIpHints(options?.localIpHints);
      if (options?.boosted) {
        this.meta.boosted = true;
      }
      if (!this.meta.startedAt || this.state.mode !== 'pairing') {
        this.meta.startedAt = Date.now();
        this.meta.pass = 0;
      }
    }

    // If user clicked "I've scanned — Search faster", interrupt any slow wait or
    // ongoing pass so a fresh pass runs immediately with latest hints.
    if (options?.boosted && (this.passInFlight || this.nextPassTimer)) {
      this.clearTimersAndAbort();
      this.passInFlight = false;
    }

    await this.armDiscoveryAlarm();

    if (!this.passInFlight) {
      void this.runPairingPass(qrSession);
    } else {
      await this.persistState({
        ...this.state,
        mode: 'pairing',
        tokenExpiresAt: qrSession.expiresAt,
        boosted: this.meta.boosted,
      });
    }

    return { state: await this.getState(), qrSession };
  }

  private scheduleNextPairingPass(delayMs: number): void {
    if (this.nextPassTimer) {
      clearTimeout(this.nextPassTimer);
    }
    this.nextPassTimer = setTimeout(() => {
      this.nextPassTimer = null;
      void this.getPendingQrSession().then(fresh => {
        if (fresh) void this.runPairingPass(fresh);
      });
    }, delayMs);
  }

  private async persistDiagnosticLock(
    diagnostic: ProbeResult,
    qrSession: PendingQrSession,
    startedAt: number,
    pass: number,
    checkedCount: number,
    totalCandidates: number,
  ): Promise<void> {
    this.meta.diagnosticIp = diagnostic.ip;
    this.meta.diagnosticNotPaired = Boolean(diagnostic.notPaired);
    this.meta.diagnosticMisses = 0;

    if (diagnostic.outcome === 'auth_mismatch' && diagnostic.notPaired) {
      await this.persistState({
        mode: 'pairing',
        phase: 'waiting_next_pass',
        startedAt,
        updatedAt: Date.now(),
        pass,
        checkedCount,
        totalCandidates,
        statusText: `Phone found at ${diagnostic.ip} — scan the QR code`,
        detailText: 'Phone is ready on Sync with Desktop. Point its camera at the QR code above.',
        diagnosticKind: 'not_paired',
        diagnosticIp: diagnostic.ip,
        tokenExpiresAt: qrSession.expiresAt,
        boosted: this.meta.boosted,
        steps: [],
      });
      return;
    }

    const isAuth = diagnostic.outcome === 'auth_mismatch';
    await this.persistState({
      mode: 'pairing',
      phase: isAuth ? 'auth_mismatch' : 'battery_critical',
      startedAt,
      updatedAt: Date.now(),
      pass,
      checkedCount,
      totalCandidates,
      statusText: isAuth
        ? `Found phone at ${diagnostic.ip}, waiting for this QR code`
        : `Found phone at ${diagnostic.ip}, battery critically low (<= 20%)`,
      detailText: isAuth
        ? 'Phone is still paired to another QR/session. Scan this QR code in Tempo > Sync with Desktop.'
        : 'Plug in your phone or charge above 20% to complete pairing.',
      diagnosticKind: isAuth ? 'auth_mismatch' : 'battery_critical',
      diagnosticIp: diagnostic.ip,
      tokenExpiresAt: qrSession.expiresAt,
      boosted: this.meta.boosted,
      steps: [],
    });
  }

  private async runPairingPass(qrSession: PendingQrSession): Promise<void> {
    if (this.passInFlight) return;
    if (this.nextPassTimer) {
      clearTimeout(this.nextPassTimer);
      this.nextPassTimer = null;
    }
    this.passInFlight = true;

    const controller = new AbortController();
    this.activeController = controller;

    try {
      if (!(await this.deps.canRunNetwork())) {
        await this.persistState({
          ...makeIdleState(),
          mode: 'pairing',
          phase: 'waiting_next_pass',
          startedAt: this.meta.startedAt || Date.now(),
          statusText: 'Offline mode is enabled — waiting to resume',
          tokenExpiresAt: qrSession.expiresAt,
        });
        return;
      }

      if (await this.deps.getPairing()) {
        await this.stop('idle');
        return;
      }

      if (Date.now() >= qrSession.expiresAt) {
        await this.clearQrSession();
        await this.stop('idle');
        return;
      }

      this.meta.pass++;
      const pass = this.meta.pass;
      const startedAt = this.meta.startedAt || Date.now();

      // Pre-lock fast-poll: if we already located the phone (401 not_paired / auth_mismatch / battery),
      // poll ONLY that IP every 600ms instead of re-scanning entire subnets.
      if (this.meta.diagnosticIp) {
        const lockedIp = this.meta.diagnosticIp;
        const lockedRes = await probePhoneEndpoint(lockedIp, SERVER_PORT, qrSession.token, {
          timeoutMs: 1_500,
          signal: controller.signal,
        });
        if (controller.signal.aborted) return;

        if (lockedRes.outcome === 'ok') {
          await this.finishPairingSuccess(lockedRes, qrSession);
          return;
        }

        if (lockedRes.outcome === 'auth_mismatch' || lockedRes.outcome === 'battery_critical') {
          await this.persistDiagnosticLock(lockedRes, qrSession, startedAt, pass, 1, 1);
          const elapsedMs = Date.now() - startedAt;
          if (!controller.signal.aborted && Date.now() < qrSession.expiresAt && (elapsedMs < 120_000 || this.meta.boosted)) {
            const delayMs = lockedRes.notPaired || this.meta.boosted ? PRELOCK_POLL_INTERVAL_MS : 1_500;
            this.scheduleNextPairingPass(delayMs);
          }
          return;
        }

        const misses = (this.meta.diagnosticMisses ?? 0) + 1;
        this.meta.diagnosticMisses = misses;
        if (misses < 3) {
          await this.persistState({
            mode: 'pairing',
            phase: 'waiting_next_pass',
            startedAt,
            updatedAt: Date.now(),
            pass,
            checkedCount: 1,
            totalCandidates: 1,
            statusText: `Checking phone at ${lockedIp}…`,
            diagnosticKind: this.meta.diagnosticNotPaired ? 'not_paired' : undefined,
            diagnosticIp: lockedIp,
            tokenExpiresAt: qrSession.expiresAt,
            boosted: this.meta.boosted,
            steps: [],
          });
          if (!controller.signal.aborted && Date.now() < qrSession.expiresAt && (Date.now() - startedAt < 120_000 || this.meta.boosted)) {
            this.scheduleNextPairingPass(1_000);
          }
          return;
        }

        this.meta.diagnosticIp = undefined;
        this.meta.diagnosticNotPaired = false;
        this.meta.diagnosticMisses = 0;
      }

      await this.persistState({
        mode: 'pairing',
        phase: 'probing_fast',
        startedAt,
        updatedAt: Date.now(),
        pass,
        checkedCount: 0,
        totalCandidates: 0,
        statusText: pass === 1 ? 'Checking known addresses & gateways…' : `Searching… pass ${pass}`,
        tokenExpiresAt: qrSession.expiresAt,
        boosted: this.meta.boosted,
        diagnosticIp: this.meta.diagnosticIp,
        steps: [],
      });

      // Phase 1: Fast parallel probes (history, local sniper .1/.129, hotspot seeds) + non-blocking 500ms mDNS
      const history = await this.deps.getConnectionHistory().catch(() => [] as ConnectionHistoryEntry[]);
      const historyIps = history.slice(0, 5).map(h => h.ip);
      const sniperIps = buildSubnetSniperCandidates(this.meta.localIpHints);
      const fastList: string[] = [];
      const fastSeen = new Set<string>();
      const pushFast = (ip: string | undefined) => {
        if (!ip || fastSeen.has(ip)) return;
        fastSeen.add(ip);
        fastList.push(ip);
      };

      for (const ip of historyIps) pushFast(ip);
      for (const ip of sniperIps) pushFast(ip);
      for (const ip of HOTSPOT_GATEWAY_IPS) pushFast(ip);

      const fastTargets = fastList.map(ip => ({ ip, port: SERVER_PORT }));
      const phase1Controller = new AbortController();
      const onOuterPhase1Abort = () => phase1Controller.abort();
      controller.signal.addEventListener('abort', onOuterPhase1Abort, { once: true });

      let phase1Winner: ProbeResult | null = null;
      let phase1Diagnostic: ProbeResult | null = null;

      try {
        const [fastResult, mdnsResult] = await Promise.all([
          probeHostsConcurrently(
            fastTargets,
            qrSession.token,
            DEFAULT_FAST_PROBE_TIMEOUT_MS,
            phase1Controller.signal,
          ).then((res) => {
            if (res.winner && !phase1Winner) {
              phase1Winner = res.winner;
              phase1Controller.abort();
            }
            return res;
          }),
          probePhoneEndpoint(MDNS_HOSTNAME, SERVER_PORT, qrSession.token, {
            timeoutMs: MDNS_PROBE_TIMEOUT_MS,
            signal: phase1Controller.signal,
          }).then((res) => {
            if (res.outcome === 'ok' && !phase1Winner) {
              phase1Winner = res;
              phase1Controller.abort();
            }
            return res;
          }),
        ]);
        phase1Diagnostic =
          fastResult.diagnostic ??
          (mdnsResult.outcome === 'auth_mismatch' || mdnsResult.outcome === 'battery_critical'
            ? mdnsResult
            : null);
      } finally {
        controller.signal.removeEventListener('abort', onOuterPhase1Abort);
      }

      if (controller.signal.aborted) return;

      if (phase1Winner) {
        await this.finishPairingSuccess(phase1Winner, qrSession);
        return;
      }

      if (phase1Diagnostic) {
        await this.persistDiagnosticLock(phase1Diagnostic, qrSession, startedAt, pass, fastTargets.length, fastTargets.length);
        if (!controller.signal.aborted && Date.now() < qrSession.expiresAt) {
          this.scheduleNextPairingPass(PRELOCK_POLL_INTERVAL_MS);
        }
        return;
      }

      // Phase 2: Smart bounded subnet scan
      const { primary, fallback } = buildOrderedSubnets({
        localIpHints: this.meta.localIpHints,
        historyIps,
        includeFallbacks: true,
      });

      let orderedSubnets: string[];
      if (primary.length > 0) {
        // Never dilute a known primary subnet with unrelated fallbacks (fixes boosted slowdown).
        orderedSubnets = [...primary];
      } else {
        const gw = await detectActiveSubnetsViaGatewayProbe(fallback, qrSession.token, controller.signal);
        if (controller.signal.aborted) return;
        if (gw.winner) {
          await this.finishPairingSuccess(gw.winner, qrSession);
          return;
        }
        if (gw.diagnostic) {
          await this.persistDiagnosticLock(gw.diagnostic, qrSession, startedAt, pass, fallback.length, fallback.length);
          if (!controller.signal.aborted && Date.now() < qrSession.expiresAt) {
            this.scheduleNextPairingPass(PRELOCK_POLL_INTERVAL_MS);
          }
          return;
        }
        if (gw.activeSubnets.length > 0) {
          orderedSubnets = gw.activeSubnets;
        } else if (pass === 1) {
          orderedSubnets = fallback.slice(0, 4);
        } else if (pass === 2) {
          orderedSubnets = fallback.slice(4, 10);
        } else {
          const rest = fallback.slice(10);
          orderedSubnets = rest.length > 0 ? rest : fallback.slice(0, 6);
        }
      }

      const exclude = new Set<string>([...this.meta.localIpHints, ...fastSeen]);
      const candidates: string[] = [];
      for (const subnet of orderedSubnets) {
        const localOnSubnet = this.meta.localIpHints.find(ip => getPrivateIpv4Subnet(ip) === subnet);
        const nearOctet = localOnSubnet ? Number(localOnSubnet.split('.')[3]) : undefined;
        candidates.push(
          ...buildPrioritySubnetHosts(subnet, { excludeIps: exclude, nearHostOctet: nearOctet }),
        );
      }

      await this.persistState({
        mode: 'pairing',
        phase: 'scanning_subnet',
        startedAt,
        updatedAt: Date.now(),
        pass,
        checkedCount: 0,
        totalCandidates: candidates.length,
        statusText: `Scanning ${orderedSubnets.length} subnet${orderedSubnets.length === 1 ? '' : 's'}…`,
        tokenExpiresAt: qrSession.expiresAt,
        boosted: this.meta.boosted,
        diagnosticIp: this.meta.diagnosticIp,
        steps: [],
      });

      let lastPairingProgressPersistAt = 0;
      const scanTimeoutMs = pass === 1 || this.meta.boosted ? DEFAULT_SCAN_TIMEOUT_MS : FALLBACK_SCAN_TIMEOUT_MS;
      const scan = await scanCandidates(candidates, qrSession.token, {
        port: SERVER_PORT,
        concurrency: DEFAULT_SCAN_CONCURRENCY,
        timeoutMs: scanTimeoutMs,
        signal: controller.signal,
        onProgress: (checked, total) => {
          if (controller.signal.aborted) return;
          const nowMs = Date.now();
          if (checked < total && nowMs - lastPairingProgressPersistAt < 500) return;
          lastPairingProgressPersistAt = nowMs;
          void this.persistState({
            mode: 'pairing',
            phase: 'scanning_subnet',
            startedAt,
            updatedAt: nowMs,
            pass,
            checkedCount: checked,
            totalCandidates: total,
            statusText: `Scanning network… (${checked}/${total})`,
            tokenExpiresAt: qrSession.expiresAt,
            boosted: this.meta.boosted,
            diagnosticIp: this.meta.diagnosticIp,
            steps: [],
          });
        },
      });

      if (controller.signal.aborted) return;

      if (scan.winner) {
        await this.finishPairingSuccess(scan.winner, qrSession);
        return;
      }

      if (scan.diagnostic) {
        await this.persistDiagnosticLock(scan.diagnostic, qrSession, startedAt, pass, scan.checked, candidates.length);
        if (!controller.signal.aborted && Date.now() < qrSession.expiresAt) {
          this.scheduleNextPairingPass(PRELOCK_POLL_INTERVAL_MS);
        }
        return;
      }

      this.meta.diagnosticIp = undefined;
      this.meta.diagnosticNotPaired = false;
      this.meta.diagnosticMisses = 0;

      const elapsedSec = Math.floor((Date.now() - startedAt) / 1000);
      const guidance = elapsedSec >= 45
        ? 'Still searching. Type the phone Pair Code below for instant link.'
        : elapsedSec >= 15
          ? 'Still searching… keep Sync with Desktop open or enter Pair Code below.'
          : `Waiting for QR scan… (pass ${pass} complete)`;

      await this.persistState({
        mode: 'pairing',
        phase: 'waiting_next_pass',
        startedAt,
        updatedAt: Date.now(),
        pass,
        checkedCount: scan.checked,
        totalCandidates: candidates.length,
        statusText: guidance,
        tokenExpiresAt: qrSession.expiresAt,
        boosted: this.meta.boosted,
        steps: [],
      });

      // Schedule next pass while SW stays awake; tighten backoff before yielding to alarm.
      if (!controller.signal.aborted && Date.now() < qrSession.expiresAt) {
        const elapsedMs = Date.now() - startedAt;
        if (elapsedMs < 90_000 || this.meta.boosted) {
          const baseDelayMs = pass === 1 ? 1_500 : pass === 2 ? 3_000 : 6_000;
          const delayMs = this.meta.boosted ? Math.min(baseDelayMs, 1_500) : baseDelayMs;
          this.scheduleNextPairingPass(delayMs);
        }
      }
    } finally {
      if (this.activeController === controller) {
        this.activeController = null;
      }
      this.passInFlight = false;
    }
  }

  private async finishPairingSuccess(winner: ProbeResult, qrSession: PendingQrSession): Promise<void> {
    this.clearTimersAndAbort();
    await this.clearDiscoveryAlarm();
    await this.clearQrSession();
    this.meta = {
      localIpHints: [],
      diagnosticNotPaired: false,
      diagnosticMisses: 0,
      boosted: false,
      startedAt: 0,
      pass: 0,
    };

    await this.deps.onPairingFound(winner, qrSession.token);

    await this.persistState({
      mode: 'pairing',
      phase: 'found',
      startedAt: this.state.startedAt || Date.now(),
      updatedAt: Date.now(),
      pass: this.state.pass,
      checkedCount: this.state.checkedCount,
      totalCandidates: this.state.totalCandidates,
      statusText: `Connected to ${winner.deviceName || winner.ip}`,
      foundIp: winner.ip,
      foundPort: winner.port,
      foundDevice: winner.deviceName || 'Phone',
      foundLatencyMs: winner.latencyMs,
      diagnosticKind: winner.clockSkewSec ? 'clock_skew' : undefined,
      detailText: winner.clockSkewSec
        ? `Compensated ${Math.abs(winner.clockSkewSec)}s clock difference with phone`
        : undefined,
      steps: [],
    });
  }

  async startRebuildConnection(options?: { localIpHints?: unknown }): Promise<DiscoverySessionState> {
    await this.ensureLoaded();
    const pairing = await this.deps.getPairing();
    if (!pairing || !pairing.authToken) {
      const failed: DiscoverySessionState = {
        ...makeIdleState(),
        mode: 'rebuild',
        phase: 'failed',
        statusText: 'Not paired with any phone',
      };
      await this.persistState(failed);
      return failed;
    }

    this.clearTimersAndAbort();
    await this.clearDiscoveryAlarm();
    this.passInFlight = false;
    this.meta.localIpHints = sanitizeLocalIpHints(options?.localIpHints);
    this.meta.startedAt = Date.now();
    this.meta.pass = 1;

    const controller = new AbortController();
    this.activeController = controller;
    this.passInFlight = true;

    void this.runRebuildFlow(pairing, controller);
    return this.getState();
  }

  private async runRebuildFlow(pairing: PairingInfo, controller: AbortController): Promise<void> {
    const port = pairing.phonePort || SERVER_PORT;
    const token = pairing.authToken;
    const startedAt = Date.now();

    const steps: DiscoveryStep[] = [
      { id: 'history', label: 'Checking saved & history addresses…', state: 'active' },
      { id: 'mdns_hotspot', label: 'Trying mDNS (tempo-phone.local) & hotspot gateways…', state: 'pending' },
      { id: 'primary_subnet', label: 'Scanning local network subnets…', state: 'pending' },
    ];

    const emitRebuild = async (
      phase: DiscoveryPhase,
      statusText: string,
      extra?: Partial<DiscoverySessionState>,
    ) => {
      await this.persistState({
        mode: 'rebuild',
        phase,
        startedAt,
        updatedAt: Date.now(),
        pass: 1,
        checkedCount: extra?.checkedCount ?? 0,
        totalCandidates: extra?.totalCandidates ?? 0,
        statusText,
        steps: steps.map(s => ({ ...s })),
        ...extra,
      });
    };

    try {
      await emitRebuild('probing_fast', 'Searching for your phone…');

      const history = await this.deps.getConnectionHistory().catch(() => [] as ConnectionHistoryEntry[]);
      const fastTargets: Array<{ ip: string; port: number }> = [];
      const seenHosts = new Set<string>();
      const pushTarget = (ip: string | undefined, p: number) => {
        if (!ip) return;
        const key = `${ip}:${p}`;
        if (seenHosts.has(key)) return;
        seenHosts.add(key);
        fastTargets.push({ ip, port: p });
      };

      pushTarget(pairing.phoneIp, port);
      for (const h of history.slice(0, 5)) {
        pushTarget(h.ip, h.port || port);
      }

      // Step 1: Stored + History
      const step1Result = await probeHostsConcurrently(
        fastTargets,
        token,
        DEFAULT_FAST_PROBE_TIMEOUT_MS,
        controller.signal,
      );
      let diagnostic: ProbeResult | null = step1Result.diagnostic;

      if (controller.signal.aborted) return;

      if (step1Result.winner) {
        steps[0] = { id: 'history', label: `Found at ${step1Result.winner.ip} (${step1Result.winner.latencyMs}ms)`, state: 'success' };
        steps[1].state = 'pending';
        steps[2].state = 'pending';
        await this.finishRebuildSuccess(step1Result.winner, steps, startedAt);
        return;
      }

      steps[0] = { id: 'history', label: 'Saved addresses: unreachable', state: 'failed' };
      steps[1] = { id: 'mdns_hotspot', label: 'Trying mDNS (tempo-phone.local) & hotspot gateways…', state: 'active' };
      await emitRebuild('probing_fast', 'Trying mDNS & hotspot gateways…');

      // Step 2: mDNS + Hotspot gateways in parallel
      const step2Targets = [MDNS_HOSTNAME, ...HOTSPOT_GATEWAY_IPS]
        .filter(h => !seenHosts.has(`${h}:${port}`))
        .map(ip => ({ ip, port }));
      const step2Result = await probeHostsConcurrently(
        step2Targets,
        token,
        DEFAULT_FAST_PROBE_TIMEOUT_MS,
        controller.signal,
      );
      if (!diagnostic) diagnostic = step2Result.diagnostic;

      if (controller.signal.aborted) return;

      if (step2Result.winner) {
        steps[1] = {
          id: 'mdns_hotspot',
          label: step2Result.winner.ip === MDNS_HOSTNAME
            ? 'Found via mDNS — tempo-phone.local'
            : `Found at hotspot gateway ${step2Result.winner.ip}`,
          state: 'success',
        };
        await this.finishRebuildSuccess(step2Result.winner, steps, startedAt);
        return;
      }

      steps[1] = { id: 'mdns_hotspot', label: 'mDNS & hotspot gateways: not found', state: 'failed' };

      // Step 3: Primary + Fallback subnets
      const historyIps = history.map(h => h.ip);
      const { primary, fallback } = buildOrderedSubnets({
        localIpHints: this.meta.localIpHints,
        storedIp: pairing.phoneIp,
        historyIps,
        includeFallbacks: true,
      });

      const subnetsToScan = primary.length > 0 ? [...primary, ...fallback.slice(0, 4)] : fallback.slice(0, 8);
      const exclude = new Set<string>([
        ...this.meta.localIpHints,
        ...fastTargets.map(t => t.ip),
        ...HOTSPOT_GATEWAY_IPS,
      ]);

      const candidates: string[] = [];
      for (const subnet of subnetsToScan) {
        const localOnSubnet = this.meta.localIpHints.find(ip => getPrivateIpv4Subnet(ip) === subnet);
        const nearOctet = localOnSubnet ? Number(localOnSubnet.split('.')[3]) : undefined;
        candidates.push(
          ...buildPrioritySubnetHosts(subnet, { excludeIps: exclude, nearHostOctet: nearOctet }),
        );
      }

      steps[2] = {
        id: 'primary_subnet',
        label: `Scanning ${candidates.length} addresses across ${subnetsToScan.length} subnet(s)…`,
        state: 'active',
      };
      await emitRebuild('scanning_subnet', 'Scanning local network…', {
        checkedCount: 0,
        totalCandidates: candidates.length,
      });

      let lastRebuildProgressPersistAt = 0;
      const scan = await scanCandidates(candidates, token, {
        port,
        concurrency: DEFAULT_SCAN_CONCURRENCY,
        timeoutMs: DEFAULT_SCAN_TIMEOUT_MS,
        signal: controller.signal,
        onProgress: (checked, total) => {
          if (controller.signal.aborted) return;
          const nowMs = Date.now();
          if (checked < total && nowMs - lastRebuildProgressPersistAt < 500) return;
          lastRebuildProgressPersistAt = nowMs;
          steps[2] = {
            id: 'primary_subnet',
            label: `Scanning… ${checked}/${total} checked`,
            state: 'active',
          };
          void emitRebuild('scanning_subnet', `Scanning network… (${checked}/${total})`, {
            checkedCount: checked,
            totalCandidates: total,
          });
        },
      });

      if (controller.signal.aborted) return;

      if (scan.winner) {
        steps[2] = {
          id: 'primary_subnet',
          label: `Found at ${scan.winner.ip} (checked ${scan.checked}/${candidates.length})`,
          state: 'success',
        };
        await this.finishRebuildSuccess(scan.winner, steps, startedAt);
        return;
      }

      const finalDiag = diagnostic ?? scan.diagnostic;
      if (finalDiag) {
        const isAuth = finalDiag.outcome === 'auth_mismatch';
        steps[2] = {
          id: 'primary_subnet',
          label: isAuth
            ? `Found phone at ${finalDiag.ip} — auth token rejected`
            : `Found phone at ${finalDiag.ip} — battery critically low`,
          state: 'warning',
        };
        await emitRebuild(
          isAuth ? 'auth_mismatch' : 'battery_critical',
          isAuth ? 'Token mismatch — re-pair with a fresh QR code' : 'Phone battery critically low (<= 20%)',
          {
            checkedCount: scan.checked,
            totalCandidates: candidates.length,
            diagnosticKind: isAuth ? 'auth_mismatch' : 'battery_critical',
            diagnosticIp: finalDiag.ip,
            detailText: isAuth
              ? `Phone at ${finalDiag.ip} rejected the saved token. Unpair and scan a new QR code.`
              : `Phone at ${finalDiag.ip} paused sync due to low battery. Charge above 20% and retry.`,
          },
        );
        return;
      }

      steps[2] = {
        id: 'primary_subnet',
        label: `Scan complete (${scan.checked} checked) — phone not found`,
        state: 'failed',
      };
      await emitRebuild('failed', 'Phone not found on this network', {
        checkedCount: scan.checked,
        totalCandidates: candidates.length,
        diagnosticKind: 'not_found',
        detailText: 'Make sure Tempo is open on the same WiFi or hotspot, then try again.',
      });
    } finally {
      if (this.activeController === controller) {
        this.activeController = null;
      }
      this.passInFlight = false;
    }
  }

  private async finishRebuildSuccess(
    winner: ProbeResult,
    steps: DiscoveryStep[],
    startedAt: number,
  ): Promise<void> {
    this.clearTimersAndAbort();
    await this.deps.onRebuildFound(winner);
    await this.persistState({
      mode: 'rebuild',
      phase: 'found',
      startedAt,
      updatedAt: Date.now(),
      pass: 1,
      checkedCount: this.state.checkedCount,
      totalCandidates: this.state.totalCandidates,
      statusText: `Reconnected — ${winner.ip}:${winner.port}`,
      foundIp: winner.ip,
      foundPort: winner.port,
      foundDevice: winner.deviceName || 'Phone',
      foundLatencyMs: winner.latencyMs,
      diagnosticKind: winner.clockSkewSec ? 'clock_skew' : undefined,
      detailText: winner.clockSkewSec
        ? `Compensated ${Math.abs(winner.clockSkewSec)}s clock difference with phone`
        : undefined,
      steps: steps.map(s => ({ ...s })),
    });
  }

  async handleAlarm(alarmName: string): Promise<void> {
    if (alarmName !== PAIRING_DISCOVERY_ALARM_NAME) return;
    await this.ensureLoaded();

    if (await this.deps.getPairing()) {
      await this.stop('idle');
      return;
    }

    const qrSession = await this.getPendingQrSession();
    if (!qrSession) {
      await this.stop('idle');
      return;
    }

    if (this.state.mode !== 'pairing' || this.state.phase === 'cancelled') {
      await this.clearDiscoveryAlarm();
      return;
    }

    if (!this.passInFlight) {
      await this.runPairingPass(qrSession);
    }
  }

  async onNetworkChanged(): Promise<void> {
    await this.ensureLoaded();
    if (this.state.mode !== 'pairing' || this.state.phase === 'cancelled' || this.state.phase === 'found') {
      return;
    }
    if (await this.deps.getPairing()) {
      await this.stop('idle');
      return;
    }
    const qrSession = await this.getPendingQrSession();
    if (!qrSession) return;

    if (!this.passInFlight) {
      if (this.nextPassTimer) {
        clearTimeout(this.nextPassTimer);
        this.nextPassTimer = null;
      }
      await this.runPairingPass(qrSession);
    }
  }
}
