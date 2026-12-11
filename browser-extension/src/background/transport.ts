/**
 * Pluggable SyncTransport boundary for Tempo Stats.
 *
 * Today Tempo Stats ships with LanSyncTransport (free, local Wi-Fi / Hotspot /
 * USB Tethering / Wired LAN). Tempo Premium Cloud Mode can plug a CloudSyncTransport
 * into this exact boundary later without altering PlaybackTracker or IndexedDB storage.
 */

import { syncToPhone, type SyncOptions } from './sync';

export interface SyncTransport {
  readonly id: 'lan' | 'cloud';
  sync(options?: SyncOptions): Promise<number>;
}

export const LanSyncTransport: SyncTransport = {
  id: 'lan',
  sync(options?: SyncOptions): Promise<number> {
    return syncToPhone(options);
  },
};

export function getActiveTransport(): SyncTransport {
  return LanSyncTransport;
}
