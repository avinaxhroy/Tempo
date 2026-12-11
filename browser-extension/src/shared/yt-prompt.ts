/**
 * Shared logic for the YouTube channel opt-in prompt (pure — no chrome APIs).
 *
 * The service worker owns the snooze store (24h "Not now" dismissal). Both
 * prompt surfaces — the in-page card on youtube.com and the card inside the
 * extension popup — are thin clients over the same state, so their behavior
 * stays consistent. This module carries the pure pieces so they can be
 * smoke-tested in node (see smoke-yt-prompt.mjs).
 */

/** chrome.storage.local key for the dismissal records (channelKey → timestamp). */
export const DISMISSED_CHANNELS_KEY = 'tempo_dismissed_youtube_channels';

/** How long a "Not now" dismissal suppresses the prompt for a channel. */
export const DISMISS_TTL_MS = 24 * 60 * 60 * 1000;

/** Hard cap on stored dismissal records; oldest are dropped first. */
export const MAX_DISMISSED_CHANNELS = 500;

/**
 * Canonical comparison key for a channel name. Stored settings entries keep
 * their display casing, but every allow/block/dismiss/suggestion comparison
 * must go through this so whitespace and case differences can't split one
 * logical channel into two entries.
 */
export function normalizeChannelKey(channel: unknown): string {
  if (typeof channel !== 'string') return '';
  return channel.replace(/\s+/g, ' ').trim().toLowerCase();
}

export interface PrunedDismissals {
  records: Record<string, number>;
  changed: boolean;
}

/**
 * Validate, expire and cap a raw dismissal-records object read from storage.
 * `changed` reports whether the input needed cleaning (so callers know a
 * write-back is worthwhile). Non-object input is treated as empty; `undefined`
 * (key never written) reports `changed: false` to avoid a pointless write.
 */
export function pruneDismissedRecords(raw: unknown, now: number = Date.now()): PrunedDismissals {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return { records: {}, changed: raw !== undefined };
  }
  const entries: Array<[string, number]> = [];
  let rawCount = 0;
  for (const [channel, dismissedAt] of Object.entries(raw as Record<string, unknown>)) {
    rawCount++;
    if (typeof dismissedAt === 'number' && Number.isFinite(dismissedAt) && now - dismissedAt < DISMISS_TTL_MS) {
      entries.push([channel, dismissedAt]);
    }
  }
  let changed = entries.length !== rawCount;
  if (entries.length > MAX_DISMISSED_CHANNELS) {
    entries.sort((a, b) => b[1] - a[1]);
    entries.length = MAX_DISMISSED_CHANNELS;
    changed = true;
  }
  return { records: Object.fromEntries(entries), changed };
}

/** What the in-page prompt should do in response to a tracking response. */
export type YoutubePromptAction =
  | { type: 'show'; channelKey: string }
  | { type: 'hide' }
  | { type: 'keep' };

export interface YoutubePromptDecisionInput {
  /** Raw response object returned by the service worker (may be null on failure). */
  response: unknown;
  /** Normalized key of the channel the prompt currently shows, '' when hidden. */
  visibleChannelKey: string;
  /** Channels the user explicitly dismissed this tab session. */
  sessionDismissed: ReadonlySet<string>;
  /** Channels auto-hidden after timeout this tab session. */
  sessionAutoHidden: ReadonlySet<string>;
}

/**
 * Flicker-resistant decision for the in-page prompt. The prompt is sticky: it
 * stays up across pauses, ad breaks and transient messaging failures, and only
 * hides on positive signals (tracked, blocked, snoozed) or explicit user
 * interaction — never because a response is missing or uninteresting.
 */
export function decideYoutubePromptAction(input: YoutubePromptDecisionInput): YoutubePromptAction {
  const resp = input.response as Record<string, unknown> | null;
  if (!resp || typeof resp !== 'object') return { type: 'keep' };

  if (resp.tracked === true) return { type: 'hide' };
  if (resp.reason === 'youtube_channel_blocked' || resp.reason === 'youtube_channel_snoozed') {
    return { type: 'hide' };
  }

  if (resp.reason === 'youtube_channel_not_allowed' && typeof resp.channel === 'string') {
    const key = normalizeChannelKey(resp.channel);
    if (!key) return { type: 'keep' };
    if (input.sessionDismissed.has(key) || input.sessionAutoHidden.has(key)) return { type: 'keep' };
    if (input.visibleChannelKey === key) return { type: 'keep' };
    return { type: 'show', channelKey: key };
  }

  return { type: 'keep' };
}
