import qrcodegen from 'qrcode-generator';

/**
 * Encode `text` as an SVG QR-code data-URL. The drawing snaps to whole module cells, so the
 * result can be slightly smaller than the requested `size` px.
 */
export function generateQrDataUrl(text: string, size = 200): string {
  const svg = buildSvg(text, size);
  return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
}

function buildSvg(text: string, size: number): string {
  // typeNumber 0 = auto-pick smallest version; ECC L keeps modules larger for faster camera lock
  const qr = qrcodegen(0, 'L');
  qr.addData(text);
  qr.make();

  const count  = qr.getModuleCount();
  const margin = 4; // quiet-zone cells
  const total  = count + margin * 2;
  const cellPx = Math.max(1, Math.floor(size / total));
  const dim    = total * cellPx;

  // Merge contiguous dark horizontal runs per row into one <path> instead of ~600 <rect>s.
  const pathParts: string[] = [];
  for (let r = 0; r < count; r++) {
    const y = (r + margin) * cellPx;
    let c = 0;
    while (c < count) {
      if (!qr.isDark(r, c)) {
        c++;
        continue;
      }
      const start = c;
      while (c < count && qr.isDark(r, c)) {
        c++;
      }
      const x = (start + margin) * cellPx;
      const runW = (c - start) * cellPx;
      pathParts.push(`M${x} ${y}h${runW}v${cellPx}h-${runW}z`);
    }
  }

  return (
    `<svg xmlns="http://www.w3.org/2000/svg" version="1.1" ` +
    `viewBox="0 0 ${dim} ${dim}" width="${dim}" height="${dim}" ` +
    `shape-rendering="crispEdges">` +
    `<rect width="100%" height="100%" fill="#FFFFFF"/>` +
    `<path fill="#000000" d="${pathParts.join('')}"/>` +
    `</svg>`
  );
}
