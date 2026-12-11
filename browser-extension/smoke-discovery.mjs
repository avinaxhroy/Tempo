// Smoke test for smart discovery, probing, clock-skew compensation, and background controller.
import * as esbuild from 'esbuild';
import { mkdtempSync, readFileSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const sessionStore = new Map();
const localStore = new Map();
const createdAlarms = [];
const clearedAlarms = [];

globalThis.chrome = {
  alarms: {
    async get(name) {
      return createdAlarms.find(a => a.name === name);
    },
    create(name, info) {
      createdAlarms.push({ name, info });
    },
    async clear(name) {
      clearedAlarms.push(name);
      const idx = createdAlarms.findIndex(a => a.name === name);
      if (idx !== -1) createdAlarms.splice(idx, 1);
      return true;
    },
  },
  storage: {
    session: {
      async get(keys) {
        const list = Array.isArray(keys) ? keys : [keys];
        const out = {};
        for (const k of list) {
          if (sessionStore.has(k)) out[k] = sessionStore.get(k);
        }
        return out;
      },
      async set(obj) {
        for (const [k, v] of Object.entries(obj)) sessionStore.set(k, v);
      },
      async remove(keys) {
        const list = Array.isArray(keys) ? keys : [keys];
        for (const k of list) sessionStore.delete(k);
      },
    },
    local: {
      async get(keys) {
        const list = Array.isArray(keys) ? keys : [keys];
        const out = {};
        for (const k of list) {
          if (localStore.has(k)) out[k] = localStore.get(k);
        }
        return out;
      },
      async set(obj) {
        for (const [k, v] of Object.entries(obj)) localStore.set(k, v);
      },
      async remove(keys) {
        const list = Array.isArray(keys) ? keys : [keys];
        for (const k of list) localStore.delete(k);
      },
    },
  },
};

let fetchImpl = async () => {
  throw new Error('ECONNREFUSED');
};

globalThis.fetch = async (url, init) => {
  return fetchImpl(url, init);
};

const dir = mkdtempSync(join(tmpdir(), 'tempo-discovery-'));
const discoveryOut = join(dir, 'discovery.mjs');
const securityOut = join(dir, 'security.mjs');
const subnetProbeOut = join(dir, 'subnet-probe.mjs');

await Promise.all([
  esbuild.build({
    entryPoints: ['src/background/discovery.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: discoveryOut,
    logLevel: 'silent',
  }),
  esbuild.build({
    entryPoints: ['src/shared/security.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: securityOut,
    logLevel: 'silent',
  }),
  esbuild.build({
    entryPoints: ['src/background/subnet-probe.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: subnetProbeOut,
    logLevel: 'silent',
  }),
]);

const disc = await import(pathToFileURL(discoveryOut).href);
const sec = await import(pathToFileURL(securityOut).href);
const probeMod = await import(pathToFileURL(subnetProbeOut).href);

const {
  parsePhoneAddress,
  parseQuickConnectCode,
  connectViaQuickCode,
  encodeShortPairCode,
  decodeShortPairCode,
  detectActiveSubnetsViaGatewayProbe,
  buildPrioritySubnetHosts,
  buildSubnetSniperCandidates,
  buildOrderedSubnets,
  probePhoneEndpoint,
  scanCandidates,
  DiscoveryController,
  PAIRING_DISCOVERY_ALARM_NAME,
  HOTSPOT_GATEWAY_IPS,
  getPrivateIpv4Subnet,
  hostOriginPattern,
} = disc;

let pass = 0;
let fail = 0;
function check(name, cond, detail = '') {
  if (cond) {
    pass++;
    console.log(`  ✓ ${name}`);
  } else {
    fail++;
    console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`);
  }
}

function makeHeaders(map = {}) {
  const lowered = new Map(Object.entries(map).map(([k, v]) => [k.toLowerCase(), v]));
  return {
    get(key) {
      return lowered.get(String(key).toLowerCase()) ?? null;
    },
  };
}

function resetEnv() {
  sessionStore.clear();
  localStore.clear();
  createdAlarms.length = 0;
  clearedAlarms.length = 0;
  sec.resetClockOffset();
}

console.log('\n[1] parsePhoneAddress validation');
{
  check('bare IPv4', JSON.stringify(parsePhoneAddress('192.168.1.42')) === '{"ip":"192.168.1.42","port":8765}');
  check('IPv4 with port', JSON.stringify(parsePhoneAddress('192.168.1.42:9001')) === '{"ip":"192.168.1.42","port":9001}');
  check('http:// URL with trailing slash', JSON.stringify(parsePhoneAddress('http://10.0.0.12:8765/')) === '{"ip":"10.0.0.12","port":8765}');
  check('mDNS hostname', JSON.stringify(parsePhoneAddress('tempo-phone.local')) === '{"ip":"tempo-phone.local","port":8765}');
  check('rejects https', parsePhoneAddress('https://192.168.1.42:8765') === null);
  check('rejects bad octet', parsePhoneAddress('192.168.1.256') === null);
  check('rejects port > 65535', parsePhoneAddress('192.168.1.42:70000') === null);
  check('rejects @ userinfo', parsePhoneAddress('user@192.168.1.42') === null);
  check('rejects path injection', parsePhoneAddress('192.168.1.42/api') === null);
}

console.log('\n[2] buildPrioritySubnetHosts & buildOrderedSubnets');
{
  const hosts = buildPrioritySubnetHosts('192.168.1', {
    excludeIps: new Set(['192.168.1.50']),
    nearHostOctet: 50,
  });
  check('never emits .0 or .255', !hosts.includes('192.168.1.0') && !hosts.includes('192.168.1.255'));
  check('excludes local host IP', !hosts.includes('192.168.1.50'));
  check('exactly 253 unique hosts when 1 excluded', hosts.length === 253 && new Set(hosts).size === 253, `len=${hosts.length}`);
  check('hotspot gateway .1 and USB .129 come first', hosts[0] === '192.168.1.1' && hosts[1] === '192.168.1.129');
  check('neighbors nearHostOctet follow .1 and .129', hosts[2] === '192.168.1.51' && hosts[3] === '192.168.1.49');
  check('DHCP 100..200 precedes 2..34', hosts.indexOf('192.168.1.100') < hosts.indexOf('192.168.1.2'));

  const ordered = buildOrderedSubnets({
    localIpHints: ['192.168.29.10'],
    storedIp: '192.168.1.44',
    historyIps: ['192.168.29.8', '10.0.0.5'],
    includeFallbacks: true,
  });
  check('primary order hints -> stored -> history deduped', JSON.stringify(ordered.primary) === '["192.168.29","192.168.1","10.0.0"]');
  check('fallbacks exclude primary subnets', !ordered.fallback.includes('192.168.29') && !ordered.fallback.includes('192.168.1'));
}

console.log('\n[3] probePhoneEndpoint outcome classification & clock-skew retry');
{
  resetEnv();
  const token = '0123456789abcdef0123456789abcdef';

  fetchImpl = async () => ({
    ok: true,
    status: 200,
    headers: makeHeaders(),
    async json() {
      return {
        ok: true,
        device_name: 'Pixel 9',
        ws: true,
        protocol_version: 2,
        addresses: ['192.168.1.42', '192.168.187.1', '192.168.42.129'],
        server_time: 1_765_000_000,
        battery_level: 85,
        battery_critical: false,
      };
    },
  });
  const okRes = await probePhoneEndpoint('192.168.1.42', 8765, token);
  check(
    '200 ok extracts enriched addresses, ws, battery, server_time',
    okRes.outcome === 'ok' &&
      okRes.deviceName === 'Pixel 9' &&
      okRes.wsSupported === true &&
      okRes.protocolVersion === 2 &&
      okRes.addresses?.length === 3 &&
      okRes.batteryLevel === 85 &&
      okRes.batteryCritical === false &&
      okRes.serverTimeSec === 1_765_000_000,
  );

  fetchImpl = async () => ({
    ok: false,
    status: 401,
    headers: makeHeaders(),
    async text() { return '{"ok":false,"error":"invalid_token"}'; },
  });
  const authRes = await probePhoneEndpoint('192.168.1.42', 8765, token);
  check('401 classified as auth_mismatch', authRes.outcome === 'auth_mismatch');

  fetchImpl = async () => ({
    ok: false,
    status: 503,
    headers: makeHeaders(),
    async text() { return '{"ok":false,"error":"battery_critical"}'; },
  });
  const batRes = await probePhoneEndpoint('192.168.1.42', 8765, token);
  check('503 battery_critical classified', batRes.outcome === 'battery_critical');

  fetchImpl = async () => ({
    ok: false,
    status: 429,
    headers: makeHeaders({ 'Retry-After': '45' }),
    async text() { return '{"ok":false,"error":"rate_limited"}'; },
  });
  const rlRes = await probePhoneEndpoint('192.168.1.42', 8765, token);
  check('429 classified as rate_limited with Retry-After', rlRes.outcome === 'rate_limited' && rlRes.retryAfterMs === 45_000);

  // Clock-skew compensation: phone clock +180s ahead of PC
  let attempts = 0;
  fetchImpl = async (_url, init) => {
    attempts++;
    const ts = Number(init.headers['X-Tempo-Timestamp']);
    const phoneNow = Math.floor(Date.now() / 1000) + 180;
    const skew = Math.abs(phoneNow - ts);
    if (skew > 60) {
      return {
        ok: false,
        status: 401,
        headers: makeHeaders({ Date: new Date(phoneNow * 1000).toUTCString() }),
        async text() { return '{"ok":false,"error":"unauthorized"}'; },
      };
    }
    return {
      ok: true,
      status: 200,
      headers: makeHeaders({ Date: new Date(phoneNow * 1000).toUTCString() }),
      async json() { return { ok: true, device_name: 'Skewed Phone' }; },
    };
  };
  const skewRes = await probePhoneEndpoint('192.168.1.42', 8765, token);
  check('clock skew >45s auto-compensates and succeeds on retry', skewRes.outcome === 'ok' && attempts === 2 && Math.abs(skewRes.clockSkewSec - 180) <= 2);

  // Genuine bad token with clock skew must NOT leave stale offset or succeed
  sec.resetClockOffset();
  const skewedDate = new Date(Date.now() + 240_000).toUTCString();
  fetchImpl = async () => ({
    ok: false,
    status: 401,
    headers: makeHeaders({ Date: skewedDate }),
    async text() { return '{"ok":false,"error":"invalid_token"}'; },
  });
  const badSkewRes = await probePhoneEndpoint('192.168.1.42', 8765, token);
  check('genuine auth failure with skewed Date still returns auth_mismatch', badSkewRes.outcome === 'auth_mismatch');
}

console.log('\n[4] scanCandidates early-abort & diagnostic capture');
{
  resetEnv();
  let abortedObserved = false;
  const list = ['192.168.1.10', '192.168.1.11', '192.168.1.12', '192.168.1.13', '192.168.1.14'];
  fetchImpl = async (url, init) => {
    if (url.includes('.12:')) {
      return {
        ok: true,
        status: 200,
        headers: makeHeaders(),
        async json() { return { ok: true, device_name: 'Fast Phone' }; },
      };
    }
    if (init.signal.aborted) {
      abortedObserved = true;
      throw new Error('aborted');
    }
    return new Promise((_resolve, reject) => {
      init.signal.addEventListener('abort', () => {
        abortedObserved = true;
        reject(new Error('aborted'));
      }, { once: true });
    });
  };
  const scanRes = await scanCandidates(list, '0123456789abcdef0123456789abcdef', {
    concurrency: 5,
    timeoutMs: 2000,
  });
  check('scanCandidates returns winner immediately', scanRes.winner?.ip === '192.168.1.12');
  check('scanCandidates aborts remaining in-flight probes', abortedObserved === true);

  fetchImpl = async (url) => {
    if (url.includes('.13:')) {
      return {
        ok: false,
        status: 401,
        headers: makeHeaders(),
        async text() { return '{"ok":false,"error":"invalid_token"}'; },
      };
    }
    throw new Error('ECONNREFUSED');
  };
  const diagRes = await scanCandidates(list, '0123456789abcdef0123456789abcdef', {
    concurrency: 5,
    timeoutMs: 500,
  });
  check('scanCandidates captures auth_mismatch diagnostic', diagRes.winner === null && diagRes.diagnostic?.ip === '192.168.1.13');
}

console.log('\n[5] DiscoveryController background pairing, alarm wake, & rebuild');
{
  resetEnv();
  let pairing = null;
  const states = [];
  let phoneReady = false;

  fetchImpl = async (url) => {
    if (phoneReady && url.includes('192.168.1.88:8765/api/ping')) {
      return {
        ok: true,
        status: 200,
        headers: makeHeaders(),
        async json() { return { ok: true, device_name: 'Galaxy S25' }; },
      };
    }
    throw new Error('ECONNREFUSED');
  };

  const ctrl = new DiscoveryController({
    getPairing: async () => pairing,
    getConnectionHistory: async () => [],
    canRunNetwork: async () => true,
    onPairingFound: async (probe, token) => {
      pairing = {
        phoneIp: probe.ip,
        phonePort: probe.port,
        authToken: token,
        deviceName: probe.deviceName || 'Phone',
        pairedAt: new Date().toISOString(),
      };
    },
    onRebuildFound: async (probe) => {
      if (pairing) pairing = { ...pairing, phoneIp: probe.ip, phonePort: probe.port };
    },
    onStateChange: (s) => states.push(s),
  });

  const started = await ctrl.startPairingDiscovery({ localIpHints: ['192.168.1.50'] });
  check('created QR session token & armed alarm', started.qrSession.token.length === 64 && createdAlarms.some(a => a.name === PAIRING_DISCOVERY_ALARM_NAME));
  await new Promise(r => setTimeout(r, 80));
  check('first pass finished without pairing yet', pairing === null && states.some(s => s.phase === 'waiting_next_pass'));

  // Simulate popup closed + SW woken by chrome.alarms after phone scans QR
  phoneReady = true;
  await ctrl.handleAlarm(PAIRING_DISCOVERY_ALARM_NAME);
  check('alarm wake completed pairing in background', pairing !== null && pairing.phoneIp === '192.168.1.88' && pairing.deviceName === 'Galaxy S25');
  check('alarm cleared after pairing succeeded', !createdAlarms.some(a => a.name === PAIRING_DISCOVERY_ALARM_NAME));

  // Simulate phone IP changing on same subnet and running rebuild with empty WebRTC hints
  pairing = { ...pairing, phoneIp: '192.168.1.88' };
  fetchImpl = async (url) => {
    if (url.includes('192.168.1.120:8765/api/ping')) {
      return {
        ok: true,
        status: 200,
        headers: makeHeaders(),
        async json() { return { ok: true, device_name: 'Galaxy S25' }; },
      };
    }
    throw new Error('ECONNREFUSED');
  };

  await ctrl.startRebuildConnection({ localIpHints: [] });
  await new Promise(r => setTimeout(r, 120));
  check('rebuild found new IP using stored subnet without WebRTC hints', pairing.phoneIp === '192.168.1.120');
  await ctrl.stop('idle');
}

console.log('\n[6] Quick Connect code parsing, WebCrypto ECDH v3, and multi-IP race');
{
  resetEnv();
  const alice = await sec.generateEcdhKeyPair();
  const bob = await sec.generateEcdhKeyPair();
  const alicePub = await sec.exportPublicKeySec1Base64Url(alice.publicKey);
  const bobPub = await sec.exportPublicKeySec1Base64Url(bob.publicKey);
  const aliceSecret = await sec.deriveEcdhAuthToken(alice.privateKey, bobPub);
  const bobSecret = await sec.deriveEcdhAuthToken(bob.privateKey, alicePub);
  check('ECDH P-256 + HKDF derives identical 64-hex token on both sides', aliceSecret.length === 64 && aliceSecret === bobSecret);

  const b64UrlJson = (obj) =>
    Buffer.from(JSON.stringify(obj), 'utf8').toString('base64url');

  const v3Code = `tempo-v3:${b64UrlJson({
    v: 3,
    ips: ['192.168.1.42', '192.168.187.1', '192.168.42.129'],
    port: 8765,
    pub: bobPub,
    name: 'Pixel 9',
  })}`;
  const parsedV3 = parseQuickConnectCode(v3Code);
  check('parseQuickConnectCode parses tempo-v3 multi-IP payload', parsedV3?.v === 3 && parsedV3.ips.length === 3 && parsedV3.pub === bobPub);

  const v2Code = `tempo-v2:${b64UrlJson({
    v: 2,
    ips: ['192.168.1.42', '192.168.42.129'],
    port: 8765,
    token: '0123456789abcdef0123456789abcdef',
    name: 'Pixel 9',
  })}`;
  const parsedV2 = parseQuickConnectCode(v2Code);
  check('parseQuickConnectCode parses tempo-v2 payload', parsedV2?.v === 2 && parsedV2.ips.length === 2);
  check('parseQuickConnectCode rejects garbage', parseQuickConnectCode('tempo-v3:not-valid-base64!') === null);

  // Race across 3 IPs where Wi-Fi fails, Hotspot fails, USB tether (.129) wins!
  fetchImpl = async (url, init) => {
    if (url.includes('192.168.42.129:8765/api/pair/confirm')) {
      const body = JSON.parse(init.body);
      const derived = await sec.deriveEcdhAuthToken(bob.privateKey, body.client_pub_key);
      return {
        ok: true,
        status: 200,
        headers: makeHeaders(),
        async json() {
          return {
            ok: true,
            device_name: 'Pixel 9',
            ws: true,
            addresses: ['192.168.42.129', '192.168.187.1'],
            server_derived: derived,
          };
        },
      };
    }
    throw new Error('ECONNREFUSED');
  };
  const qcRes = await connectViaQuickCode(v3Code, 1000);
  check('connectViaQuickCode v3 pairs on winning USB tether IP', qcRes.ok === true && qcRes.ip === '192.168.42.129' && qcRes.token?.length === 64 && qcRes.addresses?.length === 2);
}

console.log('\n[7] CGNAT/USB hints, clock skew WS + JSON server_time, & duplicate Date header handling');
{
  resetEnv();
  check('HOTSPOT_GATEWAY_IPS includes USB RNDIS (.42.129) and ADB (127.0.0.1)', HOTSPOT_GATEWAY_IPS.includes('192.168.42.129') && HOTSPOT_GATEWAY_IPS.includes('127.0.0.1'));
  check('getPrivateIpv4Subnet supports CGNAT 100.64.0.0/10', getPrivateIpv4Subnet('100.64.12.34') === '100.64.12' && getPrivateIpv4Subnet('100.127.1.2') === '100.127.1');

  // Verify duplicate Date header parsing
  const dupDate = 'Sun, 06 Dec 2026 14:00:00 GMT, Sun, 06 Dec 2026 14:00:00 GMT';
  const parsedSec = sec.parseHttpDateToEpochSec(dupDate);
  check('parseHttpDateToEpochSec extracts first timestamp from duplicated Date header', typeof parsedSec === 'number' && parsedSec > 1_700_000_000);

  // Verify WS message timestamp validation respects clock offset
  const tok = '0123456789abcdef0123456789abcdef';
  sec.setClockOffsetSec(300);
  const wsPayload = { type: 'pong', ts: 1 };
  const signed = await sec.signWsMessage(tok, wsPayload);
  check('verifyWsMessage validates signed message with active +300s clock offset', await sec.verifyWsMessage(tok, wsPayload, signed.sig, signed.ts));
  sec.resetClockOffset();

  // Verify probePhoneEndpoint compensates clock skew via JSON server_time when Date header is missing
  const skewedNow = Math.floor(Date.now() / 1000) + 240;
  let pingAttempt = 0;
  fetchImpl = async () => {
    pingAttempt++;
    if (pingAttempt === 1) {
      return {
        ok: false,
        status: 401,
        headers: makeHeaders(),
        async text() { return JSON.stringify({ ok: false, error: 'unauthorized', server_time: skewedNow }); },
      };
    }
    return {
      ok: true,
      status: 200,
      headers: makeHeaders(),
      async json() { return { ok: true, device_name: 'SkewPhone', server_time: skewedNow }; },
    };
  };
  const skewRes = await probePhoneEndpoint('192.168.1.44', 8765, tok, { timeoutMs: 1000 });
  check('probePhoneEndpoint compensates clock skew from JSON server_time on 401', skewRes.outcome === 'ok' && Math.abs((skewRes.clockSkewSec ?? 0) - 240) <= 2);

  // Verify not_paired 401 does NOT retry as clock skew and reports auth_mismatch
  pingAttempt = 0;
  fetchImpl = async () => {
    pingAttempt++;
    return {
      ok: false,
      status: 401,
      headers: makeHeaders(),
      async text() { return JSON.stringify({ ok: false, error: 'not_paired', server_time: skewedNow }); },
    };
  };
  const notPairedRes = await probePhoneEndpoint('192.168.1.44', 8765, tok, { timeoutMs: 1000 });
  check('not_paired returns auth_mismatch without clock skew retry', notPairedRes.outcome === 'auth_mismatch' && pingAttempt === 1);
  sec.resetClockOffset();
}

console.log('\n[8] 2-IP subnet sniper, Chrome MV3 offscreen cleanup, and Firefox direct WebRTC');
{
  resetEnv();
  const sniper1 = buildSubnetSniperCandidates(['192.168.187.42'], new Set(['192.168.1.50']));
  check('sniper produces [.1, .129] on new random hotspot subnet', sniper1[0] === '192.168.187.1' && sniper1[1] === '192.168.187.129' && sniper1.length === 2);

  const sniperSelf = buildSubnetSniperCandidates(['192.168.187.1']);
  check('sniper excludes laptop own IP (.1)', sniperSelf.length === 1 && sniperSelf[0] === '192.168.187.129');

  // Chrome offscreen probe: returns IPs AND always closes document even on error
  let offscreenCreates = 0;
  let offscreenCloses = 0;
  let throwOnSend = false;
  delete globalThis.RTCPeerConnection;
  globalThis.chrome.offscreen = {
    async createDocument() { offscreenCreates++; },
    async closeDocument() { offscreenCloses++; },
  };
  globalThis.chrome.runtime = {
    getURL: (p) => `chrome-extension://test/${p}`,
    async getContexts() { return []; },
    async sendMessage(msg) {
      if (throwOnSend) throw new Error('boom');
      if (msg?.target === 'offscreen' && msg?.type === 'OFFSCREEN_GET_LOCAL_IPS') {
        return { ips: ['192.168.187.42', '8.8.8.8'] };
      }
      return {};
    },
  };

  probeMod.resetBackgroundLocalIpsCache();
  const chromeIps = await probeMod.getBackgroundLocalIps({ forceRefresh: true });
  check('Chrome offscreen returns sanitized private IP and closes doc', chromeIps.length === 1 && chromeIps[0] === '192.168.187.42' && offscreenCreates === 1 && offscreenCloses === 1);

  throwOnSend = true;
  probeMod.resetBackgroundLocalIpsCache();
  const errIps = await probeMod.getBackgroundLocalIps({ forceRefresh: true });
  check('Chrome offscreen closes doc cleanly even when sendMessage throws', errIps.length === 0 && offscreenCloses === 2);

  // Firefox / DOM-capable worker path: uses RTCPeerConnection directly without chrome.offscreen
  globalThis.RTCPeerConnection = class MockRTC {
    constructor() { this.onicecandidate = null; }
    createDataChannel() {}
    async createOffer() { return { sdp: '' }; }
    async setLocalDescription() {
      setTimeout(() => {
        this.onicecandidate?.({ candidate: { candidate: 'candidate:1 1 UDP 2122260223 192.168.155.88 54321 typ host' } });
        this.onicecandidate?.({ candidate: null });
      }, 5);
    }
    close() {}
  };
  probeMod.resetBackgroundLocalIpsCache();
  const ffIps = await probeMod.getBackgroundLocalIps({ forceRefresh: true });
  check('Firefox/DOM WebRTC direct probe finds local IP without touching offscreen', ffIps.length === 1 && ffIps[0] === '192.168.155.88' && offscreenCreates === 2);
  delete globalThis.RTCPeerConnection;
}

console.log('\n[9] DiscoveryController pass 2 with localIpHints skips unrelated fallback subnets');
{
  resetEnv();
  const probedIps = [];
  fetchImpl = async (url) => {
    probedIps.push(url);
    throw new Error('ECONNREFUSED');
  };
  const ctrl = new DiscoveryController({
    getPairing: async () => null,
    getConnectionHistory: async () => [],
    canRunNetwork: async () => true,
    onPairingFound: async () => {},
    onRebuildFound: async () => {},
    onStateChange: () => {},
  });

  await ctrl.startPairingDiscovery({ localIpHints: ['192.168.77.20'], boosted: false, forceNew: true });
  await new Promise(r => setTimeout(r, 80));
  const pass1Count = probedIps.length;
  await ctrl.handleAlarm(PAIRING_DISCOVERY_ALARM_NAME);
  await new Promise(r => setTimeout(r, 80));
  const pass2Count = probedIps.length - pass1Count;
  const scannedFallbackSubnet = probedIps.some(u => u.includes('192.168.29.') || u.includes('192.168.31.') || u.includes('10.0.1.'));
  check('pass 2 with localIpHints stays bounded to primary subnet (<= 270 probes)', pass2Count <= 270 && !scannedFallbackSubnet, `pass2Count=${pass2Count}`);
  await ctrl.stop('idle');
}

console.log('\n[10] probePhoneEndpoint cancels & bounds oversized streaming response body (>32 KB)');
{
  resetEnv();
  let readerCancelled = false;
  let readsIssued = 0;
  const chunk40k = new Uint8Array(40 * 1024).fill(97); // 'a'
  fetchImpl = async () => ({
    ok: true,
    status: 200,
    headers: makeHeaders({ 'content-type': 'application/json' }),
    body: {
      getReader() {
        return {
          async read() {
            readsIssued++;
            if (readsIssued <= 3) return { done: false, value: chunk40k };
            return { done: true, value: undefined };
          },
          async cancel() {
            readerCancelled = true;
          },
        };
      },
    },
  });

  const probe = await probePhoneEndpoint('192.168.1.99', 8765, '0123456789abcdef0123456789abcdef', { timeoutMs: 1000 });
  check('oversized streaming probe bounds read, cancels reader, and falls back without crashing',
    probe.outcome === 'ok' && probe.deviceName === undefined && readerCancelled === true && readsIssued <= 2,
    `outcome=${probe.outcome} device=${probe.deviceName} cancelled=${readerCancelled} reads=${readsIssued}`);
}

console.log('\n[11] hostOriginPattern and manifest host_permissions / optional_host_permissions hygiene');
{
  check('hostOriginPattern appends /* wildcard path', hostOriginPattern('192.168.1.42', 9000) === 'http://192.168.1.42:9000/*');
  const manifest = JSON.parse(readFileSync('manifest.json', 'utf8'));
  const required = manifest.host_permissions ?? [];
  const optional = manifest.optional_host_permissions ?? [];
  check('manifest host_permissions omits <all_urls>', !required.includes('<all_urls>'), JSON.stringify(required));
  check('manifest optional_host_permissions not redundant with host_permissions',
    !optional.some((p) => required.includes(p) || required.includes('http://*/*')),
    JSON.stringify({ required, optional }));
}

console.log('\n[12] ShortPairCode codec, gateway fingerprinting, and pre-lock fast-poll');
{
  resetEnv();
  check('192.168.1.42 encodes to 02-AMV', encodeShortPairCode('192.168.1.42') === '02-AMV', encodeShortPairCode('192.168.1.42'));
  check('02-AMV decodes to 192.168.1.42', decodeShortPairCode('02-AMV') === '192.168.1.42');
  check('tolerates lowercase, missing hyphen, O->0', decodeShortPairCode('o2amv') === '192.168.1.42');

  const code10 = encodeShortPairCode('10.0.5.99');
  check('10.0.5.99 encodes to XXXX-XXXX (8 chars)', typeof code10 === 'string' && /^[0-9A-Z]{4}-[0-9A-Z]{4}$/.test(code10), code10);
  check('10.0.5.99 round-trips via BigInt decode', decodeShortPairCode(code10) === '10.0.5.99');

  const code172 = encodeShortPairCode('172.20.10.1');
  const code100 = encodeShortPairCode('100.64.12.34');
  check('172.20.10.1 and 100.64.12.34 round-trip', decodeShortPairCode(code172) === '172.20.10.1' && decodeShortPairCode(code100) === '100.64.12.34');

  const codeWithOnes = encodeShortPairCode('192.168.1.1');
  const aliased = codeWithOnes.replace(/1/g, 'l');
  check('tolerates I/L -> 1 alias', decodeShortPairCode(aliased) === '192.168.1.1');
  check('rejects 1-char checksum typo', decodeShortPairCode('02-AMW') === null);
  check('rejects public and loopback IPs', encodeShortPairCode('8.8.8.8') === null && encodeShortPairCode('127.0.0.1') === null);

  // Gateway fingerprinting: fast RST on 192.168.68.1 vs timeout on others
  fetchImpl = async (url, init) => {
    if (url.includes('192.168.68.1:')) {
      throw new Error('ECONNREFUSED');
    }
    return new Promise((_resolve, reject) => {
      init.signal.addEventListener('abort', () => reject(new Error('timeout')), { once: true });
    });
  };
  const gwFast = await detectActiveSubnetsViaGatewayProbe(
    ['192.168.1', '192.168.68', '10.0.0'],
    '0123456789abcdef0123456789abcdef',
  );
  check('gateway fingerprint isolates fast-RST subnet 192.168.68', JSON.stringify(gwFast.activeSubnets) === '["192.168.68"]', JSON.stringify(gwFast));

  // Gateway fingerprinting: instant hotspot .1 winner
  fetchImpl = async (url) => {
    if (url.includes('192.168.43.1:')) {
      return {
        ok: true,
        status: 200,
        headers: makeHeaders(),
        async json() { return { ok: true, device_name: 'Hotspot Phone' }; },
      };
    }
    throw new Error('ECONNREFUSED');
  };
  const gwWin = await detectActiveSubnetsViaGatewayProbe(
    ['192.168.1', '192.168.43'],
    '0123456789abcdef0123456789abcdef',
  );
  check('gateway fingerprint returns immediate hotspot winner', gwWin.winner?.ip === '192.168.43.1');

  // Pre-lock fast-poll: 401 not_paired locks diagnosticIp, skips rescan, pairs on 200 OK
  resetEnv();
  let pairing = null;
  const states = [];
  const probedUrlsPass2 = [];
  let phonePaired = false;
  let pass1Done = false;

  fetchImpl = async (url) => {
    if (pass1Done) probedUrlsPass2.push(url);
    if (url.includes('192.168.1.88:8765/api/ping')) {
      if (!phonePaired) {
        return {
          ok: false,
          status: 401,
          headers: makeHeaders(),
          async text() { return JSON.stringify({ ok: false, error: 'not_paired' }); },
        };
      }
      return {
        ok: true,
        status: 200,
        headers: makeHeaders(),
        async json() { return { ok: true, device_name: 'Pixel PreLock' }; },
      };
    }
    throw new Error('ECONNREFUSED');
  };

  const ctrl = new DiscoveryController({
    getPairing: async () => pairing,
    getConnectionHistory: async () => [],
    canRunNetwork: async () => true,
    onPairingFound: async (probe, token) => {
      pairing = {
        phoneIp: probe.ip,
        phonePort: probe.port,
        authToken: token,
        deviceName: probe.deviceName || 'Phone',
        pairedAt: new Date().toISOString(),
      };
    },
    onRebuildFound: async () => {},
    onStateChange: (s) => states.push(s),
  });

  await ctrl.startPairingDiscovery({ localIpHints: ['192.168.1.50'], forceNew: true });
  await new Promise(r => setTimeout(r, 80));
  pass1Done = true;

  const lockedState = states.find(s => s.diagnosticKind === 'not_paired');
  check('pre-lock captures 401 not_paired with diagnosticIp', Boolean(lockedState && lockedState.diagnosticIp === '192.168.1.88' && lockedState.phase === 'waiting_next_pass'));

  // Flip phone to paired (200 OK) and wait for the 600ms pre-lock fast-poll timer
  phonePaired = true;
  await new Promise(r => setTimeout(r, 750));
  check('pre-lock fast-poll pairs in <1s without rescanning subnet', pairing !== null && pairing.phoneIp === '192.168.1.88' && probedUrlsPass2.length === 1, `probes=${probedUrlsPass2.length}`);
  await ctrl.stop('idle');
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
