// Smoke test for popup site-theme resolution and icon/CSS coverage.
import * as esbuild from 'esbuild';
import { mkdtempSync, readFileSync } from 'fs';
import { tmpdir } from 'os';
import { join } from 'path';
import { pathToFileURL } from 'url';

const dir = mkdtempSync(join(tmpdir(), 'tempo-site-theme-'));
const themeOut = join(dir, 'site-theme.mjs');
const detectOut = join(dir, 'site-detect.mjs');

await esbuild.build({
  entryPoints: ['src/popup/site-theme.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: themeOut,
  logLevel: 'silent',
});

await esbuild.build({
  entryPoints: ['src/background/site-detect.ts'],
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node18',
  outfile: detectOut,
  logLevel: 'silent',
});

const { SITE_THEME_KEYS, resolveSiteThemeKey, getSiteSymbolId } = await import(pathToFileURL(themeOut).href);
const { extractSite, getSourceApp } = await import(pathToFileURL(detectOut).href);

let pass = 0;
let fail = 0;
function check(name, cond, detail = '') {
  if (cond) {
    pass++;
    console.log(`  ✓ ${name}`);
  } else {
    fail++;
    console.log(`  ✗ ${name}${detail ? ' — ' + detail : ''}`);
  }
}

console.log('\n[1] Site detection -> theme key mapping');
{
  const expectedByUrl = [
    ['https://music.youtube.com/watch?v=abc', 'youtube-music'],
    ['https://www.youtube.com/watch?v=abc', 'youtube'],
    ['https://youtu.be/abc', 'youtube'],
    ['https://open.spotify.com/track/123', 'spotify'],
    ['https://soundcloud.com/artist/track', 'soundcloud'],
    ['https://listen.tidal.com/track/123', 'tidal'],
    ['https://music.apple.com/us/album/x', 'apple-music'],
    ['https://classical.music.apple.com/us/album/x', 'apple-music'],
    ['https://music.amazon.in/albums/123', 'amazon-music'],
    ['https://www.deezer.com/track/123', 'deezer'],
    ['https://www.pandora.com/station/123', 'pandora'],
    ['https://artist.bandcamp.com/track/song', 'bandcamp'],
    ['https://www.last.fm/music/artist', 'last-fm'],
    ['https://www.jiosaavn.com/song/x', 'jiosaavn'],
    ['https://gaana.com/song/x', 'gaana'],
    ['https://www.wynk.in/music/song/x', 'wynk'],
    ['https://audiomack.com/artist/song/x', 'audiomack'],
    ['https://play.napster.com/track/x', 'napster'],
    ['https://play.qobuz.com/album/x', 'qobuz'],
    ['https://www.mixcloud.com/dj/mix/', 'mixcloud'],
  ];

  for (const [url, expectedKey] of expectedByUrl) {
    const site = extractSite(url);
    const sourceApp = getSourceApp(url);
    const keyFromSite = resolveSiteThemeKey(site, sourceApp);
    const keyFromSourceOnly = resolveSiteThemeKey(null, sourceApp);
    check(`${url} -> ${expectedKey} (site)`, keyFromSite === expectedKey, `got "${keyFromSite}" (site="${site}")`);
    check(`${url} -> ${expectedKey} (sourceApp fallback)`, keyFromSourceOnly === expectedKey, `got "${keyFromSourceOnly}" (sourceApp="${sourceApp}")`);
  }

  check('unknown site falls back to default', resolveSiteThemeKey('example.com', 'Web Browser') === 'default');
  check('empty fields fall back to default', resolveSiteThemeKey('', '') === 'default');
  check('null fields fall back to default', resolveSiteThemeKey(null, null) === 'default');
  check('substring guard: pineapple.com does not match apple-music', resolveSiteThemeKey('pineapple.com', 'Web Browser') === 'default');
  check('substring guard: amazon.com non-music does not match amazon-music', resolveSiteThemeKey('www.amazon.com', 'Web Browser') === 'default');
}

console.log('\n[2] SVG sprite symbols and CSS theme coverage');
{
  const html = readFileSync('src/popup/popup.html', 'utf8');
  const css = readFileSync('src/popup/popup.css', 'utf8');

  for (const key of SITE_THEME_KEYS) {
    const symbolId = getSiteSymbolId(key).slice(1);
    const symbolPattern = new RegExp(`<symbol\\s+id="${symbolId}"\\s+viewBox="[^"]+"`);
    check(`popup.html defines <symbol id="${symbolId}"> with viewBox`, symbolPattern.test(html));
    const cssPattern = new RegExp(`\\.np-card\\.src-${key}\\b`);
    check(`popup.css defines .np-card.src-${key}`, cssPattern.test(css));
  }
}

console.log(`\nResults: ${pass} passed, ${fail} failed\n`);
if (fail > 0) process.exit(1);
