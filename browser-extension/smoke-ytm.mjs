// Smoke test for YouTube Music 3-way reconciliation & 1h background session tracking.
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-ytm-'));
const reconcileOut = join(dir, 'ytm-reconcile.mjs');
const trackerOut = join(dir, 'tracker.mjs');

await Promise.all([
  esbuild.build({
    entryPoints: ['src/content/ytm-reconcile.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: reconcileOut,
    logLevel: 'silent',
  }),
  esbuild.build({
    entryPoints: ['src/background/tracker.ts'],
    bundle: true,
    format: 'esm',
    platform: 'node',
    target: 'node18',
    outfile: trackerOut,
    logLevel: 'silent',
  }),
]);

const { reconcileYtmMetadata, titlesAlign, stripTopicSuffix } = await import(pathToFileURL(reconcileOut).href);
const { PlaybackTracker } = await import(pathToFileURL(trackerOut).href);

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  if (cond) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

console.log('\n[1] reconcileYtmMetadata: all 6 reconciliation cases');
{
  // 1. In-sync foreground
  const r1 = reconcileYtmMetadata(
    { title: 'Starlight', artist: 'Muse', album: 'Black Holes' },
    { title: 'Starlight', artist: 'Muse', album: 'Black Holes and Revelations' },
    { videoId: 'vid1', title: 'Starlight', author: 'Muse - Topic' },
  );
  check('in-sync keeps rich DOM album & artist', r1.title === 'Starlight' && r1.artist === 'Muse' && r1.album === 'Black Holes and Revelations' && !r1.domStale);

  // 2. Stale mediaSession (frozen on Song 1 while DOM + player moved to Song 2)
  const r2 = reconcileYtmMetadata(
    { title: 'Song One', artist: 'Artist One', album: 'Album One' },
    { title: 'Song Two', artist: 'Artist Two', album: 'Album Two' },
    { videoId: 'vid2', title: 'Song Two', author: 'Artist Two - Topic' },
  );
  check('stale mediaSession uses DOM Song Two', r2.title === 'Song Two' && r2.artist === 'Artist Two' && r2.album === 'Album Two' && !r2.domStale);

  // 3. Stale ytmusic-player-bar DOM (frozen on Song 1 while mediaSession + player moved to Song 2)
  const r3 = reconcileYtmMetadata(
    { title: 'Song Two', artist: 'Artist Two', album: 'Album Two' },
    { title: 'Song One', artist: 'Artist One', album: 'Album One' },
    { videoId: 'vid2', title: 'Song Two', author: 'Artist Two - Topic' },
  );
  check('stale DOM uses mediaSession Song Two & flags domStale', r3.title === 'Song Two' && r3.artist === 'Artist Two' && r3.album === 'Album Two' && r3.domStale);

  // 4. Both mediaSession & DOM frozen on Song 1 while #movie_player moved to Song 2
  const r4 = reconcileYtmMetadata(
    { title: 'Song One', artist: 'Artist One', album: 'Album One' },
    { title: 'Song One', artist: 'Artist One', album: 'Album One' },
    { videoId: 'vid2', title: 'Song Two', author: 'Artist Two - Topic' },
  );
  check('both stale falls back to player title + stripped Topic author', r4.title === 'Song Two' && r4.artist === 'Artist Two' && r4.album === '' && r4.domStale);
  check('stripTopicSuffix trims " - Topic"', stripTopicSuffix('Artist Two - Topic') === 'Artist Two');

  // 5. Music video title alignment + short word-boundary guard
  check('word boundary matches "One" inside "One (Official Music Video)"', titlesAlign('One', 'One (Official Music Video)'));
  check('word boundary rejects "One" inside "Alone"', !titlesAlign('One', 'Alone'));

  // 6. Player unavailable (null): prefers DOM over stale mediaSession; omits mismatched album
  const r6a = reconcileYtmMetadata(
    { title: 'Song One', artist: 'Artist One', album: 'Album One' },
    { title: 'Song Two', artist: 'Artist Two', album: '' },
    null,
  );
  check('player=null prefers DOM and does not leak Song One album', r6a.title === 'Song Two' && r6a.artist === 'Artist Two' && r6a.album === '' && !r6a.domStale);

  const r6b = reconcileYtmMetadata(
    { title: 'Song Two', artist: 'Artist Two', album: 'Album Two' },
    { title: 'Song Two', artist: 'Artist Two', album: '' },
    null,
  );
  check('player=null keeps aligned mediaSession album when DOM omits it', r6b.album === 'Album Two');
}

console.log('\n[2] PlaybackTracker: 1-hour background YTMusic session (20 x 3-min songs + delayed hydration)');
{
  const realDateNow = Date.now;
  let fakeNow = 1_700_000_000_000;
  Date.now = () => fakeNow;

  try {
    const tracker = new PlaybackTracker();
    const logged = [];

    function sample(title, artist, album, mediaId, posSec, durSec = 180) {
      const ev = tracker.process({
        url: 'https://music.youtube.com/',
        title,
        artist,
        album,
        duration: durSec,
        position: posSec,
        isPlaying: true,
        volume: 1,
        isMuted: false,
        playbackRate: 1,
        tabId: 1,
        timestamp: fakeNow,
        mediaId,
      }, 'YouTube Music');
      if (ev.type === 'ReadyToLog') {
        logged.push(ev.nowPlaying);
      }
    }

    for (let i = 1; i <= 20; i++) {
      const vid = `vid_${i}`;
      const title = `Track ${i}`;
      // Simulate #movie_player reporting single author first, then ytmusic-player-bar
      // hydrating full artist list & album mid-track with the same mediaId.
      sample(title, `Artist ${i}`, '', vid, 0, 180);
      fakeNow += 30_000;
      sample(title, `Artist ${i}, Featured ${i}`, `Album ${i}`, vid, 30, 180);
      fakeNow += 60_000;
      sample(title, `Artist ${i}, Featured ${i}`, `Album ${i}`, vid, 90, 180);
      fakeNow += 60_000;
      sample(title, `Artist ${i}, Featured ${i}`, `Album ${i}`, vid, 150, 180);
      fakeNow += 30_000;
      // Next song starts
    }
    const stopEv = tracker.onPlaybackStopped(1);
    if (stopEv.type === 'ReadyToLog') {
      logged.push(stopEv.nowPlaying);
    }

    check('all 20 songs logged separately', logged.length === 20, `logged=${logged.length}`);
    check('no song inflated near 1h', logged.length === 20 && logged.every(p => p.listenedMs >= 165_000 && p.listenedMs <= 195_000), `min=${Math.min(...logged.map(p => p.listenedMs))}, max=${Math.max(...logged.map(p => p.listenedMs))}`);
    check('hydrated artist & album preserved on Track 1', logged[0]?.artist === 'Artist 1, Featured 1' && logged[0]?.album === 'Album 1', JSON.stringify(logged[0]));
    check('distinct titles Track 1..Track 20', logged.length === 20 && logged.every((p, idx) => p.title === `Track ${idx + 1}`));
  } finally {
    Date.now = realDateNow;
  }
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
