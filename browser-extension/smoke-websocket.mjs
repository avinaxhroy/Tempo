// Smoke test for PhoneSocket capability probing & state machine (websocket.ts).
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const sessionStore = new Map();
const localStore = new Map();
const createdAlarms = [];
const clearedAlarms = [];

globalThis.chrome = {
  alarms: {
    create(name, info) {
      createdAlarms.push({ name, info });
    },
    async clear(name) {
      clearedAlarms.push(name);
      return true;
    },
  },
  storage: {
    session: {
      async get(key) {
        if (typeof key === 'string') {
          return sessionStore.has(key) ? { [key]: sessionStore.get(key) } : {};
        }
        return {};
      },
      async set(obj) {
        for (const [k, v] of Object.entries(obj)) sessionStore.set(k, v);
      },
      async remove(key) {
        sessionStore.delete(key);
      },
    },
    local: {
      async get(key) {
        if (typeof key === 'string') {
          return localStore.has(key) ? { [key]: localStore.get(key) } : {};
        }
        return {};
      },
      async set(obj) {
        for (const [k, v] of Object.entries(obj)) localStore.set(k, v);
      },
    },
  },
};

let wsInstances = [];
class MockWebSocket {
  static CONNECTING = 0;
  static OPEN = 1;
  static CLOSING = 2;
  static CLOSED = 3;

  constructor(url) {
    this.url = url;
    this.readyState = MockWebSocket.CONNECTING;
    this.sent = [];
    this.closedWith = null;
    this.onopen = null;
    this.onclose = null;
    this.onerror = null;
    this.onmessage = null;
    wsInstances.push(this);
  }
  send(data) {
    this.sent.push(data);
  }
  close(code = 1000, reason = '') {
    this.closedWith = { code, reason };
    this.readyState = MockWebSocket.CLOSED;
  }
  simulateOpen() {
    this.readyState = MockWebSocket.OPEN;
    return this.onopen?.();
  }
  simulateUnexpectedClose(code = 1006, reason = 'abnormal') {
    this.readyState = MockWebSocket.CLOSED;
    return this.onclose?.({ code, reason });
  }
}

globalThis.WebSocket = MockWebSocket;

let fetchCalls = [];
let nextFetchImpl = async () => ({
  ok: true,
  status: 200,
  async json() { return { ok: true, device_name: 'Pixel' }; },
});

globalThis.fetch = async (url, init) => {
  fetchCalls.push({ url, init });
  return nextFetchImpl(url, init);
};

const dir = mkdtempSync(join(tmpdir(), 'tempo-ws-'));
const out = join(dir, 'websocket.mjs');

await esbuild.build({
  entryPoints: ['src/background/websocket.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: out,
  logLevel: 'silent',
});

const mod = await import(pathToFileURL(out).href);
const { PhoneSocket, RECONNECT_ALARM_NAME } = mod;

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  if (cond) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

const pairing = {
  phoneIp: '192.168.1.42',
  phonePort: 8765,
  authToken: '0123456789abcdef0123456789abcdef',
  deviceName: 'Pixel 8',
  pairedAt: Date.now(),
};

function resetHarness() {
  sessionStore.clear();
  localStore.clear();
  createdAlarms.length = 0;
  clearedAlarms.length = 0;
  wsInstances = [];
  fetchCalls = [];
}

function makeSocket(statesOut, activePairing = () => pairing, shouldReconnect = () => true) {
  return new PhoneSocket(
    async () => activePairing(),
    () => {},
    (state) => statesOut.push(state),
    async () => Boolean(activePairing()),
    shouldReconnect,
  );
}

console.log('\n[1] HTTP-only phone: probe caches wsSupported=false, never opens WebSocket or reconnects');
{
  resetHarness();
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return { ok: true, device_name: 'Pixel' }; },
  });
  const states = [];
  const sock = makeSocket(states);

  await sock.connect();
  check('state stays disconnected', sock.state === 'disconnected', `got ${sock.state}`);
  check('never emitted connecting or reconnecting', !states.includes('connecting') && !states.includes('reconnecting'), JSON.stringify(states));
  check('never instantiated WebSocket', wsInstances.length === 0, `got ${wsInstances.length}`);
  check('probed /api/ping once', fetchCalls.length === 1 && fetchCalls[0].url.endsWith('/api/ping'));
  check('cleared reconnect alarm', clearedAlarms.includes(RECONNECT_ALARM_NAME));
  check('created 0 reconnect alarms', createdAlarms.length === 0);
  check('cached wsSupported=false in session storage', sessionStore.get('tempoWsCapability')?.wsSupported === false);

  fetchCalls.length = 0;
  sock.ensureConnected();
  await sock.sendNowPlaying({
    title: 'Song',
    artist: 'Artist',
    album: '',
    durationMs: 180_000,
    sourceApp: 'YouTube Music',
    isPlaying: true,
    listenedMs: 10_000,
    site: 'YouTube Music',
    skipped: false,
    replayCount: 0,
    isMuted: false,
    completionPercentage: 5,
    pauseCount: 0,
    seekCount: 0,
    contentType: 'MUSIC',
    sessionId: 's1',
    volumeLevel: 1,
  });
  await new Promise(r => setTimeout(r, 10));
  check('subsequent ensureConnected + sendNowPlaying made 0 fetches & 0 sockets', fetchCalls.length === 0 && wsInstances.length === 0);
}

console.log('\n[2] Unreachable phone: stays disconnected, 0 reconnect alarms, respects cooldown');
{
  resetHarness();
  nextFetchImpl = async () => { throw new Error('ECONNREFUSED'); };
  const states = [];
  const sock = makeSocket(states);

  await sock.connect();
  check('state is disconnected', sock.state === 'disconnected');
  check('never entered reconnecting', !states.includes('reconnecting'), JSON.stringify(states));
  check('0 WebSockets created', wsInstances.length === 0);
  check('0 reconnect alarms scheduled', createdAlarms.length === 0);
  check('1 probe fetch attempted', fetchCalls.length === 1);

  sock.ensureConnected();
  await new Promise(r => setTimeout(r, 10));
  check('cooldown prevented immediate second probe', fetchCalls.length === 1, `fetches=${fetchCalls.length}`);
}

console.log('\n[3] WS-capable phone: connects, sends signed auth, reconnects on unexpected close');
{
  resetHarness();
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return { ok: true, device_name: 'Pixel', ws: true }; },
  });
  const states = [];
  const sock = makeSocket(states);

  await sock.connect();
  check('state is connecting before WS open', sock.state === 'connecting', `got ${sock.state}`);
  check('1 WebSocket created', wsInstances.length === 1);
  check('WS URL matches pairing', wsInstances[0].url === 'ws://192.168.1.42:8765/ws');
  check('cached wsSupported=true', sessionStore.get('tempoWsCapability')?.wsSupported === true);

  await wsInstances[0].simulateOpen();
  check('state becomes connected after open', sock.state === 'connected', `got ${sock.state}`);
  const authMsg = JSON.parse(wsInstances[0].sent[0]);
  check('sent signed auth message', authMsg.type === 'auth' && typeof authMsg.sig === 'string' && authMsg.sig.length === 64);

  wsInstances[0].simulateUnexpectedClose(1006, 'dropped');
  check('unexpected close enters reconnecting', sock.state === 'reconnecting', `got ${sock.state}`);
  check('scheduled reconnect alarm', createdAlarms.some(a => a.name === RECONNECT_ALARM_NAME));
  sock.disconnect();
}

console.log('\n[4] disconnect() / reconnect() clears capability cache and re-probes');
{
  resetHarness();
  let serverSupportsWs = false;
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return serverSupportsWs ? { ok: true, ws: true } : { ok: true }; },
  });
  const states = [];
  const sock = makeSocket(states);

  await sock.connect();
  check('initial HTTP-only probe cached wsSupported=false', sessionStore.get('tempoWsCapability')?.wsSupported === false);

  sock.disconnect();
  check('disconnect cleared capability cache', !sessionStore.has('tempoWsCapability'));

  serverSupportsWs = true;
  await sock.reconnect();
  check('reconnect force-probed and opened WebSocket', wsInstances.length === 1 && sock.state === 'connecting');
  sock.disconnect();
}

console.log('\n[5] Incoming signed WS message verifies against rotated token from getPairing()');
{
  resetHarness();
  const secOut = join(dir, 'security-ws.mjs');
  await esbuild.build({
    entryPoints: ['src/shared/security.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: secOut,
    logLevel: 'silent',
  });
  const sec = await import(pathToFileURL(secOut).href);

  let activePairing = { ...pairing };
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return { ok: true, device_name: 'Pixel', ws: true }; },
  });
  const received = [];
  const sock = new PhoneSocket(
    async () => activePairing,
    (msg) => received.push(msg),
    () => {},
    async () => true,
  );
  await sock.connect();
  await wsInstances[0].simulateOpen();
  await wsInstances[0].onmessage?.({ data: JSON.stringify({ type: 'auth_ok' }) });

  // Simulate HTTP sync rotating the token while WebSocket remains open
  const rotatedToken = 'fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210';
  activePairing = { ...activePairing, authToken: rotatedToken };

  const pushPayload = { type: 'ip_changed', newIp: '192.168.43.1', addresses: ['192.168.43.1'] };
  const { sig, ts } = await sec.signWsMessage(rotatedToken, pushPayload);
  await wsInstances[0].onmessage?.({ data: JSON.stringify({ payload: pushPayload, sig, ts }) });
  check('WS accepted signed ip_changed message using newly rotated token', received.length === 1 && received[0].type === 'ip_changed');
  sock.disconnect();
}

console.log('\n[6] Idle close policy: shouldReconnect=false parks in idle with 0 reconnect alarms');
{
  resetHarness();
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return { ok: true, device_name: 'Pixel', ws: true }; },
  });
  const states = [];
  const sock = makeSocket(states, () => pairing, () => false);

  await sock.connect();
  await wsInstances[0].simulateOpen();
  createdAlarms.length = 0;

  wsInstances[0].simulateUnexpectedClose(1006, 'phone_sleep');
  check('parks in idle when shouldReconnect() is false', sock.state === 'idle', `got ${sock.state}`);
  check('0 reconnect alarms scheduled when idle', createdAlarms.length === 0, `alarms=${createdAlarms.length}`);

  //notePlaybackActivity updates traffic timestamp without sending WS frames
  const sentBefore = wsInstances[0]?.sent?.length ?? 0;
  sock.notePlaybackActivity();
  const sentAfter = wsInstances[0]?.sent?.length ?? 0;
  check('notePlaybackActivity sends 0 extra WS frames', sentBefore === sentAfter);
  sock.disconnect();
}

console.log('\n[7] MAX_RECONNECT_ATTEMPTS caps reconnect alarms and settles in disconnected');
{
  resetHarness();
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return { ok: true, device_name: 'Pixel', ws: true }; },
  });
  const states = [];
  const sock = makeSocket(states, () => pairing, () => true);

  for (let attempt = 0; attempt < 9; attempt++) {
    await sock.connect();
    const ws = wsInstances[wsInstances.length - 1];
    ws.simulateUnexpectedClose(1006, 'unreachable');
  }
  check('stops scheduling reconnects after MAX_RECONNECT_ATTEMPTS (8 alarms)', createdAlarms.length === 8, `alarms=${createdAlarms.length}`);
  check('settles in disconnected after max attempts', sock.state === 'disconnected', `got ${sock.state}`);
  sock.disconnect();
}

console.log('\n[8] disconnect() & suspendForIdle() null WS handlers and clear queued unsent frames');
{
  resetHarness();
  nextFetchImpl = async () => ({
    ok: true,
    status: 200,
    async json() { return { ok: true, device_name: 'Pixel', ws: true }; },
  });
  const states = [];
  const sock = makeSocket(states, () => pairing, () => true);

  await sock.connect();
  const ws1 = wsInstances[0];
  check('open/pending WS has active handlers before disconnect',
    ws1.onopen !== null && ws1.onclose !== null && ws1.onerror !== null && ws1.onmessage !== null);

  await sock.sendNowPlaying({
    title: 'Queued Before Idle',
    artist: 'Artist',
    album: '',
    durationMs: 180000,
    positionMs: 1000,
    isPlaying: true,
    site: 'YouTube Music',
    timestamp: Date.now(),
  });
  sock.suspendForIdle();
  check('suspendForIdle clears queued messages and detaches WS handlers',
    sock.state === 'idle' &&
    sock.sendQueue.length === 0 &&
    ws1.onopen === null && ws1.onclose === null && ws1.onerror === null && ws1.onmessage === null);

  sock.ensureConnected(true);
  await new Promise(r => setTimeout(r, 10));
  const ws2 = wsInstances[1];
  await ws2.simulateOpen();
  ws2.onmessage?.({ data: JSON.stringify({ type: 'auth_ok' }) });
  await new Promise(r => setTimeout(r, 10));
  check('reopening after suspendForIdle does not flush stale queued now_playing frames',
    !ws2.sent.some(s => String(s).includes('Queued Before Idle')));

  sock.disconnect();
  check('disconnect() nulls WS handlers and settles in disconnected',
    sock.state === 'disconnected' &&
    ws2.onopen === null && ws2.onclose === null && ws2.onerror === null && ws2.onmessage === null);
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
