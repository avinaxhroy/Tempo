/**
 * PlaybackTracker tracks media playback across browser tabs.
 * Maintains isolated per-tab state to survive tab switching
 * and service worker hibernation.
 */

import type { RawMediaState, NowPlaying, TrackEvent, TabTrackState } from '../shared/types';
import { TrackEventType } from '../shared/types';

// Constants matching Android client tracking thresholds
const MIN_LISTEN_TIME_MS = 15_000;

/** Minimum play duration to even record (filters accidental plays). */
const MIN_PLAY_DURATION_MS = 5_000;

/** Position jump threshold for seek detection. */
const SKIP_THRESHOLD_MS = 5_000;

/** Position reset threshold for replay detection. */
const REPLAY_POSITION_THRESHOLD_MS = 3_000;

/** Volume below this is "effectively muted". */
const MUTE_VOLUME_THRESHOLD = 0.01;

/** Track is "skipped" if listened < 30% of duration. */
const SKIP_FRACTION = 0.30;

/** Full play threshold: listened >= 80% of duration. */
const FULL_PLAY_FRACTION = 0.80;

/** Maximum listen cap per session (1 hour). */
const MAX_LISTEN_CAP_MS = 3_600_000;

/** Max multiplier of duration when position data is available. */
const MAX_DURATION_MULTIPLIER = 3.0;

/** Tighter multiplier when position data is unavailable. */
const WALL_CLOCK_DURATION_MULTIPLIER = 1.1;

/**
 * Minimum completion fraction to qualify for logging (when duration is known).
 * Tracks listened to less than half are considered skipped too early and not logged.
 */
const MIN_COMPLETION_FRACTION = 0.50;

/**
 * When a user skips between content-script samples, the previous track's final
 * seconds are otherwise invisible. Credit a small capped tail before finalizing
 * so "skipped after half" is not lost due to polling granularity.
 */
const FINALIZE_WALL_CLOCK_GRACE_MS = 15_000;

/** Max time to wait for <video> position reset after an early metadata switch. */
const MEDIA_RESET_WAIT_TIMEOUT_MS = 6_000;

/** Near-end tolerance for wrap-around detection when throttled polls skip past 3s. */
const WRAP_AROUND_END_TOLERANCE_MS = 5_000;

/** Floor for maximum post-wrap-around position on fast foreground transitions. */
const WRAP_AROUND_MAX_POS_FLOOR_MS = 15_000;

/** Minimum previous position to arm awaitingMediaReset when metadata leads <video>. */
const AWAITING_RESET_MIN_PREV_POS_MS = 15_000;

/** Max wall-clock listen increment credited in a single poll for positionless/stuck tabs. */
const MAX_WALL_CLOCK_POLL_INCREMENT_MS = 120_000;

/** Wall-clock gap larger than this indicates laptop sleep / hibernation rather than continuous play. */
const SLEEP_GAP_THRESHOLD_MS = 180_000;

/** Max wall-clock gap allowed for end-of-track wrap-around unless already near track end. */
const MAX_WRAP_AROUND_WALL_DELTA_MS = 180_000;

// Helper

function normKeyPart(s: string): string {
  return s.normalize('NFC').toLowerCase().replace(/\s+/g, ' ').trim();
}

function generateSessionId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID();
  }
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes).map(b => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0,8)}-${hex.slice(8,12)}-${hex.slice(12,16)}-${hex.slice(16,20)}-${hex.slice(20)}`;
}

function isMuted(raw: RawMediaState): boolean {
  return raw.isMuted || (raw.volume >= 0 && raw.volume < MUTE_VOLUME_THRESHOLD);
}

/**
 * Strip transient metadata objects (`ytDescriptionMetadata`, `ytMusicTagMetadata`,
 * expando `channelName`, etc.) before retaining `lastRaw` on a TabTracker.
 */
function stripTransientRawFields(raw: RawMediaState): RawMediaState {
  return {
    url: raw.url,
    title: raw.title,
    artist: raw.artist,
    album: raw.album,
    duration: raw.duration,
    position: raw.position,
    isPlaying: raw.isPlaying,
    volume: raw.volume,
    isMuted: raw.isMuted,
    playbackRate: raw.playbackRate,
    tabId: raw.tabId,
    timestamp: raw.timestamp,
    mediaId: raw.mediaId,
  };
}

// Single-tab tracker state

class TabTracker {
  currentTrackKey: string | null = null;
  accumulatedListenMs = 0;
  lastPositionMs = -1;
  lastPollTime = 0;
  logged = false;
  replayCount = 0;
  _isMuted = false;
  trackDurationMs = 0;
  detectedSite: string | null = null;
  pauseCount = 0;
  seekCount = 0;
  wasPlaying = false;
  _sessionId = '';
  lastVolume = -1;
  hasPositionData = false;
  lastRaw: RawMediaState | null = null;
  consecutiveStuckPolls = 0;
  // Anomaly detection tracking
  totalPauseDurationMs = 0;
  positionUpdatesCount = 0;
  lastStateChangeTime = 0;
  pausedSince = 0;
  hasAdvancingPosition = false;
  startedAt = 0;
  /** Track has met the MIN_LISTEN_TIME_MS threshold — eligible for logging at track end. */
  eligible = false;
  mediaId: string | null = null;
  awaitingMediaReset = false;
  awaitingMediaResetSince = 0;

  /** Serialize for session storage persistence. */
  serialize(tabId: number): TabTrackState {
    const url = this.lastRaw ? this.lastRaw.url : '';
    return {
      tabId,
      trackKey: this.currentTrackKey ?? '',
      accumulatedListenMs: this.accumulatedListenMs,
      lastPositionMs: this.lastPositionMs,
      lastPollTime: this.lastPollTime,
      logged: this.logged,
      replayCount: this.replayCount,
      isMuted: this._isMuted,
      trackDurationMs: this.trackDurationMs,
      site: this.detectedSite,
      pauseCount: this.pauseCount,
      seekCount: this.seekCount,
      wasPlaying: this.wasPlaying,
      sessionId: this._sessionId,
      lastVolume: this.lastVolume,
      hasPositionData: this.hasPositionData,
      consecutiveStuckPolls: this.consecutiveStuckPolls,
      url,
      sourceApp: url,
      title: this.lastRaw ? this.lastRaw.title : '',
      artist: this.lastRaw ? this.lastRaw.artist : '',
      album: this.lastRaw ? this.lastRaw.album : '',
      // Anomaly detection fields
      totalPauseDurationMs: this.totalPauseDurationMs,
      positionUpdatesCount: this.positionUpdatesCount,
      lastStateChangeTime: this.lastStateChangeTime,
      pausedSince: this.pausedSince,
      hasAdvancingPosition: this.hasAdvancingPosition,
      startedAt: this.startedAt,
      eligible: this.eligible,
      mediaId: this.mediaId ?? undefined,
      awaitingMediaReset: this.awaitingMediaReset || undefined,
      awaitingMediaResetSince: this.awaitingMediaResetSince || undefined,
    };
  }

  /** Restore from session storage. */
  static deserialize(state: TabTrackState): TabTracker {
    const t = new TabTracker();
    t.currentTrackKey = state.trackKey || null;
    t.accumulatedListenMs = state.accumulatedListenMs;
    t.lastPositionMs = state.lastPositionMs;
    t.lastPollTime = state.lastPollTime;
    t.logged = state.logged;
    t.replayCount = state.replayCount;
    t._isMuted = state.isMuted;
    t.trackDurationMs = state.trackDurationMs;
    t.detectedSite = state.site;
    t.pauseCount = state.pauseCount;
    t.seekCount = state.seekCount;
    t.wasPlaying = state.wasPlaying;
    t._sessionId = state.sessionId || generateSessionId();
    t.lastVolume = state.lastVolume;
    t.hasPositionData = state.hasPositionData;
    t.consecutiveStuckPolls = state.consecutiveStuckPolls;
    // Anomaly detection fields
    t.totalPauseDurationMs = state.totalPauseDurationMs || 0;
    t.positionUpdatesCount = state.positionUpdatesCount || 0;
    t.lastStateChangeTime = state.lastStateChangeTime || 0;
    t.pausedSince = typeof state.pausedSince === 'number' ? state.pausedSince : 0;
    t.hasAdvancingPosition = state.hasAdvancingPosition === true || (state.hasPositionData && state.lastPositionMs > 0);
    t.startedAt = typeof state.startedAt === 'number' ? state.startedAt : state.lastPollTime;
    t.eligible = state.eligible || false;
    t.mediaId = state.mediaId || null;
    t.awaitingMediaReset = state.awaitingMediaReset === true;
    t.awaitingMediaResetSince = typeof state.awaitingMediaResetSince === 'number' ? state.awaitingMediaResetSince : 0;
    return t;
  }
}

// Multi-Tab PlaybackTracker

export class PlaybackTracker {
  private trackers = new Map<number, TabTracker>();

  /** Get or create a tracker for a tab. */
  private getTracker(tabId: number): TabTracker {
    if (!this.trackers.has(tabId)) {
      this.trackers.set(tabId, new TabTracker());
    }
    return this.trackers.get(tabId)!;
  }

  /** Get the "best" tab — prefers actively playing tabs, then most recently active. */
  getBestTabId(): number | null {
    let bestPlayingId: number | null = null;
    let bestPlayingTime = 0;
    let bestPausedId: number | null = null;
    let bestPausedTime = 0;
    for (const [tabId, tracker] of this.trackers) {
      if (tracker.currentTrackKey === null) continue;
      if (tracker.wasPlaying) {
        if (tracker.lastPollTime >= bestPlayingTime) {
          bestPlayingTime = tracker.lastPollTime;
          bestPlayingId = tabId;
        }
      } else {
        if (tracker.lastPollTime >= bestPausedTime) {
          bestPausedTime = tracker.lastPollTime;
          bestPausedId = tabId;
        }
      }
    }
    return bestPlayingId ?? bestPausedId;
  }

  hasTab(tabId: number): boolean {
    const tracker = this.trackers.get(tabId);
    return Boolean(tracker && tracker.currentTrackKey !== null);
  }

  hasActivePlayback(): boolean {
    for (const tracker of this.trackers.values()) {
      if (tracker.currentTrackKey !== null && tracker.wasPlaying) return true;
    }
    return false;
  }

  getTabUrl(tabId: number): string | null {
    const tracker = this.trackers.get(tabId);
    if (!tracker || tracker.currentTrackKey === null) return null;
    return tracker.lastRaw?.url ?? null;
  }

  setTabMuted(tabId: number, muted: boolean): void {
    const tracker = this.trackers.get(tabId);
    if (!tracker || tracker.currentTrackKey === null) return;
    const now = Date.now();
    if (!tracker._isMuted && muted) {
      this.accruePendingListenTime(tracker, now);
    } else {
      tracker.lastPollTime = now;
    }
    tracker._isMuted = muted;
    if (tracker.lastRaw) {
      tracker.lastRaw = { ...tracker.lastRaw, isMuted: muted };
    }
  }

  /** Serialize all tracker states for persistence. */
  serializeAll(): TabTrackState[] {
    const states: TabTrackState[] = [];
    for (const [tabId, tracker] of this.trackers) {
      if (tracker.currentTrackKey !== null) {
        states.push(tracker.serialize(tabId));
      }
    }
    return states;
  }

  /** Restore tracker states from persistence. */
  restoreFrom(states: TabTrackState[]): void {
    for (const state of states) {
      const tracker = TabTracker.deserialize(state);
      // Reconstruct a minimal lastRaw for buildNowPlaying
      tracker.lastRaw = {
        url: state.url || state.sourceApp,
        title: state.title,
        artist: state.artist,
        album: state.album,
        duration: state.trackDurationMs / 1000,
        position: state.lastPositionMs / 1000,
        isPlaying: state.wasPlaying,
        volume: state.lastVolume,
        isMuted: state.isMuted,
        playbackRate: 1.0,
        tabId: state.tabId,
        timestamp: state.lastPollTime,
        mediaId: state.mediaId,
      };
      this.trackers.set(state.tabId, tracker);
    }
  }

  /** Remove tracker for a closed tab. */
  removeTab(tabId: number): void {
    this.trackers.delete(tabId);
  }

  /** Clear all tracked tab sessions. */
  clearAll(): void {
    this.trackers.clear();
  }

  /** Get active tab ids without serializing TabTrackState objects. */
  getTabIds(): number[] {
    const ids: number[] = [];
    for (const [tabId, tracker] of this.trackers) {
      if (tracker.currentTrackKey !== null) ids.push(tabId);
    }
    return ids;
  }

  /** Earliest lastPollTime among actively playing tabs, or null if none. */
  getEarliestPlayingLastPollTime(): number | null {
    let earliest: number | null = null;
    for (const tracker of this.trackers.values()) {
      if (tracker.currentTrackKey === null || !tracker.wasPlaying) continue;
      if (earliest === null || tracker.lastPollTime < earliest) {
        earliest = tracker.lastPollTime;
      }
    }
    return earliest;
  }

  /** Get tracker count. */
  get activeTabCount(): number {
    let count = 0;
    for (const tracker of this.trackers) {
      if (tracker[1].currentTrackKey !== null) count++;
    }
    return count;
  }

  // Accessors for best tab

  get currentListenMs(): number {
    const bestId = this.getBestTabId();
    return bestId ? this.getTracker(bestId).accumulatedListenMs : 0;
  }

  get currentSessionId(): string {
    const bestId = this.getBestTabId();
    return bestId ? this.getTracker(bestId)._sessionId : '';
  }

  // Core logic

  /**
   * Process a raw media sample for a specific tab.
   * Returns a TrackEvent describing what happened.
   */
  process(raw: RawMediaState, site: string | null): TrackEvent {
    const tabId = raw.tabId;
    const tracker = this.getTracker(tabId);
    const now = Date.now();
    const positionMs = isFinite(raw.position) ? Math.round(raw.position * 1000) : -1;
    const durationMs = isFinite(raw.duration) && raw.duration > 0 ? Math.round(raw.duration * 1000) : 0;
    const trackKey = `${raw.title}|${raw.artist}|${raw.album}`;
    const incomingMediaId = raw.mediaId || null;
    const mediaIdChanged =
      tracker.mediaId !== null &&
      incomingMediaId !== null &&
      tracker.mediaId !== incomingMediaId;

    let effectiveRaw = raw;
    let effectiveTrackKey = trackKey;

    // Freeze session during active ad playback without finalizing or accruing ad time
    if (raw.isAd === true) {
      if (tracker.currentTrackKey === null) {
        return { type: TrackEventType.NoAction };
      }
      tracker.lastPollTime = now;
      return { type: TrackEventType.StillPlaying };
    }

    // Freeze session during buffering on the same track (no phantom accrual, pause count, or lastRaw clobber)
    if (
      raw.isBuffering === true &&
      tracker.currentTrackKey !== null &&
      tracker.currentTrackKey === trackKey &&
      !mediaIdChanged
    ) {
      tracker.lastPollTime = now;
      return { type: TrackEventType.StillPlaying };
    }

    // Track change detection
    if (tracker.currentTrackKey !== trackKey || mediaIdChanged) {
      // Detect metadata updates vs real track changes.
      // When a plain YouTube music tag is found on a retry, or when a player
      // lazily hydrates album/artist metadata mid-playback, keep accumulated state.
      const isSamePlainYouTubeVideo =
        !mediaIdChanged &&
        (site === 'YouTube' || tracker.detectedSite === 'YouTube') &&
        (
          raw.isMetadataRefinement === true ||
          (tracker.mediaId !== null && incomingMediaId !== null && tracker.mediaId === incomingMediaId)
        );
      const positionWellPastStart = positionMs > REPLAY_POSITION_THRESHOLD_MS;
      const positionNotReset = tracker.lastPositionMs >= 0 && positionMs >= tracker.lastPositionMs - 1000;
      const positionDidNotReset =
        positionMs < 0 ||
        tracker.lastPositionMs < 0 ||
        positionMs >= tracker.lastPositionMs - 1000;
      const durationMatches =
        tracker.trackDurationMs > 0 &&
        durationMs > 0 &&
        Math.abs(durationMs - tracker.trackDurationMs) < 5000;
      const durationMatchesOrUnknown =
        tracker.trackDurationMs === 0 ||
        durationMs === 0 ||
        Math.abs(durationMs - tracker.trackDurationMs) < 5000;

      const sameMediaId =
        tracker.mediaId !== null &&
        incomingMediaId !== null &&
        tracker.mediaId === incomingMediaId;
      const sameNormalizedTitle =
        tracker.lastRaw !== null &&
        normKeyPart(raw.title).length > 0 &&
        normKeyPart(raw.title) === normKeyPart(tracker.lastRaw.title);
      const prevArtistEmpty = !tracker.lastRaw?.artist.trim();
      const artistsCompatible =
        tracker.lastRaw !== null &&
        (
          normKeyPart(raw.artist) === normKeyPart(tracker.lastRaw.artist) ||
          (prevArtistEmpty && raw.artist.trim().length > 0 && tracker.accumulatedListenMs < 30_000) ||
          (sameMediaId && raw.artist.trim().length > 0)
        );
      const albumsCompatible =
        tracker.lastRaw !== null &&
        (
          !tracker.lastRaw.album.trim() ||
          !raw.album.trim() ||
          normKeyPart(raw.album) === normKeyPart(tracker.lastRaw.album)
        );
      const isSameTitleHydration = sameNormalizedTitle && artistsCompatible && albumsCompatible;

      const needsEarlySplitCheck =
        tracker.lastRaw !== null &&
        !tracker.lastRaw.artist.trim() &&
        raw.artist.trim().length > 0 &&
        tracker.accumulatedListenMs < MIN_LISTEN_TIME_MS;
      let isEarlyTitleSplitHydration = false;
      if (needsEarlySplitCheck) {
        const normNewTitle = normKeyPart(raw.title);
        const normPrevTitle = tracker.lastRaw ? normKeyPart(tracker.lastRaw.title) : '';
        const escapedNewTitle = normNewTitle.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
        isEarlyTitleSplitHydration =
          normNewTitle.length >= 2 &&
          normPrevTitle.length > 0 &&
          new RegExp(`(?:^|[^\\p{L}\\p{N}])${escapedNewTitle}(?:$|[^\\p{L}\\p{N}])`, 'iu').test(normPrevTitle);
      }

      const isPlainYtRefinement =
        isSamePlainYouTubeVideo &&
        (positionWellPastStart || raw.isMetadataRefinement === true) &&
        positionNotReset &&
        (durationMatches || (raw.isMetadataRefinement === true && durationMatchesOrUnknown)) &&
        !tracker.logged;
      const isMetadataHydration =
        !mediaIdChanged &&
        !tracker.logged &&
        positionDidNotReset &&
        durationMatchesOrUnknown &&
        (isSameTitleHydration || isEarlyTitleSplitHydration);

      if (isPlainYtRefinement || isMetadataHydration) {
        // Preserve existing album across transient empty-album flickers
        if (isMetadataHydration && !raw.album.trim() && tracker.lastRaw?.album.trim()) {
          effectiveRaw = { ...raw, album: tracker.lastRaw.album };
          effectiveTrackKey = `${effectiveRaw.title}|${effectiveRaw.artist}|${effectiveRaw.album}`;
        }
        // Metadata update — keep accumulated state, update key, and fall through
        // into normal same-track accrual so no listen time is dropped.
        tracker.currentTrackKey = effectiveTrackKey;
        tracker.detectedSite = site;
        if (incomingMediaId) tracker.mediaId = incomingMediaId;
        if (durationMs > 0 && tracker.trackDurationMs === 0) {
          tracker.trackDurationMs = durationMs;
        }
      } else {
        const prevHadTrack = tracker.currentTrackKey !== null;
        const prevLastPositionMs = tracker.lastPositionMs;
        const prevEligible = tracker.eligible;

        this.accruePendingListenTime(tracker, now);
        const prevEvent = this.finalizeTab(tracker);
        this.startNewSession(tracker, raw, site, trackKey, positionMs, durationMs, now, incomingMediaId);

        // If metadata switched to the next song while <video> was still near the
        // previous song's end, absorb the 1-2s tail and transition transients
        // until <video> actually resets to the new song's start.
        if (
          prevHadTrack &&
          (prevEligible || prevLastPositionMs >= AWAITING_RESET_MIN_PREV_POS_MS) &&
          prevLastPositionMs > REPLAY_POSITION_THRESHOLD_MS &&
          positionMs > REPLAY_POSITION_THRESHOLD_MS &&
          positionMs >= prevLastPositionMs - 2000
        ) {
          tracker.awaitingMediaReset = true;
          tracker.awaitingMediaResetSince = now;
        }

        return prevEvent;
      }
    }

    // Absorb post-track-switch <video> reset transients before accruing listen time
    // or counting pauses/seeks/replays on the new session.
    if (tracker.awaitingMediaReset) {
      if (positionMs >= 0 && positionMs < tracker.lastPositionMs - SKIP_THRESHOLD_MS) {
        tracker.awaitingMediaReset = false;
        tracker.awaitingMediaResetSince = 0;
        tracker.lastPositionMs = positionMs;
        tracker.lastPollTime = now;
        tracker.wasPlaying = effectiveRaw.isPlaying;
        tracker.pausedSince = effectiveRaw.isPlaying ? 0 : now;
        tracker.lastRaw = stripTransientRawFields(effectiveRaw);
        tracker.hasPositionData = true;
        tracker.positionUpdatesCount = 1;
        tracker.trackDurationMs = durationMs;
        tracker._isMuted = isMuted(effectiveRaw);
        tracker.lastVolume = effectiveRaw.volume;
        if (incomingMediaId) tracker.mediaId = incomingMediaId;
        return { type: TrackEventType.StillPlaying };
      }
      if (now - tracker.awaitingMediaResetSince < MEDIA_RESET_WAIT_TIMEOUT_MS) {
        tracker.lastPollTime = now;
        tracker.wasPlaying = effectiveRaw.isPlaying;
        tracker.lastRaw = stripTransientRawFields(effectiveRaw);
        if (incomingMediaId) tracker.mediaId = incomingMediaId;
        return { type: TrackEventType.StillPlaying };
      }
      tracker.awaitingMediaReset = false;
      tracker.awaitingMediaResetSince = 0;
    }

    // Same track, update state
    // Transient NaN position (e.g. <video> emptied during track swap) on a player
    // that normally reports position: ignore without clobbering wasPlaying,
    // lastPollTime, lastPositionMs, or pauseCount.
    if (positionMs < 0 && tracker.hasPositionData) {
      return { type: TrackEventType.StillPlaying };
    }

    const wallDelta = Math.max(now - tracker.lastPollTime, 0);
    const posDelta = positionMs >= 0 && tracker.lastPositionMs >= 0
      ? positionMs - tracker.lastPositionMs
      : 0;
    const effectiveRate = effectiveRaw.playbackRate > 0 ? effectiveRaw.playbackRate : 1.0;

    // Track position updates
    if (positionMs >= 0) {
      tracker.hasPositionData = true;
      tracker.positionUpdatesCount++;
    }

    // Detect replay / position reset / end-of-track wrap-around BEFORE pause detection
    // so track-end resets (including paused/loading frames at pos=0) finalize cleanly
    // without incrementing pauseCount on the ending track.
    const isClassicPositionReset =
      positionMs >= 0 &&
      tracker.lastPositionMs > REPLAY_POSITION_THRESHOLD_MS &&
      positionMs < REPLAY_POSITION_THRESHOLD_MS;

    const isDurationChangedReset =
      tracker.eligible &&
      positionMs >= 0 &&
      tracker.lastPositionMs >= 0 &&
      tracker.trackDurationMs > 0 &&
      durationMs > 0 &&
      Math.abs(durationMs - tracker.trackDurationMs) > 5_000 &&
      positionMs < tracker.lastPositionMs - SKIP_THRESHOLD_MS;

    const expectedAdvance = wallDelta * effectiveRate;
    const wrapAroundNearEnd =
      tracker.trackDurationMs > 0 &&
      tracker.lastPositionMs >= tracker.trackDurationMs - 20_000;
    const isEndOfTrackWrapAround =
      tracker.eligible &&
      tracker.wasPlaying &&
      positionMs >= 0 &&
      tracker.lastPositionMs >= 0 &&
      tracker.trackDurationMs > 0 &&
      (wallDelta <= MAX_WRAP_AROUND_WALL_DELTA_MS || wrapAroundNearEnd) &&
      tracker.lastPositionMs + expectedAdvance >= tracker.trackDurationMs - WRAP_AROUND_END_TOLERANCE_MS &&
      positionMs < tracker.lastPositionMs - SKIP_THRESHOLD_MS &&
      positionMs <= Math.max(WRAP_AROUND_MAX_POS_FLOOR_MS, expectedAdvance + 5_000);

    if (isClassicPositionReset || isDurationChangedReset || isEndOfTrackWrapAround) {
      if (tracker.eligible) {
        // Track boundary — commit the previous session, start clean.
        this.accruePendingListenTime(tracker, now);
        const prevEvent = this.finalizeTab(tracker);
        this.startNewSession(tracker, effectiveRaw, site, effectiveTrackKey, positionMs, durationMs, now, incomingMediaId);
        return prevEvent;
      }
      // Too early to be a real boundary (likely a glitch or instant replay) —
      // just count it and keep accumulating.
      if (isClassicPositionReset && effectiveRaw.isPlaying) {
        tracker.replayCount++;
      }
    }

    // Detect pause: was playing → now not playing
    if (tracker.wasPlaying && !effectiveRaw.isPlaying) {
      tracker.pauseCount++;
      tracker.pausedSince = now;
      tracker.lastStateChangeTime = now;
    }

    // Detect resume: was paused → now playing
    if (!tracker.wasPlaying && effectiveRaw.isPlaying) {
      if (tracker.pausedSince > 0) {
        tracker.totalPauseDurationMs += Math.max(now - tracker.pausedSince, 0);
        tracker.pausedSince = 0;
      }
      tracker.lastStateChangeTime = now;
    }

    // Detect seek: position jumped forward significantly (scaled by playback rate)
    if (positionMs >= 0 && tracker.lastPositionMs >= 0 && posDelta > expectedAdvance + SKIP_THRESHOLD_MS && effectiveRaw.isPlaying) {
      tracker.seekCount++;
    }

    // Detect backward seek (not replay — position went back but not to start)
    if (
      positionMs >= 0 &&
      tracker.lastPositionMs >= 0 &&
      posDelta < -SKIP_THRESHOLD_MS &&
      positionMs >= REPLAY_POSITION_THRESHOLD_MS &&
      effectiveRaw.isPlaying
    ) {
      tracker.seekCount++;
    }

    // Update mute state
    tracker._isMuted = isMuted(effectiveRaw);
    tracker.lastVolume = effectiveRaw.volume;

    // Accumulate listen time only when:
    // 1. Actively playing
    // 2. Not muted
    // 3. Normal playback rate (0.5–2.0)
    const rateOk = effectiveRaw.playbackRate < 0 || (effectiveRaw.playbackRate >= 0.5 && effectiveRaw.playbackRate <= 2.0);
    if (effectiveRaw.isPlaying && !tracker._isMuted && rateOk) {
      let listenIncrement: number;

      if (positionMs >= 0 && tracker.lastPositionMs >= 0) {
        if (posDelta > 0) {
          tracker.hasAdvancingPosition = true;
          tracker.consecutiveStuckPolls = 0;
          listenIncrement = Math.max(Math.min(posDelta, wallDelta), 0);
        } else if (posDelta === 0) {
          if (tracker.hasAdvancingPosition) {
            // Player normally reports advancing position; posDelta === 0 means frozen/stalled.
            listenIncrement = 0;
          } else {
            tracker.consecutiveStuckPolls++;
            if (tracker.consecutiveStuckPolls > 2) {
              listenIncrement = wallDelta > SLEEP_GAP_THRESHOLD_MS
                ? FINALIZE_WALL_CLOCK_GRACE_MS
                : Math.min(wallDelta, MAX_WALL_CLOCK_POLL_INCREMENT_MS);
            } else {
              listenIncrement = 0;
            }
          }
        } else {
          tracker.consecutiveStuckPolls = 0;
          listenIncrement = 0;
        }
      } else if (!tracker.hasPositionData) {
        tracker.consecutiveStuckPolls = 0;
        listenIncrement = wallDelta > SLEEP_GAP_THRESHOLD_MS
          ? FINALIZE_WALL_CLOCK_GRACE_MS
          : Math.min(wallDelta, MAX_WALL_CLOCK_POLL_INCREMENT_MS);
      } else {
        listenIncrement = 0;
      }

      const cappedIncrement = this.applyDurationCap(tracker, listenIncrement);
      tracker.accumulatedListenMs += cappedIncrement;
    }

    // Update state
    tracker.wasPlaying = effectiveRaw.isPlaying;
    if (positionMs >= 0) {
      tracker.lastPositionMs = positionMs;
    }
    tracker.lastPollTime = now;
    tracker.lastRaw = stripTransientRawFields(effectiveRaw);
    if (incomingMediaId) {
      tracker.mediaId = incomingMediaId;
    }

    // Update duration if we get better data
    if (durationMs > 0 && (tracker.trackDurationMs === 0 || Math.abs(durationMs - tracker.trackDurationMs) > 1000)) {
      tracker.trackDurationMs = durationMs;
    }

    // Defer ReadyToLog until the track finishes, tab closes, or playback stops,
    // so final event captures accumulated listen duration rather than early snapshot.
    if (!tracker.eligible && tracker.accumulatedListenMs >= MIN_LISTEN_TIME_MS) {
      tracker.eligible = true;
    }

    return { type: TrackEventType.StillPlaying };
  }

  /** Finalize a tab's session when playback stops or the tab closes. */
  onPlaybackStopped(tabId: number): TrackEvent {
    const tracker = this.getTracker(tabId);
    this.accruePendingListenTime(tracker, Date.now());
    const event = this.finalizeTab(tracker);
    this.trackers.delete(tabId);
    return event;
  }

  /** Finalize every tracked tab, e.g. when the service worker is about to suspend. */
  finalizeAllTabs(): TrackEvent[] {
    const events: TrackEvent[] = [];
    for (const [tabId, tracker] of this.trackers) {
      if (tracker.currentTrackKey !== null) {
        this.accruePendingListenTime(tracker, Date.now());
        const event = this.finalizeTab(tracker);
        if (event.type !== TrackEventType.NoAction) {
          events.push(event);
        }
      }
    }
    return events;
  }

  /**
   * List tab ids of sessions that would be swept, WITHOUT finalizing them.
   * Lets the service worker check tab.audible first so a live playing tab
   * that is merely throttled (Firefox/Zen timer clamping) is not finalized
   * prematurely and double-counted.
   */
  listStaleSessionTabIds(staleAfterMs: number): number[] {
    const now = Date.now();
    const ids: number[] = [];
    for (const [tabId, tracker] of this.trackers) {
      if (tracker.currentTrackKey === null) continue;
      if (!tracker.wasPlaying) continue;
      if (now - tracker.lastPollTime < staleAfterMs) continue;
      ids.push(tabId);
    }
    return ids;
  }

  /**
   * Finalize sessions that went silent while marked as playing.
   *
   * Safety net for environments where track-end signals get lost: service
   * worker hibernation gaps, Firefox/Zen event-page suspension, laptop lid
   * close, or tabs killed without firing unload events. Without this, accrued
   * listen time only commits when the popup happens to be open.
   *
   * Only sessions last observed PLAYING are swept. Paused sessions stay
   * untouched — a paused tab legitimately goes silent (dedup suppresses
   * unchanged state) and its accrued time must survive until resume.
   *
   * `excludeTabIds` skips sessions whose tabs are confirmed still alive
   * (e.g. chrome.tabs reports them as audible), preventing premature
   * finalization of throttled-but-playing tabs.
   *
   * Returns finalized sessions with their tab ids so the caller can clean up
   * now-playing snapshots and queue logged plays.
   */
  sweepStaleSessions(staleAfterMs: number, excludeTabIds?: ReadonlySet<number>): Array<{ tabId: number; event: TrackEvent }> {
    const now = Date.now();
    const results: Array<{ tabId: number; event: TrackEvent }> = [];

    for (const [tabId, tracker] of this.trackers) {
      if (tracker.currentTrackKey === null) continue;
      if (!tracker.wasPlaying) continue;
      if (now - tracker.lastPollTime < staleAfterMs) continue;
      if (excludeTabIds?.has(tabId)) continue;

      const lastObservedAt = tracker.lastPollTime;
      this.accruePendingListenTime(tracker, now);
      const endedAtMs = Math.min(now, lastObservedAt + FINALIZE_WALL_CLOCK_GRACE_MS);
      const event = this.finalizeTab(tracker, endedAtMs);
      this.trackers.delete(tabId);
      results.push({ tabId, event });
    }

    return results;
  }

  /** Live NowPlaying snapshot for the tab in `raw`, shaped for the popup. */
  buildLiveSnapshot(raw: RawMediaState, site: string | null): NowPlaying {
    const tracker = this.getTracker(raw.tabId);
    return this.buildNowPlaying(tracker, raw, site, false);
  }

  buildLiveSnapshotForTab(tabId: number): NowPlaying | null {
    const tracker = this.trackers.get(tabId);
    if (!tracker || !tracker.lastRaw) return null;
    let displayListenMs = tracker.accumulatedListenMs;
    if (
      tracker.wasPlaying &&
      !tracker._isMuted &&
      !tracker.awaitingMediaReset &&
      tracker.lastPollTime > 0
    ) {
      const rate = tracker.lastRaw.playbackRate;
      const rateOk = rate < 0 || (rate >= 0.5 && rate <= 2.0);
      if (rateOk) {
        const now = Date.now();
        let liveElapsed = Math.min(Math.max(now - tracker.lastPollTime, 0), 60_000);
        if (tracker.hasAdvancingPosition && tracker.trackDurationMs > 0 && tracker.lastPositionMs >= 0) {
          const remainingMs = Math.max(tracker.trackDurationMs - tracker.lastPositionMs, 0);
          liveElapsed = Math.min(liveElapsed, remainingMs);
        }
        displayListenMs += this.applyDurationCap(tracker, liveElapsed);
      }
    }
    return this.buildNowPlaying(tracker, tracker.lastRaw, tracker.detectedSite, false, displayListenMs);
  }


  private applyDurationCap(tracker: TabTracker, increment: number): number {
    const newTotal = tracker.accumulatedListenMs + increment;

    if (newTotal > MAX_LISTEN_CAP_MS) {
      return Math.max(MAX_LISTEN_CAP_MS - tracker.accumulatedListenMs, 0);
    }

    if (tracker.trackDurationMs > 0) {
      const multiplier = tracker.hasAdvancingPosition ? MAX_DURATION_MULTIPLIER : WALL_CLOCK_DURATION_MULTIPLIER;
      const maxByDuration = tracker.trackDurationMs * multiplier;
      if (newTotal > maxByDuration) {
        return Math.max(maxByDuration - tracker.accumulatedListenMs, 0);
      }
    }

    return increment;
  }

  private accruePendingListenTime(tracker: TabTracker, now: number): void {
    if (!tracker.currentTrackKey || !tracker.lastRaw || tracker.logged) return;
    if (!tracker.wasPlaying || tracker._isMuted) return;

    const rate = tracker.lastRaw.playbackRate;
    const rateOk = rate < 0 || (rate >= 0.5 && rate <= 2.0);
    if (!rateOk) return;

    const wallDelta = Math.max(now - tracker.lastPollTime, 0);
    let pendingMs = Math.min(wallDelta, FINALIZE_WALL_CLOCK_GRACE_MS);
    if (tracker.hasAdvancingPosition && tracker.trackDurationMs > 0 && tracker.lastPositionMs >= 0) {
      const remainingMs = Math.max(tracker.trackDurationMs - tracker.lastPositionMs, 0);
      pendingMs = Math.min(pendingMs, remainingMs + 1_000);
    }
    if (pendingMs <= 0) return;

    tracker.accumulatedListenMs += this.applyDurationCap(tracker, pendingMs);
    tracker.lastPollTime = now;
  }

  /**
   * Reset a tab tracker to a fresh session for a (new) track. Used both for
   * real track changes and for replays (position reset to ~0 while playing),
   * so every counter — including pause/position-update anomaly fields — starts
   * clean instead of leaking across tracks.
   */
  private startNewSession(
    tracker: TabTracker,
    raw: RawMediaState,
    site: string | null,
    trackKey: string,
    positionMs: number,
    durationMs: number,
    now: number,
    mediaId: string | null,
  ): void {
    tracker.currentTrackKey = trackKey;
    tracker.accumulatedListenMs = 0;
    tracker.lastPositionMs = positionMs;
    tracker.lastPollTime = now;
    tracker.logged = false;
    tracker.replayCount = 0;
    tracker.trackDurationMs = durationMs;
    tracker.detectedSite = site;
    tracker._isMuted = isMuted(raw);
    tracker.pauseCount = 0;
    tracker.seekCount = 0;
    tracker.wasPlaying = raw.isPlaying;
    tracker._sessionId = generateSessionId();
    tracker.lastVolume = raw.volume;
    tracker.hasPositionData = positionMs >= 0;
    tracker.lastRaw = stripTransientRawFields(raw);
    tracker.consecutiveStuckPolls = 0;
    tracker.eligible = false;
    tracker.totalPauseDurationMs = 0;
    tracker.positionUpdatesCount = positionMs >= 0 ? 1 : 0;
    tracker.lastStateChangeTime = 0;
    tracker.pausedSince = raw.isPlaying ? 0 : now;
    tracker.hasAdvancingPosition = false;
    tracker.startedAt = now;
    tracker.mediaId = mediaId;
    tracker.awaitingMediaReset = false;
    tracker.awaitingMediaResetSince = 0;
  }

  private computeCompletionPercentage(tracker: TabTracker, listenMs = tracker.accumulatedListenMs): number {
    if (tracker.trackDurationMs > 0) {
      const pct = (listenMs / tracker.trackDurationMs) * 100;
      return Math.min(Math.max(pct, 0), 100);
    }
    return listenMs >= MIN_LISTEN_TIME_MS ? 90 : 0;
  }

  private isTrackSkipped(tracker: TabTracker): boolean {
    if (tracker.trackDurationMs > 0) {
      return tracker.accumulatedListenMs < tracker.trackDurationMs * SKIP_FRACTION;
    }
    return false;
  }

  /**
   * Detect anomalies in the tracking data.
   * Returns a list of anomaly descriptions.
   */
  private detectAnomalies(tracker: TabTracker): string[] {
    const anomalies: string[] = [];
    const duration = tracker.accumulatedListenMs;

    // Anomaly 1: Very high pause count relative to duration
    if (tracker.pauseCount > 0 && duration > 0) {
      const avgTimeBetweenPauses = duration / tracker.pauseCount;
      if (avgTimeBetweenPauses < 5000) { // Pause every 5 seconds
        anomalies.push(`High pause frequency: ${tracker.pauseCount} pauses in ${duration}ms`);
      }
    }

    // Anomaly 2: Pause duration exceeds play duration significantly
    if (tracker.totalPauseDurationMs > duration * 5) {
      anomalies.push(`Pause time (${tracker.totalPauseDurationMs}ms) >> play time (${duration}ms)`);
    }

    // Anomaly 3: Many seeks in short time
    if (tracker.seekCount > 10 && duration < 60000) {
      anomalies.push(`Excessive seeking: ${tracker.seekCount} seeks in ${duration}ms`);
    }

    // Anomaly 4: Very few position updates for long duration
    if (duration > 60000 && tracker.positionUpdatesCount < 10) {
      anomalies.push(`Few position updates: ${tracker.positionUpdatesCount} updates for ${duration}ms`);
    }

    // Anomaly 5: Duration far exceeds estimated
    if (tracker.trackDurationMs > 0 && duration > tracker.trackDurationMs * 2) {
      anomalies.push(`Duration ${duration}ms is 2x+ estimated ${tracker.trackDurationMs}ms`);
    }

    return anomalies;
  }

  private buildNowPlaying(
    tracker: TabTracker,
    raw: RawMediaState,
    site: string | null,
    computeAnomalies: boolean,
    displayListenMs = tracker.accumulatedListenMs,
  ): NowPlaying {
    return {
      title: raw.title,
      artist: raw.artist,
      album: raw.album,
      durationMs: tracker.trackDurationMs,
      sourceApp: `Browser Extension`,
      isPlaying: raw.isPlaying,
      listenedMs: displayListenMs,
      site: site ?? tracker.detectedSite,
      skipped: this.isTrackSkipped(tracker),
      replayCount: tracker.replayCount,
      isMuted: tracker._isMuted,
      completionPercentage: this.computeCompletionPercentage(tracker, displayListenMs),
      pauseCount: tracker.pauseCount,
      seekCount: tracker.seekCount,
      contentType: 'MUSIC',
      sessionId: tracker._sessionId,
      volumeLevel: tracker.lastVolume,
      anomalies: computeAnomalies ? this.detectAnomalies(tracker) : [],
      totalPauseDurationMs: tracker.totalPauseDurationMs,
      positionUpdatesCount: tracker.positionUpdatesCount,
    };
  }

  private finalizeTab(tracker: TabTracker, endedAtMs?: number): TrackEvent {
    if (
      tracker.currentTrackKey !== null &&
      !tracker.logged &&
      tracker.accumulatedListenMs >= MIN_PLAY_DURATION_MS
    ) {
      const skipped = this.isTrackSkipped(tracker);
      const completion = this.computeCompletionPercentage(tracker);

      // Qualification: must meet minimum listen time AND the half-play threshold.
      // When duration is known, the user must have listened to at least 50% of
      // the track. When duration is unknown, the listen-time minimum is used.
      const meetsMinListen = tracker.accumulatedListenMs >= MIN_LISTEN_TIME_MS;
      const meetsMinCompletion = tracker.trackDurationMs <= 0 ||
        (tracker.accumulatedListenMs / tracker.trackDurationMs) >= MIN_COMPLETION_FRACTION;

      if (meetsMinListen && meetsMinCompletion && tracker.lastRaw) {
        tracker.logged = true;
        return {
          type: TrackEventType.ReadyToLog,
          nowPlaying: this.buildNowPlaying(tracker, tracker.lastRaw, tracker.detectedSite, true),
          ...(endedAtMs !== undefined ? { endedAtMs } : {}),
        };
      }

      return {
        type: TrackEventType.TrackEnded,
        listenedMs: tracker.accumulatedListenMs,
        skipped,
        replayCount: tracker.replayCount,
        completionPercentage: completion,
        pauseCount: tracker.pauseCount,
        seekCount: tracker.seekCount,
        sessionId: tracker._sessionId,
      };
    }
    return { type: TrackEventType.NoAction };
  }
}
