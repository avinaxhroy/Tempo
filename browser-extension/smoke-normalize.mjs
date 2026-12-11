// Smoke test for normalize.ts and site-detect.ts.
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-norm-'));
const normOut = join(dir, 'normalize.mjs');
const siteOut = join(dir, 'site-detect.mjs');

await esbuild.build({
  entryPoints: ['src/background/normalize.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: normOut,
  logLevel: 'silent',
});

await esbuild.build({
  entryPoints: ['src/background/site-detect.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: siteOut,
  logLevel: 'silent',
});

const { normalize, cleanTitle, cleanArtist, cleanAlbum, cleanChannelName, parseYoutubeVideo } = await import(pathToFileURL(normOut).href);
const { shouldTrack, extractSite, getSourceApp } = await import(pathToFileURL(siteOut).href);

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  if (cond) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

function makeNp(over = {}) {
  return {
    title: 'Track',
    artist: 'Artist',
    album: '',
    durationMs: 180_000,
    sourceApp: 'Spotify Web (Browser)',
    isPlaying: true,
    listenedMs: 150_000,
    site: 'Spotify Web',
    skipped: false,
    replayCount: 0,
    isMuted: false,
    completionPercentage: 83,
    pauseCount: 0,
    seekCount: 0,
    contentType: 'MUSIC',
    sessionId: 'sess-1',
    volumeLevel: 1,
    anomalies: [],
    totalPauseDurationMs: 0,
    positionUpdatesCount: 15,
    ...over,
  };
}

console.log('\n[1] Label word-boundary preservation vs actual labels');
{
  const preserved = ['Eminem', 'Demi Lovato', 'My Chemical Romance', 'The Chemical Brothers', 'Remi Wolf', 'Patti LaBelle'];
  for (const name of preserved) {
    const cleaned = cleanArtist(name);
    check(`preserves artist "${name}"`, cleaned === name, `got "${cleaned}"`);
  }

  const labels = ['T-Series', 'EMI Records', 'Sony Music India', 'Universal Music'];
  for (const label of labels) {
    const cleaned = cleanArtist(label);
    check(`filters label "${label}"`, cleaned === '', `got "${cleaned}"`);
  }

  const mixed = cleanArtist('Arijit Singh, T-Series');
  check('keeps real artist when comma-joined with label', mixed === 'Arijit Singh', `got "${mixed}"`);
}

console.log('\n[2] Short track titles preserved vs ads filtered');
{
  const shortTracks = [
    { title: 'i', artist: 'Kendrick Lamar', site: 'Spotify Web' },
    { title: 'Go', artist: 'The Chemical Brothers', site: 'Spotify Web' },
    { title: 'Up', artist: 'Cardi B', site: 'YouTube Music' },
    { title: 'XO', artist: 'EDEN', site: 'YouTube Music' },
    { title: '7', artist: 'Catfish and the Bottlemen', site: 'Spotify Web' },
  ];
  for (const tr of shortTracks) {
    const res = normalize(makeNp(tr));
    check(`short title "${tr.title}" by ${tr.artist} kept`, res !== null && res.title === tr.title, `got ${JSON.stringify(res)}`);
  }

  const ads = [
    { title: 'Advertisement', artist: '', site: 'Spotify Web' },
    { title: 'Spotify', artist: 'Spotify', site: 'Spotify Web' },
    { title: 'Ad', artist: '', site: 'YouTube Music' },
    { title: 'XY', artist: '', site: 'Spotify Web' },
  ];
  for (const ad of ads) {
    const res = normalize(makeNp(ad));
    check(`ad "${ad.title}" filtered`, res === null, `got ${JSON.stringify(res)}`);
  }
}

console.log('\n[3] Dedicated music sites skip non-music keyword filter; plain YouTube filters');
{
  const musicSongs = [
    { title: 'Good News', artist: 'Mac Miller', site: 'Spotify Web' },
    { title: 'How to Save a Life', artist: 'The Fray', site: 'Apple Music Web' },
    { title: 'Highlights', artist: 'Kanye West', site: 'YouTube Music' },
    { title: 'The Recipe', artist: 'Kendrick Lamar', site: 'Tidal Web' },
  ];
  for (const s of musicSongs) {
    const res = normalize(makeNp(s));
    check(`dedicated music site keeps "${s.title}"`, res !== null && res.title === s.title, `got ${JSON.stringify(res)}`);
  }

  const ytNonMusic = [
    { title: 'Minecraft Gameplay Walkthrough Part 1', artist: 'Gamer', site: 'YouTube', sourceApp: 'YouTube (Browser)' },
    { title: 'iPhone 17 Unboxing & Review', artist: 'Tech', site: 'YouTube', sourceApp: 'YouTube (Browser)' },
  ];
  for (const v of ytNonMusic) {
    const res = normalize(makeNp(v));
    check(`plain YouTube filters "${v.title}"`, res === null, `got ${JSON.stringify(res)}`);
  }
}

console.log('\n[4] [...by]+ separator regression');
{
  const titles = ['Baby', 'Cry', 'Fly', 'Born To Die', 'Yellow', 'Blue'];
  for (const t of titles) {
    const parsed = parseYoutubeVideo(`Artist - ${t}`, 'Artist');
    check(`parseYoutubeVideo keeps "${t}" intact`, parsed.title === t, `got "${parsed.title}"`);
  }
  const res = normalize(makeNp({ title: 'Baby', artist: 'Justin Bieber', site: 'YouTube', sourceApp: 'YouTube (Browser)' }));
  check('normalize keeps "Baby" intact', res !== null && res.title === 'Baby', `got ${JSON.stringify(res)}`);
}

console.log('\n[5] Parenthesized titles not mangled; explicit "From ..." extracts album on YouTube');
{
  const keepParentheses = [
    "Don't You (Forget About Me)",
    'Bohemian Rhapsody (Remastered 2011)',
    'Part 1 - The Beginning',
  ];
  for (const title of keepParentheses) {
    const res = normalize(makeNp({ title, artist: 'Band', album: '', site: 'YouTube', sourceApp: 'YouTube (Browser)' }));
    check(`keeps "${title}" intact`, res !== null && res.title === title && res.album === '', `got title="${res?.title}" album="${res?.album}"`);
  }

  const fromMovie = normalize(makeNp({
    title: 'Sunflower (From "Spider-Man: Into the Spider-Verse")',
    artist: 'Post Malone',
    album: '',
    site: 'YouTube',
    sourceApp: 'YouTube (Browser)',
  }));
  check('extracts explicit "From ..." soundtrack album on YouTube', fromMovie !== null && fromMovie.title === 'Sunflower' && fromMovie.album === 'Spider-Man: Into the Spider-Verse', `got title="${fromMovie?.title}" album="${fromMovie?.album}"`);

  const onSpotify = normalize(makeNp({
    title: 'Sunflower (From "Spider-Man")',
    artist: 'Post Malone',
    album: '',
    site: 'Spotify Web',
  }));
  check('does not alter title on dedicated music site', onSpotify !== null && onSpotify.title === 'Sunflower (From "Spider-Man")', `got "${onSpotify?.title}"`);
}

console.log('\n[6] ContentType EP vs Podcast detection');
{
  const epMusic = normalize(makeNp({ title: 'Track One', album: 'Acoustic EP 2', site: 'Bandcamp', sourceApp: 'Bandcamp (Browser)' }));
  check('Acoustic EP 2 stays MUSIC', epMusic !== null && epMusic.contentType === 'MUSIC', `got ${epMusic?.contentType}`);

  const podcastEp = normalize(makeNp({ title: 'Weekly Tech Ep. 42', album: '', site: 'YouTube', sourceApp: 'YouTube (Browser)' }));
  check('Ep. 42 classified as PODCAST', podcastEp !== null && podcastEp.contentType === 'PODCAST', `got ${podcastEp?.contentType}`);
}

console.log('\n[7] Duplicate featuring artist deduplication & title cleanup');
{
  const dedup = normalize(makeNp({
    title: 'SICKO MODE (feat. Drake)',
    artist: 'Travis Scott, Drake',
    site: 'Spotify Web',
  }));
  check('deduplicates feat. Drake', dedup !== null && dedup.artist === 'Travis Scott, Drake', `got "${dedup?.artist}"`);

  const cleaned = cleanTitle('Song Name (Official Lyrical Video) (4K) -');
  check('cleanTitle strips lyrical video, 4K, orphan separator', cleaned === 'Song Name', `got "${cleaned}"`);
}

console.log('\n[8] Site detection & multi-artist YouTube knownArtists matching');
{
  check('music.amazon.co.uk detected', extractSite('https://music.amazon.co.uk/home') === 'Amazon Music');
  check('beta.music.apple.com detected', extractSite('https://beta.music.apple.com/') === 'Apple Music Web');
  check('play.qobuz.com detected', extractSite('https://play.qobuz.com/') === 'Qobuz');
  check('www.wynk.in detected', extractSite('https://www.wynk.in/') === 'Wynk');
  check('mixcloud.com detected & sourceApp formatted', getSourceApp('https://www.mixcloud.com/user/mix') === 'Mixcloud (Browser)');

  const rawMulti = {
    url: 'https://www.youtube.com/watch?v=abc',
    title: 'Collab Song',
    artist: 'Artist One, Artist Two',
    channelName: 'Some Channel',
    album: '',
    duration: 200,
    position: 10,
    isPlaying: true,
    volume: 1,
    isMuted: false,
    playbackRate: 1,
    tabId: 1,
    timestamp: Date.now(),
  };
  check('multi-artist knownArtists match on plain YouTube', shouldTrack(rawMulti, [], ['Artist Two'], []) === true);
  check('blocked channel still wins over knownArtists', shouldTrack(rawMulti, [], ['Artist Two'], ['Some Channel']) === false);
}

console.log('\n[9] Edge-case regressions (balanced parens, numeric ft., Lil Nas X, Commercial)');
{
  const remixFeat = normalize(makeNp({
    title: 'Song (Remix feat. Drake)',
    artist: 'Main Artist',
    site: 'Spotify Web',
  }));
  check('balanced paren featuring preserves "(Remix)"', remixFeat !== null && remixFeat.title === 'Song (Remix)' && remixFeat.artist === 'Main Artist, Drake',
    `got title="${remixFeat?.title}" artist="${remixFeat?.artist}"`);

  const deluxeProd = cleanTitle('Song (Deluxe, prod. Metro Boomin)');
  check('balanced paren prod preserves "(Deluxe)"', deluxeProd === 'Song (Deluxe)', `got "${deluxeProd}"`);

  const featWithProd = normalize(makeNp({
    title: 'Song (feat. Drake, prod. Metro Boomin)',
    artist: '21 Savage',
    site: 'Spotify Web',
  }));
  check('feat with prod strips producer from artist', featWithProd !== null && featWithProd.artist === '21 Savage, Drake',
    `got "${featWithProd?.artist}"`);

  const sixFtUnder = normalize(makeNp({
    title: '6 ft. Under',
    artist: 'Billie Eilish',
    site: 'Spotify Web',
  }));
  check('"6 ft. Under" is NOT split as featuring', sixFtUnder !== null && sixFtUnder.title === '6 ft. Under' && sixFtUnder.artist === 'Billie Eilish',
    `got title="${sixFtUnder?.title}" artist="${sixFtUnder?.artist}"`);

  const lilNasX = normalize(makeNp({
    title: 'Old Town Road (feat. Lil Nas X & Billy Ray Cyrus)',
    artist: 'Diplo',
    site: 'Spotify Web',
  }));
  check('Lil Nas X not mangled by x splitter', lilNasX !== null && lilNasX.artist === 'Diplo, Lil Nas X, Billy Ray Cyrus',
    `got "${lilNasX?.artist}"`);

  const xAmbassadors = normalize(makeNp({
    title: 'Track (feat. X Ambassadors, Static-X, Drake x Future)',
    artist: 'Main Artist',
    site: 'Spotify Web',
  }));
  check('X Ambassadors & Static-X preserved while "Drake x Future" splits',
    xAmbassadors !== null && xAmbassadors.artist === 'Main Artist, X Ambassadors, Static-X, Drake, Future',
    `got "${xAmbassadors?.artist}"`);

  const commercialSong = normalize(makeNp({
    title: 'Commercial',
    artist: 'Lil Baby, Lil Uzi Vert',
    site: 'Spotify Web',
  }));
  check('"Commercial" by Lil Baby NOT dropped as ad', commercialSong !== null && commercialSong.title === 'Commercial',
    `got ${JSON.stringify(commercialSong)}`);

  const commercialAd = normalize(makeNp({
    title: 'Commercial Break',
    artist: '',
    site: 'Spotify Web',
  }));
  check('"Commercial Break" IS dropped as ad', commercialAd === null, `got ${JSON.stringify(commercialAd)}`);
}

console.log('\n[10] Multi-language, Unicode NFC, non-Latin YouTube, and metacharacter artists');
{
  const jpYt = parseYoutubeVideo('米津玄師 - Lemon 【Official Music Video】 （Live）', '米津玄師 公式');
  check('Japanese YouTube title & channel parsed cleanly',
    jpYt.artist === '米津玄師' && jpYt.title === 'Lemon',
    `got title="${jpYt.title}" artist="${jpYt.artist}"`);

  const koYt = parseYoutubeVideo('아이유 - 밤편지 [공식 뮤직비디오]', '아이유 공식');
  check('Korean YouTube title & channel parsed cleanly',
    koYt.artist === '아이유' && koYt.title === '밤편지',
    `got title="${koYt.title}" artist="${koYt.artist}"`);

  const hiYt = parseYoutubeVideo('अरिजीत सिंह - तुम ही हो (ऑफिशियल वीडियो)', 'अरिजीत सिंह');
  check('Hindi/Devanagari YouTube title & channel parsed cleanly',
    hiYt.artist === 'अरिजीत सिंह' && hiYt.title === 'तुम ही हो',
    `got title="${hiYt.title}" artist="${hiYt.artist}"`);

  const ruYt = parseYoutubeVideo('Егор Крид - Самая самая (Официальный клип)', 'Егор Крид');
  check('Cyrillic YouTube title & channel parsed cleanly',
    ruYt.artist === 'Егор Крид' && ruYt.title === 'Самая самая',
    `got title="${ruYt.title}" artist="${ruYt.artist}"`);

  const arYt = parseYoutubeVideo('فيروز - كيفك إنت', 'فيروز');
  check('Arabic YouTube title & channel parsed cleanly',
    arYt.artist === 'فيروز' && arYt.title === 'كيفك إنت',
    `got title="${arYt.title}" artist="${arYt.artist}"`);

  const nfdNorm = normalize(makeNp({
    title: 'Cafe\u0301',
    artist: 'Bjo\u0308rk',
    site: 'Spotify Web',
  }));
  check('NFD accents normalized to NFC',
    nfdNorm !== null && nfdNorm.title === 'Caf\u00e9' && nfdNorm.artist === 'Bj\u00f6rk',
    `got title="${nfdNorm?.title}" artist="${nfdNorm?.artist}"`);

  const cjkFeat = normalize(makeNp({
    title: 'コラボ曲 (feat. 米津玄師、宇多田ヒカル)',
    artist: '米津玄師',
    site: 'YouTube Music',
  }));
  check('CJK comma 、 splits and deduplicates featuring artists',
    cjkFeat !== null && cjkFeat.artist === '米津玄師, 宇多田ヒカル',
    `got "${cjkFeat?.artist}"`);

  const metaArtists = [
    { rawTitle: '[Alexandros] - ワタリドリ', channel: '[Alexandros]', expectedArtist: '[Alexandros]', expectedTitle: 'ワタリドリ' },
    { rawTitle: 'P!nk - So What', channel: 'P!nk', expectedArtist: 'P!nk', expectedTitle: 'So What' },
    { rawTitle: 'AC/DC - Back In Black', channel: 'AC/DC', expectedArtist: 'AC/DC', expectedTitle: 'Back In Black' },
    { rawTitle: 'm-flo - come again', channel: 'm-flo', expectedArtist: 'm-flo', expectedTitle: 'come again' },
    { rawTitle: 'A$AP Rocky - Praise The Lord', channel: 'A$AP Rocky', expectedArtist: 'A$AP Rocky', expectedTitle: 'Praise The Lord' },
  ];
  for (const ma of metaArtists) {
    const res = parseYoutubeVideo(ma.rawTitle, ma.channel, [ma.expectedArtist]);
    check(`metacharacter artist "${ma.expectedArtist}" handled safely`,
      res.artist === ma.expectedArtist && res.title === ma.expectedTitle,
      `got title="${res.title}" artist="${res.artist}"`);
  }

  const localizedAds = ['Anuncio', 'Publicité', 'Werbung', '広告', '광고', 'विज्ञापन'];
  for (const adTitle of localizedAds) {
    const res = normalize(makeNp({ title: adTitle, artist: '', site: 'Spotify Web' }));
    check(`localized ad "${adTitle}" filtered`, res === null, `got ${JSON.stringify(res)}`);
  }
}

console.log('\n[11] cleanChannelName() & bounded ARTIST_REGEX_CACHE LRU under >70 knownArtists');
{
  check('cleanChannelName strips " - Topic"', cleanChannelName('Taylor Swift - Topic') === 'taylor swift');
  check('cleanChannelName strips "Official"', cleanChannelName('Linkin Park Official') === 'linkin park');

  const manyArtists = Array.from({ length: 80 }, (_, i) => `Synthetic Artist ${i + 1}`);
  const midRes = parseYoutubeVideo('Synthetic Artist 5 - Track Five (Official Video)', 'VEVO', manyArtists);
  const tailRes = parseYoutubeVideo('Synthetic Artist 80 - Track Eighty [Lyrics]', 'Channel', manyArtists);
  const repeatRes = parseYoutubeVideo('Synthetic Artist 5 - Track Five Again', 'VEVO', manyArtists);
  check('LRU artist regex cache handles >70 distinct knownArtists cleanly',
    midRes.artist === 'Synthetic Artist 5' &&
    midRes.title === 'Track Five' &&
    tailRes.artist === 'Synthetic Artist 80' &&
    tailRes.title === 'Track Eighty' &&
    repeatRes.artist === 'Synthetic Artist 5' &&
    repeatRes.title === 'Track Five Again');
}

console.log('\n[12] Plain YouTube regressions (bogus desc title, UI chrome, uppercase "I")');
{
  const aleemrkFixed = parseYoutubeVideo(
    'aleemrk - Living In The City (Official Music Video)',
    'aleemrk',
    [],
    undefined,
    { title: 'aleemrk', artist: 'aleemrk' },
  );
  check('rejects bogus desc title matching artist/channel on "aleemrk - Living In The City"',
    aleemrkFixed.title === 'Living In The City' && aleemrkFixed.artist === 'aleemrk',
    JSON.stringify(aleemrkFixed));

  const selfTitled = parseYoutubeVideo(
    'Black Sabbath - Black Sabbath',
    'Black Sabbath',
    [],
    undefined,
    { title: 'Black Sabbath', artist: 'Black Sabbath' },
  );
  check('preserves genuine self-titled song "Black Sabbath - Black Sabbath"',
    selfTitled.title === 'Black Sabbath' && selfTitled.artist === 'Black Sabbath',
    JSON.stringify(selfTitled));

  const artistOnlyDesc = parseYoutubeVideo(
    'aleemrk - Living In The City (Official Music Video)',
    'Some Label',
    [],
    undefined,
    { artist: 'aleemrk' },
  );
  check('artist-only description metadata still strips "aleemrk - " prefix from title',
    artistOnlyDesc.title === 'Living In The City' && artistOnlyDesc.artist === 'aleemrk',
    JSON.stringify(artistOnlyDesc));

  check('cleanArtist strips "…more"',
    cleanArtist('KR$NA, SEEDHE MAUT …more') === 'KR$NA, SEEDHE MAUT',
    `got "${cleanArtist('KR$NA, SEEDHE MAUT …more')}"`);
  check('cleanArtist strips "...more"',
    cleanArtist('KR$NA, SEEDHE MAUT ...more') === 'KR$NA, SEEDHE MAUT',
    `got "${cleanArtist('KR$NA, SEEDHE MAUT ...more')}"`);

  const allIWant = parseYoutubeVideo('All I Want', 'Kodaline');
  check('does not split on uppercase English "I"',
    allIWant.title === 'All I Want' && allIWant.artist === 'Kodaline',
    JSON.stringify(allIWant));

  const titleOnlyTagAleemrk = parseYoutubeVideo(
    'aleemrk - Living In The City (Official Music Video)',
    'aleemrk',
    [],
    { title: 'aleemrk' },
    undefined,
  );
  check('rejects title-only People-mentioned tag on "aleemrk - Living In The City"',
    titleOnlyTagAleemrk.title === 'Living In The City' && titleOnlyTagAleemrk.artist === 'aleemrk',
    JSON.stringify(titleOnlyTagAleemrk));

  const titleOnlyTagWakeMeUp = parseYoutubeVideo(
    'Wake Me Up - aleemrk',
    'aleemrk',
    [],
    { title: 'aleemrk' },
    undefined,
  );
  check('rejects title-only People-mentioned tag on "Wake Me Up - aleemrk"',
    titleOnlyTagWakeMeUp.title === 'Wake Me Up' && titleOnlyTagWakeMeUp.artist === 'aleemrk',
    JSON.stringify(titleOnlyTagWakeMeUp));

  const filletMignionKgTag = parseYoutubeVideo(
    'FILLET MIGNION - KR$NA, SEEDHE MAUT, RAFTAAR - OFFICIAL VISUALISER',
    'KRSNA',
    [],
    { title: 'Raftaar', artist: 'Indian rapper and singer (born 1988)' },
    { title: 'FILLET MIGNION', artist: 'KR$NA, SEEDHE MAUT, RAFTAAR', album: "DON'T TRY THIS AT HOME" },
  );
  check('rejects Knowledge Graph bio tag and keeps description metadata on "FILLET MIGNION"',
    filletMignionKgTag.title === 'FILLET MIGNION' &&
    filletMignionKgTag.artist === 'KR$NA, SEEDHE MAUT, RAFTAAR' &&
    filletMignionKgTag.album === "DON'T TRY THIS AT HOME",
    JSON.stringify(filletMignionKgTag));

  const faceoffVideoNoise = parseYoutubeVideo('FACEOFF - aleemrk (Official Music Video)', 'aleemrk');
  check('strips "(Official Music Video)" from artist in "FACEOFF - aleemrk (Official Music Video)"',
    faceoffVideoNoise.title === 'FACEOFF' && faceoffVideoNoise.artist === 'aleemrk',
    JSON.stringify(faceoffVideoNoise));

  const faceoffVisualiser = parseYoutubeVideo('FACEOFF - aleemrk [Official Visualiser]', 'aleemrk');
  check('strips "[Official Visualiser]" from artist in "FACEOFF - aleemrk [Official Visualiser]"',
    faceoffVisualiser.title === 'FACEOFF' && faceoffVisualiser.artist === 'aleemrk',
    JSON.stringify(faceoffVisualiser));

  const faceoffProd = parseYoutubeVideo('FACEOFF - aleemrk (Prod. Umair) (Official Music Video)', 'aleemrk');
  check('strips "(Prod. Umair) (Official Music Video)" in "FACEOFF - aleemrk (Prod. Umair) (Official Music Video)"',
    faceoffProd.title === 'FACEOFF' && faceoffProd.artist === 'aleemrk',
    JSON.stringify(faceoffProd));

  check('cleanArtist strips "(Official Music Video)"',
    cleanArtist('aleemrk (Official Music Video)') === 'aleemrk',
    `got "${cleanArtist('aleemrk (Official Music Video)')}"`);

  check('cleanArtist strips "[Official Audio]"',
    cleanArtist('KR$NA, SEEDHE MAUT [Official Audio]') === 'KR$NA, SEEDHE MAUT',
    `got "${cleanArtist('KR$NA, SEEDHE MAUT [Official Audio]')}"`);
}

console.log('\n[13] Structured YouTube metadata borrowing, cleanAlbum, feat extraction & middle-dot artists');
{
  const borrowedAlbum = parseYoutubeVideo(
    'Some Track (Official Video)',
    'Artist Channel',
    [],
    { title: 'Some Track', artist: 'Main Artist' },
    { title: 'Some Track', artist: 'Main Artist', album: 'Studio Album', label: 'Indie Records' },
  );
  check('borrows missing album/label from compatible ytDescriptionMetadata',
    borrowedAlbum.title === 'Some Track' &&
    borrowedAlbum.artist === 'Main Artist' &&
    borrowedAlbum.album === 'Studio Album' &&
    borrowedAlbum.label === 'Indie Records',
    JSON.stringify(borrowedAlbum));

  const conflictNoBorrow = parseYoutubeVideo(
    'Song A',
    'Artist Channel',
    [],
    { title: 'Song A', artist: 'Main Artist' },
    { title: 'Different Song B', artist: 'Other', album: 'Wrong Album' },
  );
  check('does NOT borrow album when description title conflicts with music tag title',
    conflictNoBorrow.title === 'Song A' && conflictNoBorrow.album === undefined,
    JSON.stringify(conflictNoBorrow));

  check('cleanAlbum preserves "Broken Records"', cleanAlbum('Broken Records') === 'Broken Records');
  check('cleanAlbum preserves "MTV Unplugged (Live)"', cleanAlbum('MTV Unplugged (Live)') === 'MTV Unplugged (Live)');
  check('cleanAlbum preserves "Acoustic (2024)"', cleanAlbum('Acoustic (2024)') === 'Acoustic (2024)');
  check('cleanAlbum strips UI chrome and "(Official Music Video)"',
    cleanAlbum('After Hours (Official Music Video) …more') === 'After Hours',
    `got "${cleanAlbum('After Hours (Official Music Video) …more')}"`);

  const featTag = parseYoutubeVideo(
    'SICKO MODE (feat. Drake)',
    'Travis Scott',
    [],
    { title: 'SICKO MODE (feat. Drake)', artist: 'Travis Scott · Metro Boomin' },
  );
  check('extracts (feat. ...) from ytMusicTagMetadata.title and splits "·"-joined multi-artists',
    featTag.title === 'SICKO MODE' && featTag.artist === 'Travis Scott, Metro Boomin, Drake',
    JSON.stringify(featTag));
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
