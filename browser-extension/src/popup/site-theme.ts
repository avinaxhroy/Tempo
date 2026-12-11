/**
 * Canonical streaming-site theme keys and icon symbol lookup for the popup's
 * Now Playing vinyl disc and card accent styling.
 */

export const SITE_THEME_KEYS = [
  'youtube-music',
  'youtube',
  'spotify',
  'soundcloud',
  'tidal',
  'apple-music',
  'amazon-music',
  'deezer',
  'pandora',
  'bandcamp',
  'last-fm',
  'jiosaavn',
  'gaana',
  'wynk',
  'audiomack',
  'napster',
  'qobuz',
  'mixcloud',
  'default',
] as const;

export type SiteThemeKey = (typeof SITE_THEME_KEYS)[number];

interface SiteThemeRule {
  readonly key: Exclude<SiteThemeKey, 'default'>;
  readonly patterns: readonly string[];
}

// Ordered intentionally: 'youtube music' / 'music.youtube' must precede 'youtube'.
const SITE_THEME_RULES: readonly SiteThemeRule[] = [
  { key: 'youtube-music', patterns: ['youtube music', 'music.youtube'] },
  { key: 'youtube', patterns: ['youtube', 'youtu.be'] },
  { key: 'spotify', patterns: ['spotify'] },
  { key: 'soundcloud', patterns: ['soundcloud'] },
  { key: 'tidal', patterns: ['tidal'] },
  { key: 'apple-music', patterns: ['apple music', 'music.apple'] },
  { key: 'amazon-music', patterns: ['amazon music', 'music.amazon'] },
  { key: 'deezer', patterns: ['deezer'] },
  { key: 'pandora', patterns: ['pandora'] },
  { key: 'bandcamp', patterns: ['bandcamp'] },
  { key: 'last-fm', patterns: ['last.fm', 'lastfm'] },
  { key: 'jiosaavn', patterns: ['jiosaavn', 'saavn'] },
  { key: 'gaana', patterns: ['gaana'] },
  { key: 'wynk', patterns: ['wynk'] },
  { key: 'audiomack', patterns: ['audiomack'] },
  { key: 'napster', patterns: ['napster'] },
  { key: 'qobuz', patterns: ['qobuz'] },
  { key: 'mixcloud', patterns: ['mixcloud'] },
];

function matchSiteTheme(raw: string): SiteThemeKey | null {
  const normalized = raw.toLowerCase().trim();
  if (!normalized) return null;
  for (const rule of SITE_THEME_RULES) {
    if (rule.patterns.some((pattern) => normalized.includes(pattern))) {
      return rule.key;
    }
  }
  return null;
}

/**
 * Resolve a playback `site` and fallback `sourceApp` label into a canonical
 * site theme key used for `.np-card.src-<key>` and `#site-icon-<key>`.
 */
export function resolveSiteThemeKey(
  site?: string | null,
  sourceApp?: string | null,
): SiteThemeKey {
  if (site) {
    const matched = matchSiteTheme(site);
    if (matched) return matched;
  }
  if (sourceApp) {
    const matched = matchSiteTheme(sourceApp);
    if (matched) return matched;
  }
  return 'default';
}

/** Return the local SVG `<symbol>` fragment href for a site theme key. */
export function getSiteSymbolId(siteKey: SiteThemeKey): string {
  return `#site-icon-${siteKey}`;
}
