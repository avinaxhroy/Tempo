/**
 * Pure YouTube metadata parsing & classification helpers.
 * Shared between the MAIN-world helper, the content script media probe,
 * and Node smoke tests (must remain free of chrome.* and DOM globals).
 */

export type YtValue = YtNode | YtValue[] | string | number | boolean | null | undefined;
export type YtNode = { [key: string]: YtValue };

export interface YtMetadata {
  title?: string;
  artist?: string;
  album?: string;
  label?: string;
}

export function isYtNode(value: YtValue): value is YtNode {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function getTextFromRenderer(field: YtValue): string {
  if (!field) return '';
  if (typeof field === 'string') return field;
  if (isYtNode(field)) {
    if (typeof field.simpleText === 'string' && field.simpleText) return field.simpleText;
    if (typeof field.content === 'string' && field.content) return field.content;
    if (Array.isArray(field.runs)) {
      const joined = field.runs
        .map((r) => (isYtNode(r) && typeof r.text === 'string' ? r.text : ''))
        .join('');
      if (joined) return joined;
    }
    if (isYtNode(field.attributedString) && typeof field.attributedString.content === 'string' && field.attributedString.content) {
      return field.attributedString.content;
    }
    if (typeof field.text === 'string' && field.text) return field.text;
  }
  return '';
}

export const YT_MUSIC_SECTION_HEADERS: ReadonlySet<string> = new Set([
  'music', 'música', 'musique', 'musik', 'musica', 'muziek', 'muzyka',
  'музыка', 'müzik', '音楽', '음악', '音乐', '音樂', 'संगीत', 'म्यूज़िक',
  'موسيقى', 'âm nhạc', 'เพลง',
]);

const YT_MUSIC_HEADER_EXCLUSION_REGEX =
  /\b(?:music\s+videos?|people|places|chapters?|products?|podcasts?|transcripts?|more\s+from|key\s+moments)\b/iu;

const YT_MUSIC_HEADER_PREFIXES = [
  ...YT_MUSIC_SECTION_HEADERS,
  'songs',
  'song',
  'featured music',
];

const YT_MUSIC_HEADER_PREFIX_REGEX = new RegExp(
  `^(?:${YT_MUSIC_HEADER_PREFIXES.map(p => p.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|')})(?:$|[\\s·•(:\\-–—])`,
  'iu',
);

const YT_MUSIC_LOCALIZED_IN_VIDEO_REGEX =
  /^(?:(?:songs?\s+in\s+this\s+video|music\s+in\s+this\s+video|featured\s+music|bu\s+videodaki\s+müzik)(?:$|[\s·•(:\-–—])|この動画の音楽|이\s*동영상의\s*음악|此视频中的音乐|此影片中的音樂|इस\s*वीडियो\s*में\s*संगीत)/iu;

export function isYtMusicSectionHeader(headerText: string): boolean {
  const normalized = sanitizeYtText(headerText).toLowerCase();
  if (!normalized) return false;
  if (YT_MUSIC_HEADER_EXCLUSION_REGEX.test(normalized)) return false;
  if (YT_MUSIC_SECTION_HEADERS.has(normalized)) return true;
  if (YT_MUSIC_HEADER_PREFIX_REGEX.test(normalized)) return true;
  if (YT_MUSIC_LOCALIZED_IN_VIDEO_REGEX.test(normalized)) return true;
  return false;
}

export function sanitizeYtText(value: string | null | undefined): string {
  return String(value || '').replace(/\s+/g, ' ').trim();
}

export function normalizeComparableYtTitle(value: string | null | undefined): string {
  return String(value || '').normalize('NFC').toLowerCase().replace(/\s+/g, ' ').trim();
}

const KG_BIO_BORN_REGEX = /\bborn\s+\d{4}\b/iu;
const KG_BIO_YEAR_PARENS_REGEX = /\(\s*(?:born\s+)?\d{4}\s*(?:[–\-]\s*(?:\d{4})?)?\s*\)/iu;
const KG_BIO_NATIONALITY_ROLE_REGEX =
  /\b(?:indian|american|british|english|canadian|pakistani|australian|korean|south\s+korean|japanese|french|german|spanish|italian|brazilian|mexican|nigerian|south\s+african|swedish|norwegian|irish|scottish|russian|punjabi|hindi)\s+(?:rapper|singer|musician|songwriter|singer-songwriter|actor|actress|record\s+producer|music\s+producer|composer|dj|vocalist|hip\s+hop\s+artist|recording\s+artist)\b/iu;

export function isKnowledgeGraphBio(value: string | null | undefined): boolean {
  const trimmed = sanitizeYtText(value).normalize('NFC');
  if (!trimmed) return false;
  return (
    KG_BIO_BORN_REGEX.test(trimmed) ||
    KG_BIO_YEAR_PARENS_REGEX.test(trimmed) ||
    KG_BIO_NATIONALITY_ROLE_REGEX.test(trimmed)
  );
}

const TRAILING_YT_ELLIPSIS_CHROME_REGEX = /\s*(?:…|\.{2,3})\s*(?:more|less)\s*$/iu;
const TRAILING_YT_SHOW_CHROME_REGEX = /\s*(?:show|see)\s+(?:more|less)\s*$/iu;

export function stripTrailingYouTubeUiChrome(value: string): string {
  let current = sanitizeYtText(value);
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

function escapeRegExp(str: string): string {
  return str.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

const YT_TITLE_ROW_LABELS = [
  'song', 'track', 'canción', 'música', 'canção', 'titre', 'chanson', 'morceau',
  'titel', 'lied', 'brano', 'traccia', 'nummer', 'utwór', 'piosenka',
  'песня', 'трек', 'композиция', 'şarkı', 'parça', '曲', '楽曲', '곡', '노래',
  '歌曲', '曲目', 'गाना', 'गीत', 'أغنية', 'lagu', 'bài hát', 'เพลง',
];

const YT_ARTIST_ROW_LABELS = [
  'artist', 'singer', 'performed by', 'artista', 'intérprete', 'cantante',
  'artiste', 'interprète', 'künstler', 'interpret', 'artiest', 'wykonawca',
  'исполнитель', 'артист', 'sanatçı', 'アーティスト', '歌手', '아티스트', '가수',
  '艺人', '藝人', 'कलाकार', 'गायक', 'فنان', 'artis', 'nghệ sĩ', 'ca sĩ', 'ศิลปิน',
];

const YT_ALBUM_ROW_LABELS = [
  'album', 'álbum', 'альбом', 'albüm', 'アルバム', '앨범', '专辑', '專輯',
  'एल्बम', 'अल्बम', 'ألبوم', 'อัลบั้ม',
];

const YT_LABEL_ROW_LABELS = [
  'record label', 'licensed to', 'licensed', 'label', 'licenciado',
  'sous licence', 'sello', 'gravadora', 'discográfica', 'licenziato',
  'etichetta', 'lizenziert', 'лицензия', 'лейбл', 'lisans', 'ライセンス',
  'レーベル', '라이선스', '레이블', '唱片公司', '发行', 'लाइसेंस', 'लेबल',
  'مرخص', 'dilisensikan', 'cấp phép', 'ได้รับอนุญาต',
];

const EXCLUDED_ROW_LABEL_LATIN_REGEX =
  /\b(?:songwriters?|writers?|lyricists?|lyrics|composers?|producers?|soundtracks?|tracklists?|music\s+videos?)\b/iu;

const EXCLUDED_ROW_LABEL_NON_LATIN = [
  'авторы песни', 'автор песни', 'автор текста', 'композитор', 'продюсер',
  '作詞', '作曲', '作词', '작사', '작곡', 'गीतकार', 'संगीतकार',
];

const HAS_LATIN_OR_CYRILLIC_REGEX = /[a-zA-Z\u00C0-\u024F\u0400-\u04FF]/;

type LabelMatcher = (lowerLabel: string) => boolean;

function compileRowLabelMatchers(keywords: readonly string[]): LabelMatcher[] {
  return keywords.map((kw) => {
    if (HAS_LATIN_OR_CYRILLIC_REGEX.test(kw)) {
      const re = new RegExp(`(?:^|[^\\p{L}\\p{N}])${escapeRegExp(kw)}(?:$|[^\\p{L}\\p{N}])`, 'iu');
      return (lowerLabel: string) => re.test(lowerLabel);
    }
    return (lowerLabel: string) => lowerLabel.includes(kw);
  });
}

const YT_LABEL_MATCHERS = compileRowLabelMatchers(YT_LABEL_ROW_LABELS);
const YT_ALBUM_MATCHERS = compileRowLabelMatchers(YT_ALBUM_ROW_LABELS);
const YT_ARTIST_MATCHERS = compileRowLabelMatchers(YT_ARTIST_ROW_LABELS);
const YT_TITLE_MATCHERS = compileRowLabelMatchers(YT_TITLE_ROW_LABELS);

export function classifyYtMetadataRowLabel(labelText: string): 'title' | 'artist' | 'album' | 'label' | null {
  const lower = labelText.trim().toLowerCase();
  if (!lower) return null;

  if (
    EXCLUDED_ROW_LABEL_LATIN_REGEX.test(lower) ||
    EXCLUDED_ROW_LABEL_NON_LATIN.some(kw => lower.includes(kw))
  ) {
    return null;
  }

  if (YT_LABEL_MATCHERS.some(match => match(lower))) return 'label';
  if (YT_ALBUM_MATCHERS.some(match => match(lower))) return 'album';
  if (YT_ARTIST_MATCHERS.some(match => match(lower))) return 'artist';
  if (YT_TITLE_MATCHERS.some(match => match(lower))) return 'title';
  return null;
}

const YT_NON_ALBUM_GENERIC_LABELS = new Set([
  'music video', 'official video', 'official music video', 'official audio',
  'youtube music', 'song', 'track', 'video',
]);

const YT_VIEW_OR_COUNT_REGEX =
  /(?:^|[^\p{L}\p{N}])(?:views?|plays?|subscribers?|vistas|visualizaciones|reproducciones|visualizações|reproduções|vues|lectures|aufrufe|wiedergaben|visualizzazioni|weergaven|wyświetleń|просмотров|görüntüleme|xem)(?:$|[^\p{L}\p{N}])|(?:回視聴|回再生|次观看|次觀看|व्यू|مشاهدة|ครั้ง|\d[kmb万억]?\s*회(?:$|[^\p{L}\p{N}]))/iu;

export function isNonAlbumSecondarySubtitle(value: string): boolean {
  const cleaned = sanitizeYtText(value);
  if (!cleaned) return true;
  if (isKnowledgeGraphBio(cleaned)) return true;
  if (/^\d{1,2}:\d{2}(?::\d{2})?$/.test(cleaned)) return true;
  if (/^\d{4}$/.test(cleaned)) return true;
  if (YT_VIEW_OR_COUNT_REGEX.test(cleaned)) return true;
  if (YT_NON_ALBUM_GENERIC_LABELS.has(cleaned.toLowerCase())) return true;
  return false;
}

export function classifyYtInfoRowKey(expandStatusKey: string | null | undefined): 'title' | 'artist' | 'album' | 'label' | null {
  const lower = sanitizeYtText(expandStatusKey).toLowerCase();
  if (!lower) return null;
  if (/(?:songwriter|writer|composer|producer)/.test(lower)) return null;
  if (/(?:^|[-_])(?:song|track)(?:[-_]|$)|(?:song|track)-row/.test(lower)) return 'title';
  if (/(?:^|[-_])artist(?:[-_]|$)|artist-row/.test(lower)) return 'artist';
  if (/(?:^|[-_])album(?:[-_]|$)|album-row/.test(lower)) return 'album';
  if (/(?:license|label)/.test(lower)) return 'label';
  return null;
}

const ART_TRACK_PROVIDED_REGEX = /^Provided to YouTube by\s+(.+)$/i;
const ART_TRACK_SEP_REGEX = /\s+[·•]\s+/;
const ART_TRACK_SEP_GLOBAL_REGEX = /\s+[·•]\s+/g;
const ART_TRACK_COPYRIGHT_REGEX = /^℗\s*(?:\d{4}\s+)?(.+)$/;
const ART_TRACK_NON_ALBUM_PREFIX_REGEX =
  /^(?:℗|©|\(p\)|\(c\)|released\s+on:|auto-generated\s+by\s+youtube)/i;
const ART_TRACK_DDEX_CREDIT_KEY_REGEX =
  /^(?:co-producer|executive\s+producer|producer|composer|lyricist|writer|author|arranger|associated\s+performer|main\s+artist|featured\s+artist|featured|background\s+vocals|vocals|vocalist|guitar|bass|drums|keyboards|piano|synthesizer|mixing\s+engineer|mastering\s+engineer|recording\s+engineer|sound\s+engineer|engineer|studio\s+personnel|music\s+publisher|conductor|orchestra|performer|programmer|remixer|mixer|masterer|chorus|strings|percussion|dj|sax|trumpet|violin|cello|flute)\s*:/i;

export function parseYoutubeArtTrackDescription(descText: string, videoTitle?: string): YtMetadata | null {
  if (!descText) return null;
  const lines = descText
    .replace(/\r\n/g, '\n')
    .split('\n')
    .map(l => l.trim())
    .filter(Boolean);
  if (lines.length < 2) return null;

  const providedMatch = lines[0].match(ART_TRACK_PROVIDED_REGEX);
  if (!providedMatch) return null;
  const distributor = stripTrailingYouTubeUiChrome(sanitizeYtText(providedMatch[1]));

  const line1 = lines[1];
  if (!ART_TRACK_SEP_REGEX.test(line1)) return null;

  let rawTitle = '';
  let rawArtistSegment = '';
  const normVideoTitle = videoTitle ? normalizeComparableYtTitle(videoTitle) : '';

  if (normVideoTitle) {
    ART_TRACK_SEP_GLOBAL_REGEX.lastIndex = 0;
    let m: RegExpExecArray | null;
    while ((m = ART_TRACK_SEP_GLOBAL_REGEX.exec(line1)) !== null) {
      const candidateLeft = line1.slice(0, m.index);
      if (normalizeComparableYtTitle(candidateLeft) === normVideoTitle) {
        rawTitle = candidateLeft;
        rawArtistSegment = line1.slice(m.index + m[0].length);
        break;
      }
    }
  }

  if (!rawTitle) {
    const parts = line1.split(ART_TRACK_SEP_REGEX).map(p => p.trim()).filter(Boolean);
    if (parts.length < 2) return null;
    rawTitle = parts[0];
    rawArtistSegment = parts.slice(1).join(', ');
  }

  const title = stripTrailingYouTubeUiChrome(sanitizeYtText(rawTitle));
  const artistParts = rawArtistSegment
    .split(ART_TRACK_SEP_REGEX)
    .map(p => stripTrailingYouTubeUiChrome(sanitizeYtText(p)))
    .filter(Boolean);
  const artist = artistParts.join(', ');
  if (!title || !artist) return null;

  let album: string | undefined;
  let label: string | undefined;

  if (lines.length >= 3) {
    const line2 = lines[2];
    if (
      !ART_TRACK_NON_ALBUM_PREFIX_REGEX.test(line2) &&
      !ART_TRACK_DDEX_CREDIT_KEY_REGEX.test(line2)
    ) {
      const cleanedAlbum = stripTrailingYouTubeUiChrome(sanitizeYtText(line2));
      if (cleanedAlbum) album = cleanedAlbum;
    }
  }

  for (let i = 2; i < lines.length; i++) {
    const pMatch = lines[i].match(ART_TRACK_COPYRIGHT_REGEX);
    if (pMatch) {
      const cleanedLabel = stripTrailingYouTubeUiChrome(sanitizeYtText(pMatch[1]));
      if (cleanedLabel) {
        label = cleanedLabel;
        break;
      }
    }
  }
  if (!label && distributor) {
    label = distributor;
  }

  return { title, artist, album, label };
}

export function extractInitialDataVideoId(data: YtValue, fallbackVideoId?: string): string | undefined {
  if (isYtNode(data)) {
    if (
      isYtNode(data.currentVideoEndpoint) &&
      isYtNode(data.currentVideoEndpoint.watchEndpoint) &&
      typeof data.currentVideoEndpoint.watchEndpoint.videoId === 'string' &&
      data.currentVideoEndpoint.watchEndpoint.videoId
    ) {
      return data.currentVideoEndpoint.watchEndpoint.videoId;
    }
    if (
      isYtNode(data.contents) &&
      isYtNode(data.contents.twoColumnWatchNextResults) &&
      isYtNode(data.contents.twoColumnWatchNextResults.playlist) &&
      isYtNode(data.contents.twoColumnWatchNextResults.playlist.playlist) &&
      typeof data.contents.twoColumnWatchNextResults.playlist.playlist.currentVideoId === 'string' &&
      data.contents.twoColumnWatchNextResults.playlist.playlist.currentVideoId
    ) {
      return data.contents.twoColumnWatchNextResults.playlist.playlist.currentVideoId;
    }
  }
  return typeof fallbackVideoId === 'string' && fallbackVideoId ? fallbackVideoId : undefined;
}

const MAX_STRUCTURED_WALK_DEPTH = 40;
const STRUCTURED_SKIP_WALK_KEYS = new Set([
  'streamingData', 'playerAds', 'attestation', 'adPlacements', 'adSlots',
  'captions', 'storyboards', 'thumbnails', 'thumbnail', 'secondaryResults',
  'topbar', 'frameworkUpdates', 'responseContext', 'trackingParams',
  'clickTrackingParams', 'loggingContext', 'heartbeatParams',
  'playbackTracking', 'endscreen', 'cardCollectionRenderer', 'annotations',
]);

function getSectionHeaderText(node: YtNode): string {
  if (node.headerTitle !== undefined) {
    return sanitizeYtText(getTextFromRenderer(node.headerTitle)).toLowerCase();
  }
  if (node.sectionTitle !== undefined) {
    return sanitizeYtText(getTextFromRenderer(node.sectionTitle)).toLowerCase();
  }
  if (node.title !== undefined) {
    return sanitizeYtText(getTextFromRenderer(node.title)).toLowerCase();
  }
  if (isYtNode(node.header)) {
    const h = node.header;
    if (isYtNode(h.richListHeaderRenderer)) {
      return sanitizeYtText(getTextFromRenderer(h.richListHeaderRenderer.title)).toLowerCase();
    }
    if (isYtNode(h.sectionHeaderViewModel)) {
      const sh = h.sectionHeaderViewModel;
      const headline = getTextFromRenderer(sh.headline ?? sh.title);
      if (headline) return sanitizeYtText(headline).toLowerCase();
    }
    if (isYtNode(h.horizontalCardListHeaderRenderer)) {
      return sanitizeYtText(getTextFromRenderer(h.horizontalCardListHeaderRenderer.title)).toLowerCase();
    }
    if (isYtNode(h.shelfHeaderRenderer)) {
      return sanitizeYtText(getTextFromRenderer(h.shelfHeaderRenderer.title)).toLowerCase();
    }
    if (h.title !== undefined) {
      return sanitizeYtText(getTextFromRenderer(h.title)).toLowerCase();
    }
  }
  return '';
}

function parseVideoAttributeViewModel(vm: YtNode, allowCircleImage = false): YtMetadata | null {
  if (!allowCircleImage && typeof vm.imageStyle === 'string' && /circle|avatar/i.test(vm.imageStyle)) {
    return null;
  }
  const title = stripTrailingYouTubeUiChrome(getTextFromRenderer(vm.title));
  const artist = stripTrailingYouTubeUiChrome(getTextFromRenderer(vm.subtitle));
  const rawAlbum = stripTrailingYouTubeUiChrome(getTextFromRenderer(vm.secondarySubtitle));
  if (!title || !artist || isKnowledgeGraphBio(artist)) return null;
  const album = rawAlbum && !isNonAlbumSecondarySubtitle(rawAlbum) ? rawAlbum : undefined;
  return {
    title,
    artist,
    album,
  };
}

function pickInfoRowValue(infoRowRenderer: YtNode): string {
  const defaultMeta = isYtNode(infoRowRenderer.defaultMetadata)
    ? stripTrailingYouTubeUiChrome(getTextFromRenderer(infoRowRenderer.defaultMetadata))
    : '';
  const expandedMeta = isYtNode(infoRowRenderer.expandedMetadata)
    ? stripTrailingYouTubeUiChrome(getTextFromRenderer(infoRowRenderer.expandedMetadata))
    : '';
  if (!defaultMeta) return expandedMeta;
  if (expandedMeta) {
    if (/(?:…|\.{3})\s*$/.test(defaultMeta) || expandedMeta.startsWith(defaultMeta)) {
      return expandedMeta;
    }
  }
  return defaultMeta;
}

function parseCarouselLockup(renderer: YtNode): YtMetadata | null {
  const infoRows = renderer.infoRows;
  let title: string | undefined;
  let artist: string | undefined;
  let album: string | undefined;
  let label: string | undefined;

  if (Array.isArray(infoRows)) {
    for (const row of infoRows) {
      if (!isYtNode(row)) continue;
      const infoRowRenderer = row.infoRowRenderer;
      if (!isYtNode(infoRowRenderer)) continue;

      const labelText = getTextFromRenderer(infoRowRenderer.title).trim().toLowerCase();
      const value = pickInfoRowValue(infoRowRenderer);
      if (!value) continue;

      const expandKey = typeof infoRowRenderer.infoRowExpandStatusKey === 'string'
        ? infoRowRenderer.infoRowExpandStatusKey
        : undefined;
      const field =
        (labelText ? classifyYtMetadataRowLabel(labelText) : null) ??
        classifyYtInfoRowKey(expandKey);
      if (field === 'title' && !title) title = value;
      else if (field === 'artist' && !artist) artist = value;
      else if (field === 'album' && !album) album = value;
      else if (field === 'label' && !label) label = value;
    }
  }

  if (!title && (artist || album) && isYtNode(renderer.videoLockup)) {
    const vl = renderer.videoLockup;
    const lockupTitle = isYtNode(vl.compactVideoRenderer)
      ? getTextFromRenderer(vl.compactVideoRenderer.title)
      : (
          isYtNode(vl.lockupViewModel) &&
          isYtNode(vl.lockupViewModel.metadata) &&
          isYtNode(vl.lockupViewModel.metadata.lockupMetadataViewModel)
        )
        ? getTextFromRenderer(vl.lockupViewModel.metadata.lockupMetadataViewModel.title)
        : '';
    const cleanedLockupTitle = stripTrailingYouTubeUiChrome(lockupTitle);
    if (cleanedLockupTitle) title = cleanedLockupTitle;
  }

  if (title || artist || album || label) {
    return { title, artist, album, label };
  }
  return null;
}

function parseMetadataRowInto(row: YtNode, acc: YtMetadata): void {
  const labelText = getTextFromRenderer(row.title).trim().toLowerCase();
  if (!labelText) return;

  let value = '';
  if (Array.isArray(row.contents)) {
    const parts: string[] = [];
    for (let i = 0; i < row.contents.length; i++) {
      const txt = stripTrailingYouTubeUiChrome(getTextFromRenderer(row.contents[i]));
      if (txt) parts.push(txt);
    }
    value = parts.join(', ').trim();
  } else {
    value = stripTrailingYouTubeUiChrome(getTextFromRenderer(row.contents));
  }
  if (!value) return;

  const field = classifyYtMetadataRowLabel(labelText);
  if (field === 'title' && !acc.title) acc.title = value;
  else if (field === 'artist' && !acc.artist) acc.artist = value;
  else if (field === 'album' && !acc.album) acc.album = value;
  else if (field === 'label' && !acc.label) acc.label = value;
}

function collectMusicSectionItems(items: YtValue, carousels: YtMetadata[]): void {
  if (!Array.isArray(items)) return;
  for (let i = 0; i < items.length; i++) {
    const item = items[i];
    if (!isYtNode(item)) continue;
    if (isYtNode(item.carouselLockupRenderer)) {
      const parsed = parseCarouselLockup(item.carouselLockupRenderer);
      if (parsed) carousels.push(parsed);
      continue;
    }
    const vm = isYtNode(item.videoAttributeViewModel) ? item.videoAttributeViewModel : item;
    const parsed = parseVideoAttributeViewModel(vm);
    if (parsed) carousels.push(parsed);
  }
}

function walkStructuredMusicRenderers(
  obj: YtValue,
  depth: number,
  inMusicSection: boolean,
  carousels: YtMetadata[],
  rowAcc: YtMetadata,
): void {
  if (!obj || typeof obj !== 'object' || depth > MAX_STRUCTURED_WALK_DEPTH) return;

  if (Array.isArray(obj)) {
    for (let i = 0; i < obj.length; i++) {
      walkStructuredMusicRenderers(obj[i], depth + 1, inMusicSection, carousels, rowAcc);
    }
    return;
  }

  const node = obj as YtNode;

  if (isYtNode(node.videoDescriptionMusicSectionRenderer)) {
    walkStructuredMusicRenderers(node.videoDescriptionMusicSectionRenderer, depth + 1, true, carousels, rowAcc);
    return;
  }

  if (isYtNode(node.carouselLockupRenderer)) {
    const parsed = parseCarouselLockup(node.carouselLockupRenderer);
    if (parsed) carousels.push(parsed);
    return;
  }

  if (isYtNode(node.metadataRowRenderer)) {
    parseMetadataRowInto(node.metadataRowRenderer, rowAcc);
    return;
  }

  if (isYtNode(node.videoAttributesSectionViewModel)) {
    const section = node.videoAttributesSectionViewModel;
    if (inMusicSection || isYtMusicSectionHeader(getSectionHeaderText(section))) {
      collectMusicSectionItems(section.videoAttributeViewModels ?? section.cards ?? section.items, carousels);
    }
    return;
  }

  if (isYtNode(node.horizontalCardListRenderer)) {
    const list = node.horizontalCardListRenderer;
    if (inMusicSection || isYtMusicSectionHeader(getSectionHeaderText(list))) {
      collectMusicSectionItems(list.cards, carousels);
    }
    return;
  }

  if (inMusicSection && isYtNode(node.videoAttributeViewModel)) {
    const parsed = parseVideoAttributeViewModel(node.videoAttributeViewModel);
    if (parsed) carousels.push(parsed);
    return;
  }

  for (const key in node) {
    if (!Object.prototype.hasOwnProperty.call(node, key) || STRUCTURED_SKIP_WALK_KEYS.has(key)) continue;
    walkStructuredMusicRenderers(node[key], depth + 1, inMusicSection, carousels, rowAcc);
  }
}

export function collectYtStructuredMusicMetadata(root: YtValue): {
  carousels: YtMetadata[];
  rowSummary: YtMetadata | null;
} {
  const carousels: YtMetadata[] = [];
  const rowAcc: YtMetadata = {};
  walkStructuredMusicRenderers(root, 0, false, carousels, rowAcc);
  const hasRow = Boolean(rowAcc.title || rowAcc.artist || rowAcc.album || rowAcc.label);
  return {
    carousels,
    rowSummary: hasRow ? rowAcc : null,
  };
}

export function mergeYtMetadataFields(
  primary: YtMetadata | null | undefined,
  secondary: YtMetadata | null | undefined,
): YtMetadata | null {
  if (!primary && !secondary) return null;
  if (!primary) return secondary ? { ...secondary } : null;
  if (!secondary) return { ...primary };

  const primaryTitle = sanitizeYtText(primary.title);
  const secondaryTitle = sanitizeYtText(secondary.title);
  if (
    primaryTitle &&
    secondaryTitle &&
    normalizeComparableYtTitle(primaryTitle) !== normalizeComparableYtTitle(secondaryTitle)
  ) {
    return { ...primary };
  }

  const merged: YtMetadata = {
    title: primary.title || secondary.title,
    artist: primary.artist || secondary.artist,
    album: primary.album || secondary.album,
    label: primary.label || secondary.label,
  };
  return (merged.title || merged.artist || merged.album || merged.label) ? merged : null;
}

function tokenizeComparableWords(text: string): string[] {
  return normalizeComparableYtTitle(text)
    .split(/[^\p{L}\p{N}]+/u)
    .filter(w => w.length >= 2);
}

export function selectBestYtMusicCandidate(
  candidates: readonly YtMetadata[],
  videoTitle?: string,
  author?: string,
): YtMetadata | null {
  const valid = candidates.filter(
    (c): c is YtMetadata => Boolean(c && (c.title || c.artist) && !isKnowledgeGraphBio(c.artist))
  );
  if (valid.length === 0) return null;

  const withTitle = valid.filter(c => Boolean(c.title));
  const pool = withTitle.length > 0 ? withTitle : valid;
  if (pool.length === 1) return { ...pool[0] };

  const normVideoTitle = normalizeComparableYtTitle(videoTitle);
  const normAuthor = normalizeComparableYtTitle(author);
  const videoTitleWords = normVideoTitle ? tokenizeComparableWords(normVideoTitle) : [];

  let bestIndex = 0;
  let bestScore = -Infinity;

  for (let i = 0; i < pool.length; i++) {
    const c = pool[i];
    let score = 0;
    const normCandTitle = normalizeComparableYtTitle(c.title);
    const normCandArtist = normalizeComparableYtTitle(c.artist);

    if (normVideoTitle && normCandTitle) {
      if (normVideoTitle === normCandTitle) {
        score += 100;
      } else if (normVideoTitle.includes(normCandTitle)) {
        score += 70 + Math.min(20, normCandTitle.length);
      } else if (normCandTitle.includes(normVideoTitle)) {
        score += 50;
      } else {
        const candWords = tokenizeComparableWords(normCandTitle);
        let overlap = 0;
        for (const w of candWords) {
          if (videoTitleWords.includes(w)) overlap++;
        }
        score += overlap * 15;
      }
    }

    if (normCandArtist && (normVideoTitle || normAuthor)) {
      if (normAuthor && (normCandArtist === normAuthor || normCandArtist.includes(normAuthor) || normAuthor.includes(normCandArtist))) {
        score += 25;
      }
      if (normVideoTitle && normVideoTitle.includes(normCandArtist)) {
        score += 30;
      }
    }

    if (c.album) score += 10;
    if (c.artist) score += 5;
    if (c.label) score += 2;
    // Slight tie-breaker favoring earlier candidates
    score -= i * 0.01;

    if (score > bestScore) {
      bestScore = score;
      bestIndex = i;
    }
  }

  let winner: YtMetadata = { ...pool[bestIndex] };
  const winnerNormTitle = normalizeComparableYtTitle(winner.title);
  if (winnerNormTitle) {
    for (let i = 0; i < pool.length; i++) {
      if (i === bestIndex) continue;
      const other = pool[i];
      if (normalizeComparableYtTitle(other.title) === winnerNormTitle) {
        winner = mergeYtMetadataFields(winner, other) ?? winner;
      }
    }
  }
  return winner;
}

export function ytMetadataEquals(
  a: YtMetadata | null | undefined,
  b: YtMetadata | null | undefined,
): boolean {
  if (!a && !b) return true;
  if (!a || !b) return false;
  return (
    (a.title ?? '') === (b.title ?? '') &&
    (a.artist ?? '') === (b.artist ?? '') &&
    (a.album ?? '') === (b.album ?? '') &&
    (a.label ?? '') === (b.label ?? '')
  );
}

const YT_DESC_TITLE_REGEX = /^\s*(song\s*name|song|track\s*name|track|title|music\s*name)\s*[\-–—:|~]\s*(.+)$/i;
const YT_DESC_PRIMARY_ARTIST_REGEX = /^\s*(singer|singers|artist|artists|performed\s+by|vocals|vocals\s+by|sung\s+by|vocalist)\s*[\-–—:|~]\s*(.+)$/i;
const YT_DESC_SECONDARY_ARTIST_REGEX = /^\s*(music\s+by|composed\s+by|written\s+by|created\s+by)\s*[\-–—:|~]\s*(.+)$/i;
const YT_DESC_ALBUM_REGEX = /^\s*(album|mixtape|ep|lp|single)\s*[\-–—:|~]\s*(.+)$/i;
const YT_DESC_LABEL_REGEX = /^\s*(label|record\s*label|distributed\s*by|released\s*by|under)\s*[\-–—:|~]\s*(.+)$/i;
const YT_DESC_AUDIO_ON_REGEX = /^\s*audio\s+on\s+(.+)$/i;
const YT_DESC_SKIP_SOCIAL_REGEX = /^(https?:|www\.|click\s+to|instagram|facebook|twitter|youtube|subscribe|follow)/i;
const YT_DESC_SKIP_CREDITS_REGEX = /^(director|dop|editor|choreographer|production|bts|casting|art\s+director|light|camera|executive|artwork|hair|makeup|stylist)/i;

function normalizeDescArtistValue(rawValue: string): string | undefined {
  const cleaned = stripTrailingYouTubeUiChrome(sanitizeYtText(rawValue));
  if (!cleaned) return undefined;
  const normalized = cleaned.replace(/\s+(?:and|&|x)\s+/gi, ', ');
  return stripTrailingYouTubeUiChrome(normalized) || undefined;
}

export function parseYoutubeDescription(descText: string): YtMetadata | null {
  if (!descText) return null;

  const lines = descText.split('\n');
  let title: string | undefined;
  let primaryArtist: string | undefined;
  let fallbackArtist: string | undefined;
  let album: string | undefined;
  let label: string | undefined;

  for (const line of lines) {
    if (title && primaryArtist && album && label) break;
    const trimmed = line.trim();
    if (!trimmed) continue;

    if (YT_DESC_SKIP_SOCIAL_REGEX.test(trimmed)) continue;
    if (YT_DESC_SKIP_CREDITS_REGEX.test(trimmed)) continue;

    if (!title) {
      const match = trimmed.match(YT_DESC_TITLE_REGEX);
      if (match) {
        const cleanedTitle = stripTrailingYouTubeUiChrome(sanitizeYtText(match[2]));
        if (cleanedTitle) title = cleanedTitle;
        continue;
      }
    }
    if (!primaryArtist) {
      const match = trimmed.match(YT_DESC_PRIMARY_ARTIST_REGEX);
      if (match) {
        const artistValue = normalizeDescArtistValue(match[2]);
        if (artistValue) primaryArtist = artistValue;
        continue;
      }
    }
    if (!fallbackArtist) {
      const match = trimmed.match(YT_DESC_SECONDARY_ARTIST_REGEX);
      if (match) {
        const artistValue = normalizeDescArtistValue(match[2]);
        if (artistValue) fallbackArtist = artistValue;
        continue;
      }
    }
    if (!album) {
      const match = trimmed.match(YT_DESC_ALBUM_REGEX);
      if (match) {
        const cleanedAlbum = stripTrailingYouTubeUiChrome(sanitizeYtText(match[2]));
        if (cleanedAlbum) album = cleanedAlbum;
        continue;
      }
    }
    if (!label) {
      const match = trimmed.match(YT_DESC_LABEL_REGEX);
      if (match) {
        const cleanedLabel = stripTrailingYouTubeUiChrome(sanitizeYtText(match[2]));
        if (cleanedLabel) label = cleanedLabel;
      } else {
        const audioOnMatch = trimmed.match(YT_DESC_AUDIO_ON_REGEX);
        if (audioOnMatch) {
          const cleanedLabel = stripTrailingYouTubeUiChrome(sanitizeYtText(audioOnMatch[1]));
          if (cleanedLabel) label = cleanedLabel;
        }
      }
    }
  }

  const artist = primaryArtist ?? fallbackArtist;
  if (title || artist || album || label) {
    return { title, artist, album, label };
  }
  return null;
}
