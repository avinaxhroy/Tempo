// Smoke test for storage.ts (IndexedDB transactions, quota recovery, locking, caches, sanitization).
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

// ---------------------------------------------------------------------------
// Minimal faithful in-memory IndexedDB + IDBKeyRange + chrome.storage mocks
// ---------------------------------------------------------------------------

class MockKeyRange {
  constructor(lower, upper, lowerOpen = false, upperOpen = false) {
    this.lower = lower;
    this.upper = upper;
    this.lowerOpen = lowerOpen;
    this.upperOpen = upperOpen;
  }
  includes(val) {
    if (this.lower !== undefined) {
      if (val < this.lower || (this.lowerOpen && val === this.lower)) return false;
    }
    if (this.upper !== undefined) {
      if (val > this.upper || (this.upperOpen && val === this.upper)) return false;
    }
    return true;
  }
  static bound(lower, upper, lowerOpen = false, upperOpen = false) {
    return new MockKeyRange(lower, upper, lowerOpen, upperOpen);
  }
  static upperBound(upper, upperOpen = false) {
    return new MockKeyRange(undefined, upper, false, upperOpen);
  }
  static only(val) {
    return new MockKeyRange(val, val, false, false);
  }
}

function makeDomError(name, message) {
  const err = new Error(message || name);
  err.name = name;
  return err;
}

function cloneRecord(val) {
  return structuredClone(val);
}

class MockIDBSystem {
  constructor() {
    this.databases = new Map(); // name -> { version, stores: Map<string, ...>, txChain: Promise<void> }
    this.openConnections = new Set();
    this.injectQuotaErrorCount = 0;
    this.injectInvalidStateCount = 0;
  }

  open(name, version = 1) {
    const req = {
      result: null,
      error: null,
      transaction: null,
      onupgradeneeded: null,
      onsuccess: null,
      onerror: null,
      onblocked: null,
    };

    queueMicrotask(() => {
      let dbMeta = this.databases.get(name);
      const needsUpgrade = !dbMeta || version > dbMeta.version;
      if (!dbMeta) {
        dbMeta = { version: 0, stores: new Map(), txChain: Promise.resolve() };
        this.databases.set(name, dbMeta);
      }
      const db = new MockIDBDatabase(this, name, dbMeta);
      req.result = db;

      if (needsUpgrade) {
        dbMeta.version = version;
        const upgradeTx = new MockIDBTransaction(this, db, Array.from(dbMeta.stores.keys()), 'versionchange', true);
        req.transaction = upgradeTx;
        if (typeof req.onupgradeneeded === 'function') {
          req.onupgradeneeded({ target: req });
        }
        upgradeTx._scheduleComplete(() => {
          this.openConnections.add(db);
          req.transaction = null;
          if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
        });
      } else {
        this.openConnections.add(db);
        if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
      }
    });

    return req;
  }
}

class MockIDBDatabase {
  constructor(sys, name, meta) {
    this._sys = sys;
    this.name = name;
    this._meta = meta;
    this.closed = false;
    this.onclose = null;
    this.onversionchange = null;
  }
  get objectStoreNames() {
    const names = Array.from(this._meta.stores.keys());
    return {
      contains: (n) => this._meta.stores.has(n),
      length: names.length,
    };
  }
  createObjectStore(name, opts = {}) {
    const storeMeta = {
      name,
      keyPath: opts.keyPath ?? null,
      autoIncrement: Boolean(opts.autoIncrement),
      nextKey: 1,
      indexes: new Map(),
      records: new Map(),
    };
    this._meta.stores.set(name, storeMeta);
    return new MockIDBObjectStore(this._sys, null, storeMeta);
  }
  transaction(storeNames, mode = 'readonly') {
    if (this.closed) {
      throw makeDomError('InvalidStateError', 'The database connection is closing.');
    }
    if (this._sys.injectInvalidStateCount > 0) {
      this._sys.injectInvalidStateCount--;
      this.closed = true;
      throw makeDomError('InvalidStateError', 'The database connection is closing.');
    }
    const names = Array.isArray(storeNames) ? storeNames : [storeNames];
    for (const n of names) {
      if (!this._meta.stores.has(n)) {
        throw makeDomError('NotFoundError', `Object store ${n} not found`);
      }
    }
    return new MockIDBTransaction(this._sys, this, names, mode, false);
  }
  close() {
    if (!this.closed) {
      this.closed = true;
      this._sys.openConnections.delete(this);
      if (typeof this.onclose === 'function') this.onclose({});
    }
  }
  triggerVersionChange() {
    if (typeof this.onversionchange === 'function') {
      this.onversionchange({ newVersion: this._meta.version + 1 });
    }
  }
}

class MockIDBTransaction {
  constructor(sys, db, storeNames, mode, manualComplete) {
    this._sys = sys;
    this._db = db;
    this._storeNames = new Set(storeNames);
    this.mode = mode;
    this.error = null;
    this.oncomplete = null;
    this.onerror = null;
    this.onabort = null;
    this._pendingOps = 0;
    this._aborted = false;
    this._finished = false;
    this._manualComplete = manualComplete;
    this._snapshot = null;
    this._queuedOps = [];
    this._active = false;
    this._releaseLock = () => {};

    if (!manualComplete) {
      const prev = db._meta.txChain ?? Promise.resolve();
      const gate = new Promise((resolve) => {
        this._releaseLock = resolve;
      });
      db._meta.txChain = prev.then(() => gate, () => gate);
      prev.then(() => {
        this._begin();
      });
    } else {
      this._active = true;
    }
  }

  _begin() {
    if (this._aborted || this._finished) {
      this._releaseLock();
      return;
    }
    this._active = true;
    if (this.mode === 'readwrite') {
      // Capture snapshot when this transaction actually acquires the store lock
      this._snapshot = new Map();
      for (const name of this._storeNames) {
        const meta = this._db._meta.stores.get(name);
        if (meta) {
          const recCopy = new Map();
          for (const [k, v] of meta.records) recCopy.set(k, cloneRecord(v));
          this._snapshot.set(name, { nextKey: meta.nextKey, records: recCopy });
        }
      }
    }
    const queued = this._queuedOps;
    this._queuedOps = [];
    for (const fn of queued) {
      this._runOp(fn);
    }
    queueMicrotask(() => this._maybeComplete());
  }

  objectStore(name) {
    if (!this._manualComplete && !this._storeNames.has(name)) {
      throw makeDomError('NotFoundError', `Store ${name} not in transaction`);
    }
    const meta = this._db._meta.stores.get(name);
    return new MockIDBObjectStore(this._sys, this, meta);
  }

  _runOp(fn) {
    this._pendingOps++;
    queueMicrotask(() => {
      try {
        if (!this._aborted && !this._finished) {
          fn();
        }
      } finally {
        this._pendingOps--;
        this._maybeComplete();
      }
    });
  }

  _enqueue(fn) {
    if (this._aborted || this._finished) return;
    if (!this._active) {
      this._queuedOps.push(fn);
      return;
    }
    this._runOp(fn);
  }

  _scheduleComplete(cb) {
    queueMicrotask(() => {
      if (this._pendingOps === 0) cb();
      else this._scheduleComplete(cb);
    });
  }

  _rollback() {
    if (!this._snapshot) return;
    for (const [name, snap] of this._snapshot) {
      const meta = this._db._meta.stores.get(name);
      if (meta) {
        meta.nextKey = snap.nextKey;
        meta.records = snap.records;
      }
    }
  }

  abort(err) {
    if (this._aborted || this._finished) return;
    this._aborted = true;
    this._finished = true;
    this._rollback();
    this.error = err ?? makeDomError('AbortError', 'Transaction aborted');
    this._releaseLock();
    if (typeof this.onabort === 'function') this.onabort({ target: this });
  }

  _fail(err) {
    if (this._aborted || this._finished) return;
    this._aborted = true;
    this._finished = true;
    this._rollback();
    this.error = err;
    this._releaseLock();
    if (typeof this.onerror === 'function') this.onerror({ target: this });
  }

  _maybeComplete() {
    if (this._manualComplete || !this._active || this._aborted || this._finished) return;
    if (this._pendingOps === 0 && this._queuedOps.length === 0) {
      this._finished = true;
      this._releaseLock();
      if (typeof this.oncomplete === 'function') this.oncomplete({ target: this });
    }
  }
}

class MockIDBObjectStore {
  constructor(sys, tx, meta) {
    this._sys = sys;
    this._tx = tx;
    this._meta = meta;
  }
  get indexNames() {
    return {
      contains: (n) => this._meta.indexes.has(n),
    };
  }
  createIndex(name, keyPath, opts = {}) {
    this._meta.indexes.set(name, { name, keyPath, unique: Boolean(opts.unique) });
    return new MockIDBIndex(this._sys, this._tx, this._meta, keyPath);
  }
  index(name) {
    const idx = this._meta.indexes.get(name);
    if (!idx) throw makeDomError('NotFoundError', `Index ${name} not found`);
    return new MockIDBIndex(this._sys, this._tx, this._meta, idx.keyPath);
  }
  add(value) {
    const req = { result: undefined, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      if (this._sys.injectQuotaErrorCount > 0) {
        this._sys.injectQuotaErrorCount--;
        const err = makeDomError('QuotaExceededError', 'Storage quota exceeded');
        req.error = err;
        if (typeof req.onerror === 'function') req.onerror({ target: req });
        this._tx._fail(err);
        return;
      }
      const copy = cloneRecord(value);
      let key;
      if (this._meta.keyPath) {
        if (copy[this._meta.keyPath] !== undefined) {
          key = copy[this._meta.keyPath];
        } else {
          key = this._meta.nextKey++;
          copy[this._meta.keyPath] = key;
        }
      } else {
        key = this._meta.nextKey++;
      }
      if (this._meta.records.has(key)) {
        const err = makeDomError('ConstraintError', 'Key already exists');
        req.error = err;
        if (typeof req.onerror === 'function') req.onerror({ target: req });
        this._tx._fail(err);
        return;
      }
      this._meta.records.set(key, copy);
      req.result = key;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  put(value) {
    const req = { result: undefined, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      const copy = cloneRecord(value);
      let key = this._meta.keyPath ? copy[this._meta.keyPath] : undefined;
      if (key === undefined) {
        key = this._meta.nextKey++;
        if (this._meta.keyPath) copy[this._meta.keyPath] = key;
      }
      this._meta.records.set(key, copy);
      req.result = key;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  get(key) {
    const req = { result: undefined, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      const val = this._meta.records.get(key);
      req.result = val !== undefined ? cloneRecord(val) : undefined;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  getKey(key) {
    const req = { result: undefined, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      req.result = this._meta.records.has(key) ? key : undefined;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  delete(key) {
    const req = { result: undefined, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      this._meta.records.delete(key);
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  count() {
    const req = { result: 0, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      req.result = this._meta.records.size;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  openCursor(range = null, direction = 'next') {
    return createCursor(this._tx, this._meta, null, range, direction);
  }
}

class MockIDBIndex {
  constructor(sys, tx, meta, keyPath) {
    this._sys = sys;
    this._tx = tx;
    this._meta = meta;
    this._keyPath = keyPath;
  }
  _matchingEntries(query) {
    const range = query instanceof MockKeyRange
      ? query
      : query !== null && query !== undefined
        ? MockKeyRange.only(query)
        : null;
    const entries = [];
    for (const [pk, rec] of this._meta.records.entries()) {
      const ik = rec[this._keyPath];
      if (ik === undefined || ik === null || (typeof ik === 'number' && Number.isNaN(ik))) continue;
      if (range && !range.includes(ik)) continue;
      entries.push({ key: ik, primaryKey: pk, value: rec });
    }
    entries.sort((a, b) => (a.key < b.key ? -1 : a.key > b.key ? 1 : a.primaryKey - b.primaryKey));
    return entries;
  }
  getAll(query) {
    const req = { result: [], error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      req.result = this._matchingEntries(query).map(e => cloneRecord(e.value));
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  count(query) {
    const req = { result: 0, error: null, onsuccess: null, onerror: null };
    this._tx._enqueue(() => {
      req.result = this._matchingEntries(query).length;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
    return req;
  }
  openCursor(range = null, direction = 'next') {
    return createCursor(this._tx, this._meta, this._keyPath, range, direction);
  }
}

function createCursor(tx, meta, indexKeyPath, range, direction) {
  const req = { result: null, error: null, onsuccess: null, onerror: null };

  const keyRange = range instanceof MockKeyRange
    ? range
    : range !== null && range !== undefined
      ? MockKeyRange.only(range)
      : null;

  const getEntries = () => {
    const list = [];
    for (const [pk, rec] of meta.records.entries()) {
      const key = indexKeyPath ? rec[indexKeyPath] : pk;
      if (key === undefined || key === null || (typeof key === 'number' && Number.isNaN(key))) continue;
      if (keyRange && !keyRange.includes(key)) continue;
      list.push({ key, primaryKey: pk });
    }
    list.sort((a, b) => (a.key < b.key ? -1 : a.key > b.key ? 1 : a.primaryKey - b.primaryKey));
    if (direction === 'prev') list.reverse();
    return list;
  };

  let entries = null;
  let idx = 0;

  const emitNext = () => {
    tx._enqueue(() => {
      if (entries === null) entries = getEntries();
      if (idx >= entries.length) {
        req.result = null;
        if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
        return;
      }
      const entry = entries[idx++];
      const liveRec = meta.records.get(entry.primaryKey);
      if (!liveRec) {
        emitNext();
        return;
      }
      const cursor = {
        key: entry.key,
        primaryKey: entry.primaryKey,
        value: cloneRecord(liveRec),
        update(updatedVal) {
          const copy = cloneRecord(updatedVal);
          meta.records.set(entry.primaryKey, copy);
          return { onsuccess: null, onerror: null };
        },
        delete() {
          meta.records.delete(entry.primaryKey);
          return { onsuccess: null, onerror: null };
        },
        continue() {
          emitNext();
        },
      };
      req.result = cursor;
      if (typeof req.onsuccess === 'function') req.onsuccess({ target: req });
    });
  };

  emitNext();
  return req;
}

// ---------------------------------------------------------------------------
// Mock chrome.storage (supports callback + Promise + lastError + onChanged)
// ---------------------------------------------------------------------------

function createChromeMock() {
  const listeners = new Set();
  const areas = {
    local: new Map(),
    session: new Map(),
  };

  let lastError = null;
  let nextWriteError = null;
  let readDelayMs = 0;

  const makeArea = (areaName) => {
    const store = areas[areaName];
    return {
      get(keys, cb) {
        const exec = () => {
          if (lastError) {
            const err = lastError;
            if (cb) {
              chromeRuntime.lastError = err;
              cb(undefined);
              chromeRuntime.lastError = null;
              return undefined;
            }
            throw new Error(err.message);
          }
          const out = {};
          if (keys === null || keys === undefined) {
            for (const [k, v] of store.entries()) out[k] = cloneRecord(v);
          } else if (typeof keys === 'string') {
            if (store.has(keys)) out[keys] = cloneRecord(store.get(keys));
          } else if (Array.isArray(keys)) {
            for (const k of keys) {
              if (store.has(k)) out[k] = cloneRecord(store.get(k));
            }
          }
          if (cb) {
            cb(out);
            return undefined;
          }
          return out;
        };

        if (cb) {
          const run = () => {
            if (readDelayMs > 0) {
              setTimeout(exec, readDelayMs);
            } else {
              queueMicrotask(exec);
            }
          };
          run();
          return undefined;
        }
        return new Promise((resolve, reject) => {
          const finish = () => {
            try {
              resolve(exec());
            } catch (e) {
              reject(e);
            }
          };
          if (readDelayMs > 0) setTimeout(finish, readDelayMs);
          else queueMicrotask(finish);
        });
      },
      set(items, cb) {
        const exec = () => {
          if (nextWriteError) {
            const msg = nextWriteError;
            nextWriteError = null;
            if (cb) {
              chromeRuntime.lastError = { message: msg };
              cb();
              chromeRuntime.lastError = null;
              return undefined;
            }
            throw new Error(msg);
          }
          const changes = {};
          for (const [k, v] of Object.entries(items)) {
            const oldValue = store.has(k) ? cloneRecord(store.get(k)) : undefined;
            const newValue = cloneRecord(v);
            store.set(k, newValue);
            changes[k] = { oldValue, newValue };
          }
          for (const fn of listeners) fn(changes, areaName);
          if (cb) {
            cb();
            return undefined;
          }
          return undefined;
        };
        if (cb) {
          queueMicrotask(exec);
          return undefined;
        }
        return new Promise((resolve, reject) => {
          queueMicrotask(() => {
            try {
              resolve(exec());
            } catch (e) {
              reject(e);
            }
          });
        });
      },
      remove(keys, cb) {
        const exec = () => {
          const list = Array.isArray(keys) ? keys : [keys];
          const changes = {};
          for (const k of list) {
            if (store.has(k)) {
              changes[k] = { oldValue: cloneRecord(store.get(k)), newValue: undefined };
              store.delete(k);
            }
          }
          if (Object.keys(changes).length > 0) {
            for (const fn of listeners) fn(changes, areaName);
          }
          if (cb) {
            cb();
            return undefined;
          }
          return undefined;
        };
        if (cb) {
          queueMicrotask(exec);
          return undefined;
        }
        return Promise.resolve().then(exec);
      },
    };
  };

  const chromeRuntime = { lastError: null };
  return {
    runtime: chromeRuntime,
    storage: {
      local: makeArea('local'),
      session: makeArea('session'),
      onChanged: {
        addListener: (fn) => listeners.add(fn),
        removeListener: (fn) => listeners.delete(fn),
      },
    },
    _controls: {
      areas,
      listeners,
      failNextWrite(msg = 'QUOTA_BYTES quota exceeded') {
        nextWriteError = msg;
      },
      setReadDelay(ms) {
        readDelayMs = ms;
      },
      clearAll() {
        areas.local.clear();
        areas.session.clear();
        listeners.clear();
        nextWriteError = null;
        lastError = null;
        readDelayMs = 0;
        chromeRuntime.lastError = null;
      },
    },
  };
}

// Install globals before importing bundled storage module
const idbSys = new MockIDBSystem();
const chromeMock = createChromeMock();
globalThis.indexedDB = idbSys;
globalThis.IDBKeyRange = MockKeyRange;
globalThis.chrome = chromeMock;

// Bundle storage.ts
const dir = mkdtempSync(join(tmpdir(), 'tempo-storage-'));
const out = join(dir, 'storage.mjs');

await esbuild.build({
  entryPoints: ['src/background/storage.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: out,
  logLevel: 'silent',
});

const storage = await import(pathToFileURL(out).href);

// Helper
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

function makePlay(overrides = {}) {
  return {
    title: 'Track',
    artist: 'Artist',
    album: 'Album',
    durationMs: 180_000,
    timestampUtc: Date.now(),
    sourceApp: 'YouTube Music',
    status: 'queued',
    listenedMs: 120_000,
    skipped: false,
    replayCount: 0,
    isMuted: false,
    completionPercentage: 67,
    pauseCount: 0,
    seekCount: 0,
    sessionId: 'sess-1',
    site: 'music.youtube.com',
    contentType: 'MUSIC',
    volumeLevel: 0.8,
    anomalies: [],
    totalPauseDurationMs: 0,
    positionUpdatesCount: 10,
    ...overrides,
  };
}

function resetAll() {
  storage.__resetStorageCachesForTests();
  idbSys.databases.clear();
  idbSys.openConnections.clear();
  idbSys.injectQuotaErrorCount = 0;
  idbSys.injectInvalidStateCount = 0;
  chromeMock._controls.clearAll();
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

console.log('\n[1] enforceMaxRecords() priority: synced -> failed -> queued');
{
  resetAll();
  const baseTs = Date.now() - 10_000_000;
  // Insert 4990 synced, 10 failed, 20 queued (total = 5020 > 5000)
  // Using insertPlaysBatch for speed
  const batch = [];
  for (let i = 0; i < 4990; i++) {
    batch.push(makePlay({ title: `Synced-${i}`, status: 'synced', timestampUtc: baseTs + i }));
  }
  for (let i = 0; i < 10; i++) {
    batch.push(makePlay({ title: `Failed-${i}`, status: 'failed', timestampUtc: baseTs - 50_000 + i }));
  }
  for (let i = 0; i < 20; i++) {
    batch.push(makePlay({ title: `Queued-${i}`, status: 'queued', timestampUtc: baseTs - 100_000 + i }));
  }
  await storage.insertPlaysBatch(batch);
  await storage.enforceMaxRecords();

  const stats = await storage.getStats();
  const queued = await storage.getQueuedPlays();
  const failed = await storage.getFailedPlays();
  check('totalPlays capped at 5000', stats.totalPlays === 5000, `got ${stats.totalPlays}`);
  check('all 20 oldest queued plays preserved', queued.length === 20, `got ${queued.length}`);
  check('all 10 oldest failed plays preserved when synced covered excess', failed.length === 10, `got ${failed.length}`);
  check('20 synced plays evicted', stats.syncedCount === 4970, `got ${stats.syncedCount}`);

  // Now exceed with 4995 queued + 10 failed + 5 synced (5010 total) -> evicts all 5 synced + 5 failed, keeps all 4995 queued
  resetAll();
  const batch2 = [];
  for (let i = 0; i < 4995; i++) {
    batch2.push(makePlay({ title: `Q-${i}`, status: 'queued', timestampUtc: baseTs + i }));
  }
  for (let i = 0; i < 10; i++) {
    batch2.push(makePlay({ title: `F-${i}`, status: 'failed', timestampUtc: baseTs + 10_000 + i }));
  }
  for (let i = 0; i < 5; i++) {
    batch2.push(makePlay({ title: `S-${i}`, status: 'synced', timestampUtc: baseTs + 20_000 + i }));
  }
  await storage.insertPlaysBatch(batch2);
  await storage.enforceMaxRecords();
  const stats2 = await storage.getStats();
  const failed2 = await storage.getFailedPlays();
  check('totalPlays capped at 5000 (stage 2)', stats2.totalPlays === 5000, `got ${stats2.totalPlays}`);
  check('all 4995 queued preserved', stats2.queuedCount === 4995, `got ${stats2.queuedCount}`);
  check('all 5 synced evicted first', stats2.syncedCount === 0, `got ${stats2.syncedCount}`);
  check('5 failed remain', failed2.length === 5, `got ${failed2.length}`);
}

console.log('\n[2] insertPlayIfNotRecent() atomic dedup & sanitization');
{
  resetAll();
  const ts = Date.now();
  const r1 = await storage.insertPlayIfNotRecent(
    makePlay({ title: 'Hello', artist: 'Adele', timestampUtc: ts, volumeLevel: -1, completionPercentage: 140 }),
    60_000,
  );
  const r2 = await storage.insertPlayIfNotRecent(
    makePlay({ title: 'hello', artist: 'ADELE', timestampUtc: ts + 5_000 }),
    60_000,
  );
  // Concurrent duplicate race
  const [c1, c2] = await Promise.all([
    storage.insertPlayIfNotRecent(makePlay({ title: 'Race Song', artist: 'Artist', timestampUtc: ts }), 60_000),
    storage.insertPlayIfNotRecent(makePlay({ title: 'Race Song', artist: 'Artist', timestampUtc: ts + 1000 }), 60_000),
  ]);
  // Malformed NaN timestamp + oversized volume
  const r3 = await storage.insertPlayIfNotRecent(
    makePlay({ title: 'Bad Fields', artist: 'Tester', timestampUtc: Number.NaN, volumeLevel: 3.5, completionPercentage: -20 }),
    60_000,
  );
  // Existing malformed record without string title in same time window must not throw
  await storage.insertPlay(makePlay({ title: undefined, artist: null, timestampUtc: ts + 200 }));
  const r4 = await storage.insertPlayIfNotRecent(
    makePlay({ title: 'Fresh Song', artist: 'Fresh Artist', timestampUtc: ts + 300 }),
    60_000,
  );

  const plays = await storage.getAllPlays(20);
  const helloPlay = plays.find(p => p.title === 'Hello');
  const badPlay = plays.find(p => p.title === 'Bad Fields');

  check('first insert succeeded', r1.inserted === true && typeof r1.id === 'number');
  check('case-insensitive duplicate rejected', r2.inserted === false);
  check('concurrent duplicate only inserts once', [c1.inserted, c2.inserted].filter(Boolean).length === 1);
  check('volumeLevel -1 preserved', helloPlay?.volumeLevel === -1, `got ${helloPlay?.volumeLevel}`);
  check('completionPercentage clamped to 100', helloPlay?.completionPercentage === 100);
  check('NaN timestamp sanitized to finite positive number', r3.inserted && Number.isFinite(badPlay?.timestampUtc) && badPlay.timestampUtc > 0);
  check('oversized volume clamped to 1 and negative completion clamped to 0', badPlay?.volumeLevel === 1 && badPlay?.completionPercentage === 0);
  check('malformed neighbor does not crash dedup', r4.inserted === true);
}

console.log('\n[3] retryFailedPlays() & clearQueue() single-tx atomicity');
{
  resetAll();
  const idFailed = await storage.insertPlay(makePlay({ title: 'FailedOne', status: 'failed' }));
  const idSynced = await storage.insertPlay(makePlay({ title: 'SyncedOne', status: 'synced' }));
  const idQueued = await storage.insertPlay(makePlay({ title: 'QueuedOne', status: 'queued' }));

  const retried = await storage.retryFailedPlays();
  const queuedAfterRetry = await storage.getQueuedPlays();
  check('retried 1 failed play', retried === 1);
  check('queued now has FailedOne and QueuedOne', queuedAfterRetry.length === 2 && queuedAfterRetry.some(p => p.id === idFailed));

  const cleared = await storage.clearQueue();
  const remaining = await storage.getAllPlays(10);
  check('clearQueue deleted 2 queued plays', cleared === 2);
  check('synced play untouched by clearQueue', remaining.length === 1 && remaining[0].id === idSynced && idQueued > 0);
}

console.log('\n[4] setPlaysStatus() dense, sparse, and invalid IDs');
{
  resetAll();
  const ids = [];
  for (let i = 1; i <= 30; i++) {
    ids.push(await storage.insertPlay(makePlay({ title: `S-${i}`, timestampUtc: Date.now() + i })));
  }
  // Sparse: mark index 0 and index 29 plus invalid NaN/-1
  await storage.markPlaysSynced([ids[0], ids[29], Number.NaN, -5, 999999]);
  // Dense: mark indices 1..5 failed
  await storage.markPlaysFailed(ids.slice(1, 6));

  const stats = await storage.getStats();
  check('sparse markPlaysSynced updated 2 plays', stats.syncedCount === 2, `got ${stats.syncedCount}`);
  check('dense markPlaysFailed left 23 queued', stats.queuedCount === 23, `got ${stats.queuedCount}`);
}

console.log('\n[5] getStats() single-tx consistency & malformed record tolerance');
{
  resetAll();
  await storage.insertPlay(makePlay({ title: 'Song A', artist: 'Artist 1', status: 'queued' }));
  await storage.insertPlay(makePlay({ title: 'Song A', artist: 'Artist 1', status: 'synced' }));
  await storage.insertPlay(makePlay({ title: undefined, artist: undefined, status: 'queued' }));
  await storage.recordSync(1, 'success', null);

  const stats = await storage.getStats();
  check('totalPlays === 3', stats.totalPlays === 3);
  check('queuedCount === 2', stats.queuedCount === 2);
  check('syncedCount === 1', stats.syncedCount === 1);
  check('totalSyncs === 1', stats.totalSyncs === 1);
  check('topArtist is Artist 1', stats.topArtist === 'Artist 1');
  check('topTrack is Song A - Artist 1', stats.topTrack === 'Song A - Artist 1');
}

console.log('\n[6] chrome.storage lastError, cache safety, generation guard & locks');
{
  resetAll();
  await storage.savePairing({
    phoneIp: '192.168.1.10',
    phonePort: 8765,
    authToken: 'tok-1',
    deviceName: 'Pixel',
    pairedAt: '2026-01-01T00:00:00Z',
  });

  // Defensive clone isolation
  const p = await storage.getPairing();
  p.phoneIp = '0.0.0.0';
  const pAgain = await storage.getPairing();
  check('getPairing returns defensive clone', pAgain.phoneIp === '192.168.1.10');

  const s = await storage.getSettings();
  s.knownArtists.push('Mutated');
  const sAgain = await storage.getSettings();
  check('getSettings returns defensive clone of arrays', sAgain.knownArtists.length === 0);

  // Write failure must reject AND not poison cache
  chromeMock._controls.failNextWrite('QUOTA_BYTES exceeded');
  let threw = false;
  try {
    await storage.saveSettings({ ...sAgain, syncIntervalMinutes: 99 });
  } catch {
    threw = true;
  }
  const sAfterErr = await storage.getSettings();
  check('saveSettings rejects on write error', threw);
  check('failed write does not poison settings cache', sAfterErr.syncIntervalMinutes === 30);

  // Stale-read generation guard: start slow getPairing, then concurrently updatePairing before read resolves
  storage.__resetStorageCachesForTests();
  await storage.savePairing({
    phoneIp: '192.168.1.1',
    phonePort: 8765,
    authToken: 'old-token',
    deviceName: 'Pixel',
    pairedAt: null,
  });
  storage.__resetStorageCachesForTests();
  chromeMock._controls.setReadDelay(25);
  const slowRead = storage.getPairing();
  await new Promise(r => setTimeout(r, 5));
  chromeMock._controls.setReadDelay(0);
  await storage.savePairing({
    phoneIp: '192.168.1.2',
    phonePort: 8765,
    authToken: 'new-token',
    deviceName: 'Pixel',
    pairedAt: null,
  });
  await slowRead;
  const currentAfterRace = await storage.getPairing();
  check('generation guard prevents stale read from overwriting newer write', currentAfterRace.authToken === 'new-token');

  // Concurrent updatePairing preserves both IP change & token rotation
  await Promise.all([
    storage.updatePairing(curr => curr ? { ...curr, phoneIp: '192.168.1.99' } : null),
    storage.updatePairing(curr => curr ? { ...curr, authToken: 'rotated-token' } : null),
  ]);
  const mergedPairing = await storage.getPairing();
  check(
    'concurrent updatePairing serializes without lost update',
    mergedPairing.phoneIp === '192.168.1.99' && mergedPairing.authToken === 'rotated-token',
    JSON.stringify(mergedPairing),
  );

  // Concurrent recordHealthPing / recordAuthFailure / recordConnectionSuccess serialization
  await Promise.all([
    storage.recordHealthPing(false),
    storage.recordHealthPing(false),
    storage.recordHealthPing(false),
  ]);
  const health = await storage.getConnectionHealth();
  check('concurrent recordHealthPing serializes failures=3', health.consecutiveFailures === 3 && health.healthy === false);

  await Promise.all([
    storage.recordConnectionSuccess('10.0.0.2', 8765, '4g-wifi'),
    storage.recordConnectionSuccess('10.0.0.2', 8765, '4g-wifi'),
    storage.recordConnectionSuccess('10.0.0.3', 8765, '4g-wifi'),
  ]);
  const hist = await storage.getConnectionHistory();
  const h2 = hist.find(e => e.ip === '10.0.0.2');
  const h3 = hist.find(e => e.ip === '10.0.0.3');
  check('concurrent recordConnectionSuccess preserves all updates', h2?.successCount === 2 && h3?.successCount === 1);
}

console.log('\n[7] QuotaExceededError automatic prune-and-retry recovery');
{
  resetAll();
  const baseTs = Date.now() - 100_000;
  await storage.insertPlaysBatch([
    makePlay({ title: 'OldSynced1', status: 'synced', timestampUtc: baseTs }),
    makePlay({ title: 'OldSynced2', status: 'synced', timestampUtc: baseTs + 1 }),
    makePlay({ title: 'ImportantQueued', status: 'queued', timestampUtc: baseTs + 2 }),
  ]);
  idbSys.injectQuotaErrorCount = 1;
  const insertedId = await storage.insertPlay(makePlay({ title: 'AfterQuota', status: 'queued', timestampUtc: baseTs + 3 }));
  const queued = await storage.getQueuedPlays();
  const stats = await storage.getStats();
  check('insertPlay recovered after QuotaExceededError', typeof insertedId === 'number');
  check('queued plays preserved during emergency quota prune', queued.length === 2);
  check('synced plays pruned to free space', stats.syncedCount === 0);
}

console.log('\n[8] InvalidStateError reconnect & onversionchange cleanup');
{
  resetAll();
  await storage.insertPlay(makePlay({ title: 'First' }));
  // Simulate external versionchange
  for (const conn of idbSys.openConnections) {
    conn.triggerVersionChange();
  }
  // Also simulate connection dying right before next transaction
  idbSys.injectInvalidStateCount = 1;
  const id2 = await storage.insertPlay(makePlay({ title: 'AfterReconnect' }));
  const all = await storage.getAllPlays(10);
  check('recovered cleanly from versionchange + InvalidStateError', typeof id2 === 'number' && all.length === 2);
}

console.log('\n[9] Sanitization resilience against corrupted storage values');
{
  const badSettings = storage.sanitizeSettings({
    syncIntervalMinutes: -999,
    pollingIntervalSeconds: 'fast',
    trackingEnabled: 'yes',
    offlineMode: 123,
    knownArtists: ['Valid', '', 42, null, '  Trimmed  '],
    youtubeChannels: 'not-an-array',
    blockedYoutubeChannels: Array.from({ length: 250 }, (_, i) => `Ch-${i}`),
  });
  check('syncIntervalMinutes clamped >= 1', badSettings.syncIntervalMinutes === 1);
  check('pollingIntervalSeconds falls back on non-number', badSettings.pollingIntervalSeconds === 2);
  check('booleans reject non-booleans', badSettings.trackingEnabled === true && badSettings.offlineMode === false);
  check('knownArtists filters invalid & trims', badSettings.knownArtists.length === 2 && badSettings.knownArtists[1] === 'Trimmed');
  check('youtubeChannels falls back to []', Array.isArray(badSettings.youtubeChannels) && badSettings.youtubeChannels.length === 0);
  check('blockedYoutubeChannels capped at 200', badSettings.blockedYoutubeChannels.length === 200);

  check('sanitizePairing rejects empty token', storage.sanitizePairing({ phoneIp: '1.2.3.4', authToken: '   ' }) === null);
  const repairedPairing = storage.sanitizePairing({ phoneIp: '1.2.3.4', phonePort: 999999, authToken: 'abc' });
  check('sanitizePairing clamps port to 65535', repairedPairing?.phonePort === 65535);

  const states = storage.sanitizeTabTrackStates([
    'corrupt',
    { tabId: 'bad', trackKey: 'x', lastPollTime: 1, accumulatedListenMs: 1 },
    ...Array.from({ length: 60 }, (_, i) => ({
      tabId: i + 1,
      trackKey: `k-${i}`,
      lastPollTime: i,
      accumulatedListenMs: 1000,
    })),
  ]);
  check('sanitizeTabTrackStates filters invalid & caps at 50 newest', states.length === 50 && states[0].lastPollTime === 59);
}

console.log('\n[10] Streaming getQueuedPlaysBatch, markAllQueuedPlaysFailed, and idle IDB auto-close');
{
  resetAll();
  const baseTs = Date.now() - 50_000;
  await storage.insertPlaysBatch([
    makePlay({ title: 'Batch1', status: 'queued', timestampUtc: baseTs + 1 }),
    makePlay({ title: 'Batch2', status: 'queued', timestampUtc: baseTs + 2 }),
    makePlay({ title: 'Batch3', status: 'queued', timestampUtc: baseTs + 3 }),
    makePlay({ title: 'AlreadySynced', status: 'synced', timestampUtc: baseTs + 4 }),
  ]);

  const firstBatch = await storage.getQueuedPlaysBatch(2);
  check('getQueuedPlaysBatch(2) caps returned queued plays at 2', firstBatch.length === 2);
  await storage.markPlaysSynced(firstBatch.map(p => p.id));

  const failedCount = await storage.markAllQueuedPlaysFailed();
  const remainingQueued = await storage.getQueuedPlays();
  const stats = await storage.getStats();
  const allPlays = await storage.getAllPlays(10);
  const failedStatusCount = allPlays.filter(p => p.status === 'failed').length;
  check('markAllQueuedPlaysFailed transitions remaining queued plays without touching synced',
    failedCount === 1 && remainingQueued.length === 0 && failedStatusCount === 1 && stats.syncedCount === 3,
    `failed=${failedCount} remaining=${remainingQueued.length} failedStatus=${failedStatusCount} stats=${JSON.stringify(stats)}`);

  storage.__setDbIdleCloseMsForTests(20);
  try {
    await storage.insertPlay(makePlay({ title: 'IdleClosePlay', timestampUtc: baseTs + 5 }));
    await new Promise(r => setTimeout(r, 80));
    check('idle IDB timer closes connection automatically', idbSys.openConnections.size === 0,
      `openConnections=${idbSys.openConnections.size}`);

    const allAfterReopen = await storage.getAllPlays(10);
    check('storage transparently reopens DB after idle close',
      allAfterReopen.some(p => p.title === 'IdleClosePlay') && idbSys.openConnections.size >= 1);
  } finally {
    storage.__setDbIdleCloseMsForTests(60_000);
  }
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
