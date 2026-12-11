/**
 * Three-way metadata reconciliation for YouTube Music.
 *
 * In background tabs on Brave / Chromium, navigator.mediaSession.metadata and
 * ytmusic-player-bar DOM nodes can freeze on an earlier track while #movie_player
 * advances to the next video. Reconciling all three sources picks the live track
 * without sacrificing rich ytmusic-player-bar album/artist metadata when in sync.
 */

export interface YtmPlayerState {
  videoId?: string;
  title?: string;
  author?: string;
  duration?: number;
  currentTime?: number;
  playerState?: number | null;
}

export interface YtmMetadataCandidate {
  title: string;
  artist: string;
  album: string;
}

export interface YtmReconciledMetadata {
  title: string;
  artist: string;
  album: string;
  domStale: boolean;
}

function sanitizeText(value: string | null | undefined): string {
  return String(value || '').replace(/\s+/g, ' ').trim();
}

function normalizeTitleForAlign(value: string): string {
  return value.normalize('NFC').toLowerCase().replace(/\s+/g, ' ').trim();
}

function escapeRegex(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

export function stripTopicSuffix(artist: string): string {
  return sanitizeText(artist).replace(/\s*-\s*topic$/iu, '').trim();
}

export function titlesAlign(a: string, b: string): boolean {
  const normA = normalizeTitleForAlign(a);
  const normB = normalizeTitleForAlign(b);
  if (!normA || !normB) return false;
  if (normA === normB) return true;

  const shorter = normA.length <= normB.length ? normA : normB;
  const longer = normA.length <= normB.length ? normB : normA;
  if (shorter.length < 2) return false;

  const pattern = new RegExp(`(?:^|[^\\p{L}\\p{N}])${escapeRegex(shorter)}(?:$|[^\\p{L}\\p{N}])`, 'iu');
  return pattern.test(longer);
}

export function reconcileYtmMetadata(
  ms: YtmMetadataCandidate,
  dom: YtmMetadataCandidate,
  player: YtmPlayerState | null,
): YtmReconciledMetadata {
  const msTitle = sanitizeText(ms.title);
  const msArtist = sanitizeText(ms.artist);
  const msAlbum = sanitizeText(ms.album);

  const domTitle = sanitizeText(dom.title);
  const domArtist = sanitizeText(dom.artist);
  const domAlbum = sanitizeText(dom.album);

  const ytmTitle = sanitizeText(player?.title);
  const ytmAuthor = stripTopicSuffix(player?.author || '');

  if (ytmTitle) {
    const domMatches = titlesAlign(domTitle, ytmTitle);
    const msMatches = titlesAlign(msTitle, ytmTitle);

    if (domMatches) {
      return {
        title: domTitle,
        artist: domArtist || (msMatches ? msArtist : '') || ytmAuthor,
        album: domAlbum || (msMatches ? msAlbum : ''),
        domStale: false,
      };
    }

    if (msMatches) {
      return {
        title: msTitle,
        artist: msArtist || ytmAuthor,
        album: msAlbum,
        domStale: true,
      };
    }

    // Both ytmusic-player-bar and MediaSession are stuck on an older song
    // while #movie_player has already moved on.
    return {
      title: ytmTitle,
      artist: ytmAuthor,
      album: '',
      domStale: true,
    };
  }

  // Player state unavailable: prefer ytmusic-player-bar DOM over MediaSession
  if (domTitle) {
    const aligned = titlesAlign(domTitle, msTitle);
    return {
      title: domTitle,
      artist: domArtist || (aligned ? msArtist : ''),
      album: domAlbum || (aligned ? msAlbum : ''),
      domStale: false,
    };
  }

  return {
    title: msTitle,
    artist: msArtist,
    album: msAlbum,
    domStale: false,
  };
}
