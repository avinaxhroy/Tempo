/**
 * Ephemeral Chrome MV3 offscreen document entrypoint for reading local LAN /
 * Hotspot IPv4 hints via local-only WebRTC (`iceServers: []`). Created on demand
 * by `subnet-probe.ts` and closed immediately after responding.
 */

import { probeLocalIpsViaWebRTC } from '../shared/local-ip-probe';

chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  if (message?.target !== 'offscreen' || message?.type !== 'OFFSCREEN_GET_LOCAL_IPS') {
    return false;
  }

  const timeoutMs =
    typeof message?.timeoutMs === 'number' && Number.isFinite(message.timeoutMs)
      ? Math.max(200, Math.min(2000, message.timeoutMs))
      : 700;

  void probeLocalIpsViaWebRTC(timeoutMs)
    .then((ips) => sendResponse({ ips }))
    .catch(() => sendResponse({ ips: [] }));

  return true;
});
