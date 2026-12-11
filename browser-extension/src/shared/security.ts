/**
 * HMAC-SHA256 request signing and AES-256-GCM body encryption
 * for communication with the Tempo Android app.
 */

export interface TempoHeaders extends Record<string, string> {
  'Authorization': string;
  'X-Tempo-Signature': string;
  'X-Tempo-Timestamp': string;
  'X-Tempo-Nonce': string;
}

// Session-scoped clock skew compensation (seconds added to local epoch)
const MAX_CLOCK_OFFSET_SEC = 86_400;
const CLOCK_OFFSET_STORAGE_KEY = 'tempoClockOffsetSec';
let _clockOffsetSec = 0;

export function setClockOffsetSec(offsetSec: number): void {
  if (!Number.isFinite(offsetSec)) return;
  const rounded = Math.round(offsetSec);
  _clockOffsetSec = Math.max(-MAX_CLOCK_OFFSET_SEC, Math.min(MAX_CLOCK_OFFSET_SEC, rounded));
  try {
    void chrome?.storage?.session?.set({ [CLOCK_OFFSET_STORAGE_KEY]: _clockOffsetSec });
  } catch { /* session storage unavailable */ }
}

export function getClockOffsetSec(): number {
  return _clockOffsetSec;
}

export function resetClockOffset(): void {
  _clockOffsetSec = 0;
  try {
    void chrome?.storage?.session?.remove(CLOCK_OFFSET_STORAGE_KEY);
  } catch { /* session storage unavailable */ }
}

export async function restoreClockOffset(): Promise<void> {
  try {
    const data = await chrome?.storage?.session?.get(CLOCK_OFFSET_STORAGE_KEY);
    const saved = data?.[CLOCK_OFFSET_STORAGE_KEY];
    if (typeof saved === 'number' && Number.isFinite(saved)) {
      _clockOffsetSec = Math.max(-MAX_CLOCK_OFFSET_SEC, Math.min(MAX_CLOCK_OFFSET_SEC, Math.round(saved)));
    }
  } catch { /* session storage unavailable */ }
}

export function parseHttpDateToEpochSec(dateHeader: string | null): number | null {
  if (!dateHeader) return null;
  const ms = Date.parse(dateHeader);
  if (!Number.isNaN(ms) && ms > 0) return Math.floor(ms / 1000);
  // Handle duplicate comma-joined Date headers (e.g. "Sun, 06 Dec 2026 14:00:00 GMT, Sun, ...")
  const firstMatch = /([A-Za-z]{3},\s+\d{1,2}\s+[A-Za-z]{3}\s+\d{4}\s+\d{2}:\d{2}:\d{2}\s+GMT)/i.exec(dateHeader);
  if (firstMatch) {
    const parsed = Date.parse(firstMatch[1]);
    if (!Number.isNaN(parsed) && parsed > 0) return Math.floor(parsed / 1000);
  }
  return null;
}

// CryptoKey cache — avoids re-importing for every request in hot paths (LRU-bounded)
const MAX_KEY_CACHE_SIZE = 4;
const _keyCache = new Map<string, CryptoKey>();
const _textEncoder = new TextEncoder();
const _textDecoder = new TextDecoder();

function setLruCache<K, V>(cache: Map<K, V>, key: K, value: V): void {
  if (cache.has(key)) cache.delete(key);
  cache.set(key, value);
  while (cache.size > MAX_KEY_CACHE_SIZE) {
    const oldest = cache.keys().next().value;
    if (oldest === undefined) break;
    cache.delete(oldest);
  }
}

export function clearKeyCaches(): void {
  _keyCache.clear();
  _aesKeyCache.clear();
}

// Pre-computed hex lookup table — avoids .toString(16).padStart(2,'0') per byte
const _hexTable: string[] = new Array(256);
for (let i = 0; i < 256; i++) {
  _hexTable[i] = i.toString(16).padStart(2, '0');
}

async function importHmacKey(token: string): Promise<CryptoKey> {
  const cached = _keyCache.get(token);
  if (cached) {
    _keyCache.delete(token);
    _keyCache.set(token, cached);
    return cached;
  }

  const key = await crypto.subtle.importKey(
    'raw',
    _textEncoder.encode(token),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  setLruCache(_keyCache, token, key);
  return key;
}

export async function signRequest(token: string, body = '{}'): Promise<TempoHeaders> {
  const timestamp = Math.floor(Date.now() / 1000) + _clockOffsetSec;
  const nonce     = crypto.randomUUID();

  const signedMessage = body + '\n' + timestamp + '\n' + nonce;

  const key = await importHmacKey(token);
  const raw = await crypto.subtle.sign('HMAC', key, _textEncoder.encode(signedMessage));
  const bytes = new Uint8Array(raw);
  let signature = '';
  for (let i = 0; i < bytes.length; i++) {
    signature += _hexTable[bytes[i]];
  }

  return {
    'Authorization':     `Bearer ${token}`,
    'X-Tempo-Signature': signature,
    'X-Tempo-Timestamp': String(timestamp),
    'X-Tempo-Nonce':     nonce,
  };
}

/**
 * Build a full fetch headers object for a JSON request.
 * Includes Content-Type along with the security headers.
 */
export async function buildJsonHeaders(
  token: string,
  body = '{}'
): Promise<Record<string, string>> {
  return {
    'Content-Type': 'application/json',
    ...(await signRequest(token, body)),
  };
}

/**
 * Sign a WebSocket message payload and return the signature envelope.
 * Signing format: HMAC-SHA256(token, JSON.stringify(payload) + "\n" + ts)
 */
export async function signWsMessage(token: string, payload: unknown): Promise<{ sig: string; ts: number }> {
  const ts = Math.floor(Date.now() / 1000) + _clockOffsetSec;
  const message = JSON.stringify(payload) + '\n' + ts;
  const key = await importHmacKey(token);
  const raw = await crypto.subtle.sign('HMAC', key, _textEncoder.encode(message));
  const bytes = new Uint8Array(raw);
  let sig = '';
  for (let i = 0; i < bytes.length; i++) {
    sig += _hexTable[bytes[i]];
  }
  return { sig, ts };
}

/**
 * Verify a signed WebSocket message.
 * Returns true if the signature is valid and the message is within ±120s of current time.
 */
export async function verifyWsMessage(token: string, payload: unknown, sig: string, ts: number): Promise<boolean> {
  if (typeof sig !== 'string' || sig.length !== 64) return false;
  if (typeof ts !== 'number' || ts <= 0) return false;

  const now = Math.floor(Date.now() / 1000) + _clockOffsetSec;
  if (Math.abs(now - ts) > 120) return false;

  const expected = await computeWsSignature(token, payload, ts);
  return constantTimeEqual(sig, expected);
}

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let result = 0;
  for (let i = 0; i < a.length; i++) {
    result |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return result === 0;
}

async function computeWsSignature(token: string, payload: unknown, ts: number): Promise<string> {
  const message = JSON.stringify(payload) + '\n' + ts;
  const key = await importHmacKey(token);
  const raw = await crypto.subtle.sign('HMAC', key, _textEncoder.encode(message));
  const bytes = new Uint8Array(raw);
  let sig = '';
  for (let i = 0; i < bytes.length; i++) {
    sig += _hexTable[bytes[i]];
  }
  return sig;
}

/**
 * Validate the shape of a ping response from the phone.
 * Returns the device name if valid, null if the response is suspicious.
 */
export function validatePingResponse(data: unknown): string | null {
  if (!data || typeof data !== 'object') return null;
  const d = data as Record<string, unknown>;

  if (!('device_name' in d) && !('ok' in d) && !('status' in d)) return null;

  const name = d.device_name;
  if (name !== undefined && typeof name !== 'string') return null;

  if ('ok' in d && typeof d.ok !== 'boolean' && typeof d.ok !== 'number') return null;
  if ('status' in d && typeof d.status !== 'string') return null;

  return typeof name === 'string' && name.length > 0 ? name : null;
}

/**
 * Check if a stored pairing token is approaching expiry (30 days).
 * Returns days since pairing, or null if pairedAt is not set.
 */
export function pairingAgeDays(pairedAt: string | null | undefined): number | null {
  if (!pairedAt) return null;
  const ms = Date.now() - new Date(pairedAt).getTime();
  return Math.floor(ms / (1000 * 60 * 60 * 24));
}

// AES-256-GCM Body Encryption
//
// Key = HMAC-SHA256("tempo-body-encrypt-v1", token)
// IV  = 12 random bytes
// Body = base64url(IV || AES-256-GCM(gzip(plaintext), key, IV))

const _aesKeyCache = new Map<string, CryptoKey>();

async function deriveEncryptionKey(token: string): Promise<CryptoKey> {
  const cached = _aesKeyCache.get(token);
  if (cached) {
    _aesKeyCache.delete(token);
    _aesKeyCache.set(token, cached);
    return cached;
  }

  const hmacKey = await crypto.subtle.importKey(
    'raw',
    _textEncoder.encode('tempo-body-encrypt-v1'),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const rawKey = await crypto.subtle.sign('HMAC', hmacKey, _textEncoder.encode(token));

  const aesKey = await crypto.subtle.importKey(
    'raw',
    rawKey,
    { name: 'AES-GCM' },
    false,
    ['encrypt', 'decrypt']
  );
  setLruCache(_aesKeyCache, token, aesKey);
  return aesKey;
}

async function gzipCompress(data: Uint8Array): Promise<Uint8Array> {
  const stream = new Blob([data as BlobPart])
    .stream()
    .pipeThrough(new CompressionStream('gzip'));
  const compressed = await new Response(stream).arrayBuffer();
  return new Uint8Array(compressed);
}

async function gzipDecompress(data: Uint8Array): Promise<Uint8Array> {
  const stream = new Blob([data as BlobPart])
    .stream()
    .pipeThrough(new DecompressionStream('gzip'));
  const decompressed = await new Response(stream).arrayBuffer();
  return new Uint8Array(decompressed);
}

function bytesToBase64Url(bytes: Uint8Array): string {
  const CHUNK_SIZE = 8192;
  const chunks: string[] = [];
  for (let i = 0; i < bytes.length; i += CHUNK_SIZE) {
    const end = Math.min(i + CHUNK_SIZE, bytes.length);
    let chunk = '';
    for (let j = i; j < end; j++) {
      chunk += String.fromCharCode(bytes[j]);
    }
    chunks.push(chunk);
  }
  return btoa(chunks.join('')).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function base64UrlToBytes(str: string): Uint8Array {
  const base64 = str.replace(/-/g, '+').replace(/_/g, '/');
  const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

export async function encryptBody(plaintext: string, token: string): Promise<string> {
  const key = await deriveEncryptionKey(token);
  const iv = crypto.getRandomValues(new Uint8Array(12));

  const compressed = await gzipCompress(_textEncoder.encode(plaintext));
  const ciphertext = await crypto.subtle.encrypt(
    { name: 'AES-GCM', iv },
    key,
    compressed as BufferSource
  );

  const ciphertextBytes = new Uint8Array(ciphertext);
  const combined = new Uint8Array(iv.length + ciphertextBytes.length);
  combined.set(iv, 0);
  combined.set(ciphertextBytes, iv.length);

  return bytesToBase64Url(combined);
}

export async function decryptBody(encryptedB64: string, token: string): Promise<string> {
  const key = await deriveEncryptionKey(token);
  const combined = base64UrlToBytes(encryptedB64);

  if (combined.length < 13) throw new Error('ciphertext too short');

  const iv = combined.subarray(0, 12);
  const ciphertext = combined.subarray(12);

  const compressed = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: iv as BufferSource },
    key,
    ciphertext as BufferSource
  );

  const decompressed = await gzipDecompress(new Uint8Array(compressed));
  return _textDecoder.decode(decompressed);
}

// ECDH P-256 + HKDF-SHA256 (v3 pairing — matches Android EcdhKeyExchange.kt)
const ECDH_HKDF_SALT = 'tempo-ecdh-salt-v1';
const ECDH_HKDF_INFO = 'tempo-sync-auth-v3';

export async function generateEcdhKeyPair(): Promise<CryptoKeyPair> {
  return crypto.subtle.generateKey(
    { name: 'ECDH', namedCurve: 'P-256' },
    true,
    ['deriveBits'],
  );
}

export async function exportPublicKeySec1Base64Url(publicKey: CryptoKey): Promise<string> {
  const raw = await crypto.subtle.exportKey('raw', publicKey);
  return bytesToBase64Url(new Uint8Array(raw));
}

export async function importPublicKeySec1Base64Url(b64: string): Promise<CryptoKey> {
  const bytes = base64UrlToBytes(b64);
  if (bytes.length !== 65 || bytes[0] !== 0x04) {
    throw new Error('Invalid SEC1 P-256 public key');
  }
  return crypto.subtle.importKey(
    'raw',
    bytes as BufferSource,
    { name: 'ECDH', namedCurve: 'P-256' },
    true,
    [],
  );
}

export async function deriveEcdhAuthToken(
  privateKey: CryptoKey,
  remotePublicKeyB64: string,
): Promise<string> {
  const remotePub = await importPublicKeySec1Base64Url(remotePublicKeyB64);
  const sharedSecret = await crypto.subtle.deriveBits(
    { name: 'ECDH', public: remotePub },
    privateKey,
    256,
  );
  const hkdfKey = await crypto.subtle.importKey('raw', sharedSecret, 'HKDF', false, ['deriveBits']);
  const okm = await crypto.subtle.deriveBits(
    {
      name: 'HKDF',
      hash: 'SHA-256',
      salt: _textEncoder.encode(ECDH_HKDF_SALT),
      info: _textEncoder.encode(ECDH_HKDF_INFO),
    },
    hkdfKey,
    256,
  );
  const outBytes = new Uint8Array(okm);
  let hex = '';
  for (let i = 0; i < outBytes.length; i++) {
    hex += _hexTable[outBytes[i]];
  }
  return hex;
}
