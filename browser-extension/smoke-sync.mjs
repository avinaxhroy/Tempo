// Smoke test for sync error taxonomy + backoff helpers (pure functions).
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-sync-'));
const out = join(dir, 'sync.mjs');

await esbuild.build({
  entryPoints: ['src/background/sync.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: out,
  logLevel: 'silent',
});

const mod = await import(pathToFileURL(out).href);
const { isTransientSyncError, backoffDelayMinutes, SyncError } = mod;

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  if (cond) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

console.log('\n[1] Error taxonomy: transient vs fatal');
{
  check('rate_limited is transient', isTransientSyncError('rate_limited'));
  check('server is transient', isTransientSyncError('server'));
  check('network is transient', isTransientSyncError('network'));
  check('unreachable is transient', isTransientSyncError('unreachable'));
  check('battery is transient', isTransientSyncError('battery'));
  check('auth is NOT transient', !isTransientSyncError('auth'));
  check('rejected is NOT transient', !isTransientSyncError('rejected'));
  check('unknown is NOT transient', !isTransientSyncError('unknown'));
}

console.log('\n[2] Exponential backoff: 0.5,1,2,4,8,… capped at 60');
{
  check('1 failure → 0.5 min', backoffDelayMinutes(1) === 0.5, `got ${backoffDelayMinutes(1)}`);
  check('2 failures → 1 min', backoffDelayMinutes(2) === 1, `got ${backoffDelayMinutes(2)}`);
  check('3 failures → 2 min', backoffDelayMinutes(3) === 2, `got ${backoffDelayMinutes(3)}`);
  check('4 failures → 4 min', backoffDelayMinutes(4) === 4, `got ${backoffDelayMinutes(4)}`);
  check('5 failures → 8 min', backoffDelayMinutes(5) === 8, `got ${backoffDelayMinutes(5)}`);
  check('10 failures → capped at 60', backoffDelayMinutes(10) === 60, `got ${backoffDelayMinutes(10)}`);
  check('0 failures → 0.5 min floor', backoffDelayMinutes(0) === 0.5, `got ${backoffDelayMinutes(0)}`);
}

console.log('\n[3] SyncError carries kind, status, retryAfter');
{
  const e = new SyncError('boom', 'rate_limited', 429, 30_000);
  check('kind preserved', e.kind === 'rate_limited');
  check('httpStatus preserved', e.httpStatus === 429);
  check('retryAfterMs preserved', e.retryAfterMs === 30_000);
  check('is an Error', e instanceof Error);
  const auth = new SyncError('denied', 'auth', 401);
  check('auth error has no retryAfter', auth.retryAfterMs === undefined);
}

console.log('\n[4] syncToPhone stops immediately on battery_critical (503) and auth_mismatch (401) without scanning subnet');
{
  const mockedAlarms = new Map();
  const alarmCreateEvents = [];
  const alarmClearEvents = [];
  globalThis.__mockQueueCount = 1;
  globalThis.__mockHealth = { lastPing: 0, healthy: false, consecutiveFailures: 0, consecutiveAuthFailures: 0, lastSuccessAt: null };
  globalThis.chrome = {
    alarms: {
      create(n, i) {
        mockedAlarms.set(n, { name: n, ...i });
        alarmCreateEvents.push({ n, i });
      },
      async clear(n) {
        alarmClearEvents.push(n);
        return mockedAlarms.delete(n);
      },
      async get(n) { return mockedAlarms.get(n); },
    },
    permissions: { async contains() { return true; } },
    storage: {
      session: { async get() { return {}; }, async set() {}, async remove() {} },
    },
  };
  let mockPingCalls = [];
  globalThis.fetch = async (url) => {
    mockPingCalls.push(url);
    if (mockPingCalls.length === 1) {
      return { ok: false, status: 503, headers: { get: () => null }, async text() { return '{"ok":false,"error":"battery_critical"}'; } };
    }
    return { ok: false, status: 401, headers: { get: () => null }, async text() { return '{"ok":false,"error":"invalid_token"}'; } };
  };
  const syncMockOut = join(dir, 'sync-mocked.mjs');
  await esbuild.build({
    entryPoints: ['src/background/sync.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: syncMockOut,
    logLevel: 'silent',
    plugins: [{
      name: 'mock-storage',
      setup(build) {
        build.onResolve({ filter: /^\.\/storage$/ }, () => ({ path: 'mock-storage', namespace: 'ns' }));
        build.onLoad({ filter: /.*/, namespace: 'ns' }, () => ({
          contents: `
            const defaultQueuedPlay = { id: 1, title: 'Song', artist: 'Artist', album: '', timestampUtc: Date.now(), durationMs: 180000, sourceApp: 'Spotify', listenedMs: 180000 };
            export const getSettings = async () => ({ offlineMode: false, syncIntervalMinutes: 30 });
            export const retryFailedPlays = async () => 0;
            export const getQueuedPlays = async () => {
              globalThis.__mockGetQueuedPlaysCalls = (globalThis.__mockGetQueuedPlaysCalls || 0) + 1;
              return globalThis.__mockQueuedPlays ? [...globalThis.__mockQueuedPlays] : [defaultQueuedPlay];
            };
            export const getQueuedPlaysBatch = async (limit) => {
              const list = globalThis.__mockQueuedPlays ?? [defaultQueuedPlay];
              return list.slice(0, limit);
            };
            export const getQueueCount = async () => globalThis.__mockQueueCount ?? 0;
            export const getConnectionHealth = async () => globalThis.__mockHealth ?? { lastPing: 0, healthy: false, consecutiveFailures: 0, consecutiveAuthFailures: 0, lastSuccessAt: null };
            export const getConnectionHistory = async () => [];
            export const recordConnectionFailure = async () => {};
            export const recordConnectionFailures = async () => {};
            export const recordConnectionSuccess = async () => {};
            export const recordHealthPing = async () => {};
            export const saveSyncBackoff = async () => {};
            export const getSyncBackoff = async () => null;
            export const clearSyncBackoff = async () => {};
            export const clearSyncCheckpoint = async () => {};
            export const getSyncCheckpoint = async () => null;
            export const recordSync = async () => {};
            export const markPlaysSynced = async (ids) => {
              if (Array.isArray(globalThis.__mockQueuedPlays)) {
                const syncedSet = new Set(ids);
                globalThis.__mockQueuedPlays = globalThis.__mockQueuedPlays.filter(p => !syncedSet.has(p.id));
                globalThis.__mockQueueCount = globalThis.__mockQueuedPlays.length;
              }
            };
            export const markPlaysFailed = async () => {};
            export const markAllQueuedPlaysFailed = async () => {
              globalThis.__mockMarkAllFailedCalls = (globalThis.__mockMarkAllFailedCalls || 0) + 1;
              return 0;
            };
            export const cleanupOldRecords = async () => {};
            export const enforceMaxRecords = async () => {};
            export const saveSyncCheckpoint = async () => {};
            let currentPairing = { phoneIp: '192.168.1.50', phonePort: 8765, authToken: '0123456789abcdef0123456789abcdef', deviceName: 'Phone', pairedAt: new Date().toISOString() };
            export const getPairing = async () => currentPairing;
            export const updatePairing = async (fn) => { currentPairing = fn(currentPairing); return currentPairing; };
          `,
          loader: 'js',
        }));
      },
    }],
  });
  const sm = await import(pathToFileURL(syncMockOut).href);

  let err1 = null;
  try { await sm.syncToPhone(); } catch (e) { err1 = e; }
  check('503 battery_critical throws SyncError(battery) in 1 request (no LAN scan)', err1?.kind === 'battery' && mockPingCalls.length === 1, `kind=${err1?.kind} calls=${mockPingCalls.length}`);

  let err2 = null;
  try { await sm.syncToPhone(); } catch (e) { err2 = e; }
  check('401 invalid_token throws SyncError(auth) immediately (no LAN scan)', err2?.kind === 'auth' && mockPingCalls.length === 3, `kind=${err2?.kind} calls=${mockPingCalls.length}`);

  console.log('\n[5] Auto-heal sniper check finds new Android 11+ random hotspot (.1) without 254-host scan');
  const sniperUrls = [];
  globalThis.fetch = async (url) => {
    sniperUrls.push(url);
    if (url === 'http://192.168.187.1:8765/api/ping') {
      return {
        ok: true,
        status: 200,
        headers: { get: () => null },
        async json() {
          return {
            ok: true,
            device_name: 'HotspotPhone',
            addresses: ['192.168.187.1', '192.168.42.129'],
            battery_critical: false,
            ws: true,
          };
        },
      };
    }
    if (url === 'http://192.168.187.1:8765/api/plays') {
      return {
        ok: true,
        status: 200,
        headers: { get: () => null },
        async text() { return '{"ok":true,"accepted":1}'; },
      };
    }
    throw new Error('ECONNREFUSED');
  };
  await sm.resetSyncState();
  const synced = await sm.syncToPhone({ forceDiscovery: true, localIpHints: ['192.168.187.42'] });
  check('syncToPhone healed to random hotspot 192.168.187.1 and synced 1 play cleanly', synced === 1 && sniperUrls.includes('http://192.168.187.1:8765/api/plays'));
  check('total probes bounded without 254-host scan', sniperUrls.length <= 12, `calls=${sniperUrls.length}`);

  console.log('\n[6] Queue-driven lazy auto-sync, heartbeat unreachable backoff, and alarm churn prevention');
  mockedAlarms.clear();
  alarmCreateEvents.length = 0;
  alarmClearEvents.length = 0;
  globalThis.__mockQueueCount = 0;
  await sm.initAutoSync();
  check('initAutoSync clears sync alarm when queue is empty', !mockedAlarms.has(sm.SYNC_ALARM_NAME) && alarmCreateEvents.length === 0);

  globalThis.__mockQueueCount = 3;
  await sm.adjustSyncInterval();
  check('adjustSyncInterval arms sync alarm when queue > 0', mockedAlarms.has(sm.SYNC_ALARM_NAME));

  globalThis.__mockQueueCount = 0;
  await sm.adjustSyncInterval();
  check('adjustSyncInterval retires sync alarm when queue empties', !mockedAlarms.has(sm.SYNC_ALARM_NAME));

  alarmCreateEvents.length = 0;
  alarmClearEvents.length = 0;
  await sm.initTokenRefresh();
  const createsAfterFirstInit = alarmCreateEvents.length;
  alarmClearEvents.length = 0;
  await sm.initTokenRefresh();
  check('initTokenRefresh does not clear+recreate when period is unchanged', createsAfterFirstInit === 1 && alarmCreateEvents.length === 1 && alarmClearEvents.length === 0);

  let heartbeatFetchCount = 0;
  globalThis.fetch = async () => {
    heartbeatFetchCount++;
    return { ok: true, status: 200, headers: { get: () => null }, async json() { return { ok: true, device_name: 'Phone' }; } };
  };
  globalThis.__mockHealth = { lastPing: Date.now() - 60_000, healthy: false, consecutiveFailures: 2, consecutiveAuthFailures: 0, lastSuccessAt: null };
  await sm.executeHeartbeat(false, false);
  check('executeHeartbeat backs off when phone repeatedly unreachable (0 fetches)', heartbeatFetchCount === 0);
  await sm.executeHeartbeat(false, true);
  check('executeHeartbeat(force=true) still probes immediately', heartbeatFetchCount === 1);

  console.log('\n[7] Streaming batch sync drains multiple batches without calling getQueuedPlays()');
  globalThis.__mockGetQueuedPlaysCalls = 0;
  const baseStreamTs = Date.now() - 200_000;
  globalThis.__mockQueuedPlays = Array.from({ length: 120 }, (_, i) => ({
    id: i + 1,
    title: `Stream Song ${i + 1}`,
    artist: 'Artist',
    album: '',
    timestampUtc: baseStreamTs + i * 1000,
    durationMs: 180000,
    sourceApp: 'Spotify',
    listenedMs: 180000,
  }));
  globalThis.__mockQueueCount = 120;
  let streamPlayPosts = 0;
  globalThis.fetch = async (url, init) => {
    if (url.endsWith('/api/ping')) {
      return {
        ok: true,
        status: 200,
        headers: { get: () => null },
        async json() { return { ok: true, device_name: 'Phone', battery_critical: false, ws: true }; },
      };
    }
    if (url.endsWith('/api/plays')) {
      streamPlayPosts++;
      let count = 50;
      try {
        const bodyObj = JSON.parse(init?.body || '{}');
        if (Array.isArray(bodyObj.plays)) count = bodyObj.plays.length;
      } catch {}
      return {
        ok: true,
        status: 200,
        headers: { get: () => null },
        async text() { return JSON.stringify({ ok: true, accepted: count }); },
      };
    }
    throw new Error(`Unexpected URL: ${url}`);
  };
  await sm.resetSyncState();
  const streamSynced = await sm.syncToPhone();
  check('streaming sync drains all 120 plays across multiple batches',
    streamSynced === 120 && streamPlayPosts >= 2 && globalThis.__mockQueuedPlays.length === 0,
    `synced=${streamSynced} posts=${streamPlayPosts} rem=${globalThis.__mockQueuedPlays.length}`);
  check('streaming sync never calls full-load getQueuedPlays()',
    globalThis.__mockGetQueuedPlaysCalls === 0,
    `calls=${globalThis.__mockGetQueuedPlaysCalls}`);
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
