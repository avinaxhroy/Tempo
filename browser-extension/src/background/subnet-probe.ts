/**
 * Zero-battery background local subnet detection for Chrome & Firefox.
 *
 * - Never polls on a timer. Runs only when an active connection drops or when
 *   a network switch happens and recovery is needed.
 * - Firefox (or any DOM-capable worker): calls local-only WebRTC directly.
 * - Chrome MV3 service worker: spins up an ephemeral offscreen document for
 *   ~250ms, collects private/CGNAT local IPs via `iceServers: []`, and closes
 *   the document immediately in `finally`.
 */

import { probeLocalIpsViaWebRTC } from '../shared/local-ip-probe';
import { sanitizeLocalIpHints } from './discovery';

const CACHE_TTL_MS = 10_000;
const OFFSCREEN_PATH = 'offscreen/ip-probe.html';

let cachedIps: string[] = [];
let cachedAt = 0;
let inFlightProbe: Promise<string[]> | null = null;

interface OffscreenApi {
  createDocument(opts: { url: string; reasons: string[]; justification: string }): Promise<void>;
  closeDocument(): Promise<void>;
}

export function resetBackgroundLocalIpsCache(): void {
  cachedIps = [];
  cachedAt = 0;
}

async function hasExistingOffscreenDoc(): Promise<boolean> {
  try {
    const rt = chrome?.runtime as unknown as {
      getContexts?: (filter: { contextTypes: string[]; documentUrls?: string[] }) => Promise<unknown[]>;
      getURL?: (path: string) => string;
    };
    if (typeof rt?.getContexts === 'function' && typeof rt?.getURL === 'function') {
      const url = rt.getURL(OFFSCREEN_PATH);
      const contexts = await rt.getContexts({ contextTypes: ['OFFSCREEN_DOCUMENT'], documentUrls: [url] });
      return Array.isArray(contexts) && contexts.length > 0;
    }
  } catch { /* ignore */ }
  return false;
}

async function probeViaChromeOffscreen(timeoutMs: number): Promise<string[]> {
  const offscreen = (chrome as unknown as { offscreen?: OffscreenApi })?.offscreen;
  if (!offscreen || typeof offscreen.createDocument !== 'function') {
    return [];
  }

  let createdHere = false;
  try {
    const alreadyOpen = await hasExistingOffscreenDoc();
    if (!alreadyOpen) {
      try {
        await offscreen.createDocument({
          url: OFFSCREEN_PATH,
          reasons: ['WEB_RTC'],
          justification: 'Detect local LAN or hotspot subnet to reconnect paired Tempo phone without external servers',
        });
        createdHere = true;
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        if (!msg.toLowerCase().includes('single offscreen') && !msg.toLowerCase().includes('already exists')) {
          return [];
        }
      }
    }

    const askOffscreen = async (): Promise<unknown> =>
      chrome.runtime.sendMessage({
        target: 'offscreen',
        type: 'OFFSCREEN_GET_LOCAL_IPS',
        timeoutMs: Math.min(timeoutMs, 700),
      });

    let timer: ReturnType<typeof setTimeout> | null = null;
    try {
      const response = await Promise.race([
        askOffscreen().catch(async () => {
          // One tiny retry if the newly created offscreen listener is still initializing.
          await new Promise((r) => setTimeout(r, 50));
          return askOffscreen();
        }),
        new Promise<null>((resolve) => {
          timer = setTimeout(() => resolve(null), timeoutMs + 800);
        }),
      ]);
      const rawIps = (response as { ips?: unknown } | null)?.ips;
      return sanitizeLocalIpHints(rawIps);
    } finally {
      if (timer !== null) clearTimeout(timer);
    }
  } catch {
    return [];
  } finally {
    if (createdHere || (await hasExistingOffscreenDoc())) {
      try {
        await offscreen.closeDocument();
      } catch { /* ignore if already closed */ }
    }
  }
}

export async function getBackgroundLocalIps(options?: {
  forceRefresh?: boolean;
  timeoutMs?: number;
}): Promise<string[]> {
  const force = options?.forceRefresh === true;
  const timeoutMs = options?.timeoutMs ?? 800;

  if (!force && cachedIps.length > 0 && Date.now() - cachedAt < CACHE_TTL_MS) {
    return [...cachedIps];
  }

  if (inFlightProbe) {
    return inFlightProbe;
  }

  inFlightProbe = (async () => {
    try {
      let ips: string[] = [];
      if (typeof RTCPeerConnection !== 'undefined') {
        ips = sanitizeLocalIpHints(await probeLocalIpsViaWebRTC(timeoutMs));
      } else {
        ips = await probeViaChromeOffscreen(timeoutMs);
      }
      if (ips.length > 0) {
        cachedIps = ips;
        cachedAt = Date.now();
      }
      return ips;
    } catch {
      return [];
    } finally {
      inFlightProbe = null;
    }
  })();

  return inFlightProbe;
}
