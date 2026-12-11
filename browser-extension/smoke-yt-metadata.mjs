// Smoke test for pure YouTube metadata description & row label parsing.
import * as esbuild from 'esbuild';
import { mkdtempSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-ytmeta-'));
const outFile = join(dir, 'yt-metadata-parse.mjs');

await esbuild.build({
  entryPoints: ['src/content/yt-metadata-parse.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: outFile,
  logLevel: 'silent',
});

const {
  classifyYtInfoRowKey,
  classifyYtMetadataRowLabel,
  collectYtStructuredMusicMetadata,
  extractInitialDataVideoId,
  getTextFromRenderer,
  isKnowledgeGraphBio,
  isNonAlbumSecondarySubtitle,
  isYtMusicSectionHeader,
  mergeYtMetadataFields,
  parseYoutubeArtTrackDescription,
  parseYoutubeDescription,
  selectBestYtMusicCandidate,
  stripTrailingYouTubeUiChrome,
  ytMetadataEquals,
} = await import(pathToFileURL(outFile).href);

let pass = 0, fail = 0;
function check(name, cond, detail = '') {
  if (cond) { pass++; console.log(`  ✓ ${name}`); }
  else { fail++; console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`); }
}

console.log('\n[1] parseYoutubeDescription: Music credit lines vs Song/Artist lines & UI chrome stripping');
{
  const musicCredit = parseYoutubeDescription([
    'Official Music Video for Living In The City',
    'Music - aleemrk',
    'Produced by Umair',
  ].join('\n'));
  check('"Music - aleemrk" is NOT parsed as song title',
    musicCredit === null || musicCredit.title === undefined,
    JSON.stringify(musicCredit));

  const musicColonCredit = parseYoutubeDescription('Music: Umair\nMix & Master: Umair');
  check('"Music: Umair" is NOT parsed as song title',
    musicColonCredit === null || musicColonCredit.title === undefined,
    JSON.stringify(musicColonCredit));

  const pleaseDesc = parseYoutubeDescription([
    'Song - PLEASE',
    'Artists - KR$NA, SEEDHE MAUT …more',
    'Album - Don\'t Try This At Home ...more Show less',
  ].join('\n'));
  check('extracts Song "PLEASE" and strips …more from Artists and Album',
    pleaseDesc !== null &&
    pleaseDesc.title === 'PLEASE' &&
    pleaseDesc.artist === 'KR$NA, SEEDHE MAUT' &&
    pleaseDesc.album === 'Don\'t Try This At Home',
    JSON.stringify(pleaseDesc));

  const secondaryThenPrimary = parseYoutubeDescription([
    'Music by: Producer Name',
    'Artist: Real Artist',
  ].join('\n'));
  check('primary Artist line wins over earlier "Music by:" producer line',
    secondaryThenPrimary !== null && secondaryThenPrimary.artist === 'Real Artist',
    JSON.stringify(secondaryThenPrimary));

  const onlySecondary = parseYoutubeDescription('Music by: Producer Only');
  check('"Music by:" still acts as fallback when no primary Artist line exists',
    onlySecondary !== null && onlySecondary.artist === 'Producer Only',
    JSON.stringify(onlySecondary));

  check('stripTrailingYouTubeUiChrome removes stacked chrome',
    stripTrailingYouTubeUiChrome('KR$NA, SEEDHE MAUT …more Show less') === 'KR$NA, SEEDHE MAUT');
}

console.log('\n[2] classifyYtMetadataRowLabel: exact boundaries vs writer/soundtrack exclusions');
{
  check('Song -> title', classifyYtMetadataRowLabel('Song') === 'title');
  check('Track -> title', classifyYtMetadataRowLabel('Track') === 'title');
  check('Artist -> artist', classifyYtMetadataRowLabel('Artist') === 'artist');
  check('Album -> album', classifyYtMetadataRowLabel('Album') === 'album');
  check('Licensed to YouTube by -> label', classifyYtMetadataRowLabel('Licensed to YouTube by') === 'label');

  const nonTitleRows = ['Songwriters', 'Songwriter', 'Writers', 'Soundtrack', 'Tracklist', 'Producer', 'Composer'];
  for (const label of nonTitleRows) {
    const res = classifyYtMetadataRowLabel(label);
    check(`"${label}" is NOT classified as title (got ${res})`, res === null, `got ${res}`);
  }
}

console.log('\n[3] isKnowledgeGraphBio: rejects People-mentioned bios, keeps real artist strings');
{
  check('flags "Indian rapper and singer (born 1988)"',
    isKnowledgeGraphBio('Indian rapper and singer (born 1988)') === true);
  check('flags "Indian rapper, singer (born 1988)"',
    isKnowledgeGraphBio('Indian rapper, singer (born 1988)') === true);
  check('does NOT flag "KR$NA, SEEDHE MAUT, RAFTAAR"',
    isKnowledgeGraphBio('KR$NA, SEEDHE MAUT, RAFTAAR') === false);
}

console.log('\n[4] getTextFromRenderer: string, simpleText, content, runs, attributedString');
{
  check('plain string', getTextFromRenderer('Hello') === 'Hello');
  check('simpleText', getTextFromRenderer({ simpleText: 'Simple' }) === 'Simple');
  check('ViewModel content', getTextFromRenderer({ content: 'Album Name' }) === 'Album Name');
  check('runs array', getTextFromRenderer({ runs: [{ text: 'Part 1' }, { text: ' Part 2' }] }) === 'Part 1 Part 2');
  check('attributedString.content', getTextFromRenderer({ attributedString: { content: 'Attributed' } }) === 'Attributed');
}

console.log('\n[5] isYtMusicSectionHeader: accepts music headers, rejects non-music');
{
  const validHeaders = [
    'Music', 'Música', '音楽', '음악', 'संगीत',
    'Music in this video', 'Songs in this video', 'Music · 1 song',
    'Music (2)', 'Featured music', 'この動画の音楽', '이 동영상의 음악',
  ];
  for (const h of validHeaders) {
    check(`accepts "${h}"`, isYtMusicSectionHeader(h) === true);
  }
  const invalidHeaders = ['Music videos', 'People mentioned', 'Chapters', 'Products', 'Key moments', 'Places'];
  for (const h of invalidHeaders) {
    check(`rejects "${h}"`, isYtMusicSectionHeader(h) === false);
  }
}

console.log('\n[6] collectYtStructuredMusicMetadata: ViewModels, legacy renderers, exclusions');
{
  const ytInitialDataPayload = {
    engagementPanels: [
      {
        engagementPanelSectionListRenderer: {
          content: {
            structuredDescriptionContentRenderer: {
              items: [
                // Non-music People mentioned card (circle avatar + KG bio)
                {
                  horizontalCardListRenderer: {
                    header: { richListHeaderRenderer: { title: { simpleText: 'People mentioned' } } },
                    cards: [
                      {
                        videoAttributeViewModel: {
                          title: 'Raftaar',
                          subtitle: 'Indian rapper and singer (born 1988)',
                          imageStyle: 'VIDEO_ATTRIBUTE_IMAGE_STYLE_CIRCLE',
                        },
                      },
                    ],
                  },
                },
                // Non-music Chapters / Music videos section
                {
                  horizontalCardListRenderer: {
                    header: { sectionHeaderViewModel: { headline: { content: 'Music videos' } } },
                    cards: [
                      {
                        videoAttributeViewModel: {
                          title: 'Wrong Card',
                          subtitle: 'Wrong Artist',
                        },
                      },
                    ],
                  },
                },
                // Modern horizontalCardListRenderer with sectionHeaderViewModel + content secondarySubtitle
                {
                  horizontalCardListRenderer: {
                    header: { sectionHeaderViewModel: { headline: { content: 'Music' } } },
                    cards: [
                      {
                        videoAttributeViewModel: {
                          title: 'Blinding Lights',
                          subtitle: 'The Weeknd',
                          secondarySubtitle: { content: 'After Hours' },
                        },
                      },
                      {
                        videoAttributeViewModel: {
                          title: 'Live Track',
                          subtitle: 'The Weeknd',
                          secondarySubtitle: { content: 'Music video' },
                        },
                      },
                    ],
                  },
                },
                // videoAttributesSectionViewModel with headerTitle.content
                {
                  videoAttributesSectionViewModel: {
                    headerTitle: { content: 'Music in this video' },
                    videoAttributeViewModels: [
                      {
                        title: 'Starboy',
                        subtitle: 'The Weeknd',
                        secondarySubtitle: { content: '3:50' },
                      },
                      {
                        title: 'Circle Person',
                        subtitle: 'Someone',
                        imageStyle: 'VIDEO_ATTRIBUTE_IMAGE_STYLE_CIRCLE',
                      },
                    ],
                  },
                },
                // videoDescriptionMusicSectionRenderer with carouselLockupRenderer + direct videoAttributeViewModel
                {
                  videoDescriptionMusicSectionRenderer: {
                    carouselLockups: [
                      {
                        carouselLockupRenderer: {
                          infoRows: [
                            {
                              infoRowRenderer: {
                                title: { simpleText: 'UnknownLocaleArtistLabel' },
                                infoRowExpandStatusKey: 'structured-description-music-section-artist-row-state-id',
                                defaultMetadata: { runs: [{ text: 'Daft Punk…' }] },
                                expandedMetadata: { runs: [{ text: 'Daft Punk, Pharrell Williams' }] },
                              },
                            },
                            {
                              infoRowRenderer: {
                                title: { simpleText: 'ALBUM' },
                                defaultMetadata: { simpleText: 'Random Access Memories' },
                              },
                            },
                          ],
                          videoLockup: {
                            compactVideoRenderer: {
                              title: { simpleText: 'Get Lucky' },
                            },
                          },
                        },
                      },
                    ],
                    cards: [
                      {
                        videoAttributeViewModel: {
                          title: 'Direct Section Song',
                          subtitle: 'Direct Artist',
                          secondarySubtitle: { content: 'Direct Album' },
                        },
                      },
                    ],
                  },
                },
              ],
            },
          },
        },
      },
    ],
  };

  const collected = collectYtStructuredMusicMetadata(ytInitialDataPayload);
  check('extracts 5 valid music cards and rejects People mentioned / Music videos / circle cards',
    collected.carousels.length === 5,
    JSON.stringify(collected.carousels));
  check('extracts secondarySubtitle { content } as album on horizontalCardListRenderer',
    collected.carousels[0]?.title === 'Blinding Lights' &&
    collected.carousels[0]?.artist === 'The Weeknd' &&
    collected.carousels[0]?.album === 'After Hours',
    JSON.stringify(collected.carousels[0]));
  check('filters non-album secondarySubtitle ("Music video", "3:50")',
    collected.carousels[1]?.album === undefined && collected.carousels[2]?.album === undefined,
    JSON.stringify([collected.carousels[1], collected.carousels[2]]));
  check('uses expandedMetadata + infoRowExpandStatusKey + videoLockup title fallback in carouselLockupRenderer',
    collected.carousels[3]?.title === 'Get Lucky' &&
    collected.carousels[3]?.artist === 'Daft Punk, Pharrell Williams' &&
    collected.carousels[3]?.album === 'Random Access Memories',
    JSON.stringify(collected.carousels[3]));
  check('collects direct videoAttributeViewModel inside videoDescriptionMusicSectionRenderer',
    collected.carousels[4]?.title === 'Direct Section Song' &&
    collected.carousels[4]?.album === 'Direct Album',
    JSON.stringify(collected.carousels[4]));
  check('classifyYtInfoRowKey rejects songwriter key',
    classifyYtInfoRowKey('structured-description-music-section-songwriter-row-state-id') === null);
  check('isNonAlbumSecondarySubtitle rejects years and views',
    isNonAlbumSecondarySubtitle('2024') === true &&
    isNonAlbumSecondarySubtitle('1.2M views') === true &&
    isNonAlbumSecondarySubtitle('After Hours') === false);
}

console.log('\n[7] parseYoutubeArtTrackDescription: DDEX Art Track parsing');
{
  const singleArtistArt = parseYoutubeArtTrackDescription([
    'Provided to YouTube by Universal Music Group',
    '',
    'Blinding Lights · The Weeknd',
    '',
    'After Hours',
    '',
    '℗ 2019 Republic Records',
    '',
    'Released on: 2019-11-29',
    'Auto-generated by YouTube.',
  ].join('\n'));
  check('parses single-artist Art Track with album & label',
    singleArtistArt?.title === 'Blinding Lights' &&
    singleArtistArt?.artist === 'The Weeknd' &&
    singleArtistArt?.album === 'After Hours' &&
    singleArtistArt?.label === 'Republic Records',
    JSON.stringify(singleArtistArt));

  const multiArtistArt = parseYoutubeArtTrackDescription([
    'Provided to YouTube by TuneCore',
    'Resta Ancora · Al Bano · Romina Power',
    'Emozionale',
    '℗ 1996 WEA RECORDS',
  ].join('\n'));
  check('parses multi-artist Art Track joined by middle dot',
    multiArtistArt?.title === 'Resta Ancora' &&
    multiArtistArt?.artist === 'Al Bano, Romina Power' &&
    multiArtistArt?.album === 'Emozionale',
    JSON.stringify(multiArtistArt));

  const colonAlbumArt = parseYoutubeArtTrackDescription([
    'Provided to YouTube by Republic Records',
    'Sunflower · Post Malone · Swae Lee',
    'Spider-Man: Into the Spider-Verse',
    '℗ 2018 Republic Records',
  ].join('\n'));
  check('preserves colon inside album title ("Spider-Man: Into the Spider-Verse")',
    colonAlbumArt?.album === 'Spider-Man: Into the Spider-Verse',
    JSON.stringify(colonAlbumArt));

  const noAlbumSingleArt = parseYoutubeArtTrackDescription([
    'Provided to YouTube by DistroKid',
    'Solo Single · Indie Artist',
    'Producer: Beatmaker',
    '℗ 2024 Indie Label',
    'Released on: 2024-01-01',
  ].join('\n'));
  check('does NOT misclassify DDEX credit line ("Producer: Beatmaker") as album',
    noAlbumSingleArt?.title === 'Solo Single' &&
    noAlbumSingleArt?.artist === 'Indie Artist' &&
    noAlbumSingleArt?.album === undefined &&
    noAlbumSingleArt?.label === 'Indie Label',
    JSON.stringify(noAlbumSingleArt));

  const midDotTitleArt = parseYoutubeArtTrackDescription([
    'Provided to YouTube by Label',
    'Song · Part 2 · Artist One · Artist Two',
    'My Album',
  ].join('\n'), 'Song · Part 2');
  check('uses videoTitle to keep "·" inside song title intact',
    midDotTitleArt?.title === 'Song · Part 2' &&
    midDotTitleArt?.artist === 'Artist One, Artist Two' &&
    midDotTitleArt?.album === 'My Album',
    JSON.stringify(midDotTitleArt));

  const nonArt = parseYoutubeArtTrackDescription('Official Video\nSong - Artist\nAlbum - X');
  check('returns null for non-Art-Track descriptions', nonArt === null);
}

console.log('\n[8] selectBestYtMusicCandidate, extractInitialDataVideoId, mergeYtMetadataFields');
{
  const multiCards = [
    { title: 'Intro Theme', artist: 'Composer' },
    { title: 'Real Song', artist: 'Main Artist' },
    { title: 'Real Song', artist: 'Main Artist', album: 'Great Album' },
  ];
  const chosen = selectBestYtMusicCandidate(multiCards, 'Main Artist - Real Song (Official Video)', 'Main Artist');
  check('picks matching song card over intro card and merges missing album from duplicate card',
    chosen?.title === 'Real Song' && chosen?.artist === 'Main Artist' && chosen?.album === 'Great Album',
    JSON.stringify(chosen));

  check('extractInitialDataVideoId reads currentVideoEndpoint',
    extractInitialDataVideoId({ currentVideoEndpoint: { watchEndpoint: { videoId: 'vid123' } } }) === 'vid123');
  check('extractInitialDataVideoId falls back to playlist currentVideoId',
    extractInitialDataVideoId({ contents: { twoColumnWatchNextResults: { playlist: { playlist: { currentVideoId: 'pl456' } } } } }) === 'pl456');

  const merged = mergeYtMetadataFields({ title: 'Track', artist: 'A' }, { title: 'Track', album: 'Alb', label: 'Lbl' });
  check('mergeYtMetadataFields combines complementary fields on same title',
    merged?.title === 'Track' && merged?.artist === 'A' && merged?.album === 'Alb' && merged?.label === 'Lbl',
    JSON.stringify(merged));
  check('ytMetadataEquals detects field refinement',
    ytMetadataEquals({ title: 'Track', artist: 'A' }, { title: 'Track', artist: 'A', album: 'Alb' }) === false);
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail > 0 ? 1 : 0);
