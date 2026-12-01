// Pixel Blast — a port of ReactBits "Pixel Blast".
//
// Multi-directional roaming clouds, domain-warped turbulence, and staggered
// wide-travelling organic blast waves over an 8×8 Bayer dithered soft-square
// pixel grid. All motion uses smooth periodic orbits and wrapped blast ages so
// the full 15s loop has zero crossfade ghosting and zero seam at uLoop.

uniform float4 uBg;
uniform float4 uPrimary;
uniform float4 uSecondary;
uniform float4 uCrest;
uniform float uTime;
uniform float uResX;
uniform float uResY;
uniform float uLoop;

// Dave Hoskins polynomial hash — avoids sin() banding in mediump on mobile GPUs.
float hash21(float2 p) {
  p = fract(p * float2(234.34, 435.345));
  p += dot(p, p + 34.23);
  return fract(p.x * p.y);
}

float vnoise(float2 p) {
  float2 ip = floor(p);
  float2 fp = fract(p);
  float2 w = fp * fp * fp * (fp * (fp * 6.0 - 15.0) + 10.0);
  float n00 = hash21(ip);
  float n10 = hash21(ip + float2(1.0, 0.0));
  float n01 = hash21(ip + float2(0.0, 1.0));
  float n11 = hash21(ip + float2(1.0, 1.0));
  float x0 = mix(n00, n10, w.x);
  float x1 = mix(n01, n11, w.x);
  return mix(x0, x1, w.y) * 2.0 - 1.0;
}

// Rotated-octave fbm so successive octaves never align to the screen axes.
float fbm3(float2 p) {
  float sum = 0.0;
  float amp = 0.55;
  for (int i = 0; i < 3; i++) {
    sum += amp * vnoise(p);
    p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 1.92 + float2(13.7, 7.3);
    amp *= 0.55;
  }
  return sum;
}

float fbm4(float2 p) {
  float sum = 0.0;
  float amp = 0.52;
  for (int i = 0; i < 4; i++) {
    sum += amp * vnoise(p);
    p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 1.92 + float2(13.7, 7.3);
    amp *= 0.54;
  }
  return sum;
}

float roamingMass(float2 wsn, float2 center, float radius) {
  float2 d = wsn - center;
  return exp(-dot(d, d) / (radius * radius));
}

float blastWave(float2 sn, float2 origin, float startOffset, float loopLen, float jitter) {
  float age = mod(uTime - startOffset, loopLen);
  if (age >= 7.4) return 0.0;
  float env = smoothstep(0.0, 0.65, age) * exp(-age * 0.34) * smoothstep(7.4, 4.6, age);
  float waveR = 0.14 * age;
  float r = length(sn - origin) + jitter;
  float thickness = 0.08 + 0.018 * age;
  float dr = (r - waveR) / thickness;
  return exp(-(dr * dr)) * env;
}

float bayer2(float x, float y) {
  return mod(floor(x) * 0.5 + floor(y) * floor(y) * 0.75, 1.0);
}

float bayer8(float x, float y) {
  return (bayer2(x * 0.25, y * 0.25) * 0.25 + bayer2(x * 0.5, y * 0.5)) * 0.25 +
      bayer2(x, y);
}

half4 main(float2 fragCoord) {
  float2 res = float2(uResX, uResY);
  // pixelSize 3 CSS px on a 360dp card: 120 distinct pixels across the card and
  // 15 cells, exactly the reference's proportion.
  float px = res.x / 120.0;
  float2 centered = fragCoord - 0.5 * res;

  float loopLen = max(uLoop, 1.0);
  float lt = mod(uTime, loopLen) * 6.2831853 / loopLen;
  float2 sn = centered / res.y;

  // Multi-directional long-distance domain-warped turbulence (loop-periodic).
  float2 orb1 = float2(cos(lt), sin(lt)) * 1.35;
  float2 orb2 = float2(cos(-lt + 1.3), sin(-lt + 1.3)) * 1.05;
  float2 orb3 = float2(cos(lt + 2.7), sin(lt + 2.7)) * 0.75;
  float2 p = sn * 2.6;
  float2 warp = float2(
      fbm3(p * 1.15 + orb1 + float2(4.1, 1.7)),
      fbm3(p * 1.15 + orb2 + float2(9.3, 6.2)));
  float2 q = p + warp * 1.05;
  float nA = fbm4(q * 1.15 + orb2 * 0.85);
  float nB = fbm3(float2(0.6 * q.x - 0.8 * q.y, 0.8 * q.x + 0.6 * q.y) * 1.55 + orb3 + float2(2.4, 8.1));
  float turb = nA * 0.65 + nB * 0.35;

  // Four full-canvas roaming organic pixel masses evaluated in warped space.
  float2 wsn = sn + warp * 0.16;
  float2 c0 = float2(
      0.35 * sin(lt + 0.4) + 0.08 * cos(2.0 * lt + 1.9),
      0.50 * cos(lt + 0.3) + 0.11 * sin(2.0 * lt + 0.8));
  float2 c1 = float2(
      0.34 * cos(lt + 1.6) + 0.08 * sin(2.0 * lt + 0.5),
      0.50 * sin(lt + 3.0) + 0.10 * cos(2.0 * lt + 0.2));
  float2 c2 = float2(
      0.34 * cos(lt + 5.2) + 0.08 * sin(2.0 * lt + 2.9),
      0.48 * sin(lt - 0.2) + 0.10 * cos(2.0 * lt + 3.7));
  float2 c3 = float2(
      0.35 * sin(lt + 2.5) + 0.09 * cos(2.0 * lt + 4.9),
      0.50 * cos(lt + 1.8) + 0.11 * sin(2.0 * lt + 5.1));

  float r0 = 0.26 + 0.05 * sin(lt + 0.9);
  float r1 = 0.25 + 0.05 * cos(lt + 2.1);
  float r2 = 0.27 + 0.05 * sin(lt + 4.0);
  float r3 = 0.23 + 0.05 * cos(lt + 1.2);

  float masses =
      roamingMass(wsn, c0, r0) * 0.72 +
      roamingMass(wsn, c1, r1) * 0.68 +
      roamingMass(wsn, c2, r2) * 0.70 +
      roamingMass(wsn, c3, r3) * 0.62;

  // Two unhurried wide-travelling organic blast waves from distinct quadrants.
  float jitter = warp.x * 0.055 + turb * 0.045;
  float blasts =
      blastWave(sn, float2(-0.18, 0.28), 1.2, loopLen, jitter) +
      blastWave(sn, float2(0.20, -0.26), 8.7, loopLen, jitter);

  float rawFeed = 0.14 + turb * 0.46 + masses * 0.72 + blasts * 0.68;
  float feed = clamp((rawFeed - 0.5) * 1.28 + 0.5, 0.0, 1.0);
  float heat = clamp((rawFeed - 0.88) * 1.8 + blasts * 0.55, 0.0, 1.0) * 0.85;

  // MAIN: one pixel of the grid, its Bayer bit, and the soft square mask.
  float2 pixelId = floor(centered / px);
  float2 pixelUV = centered / px - pixelId;
  float2 bits = mod(pixelId, 8.0);
  float bayer = bayer8(bits.x, bits.y) - 0.5;
  float margin = feed + bayer - 0.5;
  float bw = smoothstep(-0.072, 0.072, margin);

  float coverage = bw * (1.0 + heat * 0.35);

  // maskSquare: the coverage is a side length, and for axis-aligned squares at
  // 1:1 the gradient norm simplifies to 1 / px. Skip SDF & twinkle on empty cells.
  float M = 0.0;
  if (coverage > 0.0) {
    float side = 0.5 * sqrt(min(coverage, 1.0));
    float2 c = pixelUV - 0.5;
    float2 sq = abs(c) - side;
    float d = max(sq.x, sq.y);
    float aa = max(1.0 / px, 1e-4);
    M = 1.0 - smoothstep(-aa * 0.5, aa * 0.5, d);

    // Twinkle: loop-periodic per-pixel rate from polynomial hash.
    float h = hash21(pixelId);
    float cycles = floor(1.0 + 4.0 * fract(h * 7.31));
    float wave = 0.5 + 0.5 * sin(lt * cycles + h * 37.0);
    M *= 1.0 - 0.154 * wave * wave;
  }

  float density = clamp(feed, 0.0, 1.0);
  float bloom = smoothstep(0.2, 1.0, density);
  float light = step(0.5, dot(uBg.rgb, float3(0.2126, 0.7152, 0.0722)));
  float glow = bloom * bloom * 0.4 * (light > 0.5 ? 0.12 : 0.22);

  // Edge fade: symmetric subtle feather so pixels roam across the full frame.
  float2 norm = fragCoord / res;
  float2 edgeA = clamp(norm / float2(0.06, 0.05), 0.0, 1.0);
  float2 edgeB = clamp((1.0 - norm) / float2(0.06, 0.05), 0.0, 1.0);
  float2 sa = edgeA * edgeA * edgeA * (edgeA * (edgeA * 6.0 - 15.0) + 10.0);
  float2 sb = edgeB * edgeB * edgeB * (edgeB * (edgeB * 6.0 - 15.0) + 10.0);
  float fade = sa.x * sa.y * sb.x * sb.y;
  M = clamp(M, 0.0, 1.0) * fade;
  glow *= fade;

  // Colour: the artwork's vivid tone, its light tone on the densest cells, and
  // a white-hot lift where a ripple passes.
  float hot = clamp(heat, 0.0, 1.0);
  float3 accent = mix(uSecondary.rgb, uCrest.rgb, 0.35);
  float tone = smoothstep(0.3, 1.0, density) * 0.85;
  float3 color = mix(uPrimary.rgb, accent, max(tone, hot));
  float3 lit = light > 0.5 ? color * (1.0 - 0.35 * hot) : mix(color, float3(1.0), 0.45 * hot);
  float3 haze = light > 0.5 ? mix(color, float3(1.0), 0.35) : color;

  // The reference composites premultiplied over a transparent canvas; a share
  // card needs the page behind it.
  float alpha = M + glow * (1.0 - M);
  float3 premul = lit * M + haze * glow * (1.0 - M);
  float3 outC = premul + uBg.rgb * (1.0 - alpha);
  return half4(half3(clamp(outC, 0.0, 1.0)), 1.0);
}
