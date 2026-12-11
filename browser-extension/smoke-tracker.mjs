// Smoke test for the YTMusic tracking fixes.
// Bundles tracker.ts (pure, no chrome deps) and runs behavioral assertions.
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-smoke-'));
const out = join(dir, 'tracker.mjs');
const typesOut = join(dir, 'types.mjs');

await esbuild.build({
  entryPoints: ['src/background/tracker.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: out,
  logLevel: 'silent',
});

await esbuild.build({
  entryPoints: ['src/shared/types.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: typesOut,
  logLevel: 'silent',
});

const { PlaybackTracker } = await import(pathToFileURL(out).href);
const { TrackEventType } = await import(pathToFileURL(typesOut).href);

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  if (cond) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

function sample(over) {
  return {
    url: 'https://music.youtube.com/watch?v=x',
    title: 'Song A', artist: 'Artist', album: 'Album',
    duration: 180, position: 0, isPlaying: true,
    volume: 1, isMuted: false, playbackRate: 1.0,
    tabId: 1, timestamp: Date.now(),
    ...over,
  };
}

console.log('\n[1] Position reset while eligible finalizes previous session (YTMusic 15-min bug)');
{
  const t = new PlaybackTracker();
  let now = 1_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0 }));
    for (let pos = 10; pos <= 120; pos += 10) {
      now += 10_000;
      t.process(sample({ position: pos }));
    }
    // YTMusic advances to next song but metadata lags → SAME key, position resets to ~0.
    now += 10_000;
    const ev = t.process(sample({ position: 0.5 }));
    check('position reset emits ReadyToLog for previous session', ev.type === TrackEventType.ReadyToLog, `got ${ev.type}`);
    if (ev.type === TrackEventType.ReadyToLog) {
      const listened = ev.nowPlaying.listenedMs;
      check('previous session listened ~120s (not 15min)', listened >= 115_000 && listened <= 135_000, `listened=${listened}`);
    }
    check('new session starts at ~0 accumulated', t.currentListenMs <= 1_000, `current=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[2] Duration cap prevents wall-clock overcount when position is stuck');
{
  const t = new PlaybackTracker();
  let now = 5_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0, duration: 180 }));
    // Position stuck at 0 but "playing" for ~16 minutes of wall-clock time.
    for (let i = 0; i < 100; i++) { now += 10_000; t.process(sample({ position: 0, duration: 180 })); }
    const listened = t.currentListenMs;
    check('stuck-position accrual bounded by 3x duration cap', listened <= 180_000 * 3 + 1_000, `listened=${listened}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[3] sweepStaleSessions finalizes silent playing sessions');
{
  const t = new PlaybackTracker();
  let now = 9_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0 }));
    for (let pos = 10; pos <= 120; pos += 10) { now += 10_000; t.process(sample({ position: pos })); }
    // Session goes silent (worker hibernated / tab killed).
    now += 200_000;
    const swept = t.sweepStaleSessions(150_000);
    check('one stale session swept', swept.length === 1, `got ${swept.length}`);
    if (swept.length === 1) {
      check('swept session belongs to tab 1', swept[0].tabId === 1);
      check('swept event is ReadyToLog', swept[0].event.type === TrackEventType.ReadyToLog, `got ${swept[0].event.type}`);
      if (swept[0].event.type === TrackEventType.ReadyToLog) {
        const listened = swept[0].event.nowPlaying.listenedMs;
        check('swept listened time ~120s + grace, not runaway', listened >= 115_000 && listened <= 140_000, `listened=${listened}`);
      }
    }
    check('tracker map emptied after sweep', t.activeTabCount === 0, `count=${t.activeTabCount}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[3b] sweep excludes tabs confirmed still alive (audible)');
{
  const t = new PlaybackTracker();
  let now = 14_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0 }));
    for (let pos = 10; pos <= 120; pos += 10) { now += 10_000; t.process(sample({ position: pos })); }
    now += 200_000; // silent past threshold
    const candidates = t.listStaleSessionTabIds(150_000);
    check('listStaleSessionTabIds finds the silent session', candidates.length === 1 && candidates[0] === 1, `got ${JSON.stringify(candidates)}`);
    check('listing does NOT finalize (session still tracked)', t.activeTabCount === 1, `count=${t.activeTabCount}`);
    // Tab is still audible (throttled, not dead) → excluded from sweep.
    const swept = t.sweepStaleSessions(150_000, new Set([1]));
    check('audible tab excluded from sweep', swept.length === 0, `got ${swept.length}`);
    check('excluded session keeps accruing state', t.activeTabCount === 1, `count=${t.activeTabCount}`);
    // Once the tab is gone, sweep finalizes it.
    const swept2 = t.sweepStaleSessions(150_000, new Set());
    check('session swept once tab no longer alive', swept2.length === 1, `got ${swept2.length}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[4] sweepStaleSessions leaves paused sessions alone');
{
  const t = new PlaybackTracker();
  let now = 20_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0 }));
    for (let pos = 10; pos <= 60; pos += 10) { now += 10_000; t.process(sample({ position: pos })); }
    now += 10_000; t.process(sample({ position: 60, isPlaying: false })); // pause
    now += 500_000; // long silence while paused
    const swept = t.sweepStaleSessions(150_000);
    check('paused session NOT swept', swept.length === 0, `got ${swept.length}`);
    check('paused session still tracked', t.activeTabCount === 1, `count=${t.activeTabCount}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[5] Track change finalizes previous and resets counters');
{
  const t = new PlaybackTracker();
  let now = 30_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0 }));
    for (let pos = 10; pos <= 120; pos += 10) { now += 10_000; t.process(sample({ position: pos })); }
    now += 10_000;
    const ev = t.process(sample({ title: 'Song B', position: 0 }));
    check('track change emits ReadyToLog for Song A', ev.type === TrackEventType.ReadyToLog, `got ${ev.type}`);
    check('fresh session for Song B', t.currentListenMs <= 1_000, `current=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[6] Early position reset (not eligible) counts as replay, keeps accruing');
{
  const t = new PlaybackTracker();
  let now = 40_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0 }));
    now += 5_000; t.process(sample({ position: 5 }));   // 5s accrued — below 15s eligibility
    now += 5_000; t.process(sample({ position: 0.5 })); // reset too early → replay, not boundary
    check('early reset does not finalize', t.activeTabCount === 1);
    now += 20_000; t.process(sample({ position: 20 }));
    check('accrual continues after early reset', t.currentListenMs >= 20_000, `current=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[7] YTMusic 1-2s early metadata switch (exact user bug + NaN duration variant)');
{
  // Variant A: Song B metadata arrives while <video> still at 210s / 212s, followed by emptied/loadedmetadata/playing
  const t = new PlaybackTracker();
  let now = 50_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Song A', duration: 212, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 200; pos += 10) {
      now += 10_000;
      t.process(sample({ title: 'Song A', duration: 212, position: pos }), 'YouTube Music');
    }
    // 1-2s before end: YTMusic updates metadata to Song B while <video> is still at 210s / 212s
    now += 10_000;
    const evSwitch = t.process(sample({ title: 'Song B', duration: 212, position: 210 }), 'YouTube Music');
    check('early metadata switch emits ReadyToLog for Song A', evSwitch.type === TrackEventType.ReadyToLog, `got ${evSwitch.type}`);
    if (evSwitch.type === TrackEventType.ReadyToLog) {
      check('Song A title preserved', evSwitch.nowPlaying.title === 'Song A', `title=${evSwitch.nowPlaying.title}`);
      check('Song A listened ~210s', evSwitch.nowPlaying.listenedMs >= 200_000 && evSwitch.nowPlaying.listenedMs <= 215_000, `listened=${evSwitch.nowPlaying.listenedMs}`);
    }
    // Browser swaps stream: emptied (pos NaN), loadedmetadata (pos 0, dur 251, paused), playing (0.1), then 6s
    now += 500;
    t.process(sample({ title: 'Song B', duration: NaN, position: NaN, isPlaying: false }), 'YouTube Music');
    now += 300;
    t.process(sample({ title: 'Song B', duration: 251, position: 0, isPlaying: false }), 'YouTube Music');
    now += 200;
    t.process(sample({ title: 'Song B', duration: 251, position: 0.1, isPlaying: true }), 'YouTube Music');
    now += 5_900;
    const s6 = sample({ title: 'Song B', duration: 251, position: 6, isPlaying: true });
    t.process(s6, 'YouTube Music');
    const snap = t.buildLiveSnapshot(s6, 'YouTube Music');
    check('Song B listened ~6s (not 3:28)', snap.listenedMs >= 5_000 && snap.listenedMs <= 7_000, `listened=${snap.listenedMs}`);
    check('Song B durationMs is 251000', snap.durationMs === 251_000, `dur=${snap.durationMs}`);
    check('Song B pauseCount === 0', snap.pauseCount === 0, `pauses=${snap.pauseCount}`);
    check('Song B seekCount === 0', snap.seekCount === 0, `seeks=${snap.seekCount}`);
    check('Song B replayCount === 0', snap.replayCount === 0, `replays=${snap.replayCount}`);
  } finally {
    Date.now = realNow;
  }

  // Variant B: duration is NaN at exact moment Song B metadata arrives
  const t2 = new PlaybackTracker();
  now = 55_000_000;
  Date.now = () => now;
  try {
    t2.process(sample({ title: 'Song A', duration: 212, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 200; pos += 10) {
      now += 10_000;
      t2.process(sample({ title: 'Song A', duration: 212, position: pos }), 'YouTube Music');
    }
    now += 10_000;
    const evSwitch = t2.process(sample({ title: 'Song B', duration: NaN, position: 210 }), 'YouTube Music');
    check('early switch with NaN duration still emits ReadyToLog for Song A', evSwitch.type === TrackEventType.ReadyToLog, `got ${evSwitch.type}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[8] Three consecutive YTMusic early auto-advances in a row');
{
  const t = new PlaybackTracker();
  let now = 60_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    const songs = [
      { title: 'Track 1', duration: 182 },
      { title: 'Track 2', duration: 185 },
      { title: 'Track 3', duration: 190 },
      { title: 'Track 4', duration: 200 },
    ];
    const logged = [];
    t.process(sample({ title: songs[0].title, duration: songs[0].duration, position: 0 }), 'YouTube Music');
    for (let i = 0; i < 3; i++) {
      const cur = songs[i];
      const next = songs[i + 1];
      for (let pos = 10; pos <= 170; pos += 10) {
        now += 10_000;
        t.process(sample({ title: cur.title, duration: cur.duration, position: pos }), 'YouTube Music');
      }
      // Next song metadata arrives 2s early at 180s
      now += 10_000;
      const ev = t.process(sample({ title: next.title, duration: cur.duration, position: 180 }), 'YouTube Music');
      if (ev.type === TrackEventType.ReadyToLog) logged.push(ev.nowPlaying);
      now += 500;
      t.process(sample({ title: next.title, duration: NaN, position: NaN, isPlaying: false }), 'YouTube Music');
      now += 300;
      t.process(sample({ title: next.title, duration: next.duration, position: 0, isPlaying: false }), 'YouTube Music');
      now += 200;
      t.process(sample({ title: next.title, duration: next.duration, position: 0.2, isPlaying: true }), 'YouTube Music');
    }
    check('all 3 completed tracks emitted ReadyToLog', logged.length === 3, `logged=${logged.length}`);
    for (let i = 0; i < logged.length; i++) {
      check(`Track ${i + 1} listened ~180s without carryover`, logged[i].title === songs[i].title && logged[i].listenedMs >= 170_000 && logged[i].listenedMs <= 190_000, `title=${logged[i].title} listened=${logged[i].listenedMs}`);
    }
    check('Track 4 starts fresh near 0ms', t.currentListenMs <= 1_000, `current=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[9] Video resets first (emptied + paused loadedmetadata at pos=0) while metadata lags');
{
  const t = new PlaybackTracker();
  let now = 70_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Song A', duration: 200, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 190; pos += 10) {
      now += 10_000;
      t.process(sample({ title: 'Song A', duration: 200, position: pos }), 'YouTube Music');
    }
    // <video> fires emptied (NaN) while metadata still says Song A
    now += 8_000;
    const evEmptied = t.process(sample({ title: 'Song A', duration: NaN, position: NaN, isPlaying: false }), 'YouTube Music');
    check('emptied does not finalize prematurely or corrupt position', evEmptied.type === TrackEventType.StillPlaying);
    // <video> fires loadedmetadata at pos=0, isPlaying=false with Song A still in MediaSession
    now += 200;
    const evReset = t.process(sample({ title: 'Song A', duration: 240, position: 0, isPlaying: false }), 'YouTube Music');
    check('paused loadedmetadata at pos=0 emits ReadyToLog for Song A', evReset.type === TrackEventType.ReadyToLog, `got ${evReset.type}`);
    if (evReset.type === TrackEventType.ReadyToLog) {
      check('Song A pauseCount === 0 on track end', evReset.nowPlaying.pauseCount === 0, `pauses=${evReset.nowPlaying.pauseCount}`);
      check('Song A listened ~198s', evReset.nowPlaying.listenedMs >= 190_000 && evReset.nowPlaying.listenedMs <= 205_000, `listened=${evReset.nowPlaying.listenedMs}`);
    }
    // Shortly after, Song B metadata arrives at pos=1s — must NOT double-log Song A
    now += 1_000;
    const evMetaCatchup = t.process(sample({ title: 'Song B', duration: 240, position: 1, isPlaying: true }), 'YouTube Music');
    check('metadata catchup does not double-log', evMetaCatchup.type === TrackEventType.NoAction, `got ${evMetaCatchup.type}`);
    check('Song B starts clean', t.currentListenMs === 0, `current=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[10] Throttled/background wrap-around finalizes; mid-song backward seek does not');
{
  // Foreground 11s gap landing at pos=6s
  const t = new PlaybackTracker();
  let now = 80_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Song A', duration: 200, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 195; pos += 10) {
      now += 10_000;
      t.process(sample({ title: 'Song A', duration: 200, position: Math.min(pos, 195) }), 'YouTube Music');
    }
    now += 11_000;
    const evWrap = t.process(sample({ title: 'Song A', duration: 200, position: 6 }), 'YouTube Music');
    check('11s gap wrap-around to 6s emits ReadyToLog', evWrap.type === TrackEventType.ReadyToLog, `got ${evWrap.type}`);
  } finally {
    Date.now = realNow;
  }

  // Hidden-tab 60s gap landing at pos=18s
  const tHidden = new PlaybackTracker();
  now = 82_000_000;
  Date.now = () => now;
  try {
    tHidden.process(sample({ title: 'Song A', duration: 200, position: 0 }), 'YouTube Music');
    for (let pos = 30; pos <= 150; pos += 30) {
      now += 30_000;
      tHidden.process(sample({ title: 'Song A', duration: 200, position: pos }), 'YouTube Music');
    }
    now += 60_000;
    const evHiddenWrap = tHidden.process(sample({ title: 'Song A', duration: 200, position: 18 }), 'YouTube Music');
    check('60s hidden-tab wrap-around to 18s emits ReadyToLog', evHiddenWrap.type === TrackEventType.ReadyToLog, `got ${evHiddenWrap.type}`);
  } finally {
    Date.now = realNow;
  }

  // Mid-song backward seeks must NOT finalize and MUST increment seekCount
  const tSeek = new PlaybackTracker();
  now = 84_000_000;
  Date.now = () => now;
  try {
    tSeek.process(sample({ title: 'Long Song', duration: 220, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 120; pos += 10) {
      now += 10_000;
      tSeek.process(sample({ title: 'Long Song', duration: 220, position: pos }), 'YouTube Music');
    }
    now += 5_000;
    const ev1 = tSeek.process(sample({ title: 'Long Song', duration: 220, position: 30 }), 'YouTube Music');
    check('mid-song seek 120s -> 30s does not finalize', ev1.type === TrackEventType.StillPlaying);

    now += 175_000;
    tSeek.process(sample({ title: 'Long Song', duration: 220, position: 205 }), 'YouTube Music');
    now += 5_000;
    const ev2 = tSeek.process(sample({ title: 'Long Song', duration: 220, position: 120 }), 'YouTube Music');
    check('near-end seek 205s -> 120s does not finalize', ev2.type === TrackEventType.StillPlaying);

    // Pause 5 min, resume, then seek 120s -> 60s
    now += 5_000;
    tSeek.process(sample({ title: 'Long Song', duration: 220, position: 120, isPlaying: false }), 'YouTube Music');
    now += 300_000;
    tSeek.process(sample({ title: 'Long Song', duration: 220, position: 120, isPlaying: true }), 'YouTube Music');
    now += 2_000;
    const sBack = sample({ title: 'Long Song', duration: 220, position: 60, isPlaying: true });
    const ev3 = tSeek.process(sBack, 'YouTube Music');
    check('post-pause seek 120s -> 60s does not finalize', ev3.type === TrackEventType.StillPlaying);
    const snap = tSeek.buildLiveSnapshot(sBack, 'YouTube Music');
    check('all 3 backward seeks counted', snap.seekCount === 3, `seeks=${snap.seekCount}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[11] Plain YouTube metadata refinement vs videoId change vs YTMusic mini-player nav');
{
  const t = new PlaybackTracker();
  let now = 90_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    // Plain YouTube mid-playback refinement keeps accumulated listen time
    t.process(sample({ url: 'https://www.youtube.com/watch?v=vid1', mediaId: 'vid1', title: 'Raw Video Title', artist: 'Channel', duration: 200, position: 0 }), 'YouTube');
    for (let pos = 10; pos <= 40; pos += 10) {
      now += 10_000;
      t.process(sample({ url: 'https://www.youtube.com/watch?v=vid1', mediaId: 'vid1', title: 'Raw Video Title', artist: 'Channel', duration: 200, position: pos }), 'YouTube');
    }
    now += 5_000;
    const evRefine = t.process(sample({ url: 'https://www.youtube.com/watch?v=vid1', mediaId: 'vid1', isMetadataRefinement: true, title: 'Clean Song', artist: 'Real Artist', duration: 200, position: 45 }), 'YouTube');
    check('plain YouTube refinement stays StillPlaying', evRefine.type === TrackEventType.StillPlaying);
    check('plain YouTube refinement preserves listen time', t.currentListenMs >= 40_000, `current=${t.currentListenMs}`);

    // Continue past 50% and change mediaId (same or different title) -> finalizes previous video
    for (let pos = 55; pos <= 125; pos += 10) {
      now += 10_000;
      t.process(sample({ url: 'https://www.youtube.com/watch?v=vid1', mediaId: 'vid1', title: 'Clean Song', artist: 'Real Artist', duration: 200, position: pos }), 'YouTube');
    }
    now += 5_000;
    const evNextVid = t.process(sample({ url: 'https://www.youtube.com/watch?v=vid2', mediaId: 'vid2', title: 'Clean Song', artist: 'Real Artist', duration: 200, position: 1 }), 'YouTube');
    check('changing mediaId on plain YouTube finalizes previous video', evNextVid.type === TrackEventType.ReadyToLog, `got ${evNextVid.type}`);
  } finally {
    Date.now = realNow;
  }

  // YTMusic navigation from /watch?v=AAA to / (mediaId: undefined) keeps same session uninterrupted
  const tNav = new PlaybackTracker();
  now = 95_000_000;
  Date.now = () => now;
  try {
    tNav.process(sample({ url: 'https://music.youtube.com/watch?v=AAA', mediaId: 'AAA', title: 'Song X', duration: 200, position: 0 }), 'YouTube Music');
    now += 30_000;
    tNav.process(sample({ url: 'https://music.youtube.com/watch?v=AAA', mediaId: 'AAA', title: 'Song X', duration: 200, position: 30 }), 'YouTube Music');
    now += 10_000;
    const evNav = tNav.process(sample({ url: 'https://music.youtube.com/', mediaId: undefined, title: 'Song X', duration: 200, position: 40 }), 'YouTube Music');
    check('YTMusic mini-player nav to / stays StillPlaying', evNav.type === TrackEventType.StillPlaying);
    check('YTMusic mini-player nav preserves listen time', tNav.currentListenMs >= 39_000, `current=${tNav.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[12] Accurate totalPauseDurationMs across pause/resume and serialize/restore');
{
  const t = new PlaybackTracker();
  let now = 100_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0, isPlaying: true }), 'Spotify Web');
    now += 20_000;
    t.process(sample({ position: 20, isPlaying: true }), 'Spotify Web');
    now += 5_000;
    t.process(sample({ position: 25, isPlaying: false }), 'Spotify Web'); // pause starts
    now += 120_000; // paused for 2 minutes
    const serialized = t.serializeAll();
    const restored = new PlaybackTracker();
    restored.restoreFrom(serialized);
    restored.process(sample({ position: 25, isPlaying: true }), 'Spotify Web'); // resume
    for (let pos = 35; pos <= 155; pos += 10) {
      now += 10_000;
      restored.process(sample({ position: pos, isPlaying: true }), 'Spotify Web');
    }
    const evStop = restored.onPlaybackStopped(1);
    check('stop after pause/resume emits ReadyToLog', evStop.type === TrackEventType.ReadyToLog, `got ${evStop.type}`);
    if (evStop.type === TrackEventType.ReadyToLog) {
      check('pauseCount === 1', evStop.nowPlaying.pauseCount === 1, `pauseCount=${evStop.nowPlaying.pauseCount}`);
      check('totalPauseDurationMs ~120s (not 0 or 5s)', evStop.nowPlaying.totalPauseDurationMs >= 119_000 && evStop.nowPlaying.totalPauseDurationMs <= 121_000, `pauseMs=${evStop.nowPlaying.totalPauseDurationMs}`);
    }
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[13] 1.5x and 2.0x playbackRate without false seeks + wrap-around');
{
  for (const rate of [1.5, 2.0]) {
    const t = new PlaybackTracker();
    let now = 110_000_000;
    const realNow = Date.now;
    Date.now = () => now;
    try {
      t.process(sample({ duration: 200, position: 0, playbackRate: rate }), 'YouTube Music');
      for (let i = 1; i <= 12; i++) {
        now += 10_000;
        const pos = Math.min(i * 10 * rate, 196);
        t.process(sample({ duration: 200, position: pos, playbackRate: rate }), 'YouTube Music');
      }
      const snap = t.buildLiveSnapshotForTab(1);
      check(`${rate}x playback does not trigger false seeks`, snap?.seekCount === 0, `seeks=${snap?.seekCount}`);
      now += 10_000;
      const evWrap = t.process(sample({ duration: 200, position: 8, playbackRate: rate }), 'YouTube Music');
      check(`${rate}x wrap-around emits ReadyToLog`, evWrap.type === TrackEventType.ReadyToLog, `got ${evWrap.type}`);
    } finally {
      Date.now = realNow;
    }
  }
}

console.log('\n[14] Pre-roll & mid-roll isAd freeze behavior');
{
  const t = new PlaybackTracker();
  let now = 120_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    const preAd = t.process(sample({ title: 'Ad', artist: '', position: 5, duration: 15, isAd: true }), 'YouTube');
    check('pre-roll ad with no prior session returns NoAction', preAd.type === TrackEventType.NoAction, `got ${preAd.type}`);
    check('pre-roll ad does not create active tab', t.activeTabCount === 0, `count=${t.activeTabCount}`);

    t.process(sample({ title: 'Song A', duration: 200, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 60; pos += 10) {
      now += 10_000;
      t.process(sample({ title: 'Song A', duration: 200, position: pos }), 'YouTube Music');
    }
    const listenBeforeAd = t.currentListenMs;
    now += 30_000;
    const midAd = t.process(sample({ title: 'Advertisement', artist: 'Brand', duration: 30, position: 15, isAd: true }), 'YouTube Music');
    check('mid-roll ad freezes without finalizing', midAd.type === TrackEventType.StillPlaying, `got ${midAd.type}`);
    check('mid-roll ad does not accrue listen time', t.currentListenMs === listenBeforeAd, `before=${listenBeforeAd} after=${t.currentListenMs}`);
    now += 10_000;
    const afterAd = t.process(sample({ title: 'Song A', duration: 200, position: 70 }), 'YouTube Music');
    check('resuming song after ad stays StillPlaying', afterAd.type === TrackEventType.StillPlaying, `got ${afterAd.type}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[15] isBuffering freeze behavior (no phantom time, no false pause)');
{
  const t = new PlaybackTracker();
  let now = 130_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ position: 0, isPlaying: true }), 'Spotify Web');
    now += 20_000;
    t.process(sample({ position: 20, isPlaying: true }), 'Spotify Web');
    const beforeBuf = t.currentListenMs;
    now += 25_000;
    const bufEv = t.process(sample({ position: 20, isPlaying: false, isBuffering: true }), 'Spotify Web');
    check('buffering returns StillPlaying', bufEv.type === TrackEventType.StillPlaying, `got ${bufEv.type}`);
    check('buffering does not accrue phantom time', t.currentListenMs === beforeBuf, `before=${beforeBuf} after=${t.currentListenMs}`);
    now += 5_000;
    t.process(sample({ position: 25, isPlaying: true, isBuffering: false }), 'Spotify Web');
    const snap = t.buildLiveSnapshotForTab(1);
    check('buffering does not increment pauseCount', snap?.pauseCount === 0, `pauses=${snap?.pauseCount}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[16] hasAdvancingPosition stall protection + stuck-at-0 1.1x cap');
{
  // Advancing player that freezes mid-track stops accruing
  const t = new PlaybackTracker();
  let now = 140_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ duration: 200, position: 0 }), 'YouTube Music');
    now += 10_000; t.process(sample({ duration: 200, position: 10 }), 'YouTube Music');
    now += 10_000; t.process(sample({ duration: 200, position: 20 }), 'YouTube Music');
    const beforeFreeze = t.currentListenMs;
    for (let i = 0; i < 6; i++) {
      now += 10_000;
      t.process(sample({ duration: 200, position: 20 }), 'YouTube Music');
    }
    check('stalled advancing player stops accruing', t.currentListenMs === beforeFreeze, `before=${beforeFreeze} after=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }

  // Stuck-at-0 player uses tighter 1.1x duration cap
  const tStuck = new PlaybackTracker();
  now = 145_000_000;
  Date.now = () => now;
  try {
    tStuck.process(sample({ duration: 100, position: 0 }), 'Spotify Web');
    for (let i = 0; i < 40; i++) {
      now += 10_000;
      tStuck.process(sample({ duration: 100, position: 0 }), 'Spotify Web');
    }
    check('stuck-at-0 accrual bounded by 1.1x duration cap', tStuck.currentListenMs <= 100_000 * 1.1 + 1_000, `listened=${tStuck.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[17] 3-hour sleep gap on positionless player does not inflate listen time');
{
  const t = new PlaybackTracker();
  let now = 150_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ duration: 240, position: NaN }), 'Spotify Web');
    now += 20_000;
    t.process(sample({ duration: 240, position: NaN }), 'Spotify Web');
    // Laptop sleeps for 3 hours while tab was left open
    now += 3 * 60 * 60 * 1000;
    t.process(sample({ duration: 240, position: NaN }), 'Spotify Web');
    check('3-hour sleep gap bounded (<= 40s total)', t.currentListenMs <= 40_000, `listened=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[18] Near-end accruePendingListenTime cap');
{
  const t = new PlaybackTracker();
  let now = 160_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ duration: 180, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 170; pos += 10) {
      now += 10_000;
      t.process(sample({ duration: 180, position: pos }), 'YouTube Music');
    }
    now += 9_000;
    t.process(sample({ duration: 180, position: 179 }), 'YouTube Music');
    now += 15_000; // tab closed 15s later
    const ev = t.onPlaybackStopped(1);
    check('near-end stop emits ReadyToLog', ev.type === TrackEventType.ReadyToLog, `got ${ev.type}`);
    if (ev.type === TrackEventType.ReadyToLog) {
      check('remaining tail capped near track end (<= 182s)', ev.nowPlaying.listenedMs <= 182_000, `listened=${ev.nowPlaying.listenedMs}`);
    }
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[19] Lazy metadata hydration preserves & accrues listen time');
{
  const t = new PlaybackTracker();
  let now = 170_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    // Initial sample from document.title before MediaSession hydrates
    t.process(sample({ title: 'Artist X - Song Y', artist: '', album: '', duration: 200, position: 0 }), 'Spotify Web');
    now += 5_000;
    t.process(sample({ title: 'Artist X - Song Y', artist: '', album: '', duration: 200, position: 5 }), 'Spotify Web');
    // MediaSession hydrates title + artist
    now += 5_000;
    const evHydrate1 = t.process(sample({ title: 'Song Y', artist: 'Artist X', album: '', duration: 200, position: 10 }), 'Spotify Web');
    check('early title-split hydration stays StillPlaying', evHydrate1.type === TrackEventType.StillPlaying);
    check('early title-split hydration preserves & accrues time (~10s)', t.currentListenMs >= 9_000 && t.currentListenMs <= 11_000, `listened=${t.currentListenMs}`);
    // Later album fills in
    now += 10_000;
    const evHydrate2 = t.process(sample({ title: 'Song Y', artist: 'Artist X', album: 'Deluxe Album', duration: 200, position: 20 }), 'Spotify Web');
    check('album hydration stays StillPlaying', evHydrate2.type === TrackEventType.StillPlaying);
    check('album hydration preserves & accrues time (~20s)', t.currentListenMs >= 19_000 && t.currentListenMs <= 21_000, `listened=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[20] getBestTabId prefers playing tab over newer paused tab');
{
  const t = new PlaybackTracker();
  let now = 180_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ tabId: 1, title: 'Playing Song', isPlaying: true, position: 10 }), 'YouTube Music');
    now += 5_000;
    t.process(sample({ tabId: 2, title: 'Paused Song', isPlaying: false, position: 20 }), 'Spotify Web');
    check('getBestTabId picks playing tab 1 over newer paused tab 2', t.getBestTabId() === 1, `got ${t.getBestTabId()}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[21] setTabMuted stops accrual immediately');
{
  const t = new PlaybackTracker();
  let now = 190_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ tabId: 1, position: 0, isMuted: false }), 'Spotify Web');
    now += 20_000;
    t.process(sample({ tabId: 1, position: 20, isMuted: false }), 'Spotify Web');
    now += 5_000;
    t.setTabMuted(1, true); // browser tab mute toggled
    const afterMute = t.currentListenMs;
    check('setTabMuted credits unmuted time up to mute (~25s)', afterMute >= 24_000 && afterMute <= 26_000, `listened=${afterMute}`);
    now += 30_000;
    t.process(sample({ tabId: 1, position: 50, isMuted: true }), 'Spotify Web');
    check('muted tab stops accruing', t.currentListenMs === afterMute, `before=${afterMute} after=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[22] buildLiveSnapshotForTab extrapolates read-only without mutating');
{
  const t = new PlaybackTracker();
  let now = 200_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ tabId: 1, duration: 200, position: 0 }), 'Spotify Web');
    now += 20_000;
    t.process(sample({ tabId: 1, duration: 200, position: 20 }), 'Spotify Web');
    const storedBefore = t.currentListenMs;
    now += 7_000;
    const snap = t.buildLiveSnapshotForTab(1);
    check('live snapshot extrapolates +7s (~27s)', snap !== null && snap.listenedMs >= 26_000 && snap.listenedMs <= 28_000, `snap=${snap?.listenedMs}`);
    check('stored accumulatedListenMs untouched', t.currentListenMs === storedBefore, `before=${storedBefore} after=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[23] Transient album drop preserves session & album without splitting');
{
  const t = new PlaybackTracker();
  let now = 210_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Song Z', artist: 'Artist Z', album: 'Album Y', duration: 200, position: 0 }), 'Spotify Web');
    now += 20_000;
    t.process(sample({ title: 'Song Z', artist: 'Artist Z', album: 'Album Y', duration: 200, position: 20 }), 'Spotify Web');
    now += 10_000;
    const evDrop = t.process(sample({ title: 'Song Z', artist: 'Artist Z', album: '', duration: 200, position: 30 }), 'Spotify Web');
    check('transient album drop stays StillPlaying', evDrop.type === TrackEventType.StillPlaying, `got ${evDrop.type}`);
    check('transient album drop keeps listen time (~30s)', t.currentListenMs >= 29_000 && t.currentListenMs <= 31_000, `listened=${t.currentListenMs}`);
    const snap = t.buildLiveSnapshotForTab(1);
    check('transient album drop preserves Album Y', snap?.album === 'Album Y', `album="${snap?.album}"`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[24] isBuffering freeze does NOT clobber lastRaw.isPlaying or duration');
{
  const t = new PlaybackTracker();
  let now = 220_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Buffer Song', duration: 200, position: 0, isPlaying: true }), 'YouTube Music');
    now += 20_000;
    t.process(sample({ title: 'Buffer Song', duration: 200, position: 20, isPlaying: true }), 'YouTube Music');
    now += 5_000;
    t.process(sample({ title: 'Buffer Song', duration: NaN, position: 20, isPlaying: false, isBuffering: true }), 'YouTube Music');
    const snap = t.buildLiveSnapshotForTab(1);
    check('snapshot preserves isPlaying=true during buffering', snap?.isPlaying === true, `isPlaying=${snap?.isPlaying}`);
    check('snapshot preserves durationMs=200000 during buffering', snap?.durationMs === 200_000, `dur=${snap?.durationMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[25] isEarlyTitleSplitHydration word-boundary guard ("Me" vs "Time")');
{
  const t = new PlaybackTracker();
  let now = 230_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Time', artist: '', album: '', duration: 180, position: 0 }), 'Spotify Web');
    now += 10_000;
    t.process(sample({ title: 'Time', artist: '', album: '', duration: 180, position: 10 }), 'Spotify Web');
    now += 2_000;
    t.process(sample({ title: 'Me', artist: 'Taylor Swift', album: '', duration: 180, position: 12 }), 'Spotify Web');
    check('"Me" does NOT falsely hydrate into "Time" (listen resets)', t.currentListenMs === 0, `listened=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[26] sweepStaleSessions after 3-hour sleep sets endedAtMs near lastPollTime');
{
  const t = new PlaybackTracker();
  let now = 240_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Sleep Song', duration: 200, position: 0 }), 'YouTube Music');
    for (let pos = 10; pos <= 120; pos += 10) {
      now += 10_000;
      t.process(sample({ title: 'Sleep Song', duration: 200, position: pos }), 'YouTube Music');
    }
    const lastActiveAt = now;
    // Laptop sleeps for 3 hours before stale sweep runs
    now += 3 * 60 * 60 * 1000;
    const swept = t.sweepStaleSessions(150_000);
    check('one session swept after sleep', swept.length === 1, `got ${swept.length}`);
    if (swept.length === 1 && swept[0].event.type === TrackEventType.ReadyToLog) {
      const ev = swept[0].event;
      check('endedAtMs reflects pre-sleep end (lastActiveAt + grace), not wake time',
        typeof ev.endedAtMs === 'number' &&
        ev.endedAtMs >= lastActiveAt &&
        ev.endedAtMs <= lastActiveAt + 20_000,
        `endedAtMs=${ev.endedAtMs} lastActiveAt=${lastActiveAt} now=${now}`);
    }
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[27] Unicode NFC equivalence & non-Latin early title-split hydration');
{
  const t = new PlaybackTracker();
  let now = 250_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({ title: 'Cafe\u0301', artist: 'Bjo\u0308rk', album: '', duration: 200, position: 0 }), 'Spotify Web');
    now += 15_000;
    t.process(sample({ title: 'Cafe\u0301', artist: 'Bjo\u0308rk', album: '', duration: 200, position: 15 }), 'Spotify Web');
    now += 10_000;
    const evNfc = t.process(sample({ title: 'Caf\u00e9', artist: 'Bj\u00f6rk', album: '', duration: 200, position: 25 }), 'Spotify Web');
    check('NFD -> NFC transition stays StillPlaying', evNfc.type === TrackEventType.StillPlaying, `got ${evNfc.type}`);
    check('NFD -> NFC preserves & accrues listen time (~25s)', t.currentListenMs >= 24_000 && t.currentListenMs <= 26_000, `listened=${t.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }

  // Non-Latin early title-split hydration: "米津玄師 - Lemon" -> "Lemon" merges, "あい" inside "あいう" does not
  const tCjk = new PlaybackTracker();
  now = 255_000_000;
  Date.now = () => now;
  try {
    tCjk.process(sample({ title: '米津玄師 - Lemon', artist: '', album: '', duration: 200, position: 0 }), 'YouTube Music');
    now += 8_000;
    tCjk.process(sample({ title: '米津玄師 - Lemon', artist: '', album: '', duration: 200, position: 8 }), 'YouTube Music');
    now += 4_000;
    const evMerge = tCjk.process(sample({ title: 'Lemon', artist: '米津玄師', album: '', duration: 200, position: 12 }), 'YouTube Music');
    check('non-Latin delimited title-split hydration stays StillPlaying', evMerge.type === TrackEventType.StillPlaying, `got ${evMerge.type}`);
    check('non-Latin delimited title-split hydration preserves listen time (~12s)', tCjk.currentListenMs >= 11_000 && tCjk.currentListenMs <= 13_000, `listened=${tCjk.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }

  const tSub = new PlaybackTracker();
  now = 260_000_000;
  Date.now = () => now;
  try {
    tSub.process(sample({ title: 'あいう', artist: '', album: '', duration: 200, position: 0 }), 'YouTube Music');
    now += 10_000;
    tSub.process(sample({ title: 'あいう', artist: '', album: '', duration: 200, position: 10 }), 'YouTube Music');
    now += 2_000;
    tSub.process(sample({ title: 'あい', artist: '歌手', album: '', duration: 200, position: 12 }), 'YouTube Music');
    check('"あい" does NOT falsely hydrate into "あいう"', tSub.currentListenMs === 0, `listened=${tSub.currentListenMs}`);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[28] PlaybackTracker getTabIds(), getEarliestPlayingLastPollTime(), and transient raw field stripping');
{
  const mt = new PlaybackTracker();
  let now = 270_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    mt.process(sample({
      tabId: 11,
      isPlaying: true,
      title: 'Playing Song',
      artist: 'Playing Artist',
      ytDescriptionMetadata: { artist: 'A', title: 'B', source: 'description' },
      ytMusicTagMetadata: { artist: 'A', title: 'B' },
      channelName: 'Some Channel',
    }), 'YouTube');
    const playingPoll = now;
    now += 3_000;
    mt.process(sample({
      tabId: 22,
      isPlaying: false,
      title: 'Paused Song',
      artist: 'Paused Artist',
    }), 'Spotify Web');

    const tabIds = mt.getTabIds();
    const earliest = mt.getEarliestPlayingLastPollTime();
    const internalRaw = mt.trackers.get(11)?.lastRaw;
    check('getTabIds() returns both active tabs', tabIds.includes(11) && tabIds.includes(22) && tabIds.length === 2, `got ${JSON.stringify(tabIds)}`);
    check('getEarliestPlayingLastPollTime() ignores paused tabs and returns playing poll time', earliest === playingPoll, `earliest=${earliest} expected=${playingPoll}`);
    check('lastRaw strips transient YouTube metadata expandos',
      internalRaw !== null &&
      internalRaw?.ytDescriptionMetadata === undefined &&
      internalRaw?.ytMusicTagMetadata === undefined &&
      internalRaw?.channelName === undefined);
  } finally {
    Date.now = realNow;
  }
}

console.log('\n[29] Early plain-YouTube isMetadataRefinement vs replay boundary');
{
  const t = new PlaybackTracker();
  let now = 280_000_000;
  const realNow = Date.now;
  Date.now = () => now;
  try {
    t.process(sample({
      url: 'https://www.youtube.com/watch?v=vid_early',
      mediaId: 'vid_early',
      title: 'aleemrk - Living In The City (Official Music Video)',
      artist: 'aleemrk',
      duration: 200,
      position: 0.2,
    }), 'YouTube');
    now += 600;
    const evEarly = t.process(sample({
      url: 'https://www.youtube.com/watch?v=vid_early',
      mediaId: 'vid_early',
      isMetadataRefinement: true,
      title: 'Living In The City',
      artist: 'aleemrk',
      duration: 200,
      position: 0.8,
    }), 'YouTube');
    check('early plain YouTube isMetadataRefinement at 0.8s stays StillPlaying',
      evEarly.type === TrackEventType.StillPlaying,
      `got ${evEarly.type}`);

    for (let pos = 10.8; pos <= 180.8; pos += 10) {
      now += 10_000;
      t.process(sample({
        url: 'https://www.youtube.com/watch?v=vid_early',
        mediaId: 'vid_early',
        title: 'Living In The City',
        artist: 'aleemrk',
        duration: 200,
        position: pos,
      }), 'YouTube');
    }
    now += 5_000;
    const evReplay = t.process(sample({
      url: 'https://www.youtube.com/watch?v=vid_early',
      mediaId: 'vid_early',
      title: 'Living In The City',
      artist: 'aleemrk',
      duration: 200,
      position: 1,
    }), 'YouTube');
    check('replay after 180s -> 1s still finalizes ReadyToLog',
      evReplay.type === TrackEventType.ReadyToLog,
      `got ${evReplay.type}`);
    if (evReplay.type === TrackEventType.ReadyToLog) {
      check('refined title preserved on finalized play',
        evReplay.nowPlaying.title === 'Living In The City' && evReplay.nowPlaying.artist === 'aleemrk',
        JSON.stringify(evReplay.nowPlaying));
    }
  } finally {
    Date.now = realNow;
  }
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
