/**
 * Local-only WebRTC ICE candidate probe to discover the machine's active LAN /
 * Hotspot / USB-tethering IPv4 addresses without STUN or external servers.
 */

export function isLocalRoutableIpv4(addr: string): boolean {
  const parts = addr.split('.');
  if (parts.length !== 4) return false;
  const nums = new Array<number>(4);
  for (let i = 0; i < 4; i++) {
    if (!/^\d{1,3}$/.test(parts[i])) return false;
    const n = Number(parts[i]);
    if (!Number.isInteger(n) || n < 0 || n > 255) return false;
    nums[i] = n;
  }
  return (
    nums[0] === 10 ||
    (nums[0] === 172 && nums[1] >= 16 && nums[1] <= 31) ||
    (nums[0] === 192 && nums[1] === 168) ||
    (nums[0] === 100 && nums[1] >= 64 && nums[1] <= 127)
  );
}

export async function probeLocalIpsViaWebRTC(timeoutMs = 800): Promise<string[]> {
  if (typeof RTCPeerConnection === 'undefined') {
    return [];
  }

  return new Promise((resolve) => {
    const ips = new Set<string>();
    let settled = false;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let pc: RTCPeerConnection | null = null;

    const finish = () => {
      if (settled) return;
      settled = true;
      if (timer !== null) {
        clearTimeout(timer);
        timer = null;
      }
      try {
        pc?.close();
      } catch { /* ignore */ }
      resolve([...ips]);
    };

    try {
      pc = new RTCPeerConnection({ iceServers: [] });
      timer = setTimeout(finish, timeoutMs);

      pc.createDataChannel('');
      pc.createOffer()
        .then((offer) => pc?.setLocalDescription(offer))
        .catch(() => finish());

      pc.onicecandidate = ({ candidate }) => {
        if (!candidate) {
          finish();
          return;
        }
        const m = /(?:^|\s)(\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3})(?:\s|$)/.exec(candidate.candidate);
        if (!m) return;
        const addr = m[1];
        if (isLocalRoutableIpv4(addr)) {
          ips.add(addr);
        }
      };
    } catch {
      finish();
    }
  });
}
