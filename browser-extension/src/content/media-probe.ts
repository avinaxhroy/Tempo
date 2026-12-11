/**
 * Content script media probe.
 * Injected into music tabs to observe playback events and extract
 * metadata from HTMLMediaElement, MediaSession, and DOM structures.
 */

import { reconcileYtmMetadata, type YtmPlayerState } from './ytm-reconcile';
import { decideYoutubePromptAction, normalizeChannelKey } from '../shared/yt-prompt';
import {
  classifyYtMetadataRowLabel,
  getTextFromRenderer,
  isKnowledgeGraphBio,
  isNonAlbumSecondarySubtitle,
  isYtMusicSectionHeader,
  mergeYtMetadataFields,
  normalizeComparableYtTitle,
  parseYoutubeArtTrackDescription,
  parseYoutubeDescription,
  selectBestYtMusicCandidate,
  stripTrailingYouTubeUiChrome,
  ytMetadataEquals,
  type YtMetadata,
} from './yt-metadata-parse';

(() => {
  let pollIntervalMs = 15_000;
  let pollTimer: ReturnType<typeof setInterval> | null = null;
  let activePollIntervalMs = 0;
  let lastSentKey = '';
  let lastSentAt = 0;
  let isReconnecting = false;
  let reconnectAttempts = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let lastObservedActive = false;
  let scheduledPollTimer: ReturnType<typeof setTimeout> | null = null;
  let pollMicrotaskQueued = false;
  let isTornDown = false;
  let titleObserver: MutationObserver | null = null;

  // Cached references (avoid repeated DOM queries)
  let cachedMediaElements: HTMLMediaElement[] = [];
  let mediaElementsDirty = true;
  let cachedUrl = location.href;
  let lastUrl = location.href;
  let cachedSanitizedUrl = '';
  let cachedIsYouTube = location.href.includes('youtube.com') || location.href.includes('youtu.be');
  let cachedIsPlainYouTube = isPlainYouTubeUrl(location.href);
  let cachedYouTubeChannel = '';
  let lastYtmVideoId: string | null = null;
  let ytmPlayerBarObserver: MutationObserver | null = null;
  let observedYtmPlayerBar: Element | null = null;
  let cachedYtMetadataVideoId: string | null = null;
  let cachedYtMusicTagMetadata: YtMetadata | null = null;
  let cachedYtDescriptionMetadata: YtMetadata | null = null;
  let youTubeChannelDirty = true;
  let ytMetadataDirty = true;
  let ytMetadataSettledWithInitialData = false;
  let ytSpaTransitionRetries = 0;
  const MAX_YT_SPA_TRANSITION_RETRIES = 12;
  const YT_METADATA_RETRY_DELAYS_MS = [500, 1_500, 4_000];
  let ytMusicTagRetryTimer: ReturnType<typeof setTimeout> | null = null;
  let ytMusicTagRetryCount = 0;
  let cachedMusicSectionEl: HTMLElement | null = null;
  let musicSectionDirty = true;
  let ytMusicTagObserver: MutationObserver | null = null;
  let ytMusicTagFruitlessBatches = 0;
  let ytMusicTagLastExtractAt = 0;
  let forceMetadataUpdate = false;

  function resetYtMetadataCache(): void {
    cachedYtMetadataVideoId = null;
    cachedYtDescriptionMetadata = null;
    cachedYtMusicTagMetadata = null;
    ytMetadataDirty = true;
    ytMetadataSettledWithInitialData = false;
    ytSpaTransitionRetries = 0;
    musicSectionDirty = true;
    cachedMusicSectionEl = null;
    ytMusicTagRetryCount = 0;
    ytMusicTagFruitlessBatches = 0;
    ytMusicTagLastExtractAt = 0;
    if (ytMusicTagRetryTimer) {
      clearTimeout(ytMusicTagRetryTimer);
      ytMusicTagRetryTimer = null;
    }
    if (ytMusicTagObserver) {
      ytMusicTagObserver.disconnect();
      ytMusicTagObserver = null;
    }
  }

  function syncUrlState(url: string): boolean {
    if (url === lastUrl) return false;
    lastUrl = url;
    cachedUrl = url;
    cachedSanitizedUrl = '';
    cachedIsYouTube = url.includes('youtube.com') || url.includes('youtu.be');
    cachedIsPlainYouTube = isPlainYouTubeUrl(url);
    youTubeChannelDirty = true;
    mediaElementsDirty = true;
    cachedMediaElements = cachedMediaElements.filter(el => el.isConnected);
    pendingMediaNodes = [];
    if (observedYtmPlayerBar && !observedYtmPlayerBar.isConnected) {
      ytmPlayerBarObserver?.disconnect();
      ytmPlayerBarObserver = null;
      observedYtmPlayerBar = null;
    }
    resetYtMetadataCache();
    lastTimeupdatePoll = 0;
    idlePollCount = 0;
    return true;
  }

  // ── In-page YouTube channel prompt state ────────────────────────────────
  // The persistent 24h "Not now" snooze lives in the service worker (single
  // writer); the content script keeps only tab-session memory so a click
  // suppresses re-showing synchronously, with no storage round-trip race.
  let youtubePromptEl: HTMLElement | null = null;
  let youtubePromptShadow: ShadowRoot | null = null;
  let youtubePromptChannel = '';
  let youtubePromptTitle = '';
  let youtubePromptActionInFlight = false;
  const sessionDismissedYtChannels = new Set<string>();
  const sessionAutoHiddenYtChannels = new Set<string>();
  // Smart re-fire state (session memory only — zero storage I/O).
  // ignoreCounts: how often the prompt visibly timed out per channel.
  // ignoredVideoIds: which video it timed out on, so it stays quiet for the
  // rest of that song but refires on the next one.
  const ytChannelIgnoreCounts = new Map<string, number>();
  const ytChannelIgnoredVideoIds = new Map<string, string>();
  const YT_IGNORE_MAX_BEFORE_SUPPRESS = 2;
  const YT_PROMPT_AUTO_HIDE_FIRST_MS = 45_000;
  const YT_PROMPT_AUTO_HIDE_REPEAT_MS = 30_000;
  let ytPromptAutoHideTimer: ReturnType<typeof setTimeout> | null = null;
  let ytPromptAutoHideRemaining = 0;
  let ytPromptAutoHideStartedAt = 0;

  // Auto-hide after 30s of *visible* time — the countdown pauses while the tab
  // is hidden so the full exposure budget is spent only when the user can
  // actually see the card.
  let ytPromptOutcomeTimer: ReturnType<typeof setTimeout> | null = null;
  // Idle cadence escalates the longer a tab shows nothing playing (30s → 5min).
  // Any media element event resets it instantly, so track starts are still
  // caught by events — never by waiting for the next slow tick.
  const IDLE_POLL_INTERVAL_MS = 30_000;
  const IDLE_POLL_MAX_INTERVAL_MS = 300_000;
  let idlePollCount = 0;
  const PLAYBACK_HEARTBEAT_MS = 15_000;
  const HIDDEN_HEARTBEAT_MS = 30_000;
  const MAX_RECONNECT_ATTEMPTS = 3;
  const YT_MUSIC_TAG_EXTRACT_THROTTLE_MS = 1_000;
  const YT_MUSIC_TAG_MAX_FRUITLESS_BATCHES = 20;

  // Pre-computed site suffixes for title cleaning (sorted longest-first)
  const TITLE_SUFFIXES = [
    ' - YouTube Music', ' - YouTube', ' | YouTube Music',
    ' - Spotify', ' | Spotify', ' — Spotify',
    ' - Apple Music', ' | Apple Music',
    ' - SoundCloud', ' | SoundCloud',
    ' - Deezer', ' | Deezer',
    ' | Free Listening', ' | Listen online',
    ' | Bandcamp', ' - Bandcamp',
  ];

  // Hex lookup table for fast URL sanitization (not needed here, but
  // we cache the sanitized URL per poll cycle instead)
  function sanitizeUrl(url: string): string {
    if (url !== cachedUrl) {
      cachedUrl = url;
      cachedSanitizedUrl = '';
      cachedIsYouTube = url.includes('youtube.com') || url.includes('youtu.be');
      cachedIsPlainYouTube = isPlainYouTubeUrl(url);
      youTubeChannelDirty = true;
    }
    if (cachedSanitizedUrl) return cachedSanitizedUrl;
    try {
      const parsed = new URL(url);
      cachedSanitizedUrl = parsed.origin + parsed.pathname;
    } catch {
      cachedSanitizedUrl = '';
    }
    return cachedSanitizedUrl;
  }

  function sanitize(value: string | null | undefined): string {
    return String(value || '').replace(/\s+/g, ' ').trim();
  }

  // YTMusic (and some other players) can report Infinity/NaN/garbage from
  // <video>.duration — e.g. while the stream is still buffering. Letting those
  // values through breaks listen-time math downstream (a 3-minute song can show
  // up as 15+ minutes). Keep only finite, sane values; everything else → NaN
  // ("unknown"), which the tracker treats conservatively.
  const MAX_SANE_MEDIA_SECONDS = 6 * 60 * 60; // longer than any song/podcast episode
  function saneTimeValue(v: number | undefined): number {
    if (typeof v !== 'number' || !Number.isFinite(v)) return NaN;
    if (v < 0 || v > MAX_SANE_MEDIA_SECONDS) return NaN;
    return v;
  }

  const NON_PLAYER_PAUSE_PHRASES = ['pause history', 'pause notification', 'pause watch'];
  const PAUSE_LABEL_REGEX = /(?:^|[^\p{L}\p{N}])(?:pause|pausar|pausa|pausieren|mettere in pausa|mettre en pause|wstrzymać|wstrzymaj|пауза|приостановить|duraklat|pauzeren|paus|tạm dừng|jeda|一時停止|일시\s*정지|暂停|暫停|रोकें|पॉज़|إيقاف\s*مؤقت|หยุดชั่วคราว)(?:$|[^\p{L}\p{N}])/iu;
  const PLAY_LABEL_REGEX = /(?:^|[^\p{L}\p{N}])(?:play|reproducir|reproduzir|lire|lecture|wiedergabe|abspielen|riproduci|odtwórz|odtwarzaj|воспроизвести|играть|oynat|çal|afspelen|spela|putar|phát|再生|재생|播放|चलाएं|प्ले|تشغيل|เล่น)(?:$|[^\p{L}\p{N}])/iu;
  const UNMUTE_LABEL_REGEX = /(?:^|[^\p{L}\p{N}])(?:unmute|activar\s+sonido|desmutar|ativar\s+som|réactiver\s+le\s+son|ton\s+einschalten|stumm\s+aufheben|riattiva\s+audio|wyłącz\s+wyciszenie|включить\s+звук|sesi\s+aç|dempen\s+opheffen|ljud\s+på|bật\s+tiếng|bunyikan|ミュート解除|음소거\s*해제|取消静音|取消靜音|अनम्यूट|आवाज़\s*चालू|إلغاء\s*كتم\s*الصوت|เปิดเสียง)(?:$|[^\p{L}\p{N}])/iu;

  function matchesPauseLabel(label: string): boolean {
    const lower = label.trim().toLowerCase();
    if (!lower) return false;
    if (NON_PLAYER_PAUSE_PHRASES.some(phrase => lower.includes(phrase))) return false;
    return PAUSE_LABEL_REGEX.test(lower);
  }

  function matchesPlayLabel(label: string): boolean {
    const lower = label.trim().toLowerCase();
    return Boolean(lower && PLAY_LABEL_REGEX.test(lower));
  }

  function matchesUnmuteLabel(label: string): boolean {
    const lower = label.trim().toLowerCase();
    return Boolean(lower && UNMUTE_LABEL_REGEX.test(lower));
  }

  // Used only when <audio> lives in a closed shadow root and MediaSession.playbackState
  // is silent. A visible button labelled "Pause" (in any UI language) means audio is playing.
  function isPauseButtonVisible(): boolean {
    const btns = document.querySelectorAll<HTMLButtonElement | HTMLElement>(
      'button[aria-label], [role="button"][aria-label]'
    );
    // Pass 1: collect label matches without touching layout.
    const candidates: HTMLElement[] = [];
    for (const b of btns) {
      const label = b.getAttribute('aria-label') || '';
      if (matchesPauseLabel(label)) {
        candidates.push(b);
      }
    }
    // Pass 2: one batched geometry pass over the few candidates.
    for (const b of candidates) {
      if (b.getClientRects().length > 0) return true;
    }
    return false;
  }

  // Cached media element management

  const observedMediaElements = new WeakSet<HTMLMediaElement>();
  const stalledMediaElements = new WeakSet<HTMLMediaElement>();
  const lastMediaTime = new WeakMap<HTMLMediaElement, number>();
  const MEDIA_IMMEDIATE_EVENTS = [
    'play',
    'playing',
    'pause',
    'ended',
    'seeked',
    'ratechange',
    'loadedmetadata',
    'loadeddata',
    'durationchange',
    'emptied',
    'waiting',
    'stalled',
    'canplay',
    'canplaythrough',
  ];
  const MEDIA_THROTTLED_EVENTS = [
    'timeupdate',
    'volumechange',
  ];

  let lastTimeupdatePoll = 0;
  const TIMEUPDATE_THROTTLE_MS = 5_000;

  function onTimeUpdate(event: Event): void {
    const media = event.currentTarget as HTMLMediaElement | null;
    const now = Date.now();
    if (media && event.type === 'timeupdate') {
      const prevTime = lastMediaTime.get(media);
      const curTime = media.currentTime;
      if (prevTime !== undefined && curTime !== prevTime) {
        stalledMediaElements.delete(media);
      }
      lastMediaTime.set(media, curTime);
      // Detect track wrap-around / restart immediately even in throttled background tabs.
      if (prevTime !== undefined && Number.isFinite(curTime) && curTime < prevTime - 3) {
        lastTimeupdatePoll = now;
        idlePollCount = 0;
        schedulePollMicrotask();
        return;
      }
    }
    // Background tabs don't need 5s granularity — fall back to the hidden heartbeat.
    const effectiveThrottleMs = document.hidden ? HIDDEN_HEARTBEAT_MS : TIMEUPDATE_THROTTLE_MS;
    if (now - lastTimeupdatePoll < effectiveThrottleMs) return;
    lastTimeupdatePoll = now;
    idlePollCount = 0;
    schedulePollMicrotask();
  }

  function isShadowDomMusicHost(hostname: string): boolean {
    return (
      hostname === 'open.spotify.com' ||
      hostname === 'music.apple.com' ||
      hostname === 'beta.music.apple.com' ||
      hostname === 'classical.music.apple.com' ||
      hostname.startsWith('music.amazon.') ||
      hostname === 'tidal.com' ||
      hostname === 'listen.tidal.com'
    );
  }

  function isDecorativeOrPreviewMedia(el: HTMLMediaElement): boolean {
    if (el.closest('ytd-video-preview, #inline-preview-player') !== null) {
      return true;
    }
    if (
      el.tagName === 'VIDEO' &&
      el.muted &&
      el.loop &&
      (!Number.isFinite(el.duration) || el.duration < 30)
    ) {
      return true;
    }
    return false;
  }

  // Spotify/Apple Music/Amazon Music keep their <audio> in a shadow root, so
  // document.querySelectorAll misses it. Walk open shadow roots to find it.
  function collectShadowMedia(root: ParentNode, found: HTMLMediaElement[]): HTMLMediaElement[] {
    const walkers: TreeWalker[] = [document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT)];
    while (walkers.length > 0) {
      const walker = walkers[walkers.length - 1];
      const node = walker.nextNode();
      if (!node) {
        walkers.pop();
        continue;
      }
      const sr = (node as Element & { shadowRoot?: ShadowRoot | null }).shadowRoot;
      if (!sr) continue;
      for (const m of sr.querySelectorAll<HTMLMediaElement>('audio, video')) found.push(m);
      walkers.push(document.createTreeWalker(sr, NodeFilter.SHOW_ELEMENT));
    }
    return found;
  }

  function onImmediateMediaEvent(event: Event): void {
    const media = event.currentTarget as HTMLMediaElement | null;
    const eventName = event.type;
    if (media) {
      if (eventName === 'waiting' || (eventName === 'stalled' && media.readyState < 3)) {
        stalledMediaElements.add(media);
      } else if (
        eventName === 'playing' ||
        eventName === 'canplay' ||
        eventName === 'canplaythrough' ||
        eventName === 'loadeddata' ||
        eventName === 'seeked' ||
        eventName === 'emptied' ||
        eventName === 'pause' ||
        eventName === 'ended'
      ) {
        stalledMediaElements.delete(media);
      }
    }
    idlePollCount = 0;
    schedulePollMicrotask();
  }

  function refreshMediaElements(): void {
    const light = Array.from(document.querySelectorAll<HTMLMediaElement>('audio, video'));
    const hostname = location.hostname.toLowerCase();
    // On shadow-DOM music players, always combine light + shadow media so a
    // decorative light-DOM <video> (e.g. Spotify Canvas) cannot hide the <audio>.
    if (light.length === 0 || isShadowDomMusicHost(hostname)) {
      const combined = new Set<HTMLMediaElement>(light);
      for (const el of collectShadowMedia(document, [])) {
        combined.add(el);
      }
      cachedMediaElements = Array.from(combined);
    } else {
      cachedMediaElements = light;
    }

    for (const media of cachedMediaElements) {
      if (observedMediaElements.has(media)) continue;
      observedMediaElements.add(media);
      for (const eventName of MEDIA_IMMEDIATE_EVENTS) {
        media.addEventListener(eventName, onImmediateMediaEvent, { passive: true });
      }
      for (const eventName of MEDIA_THROTTLED_EVENTS) {
        media.addEventListener(eventName, onTimeUpdate, { passive: true });
      }
    }
    mediaElementsDirty = false;
  }

  // Elements whose subtrees can never contain a rendered <audio>/<video>;
  // skipped before paying for a subtree querySelector on large insertions.
  const INERT_INSERTION_NODE_NAMES = new Set([
    'SCRIPT', 'STYLE', 'LINK', 'NOSCRIPT', 'TEMPLATE',
    'SVG', 'PATH', 'IMG', 'BR', 'HR', 'INPUT', 'META',
    'YT-LIVE-CHAT-TEXT-MESSAGE-RENDERER',
    'YTD-COMMENT-THREAD-RENDERER',
    'YTD-COMMENT-VIEW-MODEL',
  ]);

  function nodeTouchesMedia(node: Node): boolean {
    // Cheap identity/name checks first; only fall back to a subtree query
    // for container elements that could plausibly hold media.
    if (node instanceof HTMLMediaElement) return true;
    if (!(node instanceof HTMLElement) || INERT_INSERTION_NODE_NAMES.has(node.nodeName)) return false;
    return node.querySelector('audio, video') !== null;
  }

  // Scanning inserted nodes synchronously on every mutation is expensive on origins with chat or
  // feed DOM (hundreds of insertions a second). Queue the candidates and scan once per burst; the
  // follow-up poll is already debounced, so detection latency is unchanged.
  const MAX_PENDING_MEDIA_NODES = 64;
  let pendingMediaNodes: Node[] = [];
  let mediaScanTimer: ReturnType<typeof setTimeout> | null = null;

  function markMediaElementsDirtyFromObserver(): void {
    mediaElementsDirty = true;
    pendingMediaNodes = [];
    if (mediaScanTimer !== null) {
      clearTimeout(mediaScanTimer);
      mediaScanTimer = null;
    }
    schedulePollSoon(500);
  }

  function queueCandidateMediaNode(node: Node): boolean {
    if (node instanceof HTMLMediaElement) {
      markMediaElementsDirtyFromObserver();
      return true;
    }
    if (!(node instanceof HTMLElement) || INERT_INSERTION_NODE_NAMES.has(node.nodeName)) {
      return false;
    }
    if (pendingMediaNodes.length >= MAX_PENDING_MEDIA_NODES) {
      markMediaElementsDirtyFromObserver();
      return true;
    }
    pendingMediaNodes.push(node);
    return false;
  }

  // Watch for added/removed <audio>/<video> elements to invalidate cache
  const mediaElementObserver = new MutationObserver((mutations) => {
    if (mediaElementsDirty || isTornDown) return;
    for (const m of mutations) {
      for (const node of m.addedNodes) {
        if (queueCandidateMediaNode(node)) return;
      }
      for (const node of m.removedNodes) {
        if (queueCandidateMediaNode(node)) return;
      }
    }
    if (pendingMediaNodes.length === 0 || mediaScanTimer !== null) return;
    const scanDebounceMs = cachedMediaElements.some(el => el.isConnected) ? 400 : 100;
    mediaScanTimer = setTimeout(() => {
      mediaScanTimer = null;
      if (isTornDown) return;
      const pending = pendingMediaNodes;
      pendingMediaNodes = [];
      if (pending.some(nodeTouchesMedia)) {
        mediaElementsDirty = true;
        // Debounce: collapse bursts of player-DOM insertions into one delayed poll.
        schedulePollSoon(500);
      }
    }, scanDebounceMs);
  });

  function ensureMediaElementObserver(): void {
    const target = document.body || document.documentElement;
    if (target) {
      mediaElementObserver.observe(target, { childList: true, subtree: true });
    }
  }

  // Messaging

  async function sendMessageSafely(message: any): Promise<any> {
    try {
      return await chrome.runtime.sendMessage(message);
    } catch (err: any) {
      const msg = err?.message || String(err);
      if (msg.includes('Extension context invalidated') || msg.includes('Could not establish connection')) {
        attemptReconnect();
      }
      return null;
    }
  }

  function cancelYtPromptAutoHide(): void {
    if (ytPromptAutoHideTimer) {
      clearTimeout(ytPromptAutoHideTimer);
      ytPromptAutoHideTimer = null;
    }
    ytPromptAutoHideRemaining = 0;
  }

  function resumeYtPromptAutoHide(): void {
    if (ytPromptAutoHideRemaining <= 0 || ytPromptAutoHideTimer || document.hidden) return;
    ytPromptAutoHideStartedAt = Date.now();
    ytPromptAutoHideTimer = setTimeout(onYtPromptAutoHide, ytPromptAutoHideRemaining);
  }

  function pauseYtPromptAutoHide(): void {
    if (!ytPromptAutoHideTimer) return;
    clearTimeout(ytPromptAutoHideTimer);
    ytPromptAutoHideTimer = null;
    ytPromptAutoHideRemaining = Math.max(0, ytPromptAutoHideRemaining - (Date.now() - ytPromptAutoHideStartedAt));
  }

  function startYtPromptAutoHide(channelKey: string): void {
    cancelYtPromptAutoHide();
    const seen = ytChannelIgnoreCounts.get(channelKey) || 0;
    ytPromptAutoHideRemaining = seen === 0 ? YT_PROMPT_AUTO_HIDE_FIRST_MS : YT_PROMPT_AUTO_HIDE_REPEAT_MS;
    resumeYtPromptAutoHide();
  }

  // The countdown runs on visible time only: it pauses in hidden tabs, so
  // background listeners never rack up "ignores" they couldn't see. When it
  // fires, the prompt quiets down for the rest of the current video — but a
  // channel change (or even the next song) refires it, and only two visible
  // ignores suppress the channel for the session.
  function onYtPromptAutoHide(): void {
    ytPromptAutoHideTimer = null;
    ytPromptAutoHideRemaining = 0;
    if (!youtubePromptEl || !youtubePromptChannel) return;
    const count = (ytChannelIgnoreCounts.get(youtubePromptChannel) || 0) + 1;
    ytChannelIgnoreCounts.set(youtubePromptChannel, count);
    const vid = getYoutubeVideoId(location.href);
    if (vid) ytChannelIgnoredVideoIds.set(youtubePromptChannel, vid);
    if (count >= YT_IGNORE_MAX_BEFORE_SUPPRESS) {
      sessionAutoHiddenYtChannels.add(youtubePromptChannel);
    }
    hideYouTubePrompt();
  }

  function hideYouTubePrompt(): void {
    cancelYtPromptAutoHide();
    if (ytPromptOutcomeTimer) {
      clearTimeout(ytPromptOutcomeTimer);
      ytPromptOutcomeTimer = null;
    }
    youtubePromptEl?.remove();
    youtubePromptEl = null;
    youtubePromptShadow = null;
    youtubePromptChannel = '';
    youtubePromptTitle = '';
    youtubePromptActionInFlight = false;
  }

  function updateYouTubePromptTitle(title: string): void {
    if (!youtubePromptShadow) return;
    const cleaned = sanitize(title);
    if (cleaned === youtubePromptTitle) return;
    youtubePromptTitle = cleaned;
    const titleEl = youtubePromptShadow.querySelector<HTMLElement>('.tempo-title');
    if (titleEl) {
      titleEl.textContent = cleaned;
      titleEl.style.display = cleaned ? '' : 'none';
    }
  }

  function setYtPromptButtonsDisabled(disabled: boolean): void {
    if (!youtubePromptShadow) return;
    youtubePromptShadow.querySelectorAll('button').forEach(btn => { btn.disabled = disabled; });
    youtubePromptShadow.querySelector('.tempo-card')?.setAttribute('aria-busy', disabled ? 'true' : 'false');
  }

  function showYtPromptError(message: string): void {
    const errEl = youtubePromptShadow?.querySelector<HTMLElement>('.tempo-error');
    if (errEl) {
      errEl.textContent = message;
      errEl.style.display = '';
    }
  }

  /** Swap the card to a compact confirmation, then remove it after a beat. */
  function showYouTubePromptOutcome(message: string): void {
    const card = youtubePromptShadow?.querySelector('.tempo-card');
    if (!card) return;
    card.innerHTML = '<div class="tempo-success" role="status"></div>';
    const successEl = card.querySelector('.tempo-success');
    if (successEl) successEl.textContent = message;
    if (ytPromptOutcomeTimer) clearTimeout(ytPromptOutcomeTimer);
    ytPromptOutcomeTimer = setTimeout(() => {
      ytPromptOutcomeTimer = null;
      hideYouTubePrompt();
    }, 1600);
  }

  function showYouTubePrompt(channel: string, title: string): void {
    const cleanedChannel = sanitize(channel);
    if (!cleanedChannel) return;
    const channelKey = normalizeChannelKey(cleanedChannel);
    if (!channelKey) return;
    if (sessionDismissedYtChannels.has(channelKey) || sessionAutoHiddenYtChannels.has(channelKey)) return;
    const ignoredVid = ytChannelIgnoredVideoIds.get(channelKey);
    if (ignoredVid && ignoredVid === getYoutubeVideoId(location.href)) return;

    // Same channel already visible — refresh the track title in place instead
    // of rebuilding the card (no layout thrash, auto-hide budget keeps running).
    if (youtubePromptEl && youtubePromptChannel === channelKey) {
      updateYouTubePromptTitle(title);
      return;
    }

    hideYouTubePrompt();
    youtubePromptChannel = channelKey;

    const host = document.createElement('div');
    host.style.cssText = [
      'position:fixed',
      'right:18px',
      'bottom:18px',
      'z-index:2147483647',
      'font-family:Inter,Roboto,Arial,sans-serif',
    ].join(';');

    const shadow = host.attachShadow({ mode: 'closed' });
    // Static shell only — channel/title are injected via textContent below,
    // which is XSS-safe by construction and needs no escaping.
    shadow.innerHTML = `
      <style>
        .tempo-card {
          width: min(320px, calc(100vw - 36px));
          color: #f8fafc;
          background: rgba(17, 24, 39, 0.96);
          border: 1px solid rgba(255, 255, 255, 0.14);
          border-radius: 12px;
          box-shadow: 0 18px 50px rgba(0, 0, 0, 0.35);
          padding: 14px;
          backdrop-filter: blur(12px);
          animation: tempo-slide-in 180ms ease-out;
        }
        @keyframes tempo-slide-in {
          from { opacity: 0; transform: translateY(8px); }
          to { opacity: 1; transform: translateY(0); }
        }
        @media (prefers-reduced-motion: reduce) {
          .tempo-card { animation: none; }
        }
        .tempo-kicker {
          color: #a78bfa;
          font-size: 11px;
          font-weight: 700;
          letter-spacing: 0.04em;
          text-transform: uppercase;
          margin-bottom: 5px;
        }
        .tempo-copy {
          font-size: 13px;
          line-height: 1.35;
          margin-bottom: 4px;
        }
        .tempo-channel {
          font-weight: 700;
        }
        .tempo-title {
          color: #cbd5e1;
          font-size: 12px;
          line-height: 1.35;
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
          margin-bottom: 12px;
        }
        .tempo-error {
          color: #fca5a5;
          font-size: 11px;
          line-height: 1.35;
          margin-top: 6px;
        }
        .tempo-success {
          color: #86efac;
          font-size: 13px;
          font-weight: 700;
          line-height: 1.35;
          padding: 2px 0;
        }
        .tempo-actions {
          display: flex;
          justify-content: flex-end;
          gap: 8px;
          margin-top: 12px;
        }
        .tempo-actions-secondary {
          margin-right: auto;
        }
        button {
          border: 0;
          border-radius: 8px;
          cursor: pointer;
          font-size: 12px;
          font-weight: 700;
          padding: 8px 10px;
        }
        button:disabled {
          opacity: 0.55;
          cursor: default;
        }
        .tempo-dismiss {
          color: #cbd5e1;
          background: rgba(255, 255, 255, 0.08);
        }
        .tempo-block {
          color: #fecaca;
          background: rgba(248, 113, 113, 0.14);
        }
        .tempo-allow {
          color: white;
          background: linear-gradient(135deg, #7c5cff, #651dad);
        }
      </style>
      <div class="tempo-card" role="dialog" aria-live="polite">
        <div class="tempo-kicker">Tempo YouTube tracking</div>
        <div class="tempo-copy">Track music from <span class="tempo-channel"></span>?</div>
        <div class="tempo-title" style="display:none"></div>
        <div class="tempo-error" style="display:none" role="alert"></div>
        <div class="tempo-actions">
          <button class="tempo-block tempo-actions-secondary" type="button">Never allow</button>
          <button class="tempo-dismiss" type="button">Not now</button>
          <button class="tempo-allow" type="button">Allow channel</button>
        </div>
      </div>
    `;

    const channelEl = shadow.querySelector('.tempo-channel');
    if (channelEl) channelEl.textContent = cleanedChannel;

    youtubePromptEl = host;
    youtubePromptShadow = shadow;
    youtubePromptTitle = '';
    updateYouTubePromptTitle(title);

    shadow.querySelector('.tempo-dismiss')?.addEventListener('click', () => {
      if (youtubePromptActionInFlight) return;
      // Session memory is updated synchronously so the very next heartbeat
      // can't resurrect the prompt, even before the service worker persists it.
      sessionDismissedYtChannels.add(channelKey);
      hideYouTubePrompt();
      void sendMessageSafely({ type: 'DISMISS_YOUTUBE_CHANNEL', channel: cleanedChannel });
    });

    shadow.querySelector('.tempo-block')?.addEventListener('click', async () => {
      if (youtubePromptActionInFlight) return;
      youtubePromptActionInFlight = true;
      cancelYtPromptAutoHide();
      setYtPromptButtonsDisabled(true);
      const resp = await sendMessageSafely({ type: 'BLOCK_YOUTUBE_CHANNEL', channel: cleanedChannel });
      if (isTornDown) return;
      if (resp?.ok === true) {
        sessionDismissedYtChannels.add(channelKey);
        showYouTubePromptOutcome('Blocked — Tempo won\u2019t ask again');
      } else {
        youtubePromptActionInFlight = false;
        setYtPromptButtonsDisabled(false);
        showYtPromptError(typeof resp?.error === 'string' ? resp.error : 'Could not save — try again');
        startYtPromptAutoHide(channelKey);
      }
    });

    shadow.querySelector('.tempo-allow')?.addEventListener('click', async () => {
      if (youtubePromptActionInFlight) return;
      youtubePromptActionInFlight = true;
      cancelYtPromptAutoHide();
      setYtPromptButtonsDisabled(true);
      const resp = await sendMessageSafely({ type: 'ADD_YOUTUBE_CHANNEL', channel: cleanedChannel });
      if (isTornDown) return;
      if (resp?.ok === true) {
        showYouTubePromptOutcome('Added — tracking this channel');
        // Force a fresh state push so tracking of the current video starts
        // immediately instead of at the next heartbeat.
        lastSentKey = '';
        schedulePollSoon(0);
      } else {
        youtubePromptActionInFlight = false;
        setYtPromptButtonsDisabled(false);
        showYtPromptError(typeof resp?.error === 'string' ? resp.error : 'Could not save — try again');
        startYtPromptAutoHide(channelKey);
      }
    });

    document.documentElement.appendChild(host);
    startYtPromptAutoHide(channelKey);
  }

  function handleTrackingResponse(response: any): void {
    if (isTornDown) return;
    const action = decideYoutubePromptAction({
      response,
      visibleChannelKey: youtubePromptChannel,
      sessionDismissed: sessionDismissedYtChannels,
      sessionAutoHidden: sessionAutoHiddenYtChannels,
    });
    if (action.type === 'show') {
      showYouTubePrompt(String(response.channel), typeof response.title === 'string' ? response.title : '');
      return;
    }
    if (action.type === 'hide') {
      // Don't let a response-driven hide kill the just-clicked success
      // confirmation — after Allow the very next (forced) poll already answers
      // tracked:true, which would erase the outcome within milliseconds.
      // The outcome removes the card itself after its brief display.
      if (!ytPromptOutcomeTimer) {
        hideYouTubePrompt();
      }
      return;
    }
    // 'keep' — the prompt is sticky across pauses, ads and transient failures.
    // A new video from the same channel still refreshes the title in place.
    if (
      youtubePromptEl &&
      response?.reason === 'youtube_channel_not_allowed' &&
      normalizeChannelKey(response.channel) === youtubePromptChannel
    ) {
      updateYouTubePromptTitle(typeof response.title === 'string' ? response.title : '');
    }
  }

  function attemptReconnect(): void {
    if (isReconnecting || isTornDown) return;
    // Cap self-rescheduling: stop silently after a few failed attempts
    // instead of retrying every 30s forever on an invalidated context.
    if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
      teardown();
      return;
    }
    reconnectAttempts++;
    isReconnecting = true;
    console.log('[Tempo] Extension context invalidated, attempting reconnect...');
    stopPolling();
    if (reconnectTimer) clearTimeout(reconnectTimer);
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null;
      if (isTornDown) return;
      try {
        if (chrome.runtime?.id) {
          console.log('[Tempo] Reconnected successfully');
          reconnectAttempts = 0;
          isReconnecting = false;
          startPolling();
        } else {
          reconnectTimer = setTimeout(() => {
            reconnectTimer = null;
            isReconnecting = false;
            attemptReconnect();
          }, 30_000);
        }
      } catch {
        reconnectTimer = setTimeout(() => {
          reconnectTimer = null;
          isReconnecting = false;
          attemptReconnect();
        }, 30_000);
      }
    }, 5_000);
  }

  async function fetchPollingInterval(): Promise<void> {
    try {
      const response = await sendMessageSafely({ type: 'GET_POLLING_INTERVAL' });
      if (response && typeof response.pollingIntervalSeconds === 'number') {
        const newInterval = Math.max(5, response.pollingIntervalSeconds) * 1000;
        if (newInterval !== pollIntervalMs) {
          pollIntervalMs = newInterval;
          updatePollingCadence();
        }
      }
    } catch { /* Non-critical */ }
  }

  function handleSettingsChanged(changes: Record<string, chrome.storage.StorageChange>, areaName: string): void {
    if (areaName !== 'local') return;
    const nextSettings = changes.settings?.newValue as { pollingIntervalSeconds?: unknown } | undefined;
    const nextSeconds = nextSettings?.pollingIntervalSeconds;
    if (typeof nextSeconds !== 'number') return;

    const newInterval = Math.max(5, nextSeconds) * 1000;
    if (newInterval !== pollIntervalMs) {
      pollIntervalMs = newInterval;
      updatePollingCadence();
    }
  }

  // Media extraction (optimized)

  function isPlainYouTubeUrl(url: string): boolean {
    try {
      const host = new URL(url).hostname.toLowerCase();
      return (host === 'youtube.com' || host === 'www.youtube.com' ||
              host === 'm.youtube.com' || host === 'youtu.be' ||
              host.endsWith('.youtube.com')) && host !== 'music.youtube.com';
    } catch {
      return false;
    }
  }

  function isYouTubeUrl(url: string): boolean {
    if (url !== cachedUrl) {
      cachedUrl = url;
      cachedSanitizedUrl = '';
      cachedIsYouTube = url.includes('youtube.com') || url.includes('youtu.be');
      cachedIsPlainYouTube = isPlainYouTubeUrl(url);
      youTubeChannelDirty = true;
    }
    return cachedIsYouTube;
  }

  function extractTitleFromPageTitle(pageTitle: string): string {
    let cleaned = sanitize(pageTitle)
      .replace(/^\(\d+\)\s+/, '')
      .replace(/^[▶►▷●•]\s+/, '');
    for (const suffix of TITLE_SUFFIXES) {
      if (cleaned.endsWith(suffix)) {
        cleaned = cleaned.substring(0, cleaned.length - suffix.length);
        break; // Only one suffix expected
      }
    }
    return sanitize(cleaned);
  }

  const GENERIC_SITE_TITLES = new Set([
    'youtube',
    'youtube music',
    'youtube ミュージック',
    'youtube 뮤직',
    'spotify',
    'spotify – web player',
    'spotify - web player',
    'spotify – reproductor web',
    'spotify - reproductor web',
    'spotify – lecteur web',
    'spotify - lecteur web',
    'spotify – webbspelare',
    'spotify – lettore web',
    'spotify – веб-плеер',
    'spotify – ウェブプレイヤー',
    'spotify – 웹 플레이어',
    'spotify – 网页播放器',
    'spotify – वेब प्लेयर',
    'apple music',
    'soundcloud',
    'amazon music',
    'deezer',
    'tidal',
    'bandcamp',
    'pandora',
    'jiosaavn',
    'gaana',
    'wynk',
    'audiomack',
    'qobuz',
    'napster',
    'last.fm',
    'mixcloud',
  ]);

  const SPOTIFY_WEB_PLAYER_REGEX =
    /^spotify\s*[–—\-]\s*(?:web\s*player|reproductor\s*web|lecteur\s*web|webbspelare|lettore\s*web|веб-плеер|ウェブプレイヤー|웹\s*플레이어|网页播放器|वेब\s*प्लेयर)\b/iu;

  function isGenericSiteTitle(title: string): boolean {
    const lower = sanitize(title).toLowerCase();
    if (!lower) return true;
    if (GENERIC_SITE_TITLES.has(lower)) return true;
    return (
      SPOTIFY_WEB_PLAYER_REGEX.test(lower) ||
      lower.startsWith('discover the top streamed music')
    );
  }

  function extractYouTubeChannelName(): string {
    if (!youTubeChannelDirty && cachedYouTubeChannel) return cachedYouTubeChannel;

    // YouTube Music: read strictly from the player bar (not browse-feed cards)
    const ytmArtist = document.querySelector<HTMLElement>(
      'ytmusic-player-bar span.subtitle yt-formatted-string.byline, ' +
      'ytmusic-player-bar .subtitle .yt-formatted-string'
    );
    if (ytmArtist?.textContent?.trim()) {
      const firstSegment = ytmArtist.textContent.split('•')[0];
      const cleaned = stripTrailingYouTubeUiChrome(sanitize(firstSegment));
      if (cleaned) {
        cachedYouTubeChannel = cleaned;
        youTubeChannelDirty = false;
        return cachedYouTubeChannel;
      }
    }

    // Regular YouTube: channel name below the active watch video (avoid sidebar/home cards)
    const channelLink = document.querySelector<HTMLAnchorElement>(
      '#above-the-fold #owner #channel-name a, ' +
      'ytd-watch-metadata #owner #channel-name a, ' +
      'ytd-video-owner-renderer #channel-name a'
    );
    if (channelLink?.textContent?.trim()) {
      const cleaned = stripTrailingYouTubeUiChrome(sanitize(channelLink.textContent));
      if (cleaned) {
        cachedYouTubeChannel = cleaned;
        youTubeChannelDirty = false;
        return cachedYouTubeChannel;
      }
    }

    // Fallback: meta tag
    const ownerMeta = document.querySelector<HTMLMetaElement>('span[itemprop="author"] link[itemprop="name"]');
    if (ownerMeta?.getAttribute('content')) {
      const cleaned = stripTrailingYouTubeUiChrome(sanitize(ownerMeta.getAttribute('content')));
      if (cleaned) {
        cachedYouTubeChannel = cleaned;
        youTubeChannelDirty = false;
        return cachedYouTubeChannel;
      }
    }

    cachedYouTubeChannel = '';
    return '';
  }

  function getYoutubeVideoId(url: string): string | null {
    try {
      const parsed = new URL(url);
      if (parsed.hostname.includes('youtu.be')) {
        const seg = parsed.pathname.split('/').filter(Boolean)[0];
        return seg || null;
      }
      const v = parsed.searchParams.get('v');
      if (v) return v;
      const shortsMatch = parsed.pathname.match(/^\/(?:shorts|live)\/([^/?#]+)/);
      if (shortsMatch) return shortsMatch[1];
      return null;
    } catch {
      return null;
    }
  }

  // Small projected payload produced by the MAIN-world helper, so the
  // multi-megabyte ytInitialPlayerResponse/ytInitialData trees never cross
  // the world boundary.
  interface YtMainWorldProjection {
    videoId?: string;
    initialDataVideoId?: string;
    initialDataMatchesVideoId?: boolean;
    videoTitle?: string;
    author?: string;
    shortDescription: string;
    carouselsPlayerResponse: YtMetadata[];
    carouselsInitialData: YtMetadata[];
    metadataRowSummary?: YtMetadata | null;
    metadataRows?: unknown[];
  }

  function queryMainWorldYtmPlayerState(): YtmPlayerState | null {
    let responseData: YtmPlayerState | null = null;
    const listener = (event: Event) => {
      responseData = (event as CustomEvent<YtmPlayerState>).detail ?? null;
    };
    window.addEventListener('tempo-response-ytm-player-state', listener, { once: true });
    window.dispatchEvent(new CustomEvent('tempo-request-ytm-player-state'));
    window.removeEventListener('tempo-response-ytm-player-state', listener);
    return responseData;
  }

  function isYtmTimeOrSliderNode(node: Node): boolean {
    const el = node instanceof Element ? node : node.parentElement;
    if (!el) return false;
    return el.closest('.time-info, #progress-bar, tp-yt-paper-slider') !== null;
  }

  function ensureYtmPlayerBarObserver(): void {
    if (location.hostname.toLowerCase() !== 'music.youtube.com') return;
    if (ytmPlayerBarObserver && observedYtmPlayerBar?.isConnected) return;
    const bar = document.querySelector('ytmusic-player-bar');
    if (!bar) return;
    const target = bar.querySelector('.content-info-wrapper') || bar.querySelector('.middle-controls') || bar;
    if (ytmPlayerBarObserver && observedYtmPlayerBar === target && target.isConnected) return;
    ytmPlayerBarObserver?.disconnect();
    observedYtmPlayerBar = target;
    ytmPlayerBarObserver = new MutationObserver((mutations) => {
      if (mutations.every(m => isYtmTimeOrSliderNode(m.target))) return;
      youTubeChannelDirty = true;
      idlePollCount = 0;
      schedulePollSoon(150);
    });
    ytmPlayerBarObserver.observe(target, {
      childList: true,
      subtree: true,
      characterData: true,
    });
  }

  function queryMainWorldYtMetadata(includeMusicRenderers = true): YtMainWorldProjection | null {
    let responseData: YtMainWorldProjection | null = null;
    const listener = (event: Event) => {
      responseData = (event as CustomEvent<YtMainWorldProjection>).detail;
    };
    window.addEventListener('tempo-response-yt-metadata', listener, { once: true });
    window.dispatchEvent(new CustomEvent('tempo-request-yt-metadata', {
      detail: { includeMusicRenderers },
    }));
    window.removeEventListener('tempo-response-yt-metadata', listener);
    return responseData;
  }

  function parseMetadataRows(renderers: any[]): YtMetadata | null {
    let title: string | undefined;
    let artist: string | undefined;
    let album: string | undefined;
    let label: string | undefined;

    for (const row of renderers) {
      const label_text = getTextFromRenderer(row.title).trim().toLowerCase();
      let value = '';
      if (Array.isArray(row.contents)) {
        value = row.contents
          .map((c: any) => stripTrailingYouTubeUiChrome(sanitize(getTextFromRenderer(c))))
          .filter(Boolean)
          .join(', ')
          .trim();
      } else {
        value = stripTrailingYouTubeUiChrome(sanitize(getTextFromRenderer(row.contents)));
      }

      if (!label_text || !value) continue;

      const field = classifyYtMetadataRowLabel(label_text);
      if (field === 'title' && !title) title = value;
      else if (field === 'artist' && !artist) artist = value;
      else if (field === 'album' && !album) album = value;
      else if (field === 'label' && !label) label = value;
    }

    if (title || artist || album || label) {
      return { title, artist, album, label };
    }
    return null;
  }

  function extractYoutubeDescriptionText(): string {
    const textSelectors = [
      '#description-inline-expander #expanded yt-attributed-string',
      '#description-inline-expander #attributed-expanded-text',
      '#description-inline-expander #attributed-snippet-text',
      '#description-inline-expander #plain-snippet-text',
      '#description-inline-expander yt-attributed-string',
    ];
    for (const selector of textSelectors) {
      const el = document.querySelector(selector);
      const text = (el?.textContent || '').trim();
      if (text) return text;
    }

    const descEl = document.querySelector('#description-inline-expander') ||
                   document.querySelector('#description') ||
                   document.querySelector('ytd-text-inline-expander') ||
                   document.querySelector('.ytd-video-secondary-info-renderer');
    if (!descEl) return '';

    const clone = descEl.cloneNode(true) as Element;
    for (const uiNode of clone.querySelectorAll(
      'tp-yt-paper-button, button, #expand, #collapse, #ellipsis, ytd-structured-description-content-renderer'
    )) {
      uiNode.remove();
    }
    return (clone.textContent || '').trim();
  }

  const YTM_YEAR_OR_COUNT_REGEX =
    /(?:^|[^\p{L}\p{N}])(?:views?|plays?|subscribers?|vistas|visualizaciones|reproducciones|visualizações|reproduções|vues|lectures|aufrufe|wiedergaben|visualizzazioni|weergaven|wyświetleń|просмотров|görüntüleme|xem)(?:$|[^\p{L}\p{N}])|(?:回視聴|回再生|次观看|次觀看|व्यू|مشاهدة|ครั้ง|\d[kmb万억]?\s*회(?:$|[^\p{L}\p{N}]))/iu;

  function getWatchMetadataScopes(): ParentNode[] {
    const scopes = Array.from(document.querySelectorAll<HTMLElement>(
      'ytd-watch-metadata, ytd-structured-description-content-renderer, ytd-engagement-panel-section-list-renderer[target-id="engagement-panel-structured-description"]'
    )).filter(el => el.isConnected);
    return scopes.length > 0 ? scopes : [document];
  }

  function findMusicSectionEl(): HTMLElement | null {
    if (!musicSectionDirty && cachedMusicSectionEl) {
      if (cachedMusicSectionEl.isConnected) {
        return cachedMusicSectionEl;
      }
      cachedMusicSectionEl = null;
    }

    const scopes = getWatchMetadataScopes();

    for (const scope of scopes) {
      const explicitSections = scope.querySelectorAll<HTMLElement>('ytd-video-description-music-section-renderer');
      for (const el of Array.from(explicitSections)) {
        if (!el.isConnected) continue;
        cachedMusicSectionEl = el;
        musicSectionDirty = false;
        return cachedMusicSectionEl;
      }
    }

    // Look for a horizontal card list explicitly headed "Music" (localized / phrased).
    for (const scope of scopes) {
      const candidates = scope.querySelectorAll('ytd-horizontal-card-list-renderer');
      for (const el of Array.from(candidates)) {
        if (!el.isConnected) continue;
        const titleEl = el.querySelector('#title') ||
                        el.querySelector('ytd-rich-list-header-renderer #title') ||
                        el.querySelector('yt-formatted-string#title') ||
                        el.querySelector('h2, h3');
        if (titleEl) {
          const titleText = (titleEl.textContent || '').trim();
          if (isYtMusicSectionHeader(titleText)) {
            cachedMusicSectionEl = el as HTMLElement;
            musicSectionDirty = false;
            return cachedMusicSectionEl;
          }
        }
      }
    }

    // Look for newer video-attributes section view models explicitly headed "Music".
    for (const scope of scopes) {
      const attrSections = scope.querySelectorAll('yt-video-attributes-section-view-model');
      for (const el of Array.from(attrSections)) {
        if (!el.isConnected) continue;
        const titleEl = el.querySelector(
          'h3.videoAttributesSectionViewModelTitle, .videoAttributesSectionViewModelTitle, .ytVideoAttributesSectionViewModelHeaderTitle, h2, h3, #title'
        );
        if (titleEl) {
          const titleText = (titleEl.textContent || '').trim();
          if (isYtMusicSectionHeader(titleText)) {
            cachedMusicSectionEl = el as HTMLElement;
            musicSectionDirty = false;
            return cachedMusicSectionEl;
          }
        }
      }
    }

    musicSectionDirty = false;
    return null;
  }

  function isYouTubeWatchDomSynced(currentVideoId: string, projection: YtMainWorldProjection | null): boolean {
    if (!currentVideoId || !projection || projection.videoId !== currentVideoId) return false;
    if (projection.initialDataMatchesVideoId !== true) return false;

    const watchMetaVid = document.querySelector('ytd-watch-metadata')?.getAttribute('video-id');
    if (watchMetaVid && watchMetaVid !== currentVideoId) return false;

    const watchFlexyVid = document.querySelector('ytd-watch-flexy')?.getAttribute('video-id');
    if (watchFlexyVid && watchFlexyVid !== currentVideoId) return false;

    const domTitleEl = document.querySelector<HTMLElement>(
      'ytd-watch-metadata h1 yt-formatted-string, #above-the-fold #title h1 yt-formatted-string, h1.ytd-watch-metadata yt-formatted-string'
    );
    const domTitle = sanitize(domTitleEl?.textContent);
    const projTitle = sanitize(projection.videoTitle);
    if (domTitle && projTitle && normalizeComparableYtTitle(domTitle) !== normalizeComparableYtTitle(projTitle)) {
      return false;
    }

    return true;
  }

  function extractJsonTagMetadata(projection: YtMainWorldProjection): YtMetadata | null {
    const cardCandidates = [
      ...projection.carouselsPlayerResponse,
      ...projection.carouselsInitialData,
    ];
    const bestCard = selectBestYtMusicCandidate(cardCandidates, projection.videoTitle, projection.author);
    const artTrack = projection.shortDescription
      ? parseYoutubeArtTrackDescription(projection.shortDescription, projection.videoTitle)
      : null;
    const rowSummary = projection.metadataRowSummary
      ?? (Array.isArray(projection.metadataRows) && projection.metadataRows.length > 0
        ? parseMetadataRows(projection.metadataRows)
        : null);

    let combined = bestCard ?? artTrack ?? rowSummary;
    if (!combined) return null;
    if (bestCard) {
      if (artTrack) combined = mergeYtMetadataFields(combined, artTrack) ?? combined;
      if (rowSummary) combined = mergeYtMetadataFields(combined, rowSummary) ?? combined;
    } else if (artTrack && rowSummary) {
      combined = mergeYtMetadataFields(combined, rowSummary) ?? combined;
    }
    return combined;
  }

  function applyYtMetadataFromProjection(
    videoId: string,
    projection: YtMainWorldProjection,
  ): { tagMetadata: YtMetadata | null; domSynced: boolean; updated: boolean } {
    let updated = false;

    const artTrack = projection.shortDescription
      ? parseYoutubeArtTrackDescription(projection.shortDescription, projection.videoTitle)
      : null;

    if (projection.shortDescription && !artTrack) {
      const descMeta = parseYoutubeDescription(projection.shortDescription) || null;
      if (descMeta) {
        if (cachedYtMetadataVideoId !== videoId || !ytMetadataEquals(cachedYtDescriptionMetadata, descMeta)) {
          updated = true;
        }
        cachedYtDescriptionMetadata = descMeta;
        cachedYtMetadataVideoId = videoId;
      }
    }

    let tagMetadata = extractJsonTagMetadata(projection);
    const domSynced = isYouTubeWatchDomSynced(videoId, projection);

    if (domSynced) {
      if (!cachedYtDescriptionMetadata && !artTrack && !projection.shortDescription.trim()) {
        const domDescText = extractYoutubeDescriptionText();
        const domArtTrack = parseYoutubeArtTrackDescription(domDescText, projection.videoTitle);
        if (domArtTrack) {
          tagMetadata = mergeYtMetadataFields(tagMetadata, domArtTrack) ?? domArtTrack;
        } else {
          const domDescMeta = parseYoutubeDescription(domDescText) || null;
          if (domDescMeta) {
            if (cachedYtMetadataVideoId !== videoId || !ytMetadataEquals(cachedYtDescriptionMetadata, domDescMeta)) {
              updated = true;
            }
            cachedYtDescriptionMetadata = domDescMeta;
            cachedYtMetadataVideoId = videoId;
          }
        }
      }
      if (!tagMetadata) {
        musicSectionDirty = true;
        tagMetadata = extractYoutubeMusicTag(projection.videoTitle, projection.author);
      }
    }

    if (tagMetadata) {
      if (cachedYtMetadataVideoId !== videoId || !ytMetadataEquals(cachedYtMusicTagMetadata, tagMetadata)) {
        updated = true;
      }
      cachedYtMusicTagMetadata = tagMetadata;
      cachedYtMetadataVideoId = videoId;
    }

    if (domSynced && projection.initialDataMatchesVideoId) {
      ytMetadataSettledWithInitialData = true;
    }

    return { tagMetadata, domSynced, updated };
  }

  function scheduleYtMetadataRetry(retryVideoId: string, attempt: number): void {
    if (attempt >= YT_METADATA_RETRY_DELAYS_MS.length) {
      ytMusicTagObserver?.disconnect();
      ytMusicTagObserver = null;
      cachedMusicSectionEl = null;
      return;
    }
    if (ytMusicTagRetryTimer) clearTimeout(ytMusicTagRetryTimer);
    ytMusicTagRetryTimer = setTimeout(() => {
      ytMusicTagRetryTimer = null;
      if (isTornDown) return;
      if (getYoutubeVideoId(location.href) !== retryVideoId) return;

      const retryProjection = queryMainWorldYtMetadata(true);
      if (retryProjection?.videoId === retryVideoId) {
        const { tagMetadata, updated } = applyYtMetadataFromProjection(retryVideoId, retryProjection);
        if (updated) {
          forceMetadataUpdate = true;
        }
        if (tagMetadata) {
          ytMusicTagObserver?.disconnect();
          ytMusicTagObserver = null;
          schedulePollSoon(0);
          return;
        }
        if (updated) {
          schedulePollSoon(0);
        }
      }
      scheduleYtMetadataRetry(retryVideoId, attempt + 1);
    }, YT_METADATA_RETRY_DELAYS_MS[attempt]);
  }

  function setupYtMusicTagObserver(): void {
    if (ytMusicTagObserver) return;

    const descContainer = document.querySelector('#description-inline-expander') ||
                          document.querySelector('#description') ||
                          document.querySelector('ytd-text-inline-expander') ||
                          document.querySelector('ytd-structured-description-content-renderer');
    if (!descContainer) return;

    ytMusicTagObserver = new MutationObserver(() => {
      musicSectionDirty = true;
      ytMusicTagFruitlessBatches++;
      // Throttle extraction passes — YouTube fires dense mutation bursts here.
      const now = Date.now();
      if (now - ytMusicTagLastExtractAt < YT_MUSIC_TAG_EXTRACT_THROTTLE_MS) return;
      ytMusicTagLastExtractAt = now;

      const currentVid = getYoutubeVideoId(location.href);
      if (!currentVid) return;
      const syncCheck = queryMainWorldYtMetadata(false);
      if (!isYouTubeWatchDomSynced(currentVid, syncCheck)) return;

      const metadata = extractYoutubeMusicTag(syncCheck?.videoTitle, syncCheck?.author);
      if (metadata) {
        const fullProj = queryMainWorldYtMetadata(true);
        const descSource = fullProj?.videoId === currentVid && fullProj.shortDescription
          ? fullProj.shortDescription
          : (!fullProj?.shortDescription?.trim() ? extractYoutubeDescriptionText() : '');
        let mergedMeta = metadata;
        if (descSource) {
          const artTrack = parseYoutubeArtTrackDescription(descSource, syncCheck?.videoTitle);
          if (artTrack) {
            mergedMeta = mergeYtMetadataFields(metadata, artTrack) ?? metadata;
          } else if (!cachedYtDescriptionMetadata) {
            cachedYtDescriptionMetadata = parseYoutubeDescription(descSource) || null;
          }
        }
        const changed = cachedYtMetadataVideoId !== currentVid || !ytMetadataEquals(cachedYtMusicTagMetadata, mergedMeta);
        cachedYtMusicTagMetadata = mergedMeta;
        cachedYtMetadataVideoId = currentVid;
        ytMetadataSettledWithInitialData = true;
        if (changed) {
          forceMetadataUpdate = true;
        }
        ytMusicTagObserver?.disconnect();
        ytMusicTagObserver = null;
        schedulePollSoon(0);
      } else if (ytMusicTagFruitlessBatches >= YT_MUSIC_TAG_MAX_FRUITLESS_BATCHES) {
        // Give up on mutations; the timer-based retry chain keeps looking
        // within its window.
        ytMusicTagObserver?.disconnect();
        ytMusicTagObserver = null;
      }
    });

    ytMusicTagFruitlessBatches = 0;
    ytMusicTagLastExtractAt = 0;
    ytMusicTagObserver.observe(descContainer, {
      childList: true,
      subtree: true,
    });
  }

  function extractDomInfoRowMetadata(scope: ParentNode): YtMetadata | null {
    const infoRows = scope.querySelectorAll('ytd-info-row-renderer');
    if (!infoRows.length) return null;

    let title: string | undefined;
    let artist: string | undefined;
    let album: string | undefined;
    let label: string | undefined;

    for (const row of Array.from(infoRows)) {
      const labelEl = row.querySelector('#title');
      const expandedEl = row.querySelector('#expanded-metadata');
      const defaultEl = row.querySelector('#default-metadata');
      const labelText = (labelEl?.textContent || '').trim().toLowerCase();
      const rawExpanded = stripTrailingYouTubeUiChrome(sanitize(expandedEl?.textContent));
      const rawDefault = stripTrailingYouTubeUiChrome(sanitize(defaultEl?.textContent));
      const value = rawExpanded || rawDefault;
      if (!labelText || !value) continue;

      const field = classifyYtMetadataRowLabel(labelText);
      if (field === 'title' && !title) title = value;
      else if (field === 'artist' && !artist) artist = value;
      else if (field === 'album' && !album) album = value;
      else if (field === 'label' && !label) label = value;
    }

    if (!title && (artist || album)) {
      const lockupTitleEl = scope.querySelector('#video-lockup #video-title, #video-lockup #title, ytd-compact-video-renderer #video-title');
      const lockupTitle = stripTrailingYouTubeUiChrome(sanitize(lockupTitleEl?.textContent));
      if (lockupTitle) title = lockupTitle;
    }

    if (title || artist || album || label) {
      return { title, artist, album, label };
    }
    return null;
  }

  function extractYoutubeMusicTag(videoTitle?: string, author?: string): YtMetadata | null {
    const musicSection = findMusicSectionEl();

    if (musicSection) {
      const viewModels = musicSection.querySelectorAll('yt-video-attribute-view-model');
      if (viewModels.length > 0) {
        const cardCandidates: YtMetadata[] = [];
        for (const viewModel of Array.from(viewModels)) {
          const titleEl = viewModel.querySelector(
            '.ytVideoAttributeViewModelTitle, [class*="VideoAttributeViewModelTitle"], [class*="video-attribute-view-model__title"]'
          );
          const artistEl = viewModel.querySelector(
            '.ytVideoAttributeViewModelSubtitle, [class*="VideoAttributeViewModelSubtitle"], [class*="video-attribute-view-model__subtitle"]'
          );
          const albumEl = viewModel.querySelector(
            '.ytVideoAttributeViewModelSecondarySubtitle, [class*="VideoAttributeViewModelSecondarySubtitle"], [class*="video-attribute-view-model__secondary-subtitle"]'
          );

          const title = stripTrailingYouTubeUiChrome(sanitize(titleEl?.textContent));
          const artist = stripTrailingYouTubeUiChrome(sanitize(artistEl?.textContent));
          const rawAlbum = stripTrailingYouTubeUiChrome(sanitize(albumEl?.textContent));
          const album = rawAlbum && !isNonAlbumSecondarySubtitle(rawAlbum) ? rawAlbum : undefined;

          if (title && artist && !isKnowledgeGraphBio(artist)) {
            cardCandidates.push({ title, artist, album });
          }
        }
        const bestCard = selectBestYtMusicCandidate(cardCandidates, videoTitle, author);
        if (bestCard) return bestCard;
      }

      const lockups = musicSection.querySelectorAll('ytd-carousel-lockup-renderer');
      if (lockups.length > 0) {
        const lockupCandidates: YtMetadata[] = [];
        for (const lockup of Array.from(lockups)) {
          const parsed = extractDomInfoRowMetadata(lockup);
          if (parsed) lockupCandidates.push(parsed);
        }
        const bestLockup = selectBestYtMusicCandidate(lockupCandidates, videoTitle, author);
        if (bestLockup) return bestLockup;
      }

      const directInfoRows = extractDomInfoRowMetadata(musicSection);
      if (directInfoRows) return directInfoRows;
    }

    const descMusicSection = document.querySelector('ytd-video-description-music-section-renderer');
    if (descMusicSection && descMusicSection !== musicSection) {
      const lockups = descMusicSection.querySelectorAll('ytd-carousel-lockup-renderer');
      const lockupCandidates: YtMetadata[] = [];
      for (const lockup of Array.from(lockups)) {
        const parsed = extractDomInfoRowMetadata(lockup);
        if (parsed) lockupCandidates.push(parsed);
      }
      const bestLockup = selectBestYtMusicCandidate(lockupCandidates, videoTitle, author);
      if (bestLockup) return bestLockup;
    }

    const rowScope = musicSection || document.querySelector('ytd-metadata-row-container-renderer');
    if (!rowScope) return null;

    const rows = rowScope.querySelectorAll('ytd-metadata-row-renderer');
    if (!rows.length) return null;

    let title: string | undefined;
    let artist: string | undefined;
    let album: string | undefined;
    let label: string | undefined;

    for (const row of Array.from(rows)) {
      const labelEl = row.querySelector('#label') || row.querySelector('.label');
      const contentEl = row.querySelector('#content') || row.querySelector('.content');
      if (!labelEl || !contentEl) continue;

      const labelText = (labelEl.textContent || '').trim().toLowerCase();
      const content = stripTrailingYouTubeUiChrome(sanitize(contentEl.textContent));
      if (!content) continue;

      const field = classifyYtMetadataRowLabel(labelText);
      if (field === 'title' && !title) title = content;
      else if (field === 'artist' && !artist) artist = content;
      else if (field === 'album' && !album) album = content;
      else if (field === 'label' && !label) label = content;
    }

    if (title || artist || album || label) {
      return { title, artist, album, label };
    }
    return null;
  }

  interface SiteDomFallback {
    title?: string;
    artist?: string;
    album?: string;
    position?: number;
    duration?: number;
    isPlaying?: boolean;
    isMuted?: boolean;
    mediaId?: string;
  }

  function parseSignedTimeToSeconds(raw: string | null | undefined): number {
    const cleaned = sanitize(raw);
    if (!cleaned || /live|--/i.test(cleaned)) return NaN;
    const negative = cleaned.startsWith('-') || cleaned.startsWith('−');
    const unsigned = negative ? cleaned.slice(1).trim() : cleaned;
    const parts = unsigned.split(':');
    if (parts.length !== 2 && parts.length !== 3) return NaN;
    const nums = parts.map(p => (/^\d+$/.test(p.trim()) ? Number(p.trim()) : NaN));
    if (nums.some(n => !Number.isFinite(n))) return NaN;
    let total = 0;
    if (nums.length === 2) {
      if (nums[1] >= 60) return NaN;
      total = nums[0] * 60 + nums[1];
    } else {
      if (nums[1] >= 60 || nums[2] >= 60) return NaN;
      total = nums[0] * 3600 + nums[1] * 60 + nums[2];
    }
    return negative ? -total : total;
  }

  function parseTimeToSeconds(raw: string | null | undefined): number {
    const val = parseSignedTimeToSeconds(raw);
    return Number.isFinite(val) && val >= 0 ? val : NaN;
  }

  function extractSiteDomFallback(hostname: string): SiteDomFallback {
    const out: SiteDomFallback = {};
    try {
      if (hostname === 'open.spotify.com') {
        const titleEl = document.querySelector<HTMLAnchorElement>(
          '[data-testid="context-item-info-title"] a, [data-testid="now-playing-widget"] [data-testid="context-item-link"]'
        );
        if (titleEl) {
          const t = sanitize(titleEl.textContent);
          if (t) out.title = t;
          const href = titleEl.getAttribute('href');
          if (href) {
            try {
              const p = new URL(href, location.origin).pathname;
              if (p.startsWith('/track/') || p.startsWith('/episode/')) {
                out.mediaId = p;
              }
            } catch { /* ignore */ }
          }
        }
        const artistEls = document.querySelectorAll<HTMLElement>('[data-testid="context-item-info-subtitles"] a');
        if (artistEls.length > 0) {
          const artists = Array.from(artistEls).map(el => sanitize(el.textContent)).filter(Boolean);
          if (artists.length > 0) out.artist = artists.join(', ');
        }
        const posText = document.querySelector('[data-testid="playback-position"]')?.textContent;
        const pos = parseTimeToSeconds(posText);
        if (Number.isFinite(pos)) out.position = pos;
        const durText = document.querySelector('[data-testid="playback-duration"]')?.textContent;
        const signedDur = parseSignedTimeToSeconds(durText);
        if (Number.isFinite(signedDur)) {
          if (signedDur < 0 && Number.isFinite(pos)) {
            out.duration = pos + Math.abs(signedDur);
          } else if (signedDur >= 0) {
            out.duration = signedDur;
          }
        }
        const playBtn = document.querySelector<HTMLElement>('[data-testid="control-button-playpause"]');
        if (playBtn) {
          const label = playBtn.getAttribute('aria-label') || '';
          if (matchesPauseLabel(label)) out.isPlaying = true;
          else if (matchesPlayLabel(label)) out.isPlaying = false;
        }
        const muteBtn = document.querySelector<HTMLElement>('[data-testid="volume-bar-toggle-mute-button"]');
        const volRange = document.querySelector<HTMLInputElement>('[data-testid="volume-bar"] input[type="range"]');
        if (muteBtn && matchesUnmuteLabel(muteBtn.getAttribute('aria-label') || '')) {
          out.isMuted = true;
        } else if (volRange && volRange.value !== '' && Number(volRange.value) === 0) {
          out.isMuted = true;
        }
        return out;
      }

      if (hostname === 'music.youtube.com') {
        const titleEl = document.querySelector<HTMLElement>('ytmusic-player-bar yt-formatted-string.title');
        if (titleEl?.textContent) {
          const t = sanitize(titleEl.textContent);
          if (t) out.title = t;
        }
        const bylineEl = document.querySelector<HTMLElement>('ytmusic-player-bar span.subtitle yt-formatted-string.byline');
        if (bylineEl?.textContent) {
          const parts = bylineEl.textContent.split('•').map(p => sanitize(p)).filter(Boolean);
          if (parts.length >= 1) out.artist = parts[0];
          if (parts.length >= 2) {
            const second = parts[1];
            const looksLikeYearOrCount =
              /^\d{4}$/.test(second) ||
              YTM_YEAR_OR_COUNT_REGEX.test(second);
            if (!looksLikeYearOrCount) out.album = second;
          }
        }
        const timeInfo = document.querySelector<HTMLElement>('ytmusic-player-bar #left-controls .time-info')?.textContent;
        if (timeInfo && timeInfo.includes('/')) {
          const [posStr, durStr] = timeInfo.split('/');
          const pos = parseTimeToSeconds(posStr);
          const dur = parseTimeToSeconds(durStr);
          if (Number.isFinite(pos)) out.position = pos;
          if (Number.isFinite(dur)) out.duration = dur;
        }
        return out;
      }

      if (hostname === 'soundcloud.com' || hostname === 'www.soundcloud.com') {
        const titleLink = document.querySelector<HTMLAnchorElement>('.playbackSoundBadge__titleLink');
        if (titleLink) {
          const t = sanitize(titleLink.getAttribute('title') || titleLink.textContent);
          if (t) out.title = t;
          const href = titleLink.getAttribute('href');
          if (href) {
            try {
              const p = new URL(href, location.origin).pathname;
              if (p) out.mediaId = p;
            } catch { /* ignore */ }
          }
        }
        const artistLink = document.querySelector<HTMLElement>('.playbackSoundBadge__lightLink');
        if (artistLink?.textContent) {
          const a = sanitize(artistLink.textContent);
          if (a) out.artist = a;
        }
        const pos = parseTimeToSeconds(
          document.querySelector('.playbackTimeline__timePassed span[aria-hidden="true"]')?.textContent
        );
        if (Number.isFinite(pos)) out.position = pos;
        const signedDur = parseSignedTimeToSeconds(
          document.querySelector('.playbackTimeline__duration span[aria-hidden="true"]')?.textContent
        );
        if (Number.isFinite(signedDur)) {
          if (signedDur < 0 && Number.isFinite(pos)) {
            out.duration = pos + Math.abs(signedDur);
          } else if (signedDur >= 0) {
            out.duration = signedDur;
          }
        }
        if (document.querySelector('.playControl')) {
          out.isPlaying = Boolean(document.querySelector('.playControl.playing'));
        }
        if (document.querySelector('.volume.muted')) {
          out.isMuted = true;
        }
        return out;
      }

      if (hostname === 'deezer.com' || hostname === 'www.deezer.com') {
        const titleEl = document.querySelector<HTMLElement>('[data-testid="item_title"]');
        if (titleEl?.textContent) out.title = sanitize(titleEl.textContent);
        const artistEl = document.querySelector<HTMLElement>('[data-testid="item_subtitle"]');
        if (artistEl?.textContent) out.artist = sanitize(artistEl.textContent);
        const pos = parseTimeToSeconds(document.querySelector('[data-testid="elapsed_time"]')?.textContent);
        if (Number.isFinite(pos)) out.position = pos;
        const signedDur = parseSignedTimeToSeconds(document.querySelector('[data-testid="remaining_time"]')?.textContent);
        if (Number.isFinite(signedDur)) {
          if (signedDur < 0 && Number.isFinite(pos)) {
            out.duration = pos + Math.abs(signedDur);
          } else if (signedDur >= 0) {
            out.duration = signedDur;
          }
        }
        return out;
      }

      if (hostname === 'tidal.com' || hostname === 'listen.tidal.com') {
        const titleEl = document.querySelector<HTMLElement>('[data-testid="footer-track-title"]');
        if (titleEl?.textContent) out.title = sanitize(titleEl.textContent);
        const pos = parseTimeToSeconds(document.querySelector('[data-testid="current-time"]')?.textContent);
        if (Number.isFinite(pos)) out.position = pos;
        const dur = parseTimeToSeconds(document.querySelector('[data-testid="duration-time"]')?.textContent);
        if (Number.isFinite(dur)) out.duration = dur;
        return out;
      }

      if (hostname.endsWith('.bandcamp.com') || hostname === 'bandcamp.com') {
        const titleEl = document.querySelector<HTMLElement>('.track_info .title, h2.trackTitle');
        if (titleEl?.textContent) out.title = sanitize(titleEl.textContent);
        const artistEl = document.querySelector<HTMLElement>('[itemprop="byArtist"], #name-section h3 a');
        if (artistEl?.textContent) out.artist = sanitize(artistEl.textContent);
        return out;
      }
    } catch { /* Non-critical DOM fallback */ }
    return out;
  }

  const LOCALIZED_AD_TITLES = new Set([
    'advertisement', 'anuncio', 'publicidad', 'publicité', 'werbung',
    'pubblicità', 'anúncio', 'реклама', '広告', '광고', '广告', '廣告',
    'विज्ञापन', 'إعلان', 'advertentie', 'reklam', 'reklama', 'quảng cáo', 'iklan',
  ]);

  function detectAdPlaying(hostname: string, title: string): boolean {
    try {
      if (hostname === 'music.youtube.com' || isPlainYouTubeUrl(location.href)) {
        if (document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting') !== null) {
          return true;
        }
        const adEl = document.querySelector<HTMLElement>(
          '.html5-video-player .ytp-ad-player-overlay-layout, .html5-video-player .ytp-ad-text'
        );
        if (adEl && adEl.isConnected && adEl.getClientRects().length > 0 && sanitize(adEl.textContent).length > 0) {
          return true;
        }
      }
      if (hostname === 'open.spotify.com') {
        const adEls = document.querySelectorAll<HTMLElement>(
          '[data-testid="context-item-info-ad-title"], [data-testid="context-item-info-ad-subtitle"]'
        );
        for (const el of adEls) {
          if (el.getClientRects().length > 0) return true;
        }
        if (LOCALIZED_AD_TITLES.has(title.trim().toLowerCase())) {
          return true;
        }
      }
    } catch { /* Ignore DOM inspection errors */ }
    return false;
  }

  function extractMediaState(): {
    title: string;
    artist: string;
    album: string;
    isPlaying: boolean;
    duration: number;
    position: number;
    volume: number;
    isMuted: boolean;
    playbackRate: number;
    isAd: boolean;
    isBuffering: boolean;
    domMediaId?: string;
  } | null {
    const hostname = location.hostname.toLowerCase();

    // 1. Read MediaSession metadata (fast — no DOM query)
    const metadata = navigator.mediaSession?.metadata;
    let title = sanitize(metadata?.title);
    let artist = sanitize(metadata?.artist);
    let album = sanitize(metadata?.album);

    // 2. Fallback: meta tags for artist (single query)
    if (!artist) {
      const metaEl = document.querySelector<HTMLMetaElement>(
        'meta[name="music:musician"],' +
        'meta[property="music:musician"],' +
        'meta[name="og:audio:artist"],' +
        'meta[property="og:audio:artist"]'
      );
      if (metaEl?.content) {
        artist = sanitize(metaEl.content);
      }
    }

    // 3. Find the best media element (use cached list, refresh if dirty)
    if (mediaElementsDirty) refreshMediaElements();
    // Shadow-DOM media isn't covered by the light-DOM MutationObserver;
    // re-refresh when our cached element detaches (Spotify may recreate it).
    if (cachedMediaElements.length > 0 && !cachedMediaElements.some(el => el.isConnected)) {
      mediaElementsDirty = true;
      refreshMediaElements();
    }
    const connected = cachedMediaElements.filter(el => el.isConnected);
    if (connected.length !== cachedMediaElements.length) {
      cachedMediaElements = connected;
    }
    const primary = connected.filter(el => !isDecorativeOrPreviewMedia(el));
    const pool = primary.length > 0 ? primary : connected;
    // Prefer an element that is actively playing AND has sane time data.
    const bestMedia =
      pool.find(el => !el.paused && !el.ended && Number.isFinite(el.duration) && el.duration > 0) ??
      pool.find(el => !el.paused && !el.ended) ??
      pool.find(el => (el.currentTime || 0) > 0 && Number.isFinite(el.duration) && el.duration > 0) ??
      pool.find(el => (el.currentTime || 0) > 0) ??
      pool.find(el => Number.isFinite(el.duration) && el.duration > 0) ??
      null;

    // 4. Extract playback data from the media element (sanitized — see saneTimeValue)
    let duration = saneTimeValue(bestMedia?.duration);
    let position = saneTimeValue(bestMedia?.currentTime);
    const volume = typeof bestMedia?.volume === 'number' && Number.isFinite(bestMedia.volume) ? bestMedia.volume : -1;
    let isMuted = bestMedia?.muted ?? false;
    const playbackRate = typeof bestMedia?.playbackRate === 'number' && Number.isFinite(bestMedia.playbackRate) && bestMedia.playbackRate > 0
      ? bestMedia.playbackRate
      : 1.0;

    // 5. Buffering check (strictly gated on active non-paused playback)
    const isBuffering = Boolean(
      bestMedia &&
      !bestMedia.paused &&
      !bestMedia.ended &&
      (bestMedia.readyState < 2 || (stalledMediaElements.has(bestMedia) && bestMedia.readyState < 3))
    );

    // 6. Site-specific DOM fallbacks for missing fields (and YTMusic/Spotify/SoundCloud gaps)
    const domFallback = (
      !title ||
      !artist ||
      !album ||
      !Number.isFinite(duration) ||
      !Number.isFinite(position) ||
      !bestMedia ||
      hostname === 'music.youtube.com' ||
      hostname === 'open.spotify.com' ||
      hostname === 'soundcloud.com' ||
      hostname === 'www.soundcloud.com'
    )
      ? extractSiteDomFallback(hostname)
      : {};
    let ytmPlayer: YtmPlayerState | null = null;
    if (hostname === 'music.youtube.com') {
      ytmPlayer = queryMainWorldYtmPlayerState();
      if (ytmPlayer?.videoId && ytmPlayer.videoId !== lastYtmVideoId) {
        lastYtmVideoId = ytmPlayer.videoId;
        youTubeChannelDirty = true;
        lastTimeupdatePoll = 0;
      }
      const reconciled = reconcileYtmMetadata(
        { title, artist, album },
        {
          title: domFallback.title || '',
          artist: domFallback.artist || '',
          album: domFallback.album || '',
        },
        ytmPlayer,
      );
      title = reconciled.title;
      artist = reconciled.artist;
      album = reconciled.album;

      if (!reconciled.domStale) {
        if (!Number.isFinite(duration) && typeof domFallback.duration === 'number') {
          duration = saneTimeValue(domFallback.duration);
        }
        if (!Number.isFinite(position) && typeof domFallback.position === 'number') {
          position = saneTimeValue(domFallback.position);
        }
      }
      if (!Number.isFinite(duration) && typeof ytmPlayer?.duration === 'number') {
        duration = saneTimeValue(ytmPlayer.duration);
      }
      if (!Number.isFinite(position) && typeof ytmPlayer?.currentTime === 'number') {
        position = saneTimeValue(ytmPlayer.currentTime);
      }
    } else {
      if (!title && domFallback.title) title = domFallback.title;
      if (!artist && domFallback.artist) artist = domFallback.artist;
      if (!album && domFallback.album) album = domFallback.album;
      if (!Number.isFinite(duration) && typeof domFallback.duration === 'number') {
        duration = saneTimeValue(domFallback.duration);
      }
      if (!Number.isFinite(position) && typeof domFallback.position === 'number') {
        position = saneTimeValue(domFallback.position);
      }
    }
    if (!isMuted && domFallback.isMuted) {
      isMuted = true;
    }

    // 7. Determine playback state — trust connected non-decorative media element with valid duration,
    // otherwise prefer explicit DOM fallback / player state over stale MediaSession state.
    const sessionState = navigator.mediaSession?.playbackState;
    const hasRealMediaElement = Boolean(
      bestMedia &&
      bestMedia.isConnected &&
      !isDecorativeOrPreviewMedia(bestMedia) &&
      Number.isFinite(bestMedia.duration) &&
      bestMedia.duration > 0
    );
    let isPlaying = hasRealMediaElement
      ? (!bestMedia!.paused && !bestMedia!.ended && !isBuffering)
      : typeof domFallback.isPlaying === 'boolean'
        ? domFallback.isPlaying
        : typeof ytmPlayer?.playerState === 'number'
          ? ytmPlayer.playerState === 1
          : (
              sessionState === 'playing' ||
              (bestMedia ? (!bestMedia.paused && !bestMedia.ended && !isBuffering) : false)
            );

    if (!bestMedia && typeof domFallback.isPlaying !== 'boolean' && typeof ytmPlayer?.playerState !== 'number' && sessionState !== 'playing' && sessionState !== 'paused' && (title || domFallback.title)) {
      isPlaying = isPauseButtonVisible();
    }

    // 8. Fallback title from page title if empty (never emit idle generic browse titles)
    if (!title) {
      const canFallbackToDocTitle = isPlaying || Boolean(metadata?.title) || Boolean(domFallback.title) || Boolean(bestMedia && (bestMedia.currentTime || 0) > 0);
      if (canFallbackToDocTitle) {
        const candidate = extractTitleFromPageTitle(document.title);
        if (candidate && !isGenericSiteTitle(candidate)) {
          title = candidate;
        }
      }
    }

    // 9. Try to extract artist from YouTube channel name (cached)
    if (!artist && isYouTubeUrl(location.href)) {
      artist = extractYouTubeChannelName();
    }

    // 10. Ad detection
    const isAd = detectAdPlaying(hostname, title);

    if (!title && !isPlaying) return null;

    return {
      title,
      artist,
      album,
      isPlaying,
      duration,
      position,
      volume,
      isMuted,
      playbackRate,
      isAd,
      isBuffering,
      domMediaId: ytmPlayer?.videoId || domFallback.mediaId,
    };
  }

  // Polling

  function buildStateKey(state: ReturnType<typeof extractMediaState>, mediaId?: string): string {
    if (!state) return '';
    const posKey = Number.isFinite(state.position)
      ? (state.position < 5 ? Math.floor(state.position) : Math.round(state.position / 5) * 5)
      : -1;
    const durKey = Number.isFinite(state.duration) ? Math.round(state.duration) : -1;
    return `${mediaId ?? ''}|${state.title}|${state.artist}|${state.album}|${state.isPlaying ? 1 : 0}|${posKey}|${durKey}|${state.isMuted ? 1 : 0}|${Math.round(state.playbackRate * 10)}|${state.isAd ? 1 : 0}|${state.isBuffering ? 1 : 0}`;
  }

  function poll(): void {
    if (isTornDown) return;
    pollMicrotaskQueued = false;
    scheduledPollTimer = null;
    scheduledPollDelay = Infinity;
    ensureYtmPlayerBarObserver();
    syncUrlState(location.href);
    const state = extractMediaState();

    if (!state) {
      if (lastSentKey !== '') {
        sendMessageSafely({ type: 'MEDIA_STOPPED' });
        lastSentKey = '';
        lastSentAt = 0;
      }
      hideYouTubePrompt();
      lastObservedActive = false;
      idlePollCount = Math.min(idlePollCount + 1, 16);
      updatePollingCadence();
      return;
    }
    lastObservedActive = state.isPlaying;
    if (state.isPlaying) idlePollCount = 0;
    updatePollingCadence();

    const currentVideoId = cachedIsYouTube ? getYoutubeVideoId(location.href) : null;

    if (cachedIsPlainYouTube && currentVideoId && !state.isAd) {
      const ytProjection = queryMainWorldYtMetadata(ytMetadataDirty);

      // Guard against SPA transitions where URL/MediaSession updated to Video 2
      // before #movie_player's videoDetails/videoData caught up (or vice versa).
      if (ytProjection?.videoId && ytProjection.videoId !== currentVideoId) {
        if (ytSpaTransitionRetries < MAX_YT_SPA_TRANSITION_RETRIES) {
          ytSpaTransitionRetries++;
          schedulePollSoon(250);
          return;
        }
      } else if (ytProjection?.videoId === currentVideoId) {
        ytSpaTransitionRetries = 0;
        if (ytProjection.videoTitle) {
          const projTitle = stripTrailingYouTubeUiChrome(sanitize(ytProjection.videoTitle));
          if (projTitle) state.title = projTitle;
        }
        if (ytProjection.author) {
          const projAuthor = stripTrailingYouTubeUiChrome(sanitize(ytProjection.author));
          if (projAuthor) state.artist = projAuthor;
        }

        if (ytMetadataDirty) {
          const { tagMetadata, updated } = applyYtMetadataFromProjection(currentVideoId, ytProjection);
          ytMetadataDirty = false;
          if (updated && lastSentKey !== '') {
            forceMetadataUpdate = true;
          }
          if (!tagMetadata || !ytMetadataSettledWithInitialData) {
            setupYtMusicTagObserver();
            scheduleYtMetadataRetry(currentVideoId, 0);
          }
        }
      } else if (ytMetadataDirty) {
        // Projection lacked a matching videoId — defer DOM scraping and retry once settled.
        ytMetadataDirty = false;
        setupYtMusicTagObserver();
        scheduleYtMetadataRetry(currentVideoId, 0);
      }
    }

    const mediaId = state.domMediaId || (cachedIsYouTube ? (currentVideoId || undefined) : undefined);

    // Dedup: skip sending if the meaningful state hasn't changed, UNLESS forced
    // or a playback heartbeat is due (keeps positionless/throttled players alive).
    const now = Date.now();
    const stateKey = buildStateKey(state, mediaId);
    const heartbeatIntervalMs = document.hidden ? HIDDEN_HEARTBEAT_MS : PLAYBACK_HEARTBEAT_MS;
    const heartbeatDue = state.isPlaying && !state.isAd && (now - lastSentAt) >= heartbeatIntervalMs;
    if (stateKey === lastSentKey && !forceMetadataUpdate && !heartbeatDue) return;
    lastSentKey = stateKey;
    lastSentAt = now;
    const isMetadataRefinement = forceMetadataUpdate;
    forceMetadataUpdate = false;

    const attachYtMeta = Boolean(currentVideoId && cachedYtMetadataVideoId === currentVideoId);

    const messageData = {
      url: sanitizeUrl(location.href),
      title: state.title,
      artist: state.artist,
      album: state.album,
      duration: state.duration,
      position: state.position,
      isPlaying: state.isPlaying,
      volume: state.volume,
      isMuted: state.isMuted,
      playbackRate: state.playbackRate,
      timestamp: now,
      mediaId,
      isAd: state.isAd || undefined,
      isBuffering: state.isBuffering || undefined,
      isMetadataRefinement: isMetadataRefinement || undefined,
      ytDescriptionMetadata: attachYtMeta ? (cachedYtDescriptionMetadata || undefined) : undefined,
      ytMusicTagMetadata: attachYtMeta ? (cachedYtMusicTagMetadata || undefined) : undefined,
    };

    sendMessageSafely({
      type: 'MEDIA_STATE_UPDATE',
      data: messageData
    }).then(handleTrackingResponse);
  }

  function getDesiredPollIntervalMs(): number {
    if (document.hidden) {
      if (lastObservedActive) return 30_000;
      const idleMs = Math.min(IDLE_POLL_INTERVAL_MS * Math.pow(2, idlePollCount), IDLE_POLL_MAX_INTERVAL_MS);
      return Math.max(IDLE_POLL_INTERVAL_MS, idleMs);
    }
    if (lastObservedActive) return Math.max(pollIntervalMs, PLAYBACK_HEARTBEAT_MS);
    const idleMs = Math.min(IDLE_POLL_INTERVAL_MS * Math.pow(2, idlePollCount), IDLE_POLL_MAX_INTERVAL_MS);
    return Math.max(Math.max(pollIntervalMs * 2, IDLE_POLL_INTERVAL_MS), idleMs);
  }

  function updatePollingCadence(): void {
    if (!pollTimer) return;
    const desiredInterval = getDesiredPollIntervalMs();
    if (desiredInterval === activePollIntervalMs) return;
    stopPolling();
    startPolling(false);
  }

  let scheduledPollDelay = Infinity;

  function schedulePollMicrotask(): void {
    if (isTornDown || pollMicrotaskQueued) return;
    pollMicrotaskQueued = true;
    queueMicrotask(() => {
      if (isTornDown || !pollMicrotaskQueued) return;
      pollMicrotaskQueued = false;
      if (scheduledPollTimer) {
        clearTimeout(scheduledPollTimer);
        scheduledPollTimer = null;
        scheduledPollDelay = Infinity;
      }
      poll();
    });
  }

  function schedulePollSoon(delayMs = 0): void {
    if (isTornDown) return;
    if (scheduledPollTimer && delayMs >= scheduledPollDelay) return;
    if (scheduledPollTimer) clearTimeout(scheduledPollTimer);
    scheduledPollDelay = delayMs;
    scheduledPollTimer = setTimeout(() => {
      scheduledPollTimer = null;
      scheduledPollDelay = Infinity;
      poll();
    }, delayMs);
  }

  function startPolling(runImmediately = true): void {
    if (isTornDown || pollTimer) return;
    activePollIntervalMs = getDesiredPollIntervalMs();
    pollTimer = setInterval(poll, activePollIntervalMs);
    if (runImmediately) poll();
  }

  function stopPolling(): void {
    if (pollTimer) {
      clearInterval(pollTimer);
      pollTimer = null;
      activePollIntervalMs = 0;
    }
  }

  // Lifecycle

  function onVisibilityChange(): void {
    if (isTornDown) return;
    if (document.hidden) {
      pauseYtPromptAutoHide();
      cachedMediaElements = cachedMediaElements.filter(el => el.isConnected);
      pendingMediaNodes = [];
      if (mediaScanTimer !== null) {
        clearTimeout(mediaScanTimer);
        mediaScanTimer = null;
      }
      if (observedYtmPlayerBar && !observedYtmPlayerBar.isConnected) {
        ytmPlayerBarObserver?.disconnect();
        ytmPlayerBarObserver = null;
        observedYtmPlayerBar = null;
      }
      updatePollingCadence();
    } else {
      resumeYtPromptAutoHide();
      youTubeChannelDirty = true;
      mediaElementsDirty = true;
      musicSectionDirty = true;
      cachedMusicSectionEl = null;
      lastSentKey = '';
      lastTimeupdatePoll = 0;
      idlePollCount = 0;
      stopPolling();
      startPolling();
    }
  }

  function onBeforeUnload(): void {
    if (lastSentKey !== '') {
      sendMessageSafely({ type: 'MEDIA_STOPPED' });
      lastSentKey = '';
      lastSentAt = 0;
    }
  }

  function onPageHide(event: PageTransitionEvent): void {
    if (lastSentKey !== '') {
      sendMessageSafely({ type: 'MEDIA_STOPPED' });
      lastSentKey = '';
      lastSentAt = 0;
    }
    if (!event.persisted) {
      teardown();
    }
  }

  // SPA URL change detection — observe <title> changes, YouTube's custom
  // yt-navigate-finish event, Navigation API, and popstate.
  let urlCheckThrottle: ReturnType<typeof setTimeout> | null = null;

  function onUrlMaybeChanged(): void {
    if (isTornDown || urlCheckThrottle) return;
    urlCheckThrottle = setTimeout(() => {
      urlCheckThrottle = null;
      if (!isTornDown && syncUrlState(location.href)) {
        schedulePollSoon(0);
      }
    }, 300);
  }

  function onYtNavigateFinish(): void {
    if (isTornDown) return;
    if (syncUrlState(location.href)) {
      schedulePollSoon(0);
    } else if (cachedIsPlainYouTube && !ytMetadataSettledWithInitialData) {
      ytMetadataDirty = true;
      musicSectionDirty = true;
      youTubeChannelDirty = true;
      schedulePollSoon(50);
    }
  }

  function onYtPageDataUpdated(): void {
    if (isTornDown) return;
    if (syncUrlState(location.href)) {
      schedulePollSoon(0);
    } else if (cachedIsPlainYouTube && !ytMetadataSettledWithInitialData) {
      ytMetadataDirty = true;
      musicSectionDirty = true;
      youTubeChannelDirty = true;
      schedulePollSoon(50);
    }
  }

  const titleEl = document.querySelector('title');
  if (titleEl) {
    titleObserver = new MutationObserver(() => {
      if (isTornDown) return;
      if (document.hidden) {
        if (urlCheckThrottle) {
          clearTimeout(urlCheckThrottle);
          urlCheckThrottle = null;
        }
        syncUrlState(location.href);
        schedulePollMicrotask();
        return;
      }
      if (urlCheckThrottle) return;
      urlCheckThrottle = setTimeout(() => {
        urlCheckThrottle = null;
        if (isTornDown) return;
        if (syncUrlState(location.href)) {
          schedulePollSoon(0);
        } else {
          // YTMusic updates <title> when auto-advancing in the mini-player on
          // home/playlist pages without changing location.href.
          schedulePollSoon(0);
        }
      }, 300);
    });
    titleObserver.observe(titleEl, { childList: true });
  }

  const navApi = (window as unknown as { navigation?: EventTarget }).navigation;

  function teardown(): void {
    if (isTornDown) return;
    isTornDown = true;
    pollMicrotaskQueued = false;
    stopPolling();
    if (scheduledPollTimer) { clearTimeout(scheduledPollTimer); scheduledPollTimer = null; }
    if (mediaScanTimer) { clearTimeout(mediaScanTimer); mediaScanTimer = null; }
    if (ytMusicTagRetryTimer) { clearTimeout(ytMusicTagRetryTimer); ytMusicTagRetryTimer = null; }
    if (urlCheckThrottle) { clearTimeout(urlCheckThrottle); urlCheckThrottle = null; }
    if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null; }
    mediaElementObserver.disconnect();
    ytmPlayerBarObserver?.disconnect();
    ytmPlayerBarObserver = null;
    ytMusicTagObserver?.disconnect();
    ytMusicTagObserver = null;
    titleObserver?.disconnect();
    titleObserver = null;
    try { chrome.storage?.onChanged?.removeListener?.(handleSettingsChanged); } catch { /* ignore */ }
    document.removeEventListener('visibilitychange', onVisibilityChange);
    document.removeEventListener('yt-navigate-finish', onYtNavigateFinish);
    document.removeEventListener('yt-page-data-updated', onYtPageDataUpdated);
    window.removeEventListener('beforeunload', onBeforeUnload);
    window.removeEventListener('pagehide', onPageHide);
    window.removeEventListener('popstate', onUrlMaybeChanged);
    navApi?.removeEventListener?.('navigatesuccess', onUrlMaybeChanged);
    hideYouTubePrompt();
    cachedMediaElements = [];
    pendingMediaNodes = [];
    observedYtmPlayerBar = null;
    cachedMusicSectionEl = null;
    sessionDismissedYtChannels.clear();
    sessionAutoHiddenYtChannels.clear();
    ytChannelIgnoreCounts.clear();
    ytChannelIgnoredVideoIds.clear();
  }

  startPolling();
  fetchPollingInterval();
  ensureMediaElementObserver();
  ensureYtmPlayerBarObserver();
  chrome.storage.onChanged.addListener(handleSettingsChanged);
  document.addEventListener('visibilitychange', onVisibilityChange);
  window.addEventListener('beforeunload', onBeforeUnload);
  window.addEventListener('pagehide', onPageHide);
  document.addEventListener('yt-navigate-finish', onYtNavigateFinish);
  document.addEventListener('yt-page-data-updated', onYtPageDataUpdated);
  navApi?.addEventListener?.('navigatesuccess', onUrlMaybeChanged);
  window.addEventListener('popstate', onUrlMaybeChanged);
})();
