// Smoke test for the YouTube channel-prompt shared logic.
// Bundles yt-prompt.ts (pure, no chrome deps) and runs behavioral assertions.
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-smoke-ytprompt-'));
const out = join(dir, 'yt-prompt.mjs');

await esbuild.build({
  entryPoints: ['src/shared/yt-prompt.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: out,
  logLevel: 'silent',
});

const {
  DISMISS_TTL_MS,
  MAX_DISMISSED_CHANNELS,
  normalizeChannelKey,
  pruneDismissedRecords,
  decideYoutubePromptAction,
} = await import(pathToFileURL(out).href);

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  let ok;
  try {
    ok = typeof cond === 'function' ? cond() : cond;
  } catch (err) {
    ok = false;
    detail = detail || String(err && err.message || err);
  }
  if (ok) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

const DAY = 24 * 60 * 60 * 1000;

console.log('\n[1] normalizeChannelKey');
{
  check('lowercases', normalizeChannelKey('Lofi Girl') === 'lofi girl');
  check('trims', normalizeChannelKey('  Lofi Girl  ') === 'lofi girl');
  check('collapses inner whitespace', normalizeChannelKey('Lofi   \t Girl') === 'lofi girl');
  check('empty string stays empty', normalizeChannelKey('') === '');
  check('whitespace-only becomes empty', normalizeChannelKey('   ') === '');
  check('non-string input becomes empty', normalizeChannelKey(null) === '' && normalizeChannelKey(undefined) === '');
  check('unicode case folding is stable', normalizeChannelKey('ABÉC') === 'abéc');
}

console.log('\n[2] pruneDismissedRecords');
{
  const now = 1_000_000_000_000;
  check('keeps fresh records', () => {
    const { records, changed } = pruneDismissedRecords({ a: now - 1000 }, now);
    return records.a === now - 1000 && changed === false;
  });
  check('expires records older than TTL', () => {
    const { records } = pruneDismissedRecords({ a: now - DISMISS_TTL_MS - 1, b: now - 5 }, now);
    return !('a' in records) && records.b === now - 5;
  });
  check('record exactly at TTL boundary is expired', () => {
    const { records } = pruneDismissedRecords({ a: now - DISMISS_TTL_MS }, now);
    return !('a' in records);
  });
  check('drops non-numeric values', () => {
    const { records } = pruneDismissedRecords({ a: 'soon', b: null, c: now - 5 }, now);
    return !('a' in records) && !('b' in records) && records.c === now - 5;
  });
  check('drops NaN and non-finite', () => {
    const { records } = pruneDismissedRecords({ a: NaN, b: Infinity, c: now - 5 }, now);
    return !('a' in records) && !('b' in records) && records.c === now - 5;
  });
  check('non-object input yields empty records', () => {
    const a = pruneDismissedRecords(null, now);
    const b = pruneDismissedRecords([1, 2], now);
    const c = pruneDismissedRecords('x', now);
    return Object.keys(a.records).length === 0 && Object.keys(b.records).length === 0 && Object.keys(c.records).length === 0;
  });
  check('undefined input reports unchanged', () => {
    const { changed } = pruneDismissedRecords(undefined, now);
    return changed === false;
  });
  check('caps at MAX_DISMISSED_CHANNELS keeping newest', () => {
    const raw = {};
    for (let i = 0; i < MAX_DISMISSED_CHANNELS + 50; i++) raw['c' + i] = now - i;
    const { records, changed } = pruneDismissedRecords(raw, now);
    const keys = Object.keys(records);
    // c0 is newest (now - 0), must survive; oldest must be dropped
    return keys.length === MAX_DISMISSED_CHANNELS && 'c0' in records && changed === true;
  });
  check('changed flag false for already-clean input', () => {
    const { changed } = pruneDismissedRecords({ a: now - 5 }, now);
    return changed === false;
  });
  check('changed flag true when entries expire', () => {
    const { changed } = pruneDismissedRecords({ a: now - DAY * 2 }, now);
    return changed === true;
  });
}

console.log('\n[3] decideYoutubePromptAction — show decisions');
{
  const base = {
    visibleChannelKey: '',
    sessionDismissed: new Set(),
    sessionAutoHidden: new Set(),
  };
  const r = (obj) => decideYoutubePromptAction({ ...base, response: obj });

  check('untracked playing channel → show', () => {
    const a = r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: 'Lofi Girl', title: 'beats' });
    return a.type === 'show' && a.channelKey === 'lofi girl';
  });
  check('show carries normalized key', () => {
    const a = r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: '  Lofi   Girl ' });
    return a.type === 'show' && a.channelKey === 'lofi girl';
  });
  check('tracked response → hide', r({ tracked: true }).type === 'hide');
  check('blocked response → hide', r({ tracked: false, reason: 'youtube_channel_blocked' }).type === 'hide');
  check('snoozed response → hide', r({ tracked: false, reason: 'youtube_channel_snoozed' }).type === 'hide');
}

console.log('\n[4] decideYoutubePromptAction — flicker resistance');
{
  const base = {
    visibleChannelKey: 'lofi girl',
    sessionDismissed: new Set(),
    sessionAutoHidden: new Set(),
  };
  const r = (obj) => decideYoutubePromptAction({ ...base, response: obj });

  check('null response (transient failure) → keep', decideYoutubePromptAction({ ...base, response: null }).type === 'keep');
  check('undefined response → keep', decideYoutubePromptAction({ ...base, response: undefined }).type === 'keep');
  check('non-object response → keep', decideYoutubePromptAction({ ...base, response: 42 }).type === 'keep');
  check('site_blocked (paused video) → keep', r({ tracked: false, reason: 'site_blocked' }).type === 'keep');
  check('ad_break → keep', r({ tracked: false, reason: 'ad_break' }).type === 'keep');
  check('tracked still_playing → hide', r({ tracked: true, logged: false, reason: 'still_playing' }).type === 'hide',
    'tracked:true must win over any reason');
  check('same channel re-response → keep (no rebuild)', () => {
    const a = r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: 'Lofi Girl', title: 'new title' });
    return a.type === 'keep';
  });
  check('same channel different case → keep', () => {
    const a = r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: 'LOFI GIRL' });
    return a.type === 'keep';
  });
  check('different channel → show', () => {
    const a = r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: 'Other Channel' });
    return a.type === 'show' && a.channelKey === 'other channel';
  });
}

console.log('\n[5] decideYoutubePromptAction — session memory suppression');
{
  const r = (obj, dismissed = [], autoHidden = []) => decideYoutubePromptAction({
    response: obj,
    visibleChannelKey: '',
    sessionDismissed: new Set(dismissed),
    sessionAutoHidden: new Set(autoHidden),
  });
  const notAllowed = { tracked: false, reason: 'youtube_channel_not_allowed', channel: 'Lofi Girl' };

  check('session-dismissed channel → keep', r(notAllowed, ['lofi girl']).type === 'keep');
  check('auto-hidden channel → keep', r(notAllowed, [], ['lofi girl']).type === 'keep');
  check('other channels unaffected by memory', r({ ...notAllowed, channel: 'Other' }, ['lofi girl']).type === 'show');
  check('missing channel string → keep', r({ tracked: false, reason: 'youtube_channel_not_allowed' }).type === 'keep');
  check('empty channel string → keep', r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: '   ' }).type === 'keep');
  check('non-string channel → keep', r({ tracked: false, reason: 'youtube_channel_not_allowed', channel: 42 }).type === 'keep');
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail === 0 ? 0 : 1);
