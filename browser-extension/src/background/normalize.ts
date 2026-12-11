/**
 * Metadata normalization for song titles, artist names, and albums.
 * Strips video-related suffixes, cleans noise, extracts featuring artists,
 * and classifies content types without mutating inputs.
 */

import type { NowPlaying } from '../shared/types';

// Constants (pre-lowercased for fast matching)

const MIN_DURATION_MS = 30_000;

const NON_MUSIC_KEYWORDS: readonly string[] = [
  'gameplay', 'walkthrough', "let's play", 'lets play', 'tutorial',
  'unboxing', 'vlog', 'podcast', 'full match', 'funny moments',
  'top 10', 'explained', 'documentary', 'asmr', 'mukbang',
  'breaking news', 'reaction video', 'official trailer', 'movie trailer',
  'teaser trailer', 'game review', 'album review', 'tech review',
  'product review', 'cooking recipe', 'shopping haul', 'clothing haul',
  'match highlights', 'full interview',
];

const NON_MUSIC_REGEXPS: readonly RegExp[] = NON_MUSIC_KEYWORDS.map(
  kw => new RegExp(`\\b${escapeRegExp(kw)}\\b`, 'i')
);

const PODCAST_INDICATORS: readonly string[] = [
  'podcast', 'episode', 'hosted by', 'with host',
  'talk show', 'radio show', 'weekly show', 'daily show', 'morning show',
];

const PODCAST_EP_NUMBER_REGEX = /\bep\.\s*\d+\b/i;

const DEDICATED_MUSIC_SITES: ReadonlySet<string> = new Set([
  'youtube music', 'spotify web', 'apple music web', 'tidal web',
  'amazon music', 'deezer', 'pandora', 'bandcamp', 'jiosaavn',
  'gaana', 'wynk', 'audiomack', 'napster', 'qobuz', 'last.fm',
  'soundcloud', 'mixcloud',
]);

function isDedicatedMusicSite(site: string | null | undefined): boolean {
  if (!site) return false;
  return DEDICATED_MUSIC_SITES.has(site.toLowerCase().trim());
}

const AUDIOBOOK_INDICATORS: readonly string[] = [
  'audiobook', 'audio book', 'chapter ', 'narrated by',
  'unabridged', 'abridged', 'read by',
];

const AD_PATTERNS: readonly string[] = [
  'advertisement', 'sponsored', 'ad break', 'spotify ad',
  'commercial break', 'promo:', 'brought to you by',
];

const SPOTIFY_AD_PATTERNS: readonly string[] = [
  'spotify:', 'listen free', 'listen to free', 'upgrade to premium',
  'premium free', 'get premium', 'ad supported',
];

const YTM_AD_PATTERNS: readonly string[] = [
  'google podcast', 'youtube podcast', 'google news',
];

const LOCALIZED_AD_TITLES: ReadonlySet<string> = new Set([
  'advertisement', 'anuncio', 'publicidad', 'publicité', 'werbung',
  'pubblicità', 'anúncio', 'реклама', '広告', '광고', '广告', '廣告',
  'विज्ञापन', 'إعلان', 'advertentie', 'reklam', 'reklama', 'quảng cáo', 'iklan',
]);

// Pre-lowercased title strip patterns (sorted longest-first for greedy matching).
const TITLE_STRIP_PATTERNS: readonly string[] = [
  '(offizielles musikvideo)', '[offizielles musikvideo]',
  '(official lyrical video)', '[official lyrical video]',
  '(official lyric video)', '(official lyrics video)',
  '[official lyric video]', '[official lyrics video]',
  '(official music video)', '[official music video]',
  '【official music video】', '（official music video）', '［official music video］',
  '(official visualizer)', '(official visualiser)',
  '[official visualizer]', '[official visualiser]',
  '(official hd video)', '(official video)', '(official audio)',
  '[official video]', '[official audio]',
  '【official video】', '（official video）',
  '【official audio】', '（official audio）',
  '(videoclip oficial)', '[videoclip oficial]',
  '(vidéo officielle)', '[vidéo officielle]',
  '(offizielles video)', '[offizielles video]',
  '(официальный клип)', '[официальный клип]',
  '(ऑफिशियल वीडियो)', '[ऑफिशियल वीडियो]',
  '(slowed + reverb)', '[slowed + reverb]',
  '// official music video', '| official music video',
  '(premiere clip)', '(премьера клипа)', '[премьера клипа]',
  '(world premiere)', '[world premiere]',
  '(audio officiel)', '[audio officiel]',
  '(clip officiel)', '[clip officiel]',
  '(vídeo oficial)', '[vídeo oficial]',
  '(video oficial)', '[video oficial]',
  '(audio oficial)', '[audio oficial]',
  '(letra oficial)', '[letra oficial]',
  '(वीडियो सॉन्ग)', '[वीडियो सॉन्ग]',
  '(lyrical video)', '[lyrical video]',
  '(lyric video)', '(lyrics video)', '[lyric video]', '[lyrics video]',
  '【lyric video】', '（lyric video）',
  '(music video)', '[music video]',
  '(공식 뮤직비디오)', '[공식 뮤직비디오]', '［공식 뮤직비디오］',
  '(full video)', '[full video]', '(full song)', '[full song]',
  '(audio only)', '[audio only]',
  '| official video', '| official audio', '// official video',
  '(visualizer)', '(visualiser)', '[visualizer]', '[visualiser]',
  '(nightcore)', '[nightcore]', '(acoustic)', '[acoustic]',
  '(explicit)', '[explicit]', '(premiere)', '[premiere]',
  '(exclusive)', '[exclusive]', '(sped up)', '[sped up]',
  '(뮤직비디오)', '[뮤직비디오]',
  '(公式ビデオ)', '[公式ビデオ]', '【公式ビデオ】', '（公式ビデオ）',
  '(公式mv)', '[公式mv]', '【公式mv】', '（公式mv）',
  '【公式】', '（公式）',
  '(slowed)', '[slowed]', '(lyrics)', '[lyrics]', '【lyrics】', '（lyrics）',
  '(clean)', '[clean]', '(audio)', '[audio]',
  '(live)', '[live]', '【live】', '（live）',
  '(m/v)', '[m/v]', '【m/v】', '（m/v）',
  '(mv)', '[mv]', '【mv】', '（mv）', '［mv］',
  '(hq)', '[hq]', '【hq】', '（hq）',
  '(hd)', '[hd]', '【hd】', '（hd）',
  '(4k)', '[4k]', '【4k】', '（4k）',
];

// Record label patterns to strip from titles (appear after separators)
const LABEL_NOISE_PATTERNS: readonly string[] = [
  'def jam', 'sony music', 'universal music', 'warner music', 'emi',
  'columbia records', 'atlantic records', 'republic records', 'interscope',
  'capitol records', 'island records', 'virgin records', 'epic records',
  'rca records', 'warner bros', 'warner brothers', 'polygram', 'motown',
  't-series', 'zee music', 'sony music india', 'universal music india',
  'tips music', 'saregama', 'venus music', 'speed records', 'white hill music',
  'records', 'recordings', 'entertainment', 'music group', 'music company',
  'record label', 'music label', 'distributed by', 'released by', 'under exclusive license',
];

const LABEL_NOISE_WORD_REGEXPS: readonly RegExp[] = LABEL_NOISE_PATTERNS.map(
  pattern => new RegExp(`\\b${escapeRegExp(pattern)}\\b`, 'i')
);

// Precompiled label-noise regex pairs (suffix stripper, parens stripper),
// built once at module scope instead of per cleanTitle call.
const LABEL_NOISE_REGEXPS: ReadonlyArray<readonly [RegExp, RegExp]> =
  LABEL_NOISE_PATTERNS.map((pattern) => {
    const escaped = escapeRegExp(pattern);
    return [
      new RegExp(`\\s*[\\(\\[\\|\\-\\–\\—~:\\/]\\s*${escaped}\\b[\\)\\]]?\\s*$`, 'i'),
      new RegExp(`[\\(\\[]\\s*${escaped}\\s*[\\)\\]]`, 'gi'),
    ] as const;
  });

/**
 * Check if a name is likely a record label rather than an artist.
 */
function isLikelyLabel(name: string): boolean {
  return LABEL_NOISE_WORD_REGEXPS.some(re => re.test(name));
}

function mergeArtists(existing: string, added: string): string {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const source of [existing, added]) {
    if (!source) continue;
    for (const rawPart of source.split(/[,、，]/)) {
      const part = rawPart.trim();
      if (!part) continue;
      const key = part.normalize('NFC').toLowerCase();
      if (seen.has(key)) continue;
      seen.add(key);
      result.push(part);
    }
  }
  return result.join(', ');
}

const TRAILING_YT_ELLIPSIS_CHROME_REGEX = /\s*(?:…|\.{2,3})\s*(?:more|less)\s*$/iu;
const TRAILING_YT_SHOW_CHROME_REGEX = /\s*(?:show|see)\s+(?:more|less)\s*$/iu;

function stripTrailingYouTubeUiChrome(value: string): string {
  let current = value.trim();
  if (!current) return '';
  let prev = '';
  while (current !== prev) {
    prev = current;
    current = current
      .replace(TRAILING_YT_ELLIPSIS_CHROME_REGEX, '')
      .replace(TRAILING_YT_SHOW_CHROME_REGEX, '')
      .trim();
  }
  return current;
}

function stripLeadingSeparatorsAndBy(str: string): string {
  return str
    .replace(/^[\-\–\—\|~:\s,]+/, '')
    .replace(/^by\s+/i, '')
    .replace(/^[\-\–\—\|~:\s,]+/, '')
    .trim();
}

// Podcast/audiobook source apps (pre-lowercased)
const PODCAST_SOURCES: readonly string[] = ['podcast', 'overcast', 'pocket casts', 'castbox', 'stitcher'];
const AUDIOBOOK_SOURCES: readonly string[] = ['audible', 'libby', 'librivox'];

// Public API

export function normalize(np: NowPlaying): NowPlaying | null {
  const copy: NowPlaying = {
    ...np,
    title: np.title.normalize('NFC'),
    artist: np.artist.normalize('NFC'),
    album: np.album.normalize('NFC'),
  };

  if (isAdContent(copy.title, copy.artist, copy.site)) return null;

  if (copy.durationMs > 0 && copy.durationMs < MIN_DURATION_MS) return null;

  copy.contentType = detectContentType(copy.title, copy.artist, copy.album, copy.sourceApp);

  const dedicatedMusic = isDedicatedMusicSite(copy.site);
  if (!dedicatedMusic && isNonMusicContent(copy.title)) return null;

  // 1. Extract featuring from title
  const titleFeat = extractFeaturingFromTitle(copy.title);
  if (titleFeat.feat) {
    const cleanFeat = cleanFeatArtists(titleFeat.feat);
    if (cleanFeat) {
      copy.artist = mergeArtists(copy.artist, cleanFeat);
    }
    copy.title = titleFeat.title;
  }

  // 2. Extract featuring from artist
  const artistFeat = extractFeaturingFromArtist(copy.artist);
  if (artistFeat.feat) {
    const cleanFeat = cleanFeatArtists(artistFeat.feat);
    const mainArtClean = cleanArtist(artistFeat.artist);
    copy.artist = mergeArtists(mainArtClean, cleanFeat);
  }

  // 3. Extract explicit "From ..." album/soundtrack marker on non-dedicated sites
  if (!copy.album && !dedicatedMusic) {
    const titleAlbum = extractAlbumFromTitle(copy.title);
    if (titleAlbum.album) {
      copy.title = titleAlbum.title;
      copy.album = titleAlbum.album;
    }
  }

  copy.title = cleanTitle(copy.title);
  copy.artist = cleanArtist(copy.artist);

  if (!copy.title.trim()) return null;

  return copy;
}

// Helpers

function isAdContent(title: string, artist: string, site: string | null): boolean {
  const trimmedTitle = title.trim();
  const trimmedArtist = artist.trim();
  const lowerTitle = trimmedTitle.toLowerCase();
  const lowerArtist = trimmedArtist.toLowerCase();
  const lowerSite = site?.toLowerCase() ?? '';

  for (let i = 0; i < AD_PATTERNS.length; i++) {
    if (lowerTitle.includes(AD_PATTERNS[i]) || lowerArtist.includes(AD_PATTERNS[i])) return true;
  }

  if (lowerSite.includes('spotify')) {
    for (let i = 0; i < SPOTIFY_AD_PATTERNS.length; i++) {
      if (lowerTitle.includes(SPOTIFY_AD_PATTERNS[i])) return true;
    }
    if (LOCALIZED_AD_TITLES.has(lowerTitle) || lowerTitle === 'spotify') return true;
  }

  if (lowerSite.includes('youtube music')) {
    for (let i = 0; i < YTM_AD_PATTERNS.length; i++) {
      if (lowerTitle.includes(YTM_AD_PATTERNS[i])) return true;
    }
    if (LOCALIZED_AD_TITLES.has(lowerTitle) || (lowerTitle === 'ad' && !lowerArtist)) return true;
  }

  if (lowerTitle === 'commercial' && !trimmedArtist) return true;

  if (trimmedTitle.length <= 3 && !trimmedArtist) return true;

  return false;
}

function detectContentType(title: string, artist: string, album: string, sourceApp: string): string {
  const lt = title.toLowerCase();
  const la = artist.toLowerCase();
  const lab = album.toLowerCase();
  const ls = sourceApp.toLowerCase();

  for (let i = 0; i < PODCAST_INDICATORS.length; i++) {
    if (lt.includes(PODCAST_INDICATORS[i]) || lab.includes(PODCAST_INDICATORS[i]) || ls.includes(PODCAST_INDICATORS[i])) return 'PODCAST';
  }
  if (PODCAST_EP_NUMBER_REGEX.test(title) || PODCAST_EP_NUMBER_REGEX.test(album)) {
    return 'PODCAST';
  }
  for (let i = 0; i < PODCAST_SOURCES.length; i++) {
    if (ls.includes(PODCAST_SOURCES[i])) return 'PODCAST';
  }

  for (let i = 0; i < AUDIOBOOK_INDICATORS.length; i++) {
    if (lt.includes(AUDIOBOOK_INDICATORS[i]) || lab.includes(AUDIOBOOK_INDICATORS[i]) || la.includes(AUDIOBOOK_INDICATORS[i])) return 'AUDIOBOOK';
  }
  for (let i = 0; i < AUDIOBOOK_SOURCES.length; i++) {
    if (ls.includes(AUDIOBOOK_SOURCES[i])) return 'AUDIOBOOK';
  }

  return 'MUSIC';
}

function isNonMusicContent(title: string): boolean {
  return NON_MUSIC_REGEXPS.some(re => re.test(title));
}

function extractFeaturingFromTitle(title: string): { title: string; feat: string | null } {
  // 1. Parenthesized featuring: keeps any prefix inside parens like "(Remix feat. Drake)" -> "(Remix)"
  const parenMatch = title.match(/\s*\(([^()]*?)\b(ft\.?|feat\.?|featuring)\s+([^()]+)\)/i);
  if (parenMatch && !/\d\s*$/.test(parenMatch[1])) {
    const featArtist = parenMatch[3].trim();
    const beforeInParen = parenMatch[1].replace(/[,\-\–\—\|~:\s]+$/, '').trim();
    const replacement = beforeInParen ? ` (${beforeInParen})` : '';
    const cleanTitlePart = (
      title.slice(0, parenMatch.index!) +
      replacement +
      title.slice(parenMatch.index! + parenMatch[0].length)
    ).replace(/\s+/g, ' ').trim();
    return { title: cleanTitlePart, feat: featArtist };
  }

  // 2. Bracketed featuring: "[Remix feat. Drake]" -> "[Remix]"
  const bracketMatch = title.match(/\s*\[([^\[\]]*?)\b(ft\.?|feat\.?|featuring)\s+([^\[\]]+)\]/i);
  if (bracketMatch && !/\d\s*$/.test(bracketMatch[1])) {
    const featArtist = bracketMatch[3].trim();
    const beforeInBracket = bracketMatch[1].replace(/[,\-\–\—\|~:\s]+$/, '').trim();
    const replacement = beforeInBracket ? ` [${beforeInBracket}]` : '';
    const cleanTitlePart = (
      title.slice(0, bracketMatch.index!) +
      replacement +
      title.slice(bracketMatch.index! + bracketMatch[0].length)
    ).replace(/\s+/g, ' ').trim();
    return { title: cleanTitlePart, feat: featArtist };
  }

  // 3. Bare featuring: "Song feat. Drake" (never match numeric height/distance like "6 ft. Under")
  const bareMatch = title.match(/\s+\b(ft\.?|feat\.?|featuring)\s+([^()\[\]\-\–\—\|~:]+)/i);
  if (bareMatch && !/\d\s*$/.test(title.slice(0, bareMatch.index!))) {
    const featArtist = bareMatch[2].trim();
    const cleanTitlePart = (
      title.slice(0, bareMatch.index!) +
      title.slice(bareMatch.index! + bareMatch[0].length)
    ).replace(/\s+/g, ' ').trim();
    return { title: cleanTitlePart, feat: featArtist };
  }

  return {
    title: title,
    feat: null
  };
}

function stripParenthesizedProducerCredits(value: string): string {
  return value
    .replace(
      /\s*\(([^()]*?)\b(?:prod\.?|produced\s+by)\b[^()]*\)/gi,
      (_m, before: string) => {
        const kept = before.replace(/[,\-\–\—\|~:\s]+$/, '').trim();
        return kept ? ` (${kept})` : '';
      }
    )
    .replace(
      /\s*\[([^\[\]]*?)\b(?:prod\.?|produced\s+by)\b[^\[\]]*\]/gi,
      (_m, before: string) => {
        const kept = before.replace(/[,\-\–\—\|~:\s]+$/, '').trim();
        return kept ? ` [${kept}]` : '';
      }
    )
    .trim();
}

function stripVideoNoiseSuffixes(value: string): string {
  let cleaned = value;

  let changed = true;
  // Lowercase once and splice removals out of the lowercase copy in lockstep,
  // so repeated single-pattern removals never re-run toLowerCase().
  let lower = cleaned.toLowerCase();
  while (changed) {
    changed = false;
    for (let i = 0; i < TITLE_STRIP_PATTERNS.length; i++) {
      const pattern = TITLE_STRIP_PATTERNS[i];
      const idx = lower.indexOf(pattern);
      if (idx !== -1) {
        cleaned = cleaned.substring(0, idx) + cleaned.substring(idx + pattern.length);
        lower = lower.substring(0, idx) + lower.substring(idx + pattern.length);
        changed = true;
        break;
      }
    }
  }

  // Remove trailing plain video noise suffixes
  const trailingNoiseRegex = /\s*[-\–\—\|~:\s\/]*\b(official music video|official video|official audio|lyric video|lyrics video|music video|official visualizer|official visualiser|visualizer|visualiser)\b\s*$/i;
  cleaned = cleaned.replace(trailingNoiseRegex, '').trim();

  // Strip empty parentheses/brackets (ASCII & fullwidth) left behind after stripping suffixes
  cleaned = cleaned.replace(/\(\s*\)|\[\s*\]|（\s*）|【\s*】|［\s*］/g, '').trim();

  // Clean up trailing orphan separators (ASCII & fullwidth) and collapse whitespace
  cleaned = cleaned.replace(/\s+[\-\–\—\|~:/：｜／]+\s*$/, '');
  return cleaned.replace(/\s+/g, ' ').trim();
}

function cleanFeatArtists(featStr: string): string {
  // Don't call cleanTitle on artist strings - it's designed for video titles
  // and may strip legitimate artist names
  const withoutParensProd = stripParenthesizedProducerCredits(featStr);
  const withoutProd = withoutParensProd.replace(/,?\s*\b(?:prod\.?|produced\s+by)\b.*$/i, '').trim();
  const cleaned = withoutProd
    .replace(/[、，]/g, ', ')
    .replace(/\s+[·•]\s+/g, ', ')
    .replace(/\s*&\s*/g, ', ')
    .replace(/\s*\|\s*/g, ', ')
    .replace(/\s+and\s+/gi, ', ')
    .replace(/\s+x\s+/g, ', ');
  const parts = cleaned.split(',').map(p => cleanArtist(p.trim())).filter(Boolean);
  return parts.join(', ');
}

function extractAlbumFromTitle(title: string): { title: string; album: string | null } {
  // Only extract explicit "(From ...)" / "[From ...]" soundtrack/album annotations
  // so regular parenthesized titles like "Don't You (Forget About Me)" or
  // "Bohemian Rhapsody (Remastered 2011)" are never mangled into album names.
  const fromAlbumRegex = /\s*[\(\[]\s*from\s+(?:the\s+(?:album|movie|film|soundtrack|motion\s+picture)\s+)?([^()\[\]]+?)\s*[\)\]]\s*$/i;
  const match = title.match(fromAlbumRegex);
  if (match) {
    const potentialAlbum = match[1].trim().replace(/^["'“”]+|["'“”]+$/g, '').trim();
    const cleanedAlbum = stripLeadingSeparatorsAndBy(potentialAlbum)
      .replace(/[\-\–\—\|~:\s,\.]+$/, '')
      .trim();
    if (cleanedAlbum) {
      const cleanTitlePart = title.substring(0, match.index).trim();
      return {
        title: cleanTitlePart,
        album: cleanedAlbum,
      };
    }
  }

  return {
    title,
    album: null
  };
}

function extractFeaturingFromArtist(artist: string): { artist: string; feat: string | null } {
  const ftMatch = artist.match(/\s+(ft\.?|feat\.?|featuring)\s+(.*)$/i);
  if (ftMatch) {
    const mainArtist = artist.substring(0, ftMatch.index).trim();
    const featArtist = ftMatch[2].trim();
    return {
      artist: mainArtist,
      feat: featArtist
    };
  }
  return {
    artist,
    feat: null
  };
}

const ALBUM_VIDEO_ONLY_PATTERNS: readonly string[] = [
  '(official lyrical video)', '[official lyrical video]',
  '(official lyric video)', '(official lyrics video)',
  '[official lyric video]', '[official lyrics video]',
  '(official music video)', '[official music video]',
  '【official music video】', '（official music video）', '［official music video］',
  '(official visualizer)', '(official visualiser)',
  '[official visualizer]', '[official visualiser]',
  '(official hd video)', '(official video)', '(official audio)',
  '[official video]', '[official audio]',
  '【official video】', '（official video）',
  '【official audio】', '（official audio）',
  '(lyrical video)', '[lyrical video]',
  '(lyric video)', '(lyrics video)', '[lyric video]', '[lyrics video]',
  '(music video)', '[music video]',
  '(full video)', '[full video]',
  '(audio only)', '[audio only]',
  '(hq)', '[hq]', '【hq】', '（hq）',
  '(hd)', '[hd]', '【hd】', '（hd）',
  '(4k)', '[4k]', '【4k】', '（4k）',
];

/**
 * Clean an album name by removing UI chrome and video-only suffixes while
 * preserving legitimate album words like "Records", "(Live)", "(Acoustic)", or "(2024)".
 */
export function cleanAlbum(album: string): string {
  let cleaned = stripTrailingYouTubeUiChrome(album.normalize('NFC'));
  if (!cleaned) return '';

  let changed = true;
  let lower = cleaned.toLowerCase();
  while (changed) {
    changed = false;
    for (let i = 0; i < ALBUM_VIDEO_ONLY_PATTERNS.length; i++) {
      const pattern = ALBUM_VIDEO_ONLY_PATTERNS[i];
      const idx = lower.indexOf(pattern);
      if (idx !== -1) {
        cleaned = cleaned.substring(0, idx) + cleaned.substring(idx + pattern.length);
        lower = lower.substring(0, idx) + lower.substring(idx + pattern.length);
        changed = true;
        break;
      }
    }
  }

  cleaned = cleaned
    .replace(/\s*[-\–\—\|~:\s\/]*\b(official music video|official video|official audio|music video)\b\s*$/i, '')
    .replace(/\(\s*\)|\[\s*\]|（\s*）|【\s*】|［\s*］/g, '')
    .replace(/\s+[\-\–\—\|~:/：｜／]+\s*$/, '');

  return stripTrailingYouTubeUiChrome(cleaned).replace(/\s+/g, ' ').trim();
}

/**
 * Clean a track title by removing video-related suffixes and label noise.
 * Single-pass approach: lowercases once, then scans for all patterns.
 */
export function cleanTitle(title: string): string {
  let cleaned = stripVideoNoiseSuffixes(title.normalize('NFC'));

  // Remove producer credits (balanced parens/brackets first, then bare separators)
  cleaned = stripParenthesizedProducerCredits(cleaned);
  cleaned = cleaned.replace(/\s*(?:[\|\-\–\—~:\/]\s*)?\b(?:prod\.?|produced\s+by)\b[^()\[\]\-\–\—\|~:]+/gi, '').trim();

  // Remove record label noise at the end of titles
  for (const [labelRegex, labelParensRegex] of LABEL_NOISE_REGEXPS) {
    cleaned = cleaned.replace(labelRegex, '').trim();

    // Also check for label in parentheses/brackets anywhere in the title
    cleaned = cleaned.replace(labelParensRegex, '').trim();
  }

  // Remove year patterns like "(2024)" at the end
  const trimmed = cleaned.trim();
  if (trimmed.length > 7) {
    const last7 = trimmed.substring(trimmed.length - 7);
    if (last7.startsWith(' (') && last7.endsWith(')') && /^\d{4}$/.test(last7.substring(2, 6))) {
      cleaned = trimmed.substring(0, trimmed.length - 7);
    }
  }

  // Strip empty parentheses/brackets and trailing video noise left behind after label/year stripping
  cleaned = stripVideoNoiseSuffixes(cleaned);

  // Strip collapsed YouTube description chrome (e.g. "…more", "...more", "Show less")
  cleaned = stripTrailingYouTubeUiChrome(cleaned);

  // Clean up duplicate/consecutive separators and trailing orphan separators (ASCII & fullwidth)
  cleaned = cleaned.replace(/\s*[\-\–\—\|~:]\s*([\-\–\—\|~:]\s*)+/g, ' - ');
  cleaned = cleaned.replace(/\s+[\-\–\—\|~:/：｜／]+\s*$/, '');

  cleaned = cleaned.replace(/\s+/g, ' ').trim();
  return cleaned;
}

const UNKNOWN_ARTIST_EXACT: ReadonlySet<string> = new Set([
  'unknown', 'unknown artist', '<unknown>', 'various artists',
  'various', 'n/a', 'na', 'none', 'null', '', 'artist',
  'track', 'music', 'audio', 'media',
]);

function isUnknownArtistToken(trimmedLower: string): boolean {
  return (
    UNKNOWN_ARTIST_EXACT.has(trimmedLower) ||
    trimmedLower.startsWith('track ') ||
    /^\d+$/.test(trimmedLower)
  );
}

/**
 * Clean an artist name.
 */
export function cleanArtist(artist: string): string {
  if (!artist.trim()) return '';

  let cleaned = stripVideoNoiseSuffixes(stripTrailingYouTubeUiChrome(artist.normalize('NFC')));

  // Remove " - Topic" (YouTube auto-generated channels)
  const lower = cleaned.toLowerCase();
  const topicIdx = lower.indexOf(' - topic');
  if (topicIdx !== -1) {
    cleaned = cleaned.substring(0, topicIdx);
  }

  // Remove "VEVO" suffix
  const cleanedLower = cleaned.toLowerCase();
  if (cleanedLower.endsWith('vevo') && cleaned.length > 4) {
    cleaned = cleaned.substring(0, cleaned.length - 4);
  }

  const trimmed = stripTrailingYouTubeUiChrome(cleaned);
  const trimmedLower = trimmed.toLowerCase();
  if (isUnknownArtistToken(trimmedLower)) {
    return '';
  }

  // When comma-separated artists are present, filter out label-only entries
  // while keeping all legitimate artists; otherwise reject if whole string is a label.
  if (trimmed.includes(',')) {
    const kept = trimmed
      .split(',')
      .map(p => p.trim())
      .filter(p => p.length > 0 && !isUnknownArtistToken(p.toLowerCase()) && !isLikelyLabel(p));
    return kept.join(', ');
  }

  if (isLikelyLabel(trimmedLower)) {
    return '';
  }

  return trimmed;
}

const CHANNEL_NOISE_WORDS = [
  'music', 'official', 'oficial', 'officiel', 'offiziell', '公式', '공식',
  'records', 'vevo', 'topic', 'channel', 'yt', 'tv',
  'vlog', 'vlogs', 'studio', 'studios', 'media', 'entertainment',
  'productions', 'films', 'hq', 'hd', 'audio', 'video',
];
const CHANNEL_NOISE_REGEX = new RegExp(
  `(?<![\\p{L}\\p{N}])(?:${CHANNEL_NOISE_WORDS.map(escapeRegExp).join('|')})(?![\\p{L}\\p{N}])`,
  'giu',
);

/**
 * Clean common noise suffixes and symbols from a YouTube channel name.
 * Normalizes leet speak and special characters for better matching.
 */
export function cleanChannelName(channelName: string): string {
  if (!channelName) return '';

  let cleaned = channelName.normalize('NFC');

  // Normalize leet speak only when the channel name uses Latin letters so
  // non-Latin names containing digits are not altered.
  if (/[a-zA-Z]/.test(cleaned)) {
    cleaned = cleaned
      .replace(/\$/g, 's')
      .replace(/@/g, 'a')
      .replace(/0/g, 'o')
      .replace(/1/g, 'i')
      .replace(/3/g, 'e')
      .replace(/7/g, 't')
      .replace(/9/g, 'g')
      .replace(/2/g, 'z');
  }

  // Split camelCase words by inserting spaces before capital letters
  // This handles compound names like "EminemMusic" → "Eminem Music"
  cleaned = cleaned.replace(/([a-z])([A-Z])/g, '$1 $2');

  cleaned = cleaned.toLowerCase().replace(CHANNEL_NOISE_REGEX, ' ');
  // Preserve Unicode letters, numbers, combining marks, and whitespace
  cleaned = cleaned.replace(/[^\p{L}\p{N}\p{M}\s]/gu, ' ').replace(/\s+/g, ' ').trim();
  return cleaned;
}

/**
 * Extract featuring artist and move it to the song title (formatted).
 */
export function extractFeaturing(artistPart: string, titlePart: string): { artist: string; title: string; album?: string } {
  const ftMatch = artistPart.match(/\s+(ft\.?|feat\.?|featuring)\s+(.*)$/i);
  if (ftMatch) {
    const mainArtist = artistPart.substring(0, ftMatch.index).trim();
    const featArtist = ftMatch[2].trim();
    
    // Split by first parenthesis to separate featuring artist from producer/album/extra info
    const parenIdx = featArtist.search(/[\(\[]/);
    let actualFeat = featArtist;
    let albumPart = '';
    if (parenIdx !== -1) {
      actualFeat = featArtist.substring(0, parenIdx).trim();
      const extra = featArtist.substring(parenIdx).trim();
      const closeIdx = extra.indexOf(extra[0] === '(' ? ')' : ']');
      if (closeIdx !== -1) {
        albumPart = extra.substring(closeIdx + 1).trim();
        albumPart = cleanTitle(albumPart);
        albumPart = stripLeadingSeparatorsAndBy(albumPart)
          .replace(/[\-\–\—\|~:\s,\.]+$/, '')
          .trim();
      }
    }

    const cleanMain = cleanArtist(mainArtist);
    const cleanFeat = cleanFeatArtists(actualFeat);

    if (cleanMain) {
      const combinedArtist = mergeArtists(cleanMain, cleanFeat);
      return {
        artist: combinedArtist,
        title: cleanTitle(titlePart),
        album: albumPart || undefined
      };
    }
  }
  
  return {
    artist: cleanFeatArtists(artistPart),
    title: cleanTitle(titlePart)
  };
}

const SCORE_ARTIST_KEYWORDS: readonly string[] = [
  'ft.', 'feat.', 'featuring', 'prod.', 'prod by', 'produced by',
  'vocals by', 'vocalist', 'singing by', 'singer',
];

const SCORE_TITLE_KEYWORDS: readonly string[] = [
  'remix', 'cover', 'live', 'acoustic', 'unplugged', 'instrumental',
  'karaoke', 'lyric', 'lyrics', 'video', 'audio', 'visualizer', 'visualiser',
  'official', 'theme', 'ost', 'soundtrack', 'mix', 'mashup',
  'version', 'edit', 'slowed', 'reverb', 'sped up', 'nightcore',
  'performance', 'session', 'producer', 'prod', 'composed by', 'music by',
  'directed by', 'video by', 'arranged by', 'mixed by', 'mastered by',
];

function scoreArtistLikelihood(part: string, cleanedChannel: string, knownArtists: string[]): number {
  let score = 0;
  const lower = typeof part === 'string' ? part.toLowerCase() : '';

  // 0. Label penalty — if the part looks like a record label, heavily penalize
  if (isLikelyLabel(lower)) score -= 30;

  // 1. Collaboration / Artist indicators
  for (const kw of SCORE_ARTIST_KEYWORDS) {
    if (lower.includes(kw)) score += 10;
  }

  // 2. Title indicators (penalize artist score)
  for (const kw of SCORE_TITLE_KEYWORDS) {
    if (lower.includes(kw)) score -= 10;
  }

  // 3. Channel Name similarity
  if (cleanedChannel) {
    const cleanChanLower = cleanedChannel.toLowerCase();
    if (lower.includes(cleanChanLower)) {
      score += 15;
    }
    const chanWords = cleanChanLower.split(/\s+/).filter(w => w.length >= 3);
    for (const word of chanWords) {
      if (lower.includes(word)) {
        score += 5;
      }
    }
  }

  // 4. Known Artists match
  const artistsList = Array.isArray(knownArtists) ? knownArtists : [];
  for (const artist of artistsList) {
    if (typeof artist !== 'string') continue;
    const artLower = artist.toLowerCase().trim();
    if (artLower && (lower === artLower || lower.includes(artLower))) {
      score += 20;
    }
  }

  // 5. Word count heuristic: artist names are typically shorter (1-3 words)
  // Song titles often have more words (3-6+)
  const wordCount = lower.split(/\s+/).filter(w => w.length > 0).length;
  if (wordCount <= 2) {
    score += 5;  // Short = likely artist
  } else if (wordCount >= 5) {
    score -= 5;  // Long = likely song title
  }

  // 6. Length heuristic: very long strings are more likely song titles
  if (lower.length > 30) {
    score -= 3;
  } else if (lower.length < 15 && lower.length > 3) {
    score += 2;
  }

  return score;
}

function escapeRegExp(str: string): string {
  return str.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

const ARTIST_REGEX_CACHE_CAP = 64;
const ARTIST_REGEX_CACHE = new Map<string, RegExp>();

function buildArtistRegex(artistName: string): RegExp {
  const cleanName = artistName.normalize('NFC').replace(/\s+/g, ' ').trim();
  const cached = ARTIST_REGEX_CACHE.get(cleanName);
  if (cached) {
    ARTIST_REGEX_CACHE.delete(cleanName);
    ARTIST_REGEX_CACHE.set(cleanName, cached);
    return cached;
  }

  let pattern = '';
  for (const rawChar of cleanName) {
    const char = rawChar.toLowerCase();
    if (char === ' ') {
      pattern += '[\\s_+-]*';
    } else if (char === 's') {
      pattern += '[sS$]';
    } else if (char === 'a') {
      pattern += '[aA@]';
    } else if (char === 'o') {
      pattern += '[oO0]';
    } else if (char === 'i') {
      pattern += '[iI1!]';
    } else if (char === 'e') {
      pattern += '[eE3]';
    } else if (char === 't') {
      pattern += '[tT7]';
    } else if (char === 'g') {
      pattern += '[gG9]';
    } else if (char === 'z') {
      pattern += '[zZ2]';
    } else {
      const upper = rawChar.toUpperCase();
      if (char !== upper) {
        pattern += `[${escapeRegExp(char)}${escapeRegExp(upper)}]`;
      } else {
        pattern += escapeRegExp(rawChar);
      }
    }
  }
  const compiled = new RegExp(`(?:^|[^\\p{L}\\p{N}])(${pattern})(?:$|[^\\p{L}\\p{N}])`, 'u');
  ARTIST_REGEX_CACHE.set(cleanName, compiled);
  while (ARTIST_REGEX_CACHE.size > ARTIST_REGEX_CACHE_CAP) {
    const oldest = ARTIST_REGEX_CACHE.keys().next().value;
    if (oldest === undefined) break;
    ARTIST_REGEX_CACHE.delete(oldest);
  }
  return compiled;
}

const KG_BIO_BORN_REGEX = /\bborn\s+\d{4}\b/iu;
const KG_BIO_YEAR_PARENS_REGEX = /\(\s*(?:born\s+)?\d{4}\s*(?:[–\-]\s*(?:\d{4})?)?\s*\)/iu;
const KG_BIO_NATIONALITY_ROLE_REGEX =
  /\b(?:indian|american|british|english|canadian|pakistani|australian|korean|south\s+korean|japanese|french|german|spanish|italian|brazilian|mexican|nigerian|south\s+african|swedish|norwegian|irish|scottish|russian|punjabi|hindi)\s+(?:rapper|singer|musician|songwriter|singer-songwriter|actor|actress|record\s+producer|music\s+producer|composer|dj|vocalist|hip\s+hop\s+artist|recording\s+artist)\b/iu;

function isKnowledgeGraphBio(value: string | undefined): boolean {
  if (!value) return false;
  const trimmed = value.normalize('NFC').replace(/\s+/g, ' ').trim();
  if (!trimmed) return false;
  return (
    KG_BIO_BORN_REGEX.test(trimmed) ||
    KG_BIO_YEAR_PARENS_REGEX.test(trimmed) ||
    KG_BIO_NATIONALITY_ROLE_REGEX.test(trimmed)
  );
}

function partContainsArtistToken(part: string, normCandidateTitle: string): boolean {
  if (cleanChannelName(part) === normCandidateTitle) return true;
  const tokens = part
    .split(/[,、，&]|\s+(?:and|x)\s+/i)
    .map(t => cleanChannelName(t))
    .filter(Boolean);
  return tokens.includes(normCandidateTitle);
}

function isSuspiciousTitleMatchingArtist(
  candidateTitle: string,
  rawTitle: string,
  rawChannel: string,
  candidateArtist?: string,
): boolean {
  const normCandidateTitle = cleanChannelName(candidateTitle);
  if (!normCandidateTitle) return false;

  const matchesChannelOrArtist =
    (rawChannel.length > 0 && partContainsArtistToken(rawChannel, normCandidateTitle)) ||
    (Boolean(candidateArtist) && partContainsArtistToken(candidateArtist!, normCandidateTitle));
  if (!matchesChannelOrArtist) return false;

  const mainTitle = rawTitle.split(/\s*\|\s*/)[0]?.trim() || rawTitle;
  const dashParts = mainTitle.split(/\s+[\-\–\—]\s+/).map(p => p.trim()).filter(Boolean);
  if (dashParts.length < 2) return false;

  const hasMatchingPart = dashParts.some(p => partContainsArtistToken(p, normCandidateTitle));
  const hasDifferentTitlePart = dashParts.some((p) => {
    const cleanedPart = cleanTitle(p);
    if (!cleanedPart) return false;
    const normPart = cleanChannelName(cleanedPart);
    return normPart.length > 0 && normPart !== normCandidateTitle;
  });
  return hasMatchingPart && hasDifferentTitlePart;
}

function parseStructuredYtSource(
  meta: { title?: string; artist?: string; album?: string; label?: string } | undefined,
  rawTitle: string,
  rawChannel: string,
): { title: string; artist: string; album?: string; label?: string } | null {
  if (!meta || (!meta.title && !meta.artist) || isKnowledgeGraphBio(meta.artist)) {
    return null;
  }

  let artist = meta.artist ? cleanFeatArtists(meta.artist) : '';
  if (isKnowledgeGraphBio(artist)) return null;

  let title = meta.title ? cleanTitle(meta.title) : '';
  if (title) {
    const titleFeat = extractFeaturingFromTitle(title);
    if (titleFeat.feat) {
      const cleanFeat = cleanFeatArtists(titleFeat.feat);
      if (cleanFeat) {
        artist = mergeArtists(artist, cleanFeat);
      }
      title = cleanTitle(titleFeat.title);
    }
    if (isSuspiciousTitleMatchingArtist(title, rawTitle, rawChannel, artist)) {
      title = '';
    }
  }

  if (artist) {
    const artistFeat = extractFeaturingFromArtist(artist);
    if (artistFeat.feat) {
      artist = mergeArtists(cleanArtist(artistFeat.artist), cleanFeatArtists(artistFeat.feat));
    }
  }

  const album = meta.album ? cleanAlbum(meta.album) : undefined;
  const label = meta.label ? cleanTitle(meta.label) : undefined;

  return {
    title,
    artist,
    album: album || undefined,
    label: label || undefined,
  };
}

/**
 * Parse a YouTube video title and channel name into an artist and song title.
 */
export function parseYoutubeVideo(
  videoTitle: string,
  channelName: string,
  knownArtists: string[] = [],
  ytMusicTagMetadata?: { title?: string; artist?: string; album?: string; label?: string },
  ytDescriptionMetadata?: { title?: string; artist?: string; album?: string; label?: string }
): { title: string; artist: string; album?: string; label?: string } {
  try {
    const rawTitle = typeof videoTitle === 'string' ? videoTitle.normalize('NFC').trim() : '';
    const rawChannel = typeof channelName === 'string' ? channelName.normalize('NFC').trim() : '';
    const cleanedChannel = cleanChannelName(rawChannel);

    let metadataHint: { artist?: string; album?: string; label?: string } | null = null;
    const tagCandidate = parseStructuredYtSource(ytMusicTagMetadata, rawTitle, rawChannel);
    const descCandidate = parseStructuredYtSource(ytDescriptionMetadata, rawTitle, rawChannel);

    // Precedence 1: YouTube Music Tag
    if (tagCandidate) {
      if (tagCandidate.title) {
        const descCompatible = Boolean(
          descCandidate &&
          (!descCandidate.title ||
            descCandidate.title.normalize('NFC').toLowerCase() === tagCandidate.title.normalize('NFC').toLowerCase())
        );
        return {
          title: tagCandidate.title,
          artist: tagCandidate.artist || (descCompatible ? descCandidate!.artist : '') || cleanArtist(rawChannel),
          album: tagCandidate.album || (descCompatible ? descCandidate!.album : undefined) || undefined,
          label: tagCandidate.label || (descCompatible ? descCandidate!.label : undefined),
        };
      }
      if (tagCandidate.artist || tagCandidate.album || tagCandidate.label) {
        metadataHint = {
          artist: tagCandidate.artist || undefined,
          album: tagCandidate.album || undefined,
          label: tagCandidate.label,
        };
      }
    }

    // Precedence 2: Structured Description Metadata
    if (descCandidate) {
      if (descCandidate.title) {
        return {
          title: descCandidate.title,
          artist: descCandidate.artist || metadataHint?.artist || cleanArtist(rawChannel),
          album: descCandidate.album || metadataHint?.album || undefined,
          label: descCandidate.label || metadataHint?.label,
        };
      }
      if (descCandidate.artist || descCandidate.album || descCandidate.label) {
        metadataHint = {
          artist: metadataHint?.artist || descCandidate.artist || undefined,
          album: metadataHint?.album || descCandidate.album || undefined,
          label: metadataHint?.label || descCandidate.label,
        };
      }
    }

    // Precedence 3: Fallback Title/Channel parsing
    
    // In a YouTube title everything after a pipe is usually a label or company rather than part of
    // the song ("Artist - Song | Label"). Keep the first segment as the title, hold the rest as hints.
    const pipeParts = rawTitle.split(/\s*\|\s*/).map(p => p.trim()).filter(Boolean);
    let mainTitle = pipeParts[0];
    
    let workingTitle = mainTitle;
    let rawArtistPart = '';
    let titlePart = '';
    
    const artistsList = Array.isArray(knownArtists)
      ? knownArtists.filter((x): x is string => typeof x === 'string')
      : [];
    if (metadataHint?.artist) {
      artistsList.push(metadataHint.artist);
      for (const token of metadataHint.artist.split(/[,;&]/).map(s => s.trim()).filter(Boolean)) {
        artistsList.push(token);
      }
    }
    
    const titleParts = mainTitle.split(/\s+[\-\–\—]\s+/).map(p => p.trim()).filter(Boolean);
    
    // When the channel name is one of the dash-separated parts, that part is the artist — the
    // "Artist - Song" upload pattern.
    if (titleParts.length >= 2 && cleanedChannel) {
      const firstCleaned = cleanChannelName(titleParts[0]);
      const lastCleaned = cleanChannelName(titleParts[titleParts.length - 1]);

      if (firstCleaned === cleanedChannel && firstCleaned.length >= 2) {
        rawArtistPart = titleParts.shift()!;
        workingTitle = titleParts.join(' - ');
        titlePart = workingTitle;
      } else if (lastCleaned === cleanedChannel && lastCleaned.length >= 2) {
        rawArtistPart = titleParts.pop()!;
        workingTitle = titleParts.join(' - ');
        titlePart = workingTitle;
      }
    }
    
    // A pipe segment matching the channel name can also be the artist, unless it reads like a label.
    if (!rawArtistPart && cleanedChannel && pipeParts.length > 1) {
      for (let i = 1; i < pipeParts.length; i++) {
        const pipeCleaned = cleanChannelName(pipeParts[i]);
        if (pipeCleaned === cleanedChannel && pipeCleaned.length >= 2) {
          // Check if this is a label, not an artist
          if (!isLikelyLabel(pipeParts[i]) && !isLikelyLabel(pipeCleaned)) {
            rawArtistPart = pipeParts[i];
            titlePart = mainTitle;
          }
          break;
        }
      }
    }

    // Fuzzy-match the channel and the known artists, which catches stylised spellings such as
    // KR$NA for KRSNA.
    if (!rawArtistPart) {
      let searchTargets = [...artistsList];
      // Only use channel as artist reference if it's not likely a label
      if (cleanedChannel && cleanedChannel.length >= 3 && !isLikelyLabel(cleanedChannel)) {
        searchTargets.push(cleanedChannel);
        
        // Also add individual words from channel name (for compound names like "EminemVivo")
        // Only add words >= 4 chars to avoid false positives
        const channelWords = cleanedChannel.split(/\s+/).filter(w => w.length >= 4);
        searchTargets.push(...channelWords);
      }

      // Sort targets by length descending to match the longest name first
      searchTargets = searchTargets
        .map(t => t.trim())
        .filter(t => t.length >= 2)
        .sort((a, b) => b.length - a.length);

      // Search in the full raw title (including pipe-separated parts)
      const searchInTitle = rawTitle;

      for (const target of searchTargets) {
        const regex = buildArtistRegex(target);
        const match = searchInTitle.match(regex);

        if (match) {
          const matchedArtist = match[1];
          // Skip if the matched text is likely a label
          if (isLikelyLabel(matchedArtist)) continue;
          
          const matchIdx = match.index! + match[0].indexOf(matchedArtist);
          let artistEndIdx = matchIdx + matchedArtist.length;
          const remainingText = searchInTitle.substring(artistEndIdx);
          
          const isArtistAtStart = matchIdx === 0;
          const ftRegex = isArtistAtStart
            ? /^\s*(ft\.?|feat\.?|featuring|x|&)\s+([^–—|~:\-]+)/i
            : /^\s*(ft\.?|feat\.?|featuring|x|&|\||,)\s+([^–—|~:\-]+)/i;
          const ftMatch = remainingText.match(ftRegex);
          if (ftMatch) {
            artistEndIdx += ftMatch[0].length;
          }

          rawArtistPart = searchInTitle.substring(matchIdx, artistEndIdx).trim();
          titlePart = (searchInTitle.substring(0, matchIdx) + ' ' + searchInTitle.substring(artistEndIdx)).trim();

          titlePart = stripLeadingSeparatorsAndBy(titlePart)
            .replace(/[\-\–\—\|~:\s,]+$/, '')
            .trim();
          break;
        }
      }
    }

    // Nothing matched yet: split on the first separator and score both halves for artist likelihood.
    if (!rawArtistPart) {
      // Include lowercase "l" (pipe substitute) — case-sensitive so uppercase English "I" is never split.
      const separatorRegex = /\s+([\-\–\—\|~:]|l)\s+/;
      const match = separatorRegex.exec(workingTitle);

      if (match) {
        const separatorIndex = match.index;
        const separatorLength = match[0].length;

        const part1 = workingTitle.substring(0, separatorIndex).trim();
        const part2 = workingTitle.substring(separatorIndex + separatorLength).trim();

        const score1 = scoreArtistLikelihood(part1, cleanedChannel, artistsList);
        const score2 = scoreArtistLikelihood(part2, cleanedChannel, artistsList);

        if (score2 > score1) {
          rawArtistPart = part2;
          titlePart = part1;
        } else {
          rawArtistPart = part1;
          titlePart = part2;
        }
      }
    }

    let finalResult: { artist: string; title: string; album?: string; label?: string };
    if (rawArtistPart) {
      finalResult = extractFeaturing(rawArtistPart, titlePart);
    } else {
      finalResult = {
        artist: metadataHint?.artist || cleanArtist(rawChannel),
        title: cleanTitle(workingTitle)
      };
    }

    if (metadataHint) {
      if (!finalResult.artist && metadataHint.artist) {
        finalResult.artist = metadataHint.artist;
      }
      if (!finalResult.album && metadataHint.album) {
        finalResult.album = metadataHint.album;
      }
      if (metadataHint.label) {
        finalResult.label = metadataHint.label;
      }
    }

    // Extract featuring from the remaining title part
    const titleFeat = extractFeaturingFromTitle(finalResult.title);
    if (titleFeat.feat) {
      const cleanFeat = cleanFeatArtists(titleFeat.feat);
      if (cleanFeat) {
        finalResult.artist = mergeArtists(finalResult.artist, cleanFeat);
      }
      finalResult.title = cleanTitle(titleFeat.title);
    }

    // If album is not set, try to extract it from the final title
    if (!finalResult.album) {
      const titleAlbum = extractAlbumFromTitle(finalResult.title);
      if (titleAlbum.album) {
        finalResult.title = titleAlbum.title;
        finalResult.album = titleAlbum.album;
      }
    }

    finalResult.title = cleanTitle(finalResult.title);
    
    return finalResult;
  } catch (err) {
    console.error('[Tempo] Error parsing YouTube video:', err);
    return {
      artist: cleanArtist(channelName),
      title: cleanTitle(videoTitle)
    };
  }
}
