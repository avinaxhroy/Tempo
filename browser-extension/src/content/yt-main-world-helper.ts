/**
 * YouTube main-world helper script to access window-level metadata
 * from isolated content script contexts.
 *
 * Runs in the MAIN world where window.ytInitialPlayerResponse and
 * window.ytInitialData live. Instead of projecting those multi-megabyte
 * trees across the world boundary via CustomEvent.detail, this performs
 * the carousel/metadata-row extraction locally and answers with a small
 * projected payload.
 */

import {
  collectYtStructuredMusicMetadata,
  extractInitialDataVideoId,
  isYtNode,
  mergeYtMetadataFields,
  sanitizeYtText,
  type YtMetadata,
  type YtNode,
  type YtValue,
} from './yt-metadata-parse';

(() => {
  const MAX_SHORT_DESCRIPTION_LEN = 16_384;

  function hasAnyMetadata(meta: YtMetadata | null): meta is YtMetadata {
    return Boolean(meta && (meta.title || meta.artist || meta.album || meta.label));
  }

  const isYouTubeMusicHost = location.hostname.toLowerCase() === 'music.youtube.com';

  if (isYouTubeMusicHost) {
    window.addEventListener('tempo-request-ytm-player-state', () => {
    try {
      const player = (document.getElementById('movie_player') || document.querySelector('.html5-video-player')) as
        (HTMLElement & {
          getVideoData?: () => YtValue;
          getPlayerResponse?: () => YtValue;
          getDuration?: () => number;
          getCurrentTime?: () => number;
          getPlayerState?: () => number;
        }) | null;

      let videoData: YtNode | undefined;
      try {
        const rawVideoData = typeof player?.getVideoData === 'function' ? player.getVideoData() : null;
        if (isYtNode(rawVideoData)) videoData = rawVideoData;
      } catch {
        videoData = undefined;
      }

      let videoDetails: YtNode | undefined;
      try {
        const rawResp = typeof player?.getPlayerResponse === 'function' ? player.getPlayerResponse() : null;
        if (isYtNode(rawResp) && isYtNode(rawResp.videoDetails)) {
          videoDetails = rawResp.videoDetails;
        }
      } catch {
        videoDetails = undefined;
      }

      const rawVideoId =
        (typeof videoData?.video_id === 'string' && videoData.video_id) ||
        (typeof videoDetails?.videoId === 'string' && videoDetails.videoId) ||
        '';
      const rawTitle =
        (typeof videoData?.title === 'string' && videoData.title) ||
        (typeof videoDetails?.title === 'string' && videoDetails.title) ||
        '';
      const rawAuthor =
        (typeof videoData?.author === 'string' && videoData.author) ||
        (typeof videoDetails?.author === 'string' && videoDetails.author) ||
        '';

      let duration = NaN;
      try {
        const d = typeof player?.getDuration === 'function' ? player.getDuration() : NaN;
        if (typeof d === 'number' && Number.isFinite(d) && d > 0) duration = d;
      } catch { /* ignore */ }
      if (!Number.isFinite(duration) && videoDetails?.lengthSeconds !== undefined) {
        const len = Number(videoDetails.lengthSeconds);
        if (Number.isFinite(len) && len > 0) duration = len;
      }

      let currentTime = NaN;
      try {
        const t = typeof player?.getCurrentTime === 'function' ? player.getCurrentTime() : NaN;
        if (typeof t === 'number' && Number.isFinite(t) && t >= 0) currentTime = t;
      } catch { /* ignore */ }

      let playerState: number | null = null;
      try {
        const s = typeof player?.getPlayerState === 'function' ? player.getPlayerState() : null;
        if (typeof s === 'number' && Number.isInteger(s)) playerState = s;
      } catch { /* ignore */ }

      window.dispatchEvent(new CustomEvent('tempo-response-ytm-player-state', {
        detail: {
          videoId: sanitizeYtText(rawVideoId) || undefined,
          title: sanitizeYtText(rawTitle) || undefined,
          author: sanitizeYtText(rawAuthor) || undefined,
          duration,
          currentTime,
          playerState,
        },
      }));
    } catch (e) {
      console.warn('[Tempo] Error dispatching YTMusic player state:', e);
    }
    });
  } else {
    let latestNavInitialData: YtNode | null = null;
    let latestNavPlayerResponse: YtNode | null = null;
    let latestNavVideoId: string | undefined;

    function captureSpaNavPayload(event: Event): void {
      try {
        const detail = (event as CustomEvent<YtValue> | null)?.detail;
        if (!isYtNode(detail)) return;
        const resp = isYtNode(detail.response)
          ? detail.response
          : (isYtNode(detail.pageData) ? detail.pageData : detail);
        if (!isYtNode(resp)) return;

        const watchNext = isYtNode(resp.response)
          ? resp.response
          : ((resp.contents !== undefined || resp.engagementPanels !== undefined) ? resp : null);
        const playerResp = isYtNode(resp.playerResponse) && isYtNode(resp.playerResponse.videoDetails)
          ? resp.playerResponse
          : null;

        const endpointVid =
          (isYtNode(detail.endpoint) && isYtNode(detail.endpoint.watchEndpoint) && typeof detail.endpoint.watchEndpoint.videoId === 'string'
            ? detail.endpoint.watchEndpoint.videoId
            : undefined) ??
          (isYtNode(resp.endpoint) && isYtNode(resp.endpoint.watchEndpoint) && typeof resp.endpoint.watchEndpoint.videoId === 'string'
            ? resp.endpoint.watchEndpoint.videoId
            : undefined);
        const playerVid = playerResp && isYtNode(playerResp.videoDetails) && typeof playerResp.videoDetails.videoId === 'string'
          ? playerResp.videoDetails.videoId
          : undefined;
        const nextVid = endpointVid ?? playerVid ?? extractInitialDataVideoId(watchNext);

        if (watchNext) {
          latestNavInitialData = watchNext;
          if (nextVid) latestNavVideoId = nextVid;
        }
        if (playerResp) {
          latestNavPlayerResponse = playerResp;
          if (playerVid) latestNavVideoId = playerVid;
        }
      } catch {
        // Non-critical SPA capture
      }
    }

    document.addEventListener('yt-navigate-finish', captureSpaNavPayload, { passive: true });
    document.addEventListener('yt-page-data-updated', captureSpaNavPayload, { passive: true });

    window.addEventListener('tempo-request-yt-metadata', (event: Event) => {
    try {
      const includeMusicRenderers = (event as CustomEvent<{ includeMusicRenderers?: boolean }> | null)?.detail?.includeMusicRenderers !== false;

      // Prefer live SPA player/watch data over initial page-load globals, which
      // go stale after YouTube's first SPA navigation.
      const mainWindow = window as Window & { ytInitialPlayerResponse?: YtValue; ytInitialData?: YtValue };
      const moviePlayer = document.getElementById('movie_player') as
        (HTMLElement & {
          getPlayerResponse?: () => YtValue;
          getVideoData?: () => YtValue;
        }) | null;
      const isAdShowing = Boolean(
        moviePlayer?.classList?.contains('ad-showing') ||
        moviePlayer?.classList?.contains('ad-interrupting')
      );

      let livePlayerResponse: YtValue = null;
      try {
        if (typeof moviePlayer?.getPlayerResponse === 'function') {
          livePlayerResponse = moviePlayer.getPlayerResponse();
        }
      } catch {
        livePlayerResponse = null;
      }

      let videoData: YtNode | undefined;
      try {
        const rawVideoData = typeof moviePlayer?.getVideoData === 'function' ? moviePlayer.getVideoData() : null;
        if (isYtNode(rawVideoData)) videoData = rawVideoData;
      } catch {
        videoData = undefined;
      }

      let watchFlexyData: YtValue = null;
      try {
        const watchFlexy = document.querySelector('ytd-watch-flexy') as
          (HTMLElement & { data?: YtValue; __data?: { data?: YtValue } }) | null;
        watchFlexyData = watchFlexy?.data ?? watchFlexy?.__data?.data ?? null;
      } catch {
        watchFlexyData = null;
      }

      let ytdAppInitialData: YtValue = null;
      let ytdAppPlayerResponse: YtValue = null;
      try {
        const ytdApp = document.querySelector('ytd-app') as
          (HTMLElement & {
            data?: { response?: YtValue; playerResponse?: YtValue };
            __data?: { data?: { response?: YtValue; playerResponse?: YtValue } };
          }) | null;
        const appData = ytdApp?.data ?? ytdApp?.__data?.data;
        if (isYtNode(appData)) {
          ytdAppInitialData = appData.response ?? null;
          ytdAppPlayerResponse = appData.playerResponse ?? null;
        }
      } catch {
        ytdAppInitialData = null;
        ytdAppPlayerResponse = null;
      }

      const vdVideoId = !isAdShowing && isYtNode(videoData) && typeof videoData.video_id === 'string' && videoData.video_id
        ? videoData.video_id
        : undefined;

      const playerCandidates = [
        livePlayerResponse,
        latestNavPlayerResponse,
        ytdAppPlayerResponse,
        mainWindow.ytInitialPlayerResponse,
      ].filter((cand): cand is YtNode => isYtNode(cand) && isYtNode(cand.videoDetails));

      const playerResponse: YtNode | null =
        (vdVideoId
          ? playerCandidates.find(cand => isYtNode(cand.videoDetails) && cand.videoDetails.videoId === vdVideoId)
          : undefined) ??
        playerCandidates[0] ??
        null;

      const prVideoDetails = isYtNode(playerResponse) && isYtNode(playerResponse.videoDetails)
        ? playerResponse.videoDetails
        : undefined;
      const prVideoId = typeof prVideoDetails?.videoId === 'string' && prVideoDetails.videoId
        ? prVideoDetails.videoId
        : undefined;

      const playerResponseStaleForVideoData = Boolean(vdVideoId && vdVideoId !== prVideoId);
      const videoId = playerResponseStaleForVideoData ? vdVideoId : (prVideoId ?? vdVideoId);

      // Guard against SPA transition lag where playerResponse updated to Video 2
      // while ytd-watch-flexy.data still holds Video 1's initialData.
      const initialDataCandidates: Array<{ data: YtValue; fallbackVid?: string }> = [
        { data: latestNavInitialData, fallbackVid: latestNavVideoId },
        { data: watchFlexyData },
        { data: ytdAppInitialData },
        { data: mainWindow.ytInitialData },
      ];

      let safeInitialData: YtNode | null = null;
      let initialDataVideoId: string | undefined;
      let initialDataMatchesVideoId = false;

      if (videoId) {
        for (const cand of initialDataCandidates) {
          if (!isYtNode(cand.data)) continue;
          const candVid = extractInitialDataVideoId(cand.data, cand.fallbackVid);
          if (candVid === videoId) {
            safeInitialData = cand.data;
            initialDataVideoId = candVid;
            initialDataMatchesVideoId = true;
            break;
          }
        }
      }
      if (!safeInitialData) {
        for (const cand of initialDataCandidates) {
          if (!isYtNode(cand.data)) continue;
          initialDataVideoId = extractInitialDataVideoId(cand.data, cand.fallbackVid);
          break;
        }
      }

      let videoTitle: string | undefined;
      let author: string | undefined;
      let shortDescription = '';
      let carouselsPlayerResponse: YtMetadata[] = [];
      let carouselsInitialData: YtMetadata[] = [];
      let rowSummary: YtMetadata | null = null;

      if (playerResponseStaleForVideoData) {
        videoTitle = typeof videoData?.title === 'string' && videoData.title ? sanitizeYtText(videoData.title) : undefined;
        author = typeof videoData?.author === 'string' && videoData.author ? sanitizeYtText(videoData.author) : undefined;
      } else {
        videoTitle =
          (typeof prVideoDetails?.title === 'string' && prVideoDetails.title ? sanitizeYtText(prVideoDetails.title) : undefined) ||
          (typeof videoData?.title === 'string' && videoData.title ? sanitizeYtText(videoData.title) : undefined);
        author =
          (typeof prVideoDetails?.author === 'string' && prVideoDetails.author ? sanitizeYtText(prVideoDetails.author) : undefined) ||
          (typeof videoData?.author === 'string' && videoData.author ? sanitizeYtText(videoData.author) : undefined);

        if (includeMusicRenderers) {
          const microDesc =
            isYtNode(playerResponse?.microformat) &&
            isYtNode(playerResponse.microformat.playerMicroformatRenderer) &&
            isYtNode(playerResponse.microformat.playerMicroformatRenderer.description) &&
            typeof playerResponse.microformat.playerMicroformatRenderer.description.simpleText === 'string'
              ? playerResponse.microformat.playerMicroformatRenderer.description.simpleText
              : '';
          const rawShortDesc = typeof prVideoDetails?.shortDescription === 'string' && prVideoDetails.shortDescription
            ? prVideoDetails.shortDescription
            : microDesc;
          shortDescription = rawShortDesc.length > MAX_SHORT_DESCRIPTION_LEN
            ? rawShortDesc.slice(0, MAX_SHORT_DESCRIPTION_LEN)
            : rawShortDesc;

          let prRowSummary: YtMetadata | null = null;
          let idRowSummary: YtMetadata | null = null;
          if (playerResponse && (!videoId || prVideoId === videoId)) {
            const prRes = collectYtStructuredMusicMetadata(playerResponse);
            carouselsPlayerResponse = prRes.carousels;
            prRowSummary = prRes.rowSummary;
          }
          if (safeInitialData) {
            const idRes = collectYtStructuredMusicMetadata(safeInitialData);
            carouselsInitialData = idRes.carousels;
            idRowSummary = idRes.rowSummary;
          }
          rowSummary = mergeYtMetadataFields(prRowSummary, idRowSummary);
        }
      }

      const response = {
        videoId,
        initialDataVideoId,
        initialDataMatchesVideoId,
        videoTitle,
        author,
        shortDescription,
        carouselsPlayerResponse,
        carouselsInitialData,
        metadataRowSummary: hasAnyMetadata(rowSummary) ? rowSummary : null,
      };
      window.dispatchEvent(new CustomEvent('tempo-response-yt-metadata', {
        detail: response
      }));
    } catch (e) {
      console.warn('[Tempo] Error dispatching YouTube main-world metadata:', e);
    }
    });
  }
})();
