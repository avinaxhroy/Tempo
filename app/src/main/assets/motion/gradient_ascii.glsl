// Gradient ASCII — a port of ReactBits "Gradient ASCII" (`horizon` preset).
//
// Smoothly evaluates the OKLab horizon field per fragment for the glowing
// atmospheric gradient (`base`), samples the cell-quantized field for light
// monospace glyphs (` =+xX0S8#@`), and composites `base + glyph + halo` over
// pure black below the curved horizon arch.

uniform shader uAtlas;
uniform float4 uBg;
uniform float4 uOk0;
uniform float4 uOk1;
uniform float4 uOk2;
uniform float4 uOk3;
uniform float uTime;
uniform float uResX;
uniform float uResY;
uniform float uAspect;
uniform float uGlyphPx;
uniform float uGlyphCount;
uniform float uLoop;
uniform float4 uTweak;

// Dave Hoskins hash12: no sin, no axis-aligned mesh in the noise.
float hash12(float2 p) {
  float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
  p3 += dot(p3, float3(p3.y, p3.z, p3.x) + 33.33);
  return fract((p3.x + p3.y) * p3.z);
}

float noise(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
  float a = hash12(i);
  float b = hash12(i + float2(1.0, 0.0));
  float c = hash12(i + float2(0.0, 1.0));
  float d = hash12(i + float2(1.0, 1.0));
  return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float3 linearToSrgb(float3 c) {
  c = clamp(c, 0.0, 1.0);
  return mix(c * 12.92, 1.055 * pow(c, float3(1.0 / 2.4)) - 0.055,
      step(0.0031308, c));
}

float3 oklabToSrgb(float3 lab) {
  float l_ = lab.x + 0.3963377774 * lab.y + 0.2158037573 * lab.z;
  float m_ = lab.x - 0.1055613458 * lab.y - 0.0638541728 * lab.z;
  float s_ = lab.x - 0.0894841775 * lab.y - 1.2914855480 * lab.z;
  float l = l_ * l_ * l_;
  float m = m_ * m_ * m_;
  float s = s_ * s_ * s_;
  return linearToSrgb(float3(
      4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
      -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
      -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s));
}

// ReactBits `horizon` shape with portrait-adapted sun framing: curved pure-black
// arch in the lower third, deep saturated rim above it, and near-white sun core.
float3 horizon(float2 p, float span, float archOffset, float2 sun, float2 invFalloff) {
  float x = p.x / span;
  float arch = archOffset - 0.2 * x * x;
  float soft = 0.135;
  float edge = p.y - arch;
  float rim = 0.38 * smoothstep(-soft, 0.42, edge);
  float spread = length((p - sun) * invFalloff);
  float sky = mix(0.55, 1.0, smoothstep(0.2, 0.95, spread));
  return float3(rim, sky, smoothstep(0.18, 0.62, edge));
}

// ReactBits `tone()` 4-stop OKLab ramp.
float3 ramp(float t, float3 c0, float3 c1, float3 c2, float3 c3) {
  float x = smoothstep(0.3, 1.0, clamp(t, 0.0, 1.0)) * 3.0;
  float3 col = mix(c0, c1, clamp(x, 0.0, 1.0));
  col = mix(col, c2, clamp(x - 1.0, 0.0, 1.0));
  col = mix(col, c3, clamp(x - 2.0, 0.0, 1.0));
  return col;
}

float4 sampleField(
    float2 p,
    float span,
    float archOffset,
    float2 sun,
    float2 invFalloff,
    float2 orb1,
    float2 orb2,
    float3 c0,
    float3 c1,
    float3 c2,
    float3 c3) {
  float2 warp = float2(
      noise(p * 1.6 + orb1),
      noise(p * 1.6 + float2(4.3, 1.7) + orb2)) - 0.5;
  float2 q = p + warp * 0.09;
  float3 shape = horizon(q, span, archOffset, sun, invFalloff);
  float3 colA = ramp(shape.x, c0, c1, c2, c3);
  float3 colB = ramp(shape.y, c0, c1, c2, c3);
  float3 fieldRgb = oklabToSrgb(mix(colA, colB, shape.z));
  float fieldA = mix(
      smoothstep(0.0, 0.38, shape.x),
      smoothstep(0.0, 0.38, shape.y),
      shape.z);
  return float4(fieldRgb * fieldA, fieldA);
}

float glyphCoverage(float index, float2 local) {
  float column = mod(index, 16.0);
  float row = floor(index / 16.0);
  float cellW = uGlyphPx * 0.6;
  float2 safeLocal = clamp(local, 0.02, 0.98);
  float2 at = float2((column + safeLocal.x) * cellW, (row + safeLocal.y) * uGlyphPx);
  return uAtlas.eval(at).a;
}

half4 main(float2 fragCoord) {
  float2 res = float2(max(uResX, 1.0), max(uResY, 1.0));
  float aspect = res.x / res.y;

  float cols = max(uTweak.z, 1.0);
  float cellW = res.x / cols;
  float cellH = cellW / 0.6;
  float2 grid = float2(ceil(res.x / cellW), ceil(res.y / cellH));
  float2 offset = (res - grid * float2(cellW, cellH)) * 0.5;
  float2 coord = (fragCoord - offset) / float2(cellW, cellH);
  float2 cell = floor(coord);
  float2 local = coord - cell;

  float2 center = (cell + 0.5) * float2(cellW, cellH) + offset;
  float2 pFrag = float2(fragCoord.x / res.x - 0.5, 0.5 - fragCoord.y / res.y) *
      float2(aspect, 1.0);
  float2 pCell = float2(center.x / res.x - 0.5, 0.5 - center.y / res.y) *
      float2(aspect, 1.0);

  // Loop-periodic warp orbits and horizon frame terms computed once per pixel.
  float loopLen = max(uLoop, 1.0);
  float modTime = mod(uTime, loopLen);
  float lt = modTime * 6.2831853 / loopLen;
  float sinLt = sin(lt);
  float cosLt = cos(lt);
  float2 orb1 = float2(cosLt, sinLt) * 0.45;
  float2 orb2 = float2(cos(-lt + 1.3), sin(-lt + 1.3)) * 0.38;

  float span = 0.5 * max(uAspect, 1.0);
  float archOffset = -0.17 + 0.02 * (2.0 * sinLt * cosLt);
  float portrait = 1.0 - smoothstep(0.55, 1.0, uAspect);
  float2 sun = float2(0.08 * sinLt * span, mix(0.58, 0.36, portrait));
  float2 invFalloff = 1.0 / float2(mix(0.95 * span, 0.52, portrait), mix(0.75, 0.54, portrait));

  float3 c0 = uOk0.rgb;
  float3 c1 = uOk1.rgb;
  float3 c2 = uOk2.rgb;
  float3 c3 = uOk3.rgb;

  float4 smoothField = sampleField(pFrag, span, archOffset, sun, invFalloff, orb1, orb2, c0, c1, c2, c3);
  float4 cellField = sampleField(pCell, span, archOffset, sun, invFalloff, orb1, orb2, c0, c1, c2, c3);

  float luma = dot(cellField.rgb, float3(0.2126, 0.7152, 0.0722));
  float smoothLuma = dot(smoothField.rgb, float3(0.2126, 0.7152, 0.0722));

  float pick = hash12(cell);
  float level = hash12(cell * 1.73 + float2(4.1, 4.1));
  float tick = floor(modTime * 9.0 + level * 9.0);
  float wobble = (hash12(cell * 2.31 + float2(tick * 17.7, tick * 17.7)) - 0.5) *
      0.08 + (level - 0.5) * 0.1;
  float glyphMax = max(uGlyphCount - 1.0, 1.0);

  float light = step(0.5, dot(uBg.rgb, float3(0.2126, 0.7152, 0.0722)));
  float3 outc;
  if (light > 0.5) {
    float3 visible = smoothField.rgb + (1.0 - smoothField.a);
    float3 base = mix(uBg.rgb, visible, 0.85);
    float3 cellVis = cellField.rgb + (1.0 - cellField.a);
    float cellInv = clamp((1.0 - dot(cellVis, float3(0.2126, 0.7152, 0.0722))) * 1.5, 0.0, 1.0);
    float lightTone = clamp(pow(cellInv, 0.75) + wobble, 0.0, 1.0);
    float lightPresent = step(pick, 0.8 * mix(1.0, 0.3 + lightTone * 1.1, 0.55));
    float lightCutoff = smoothstep(0.03, 0.1, cellInv);
    float lightMask = lightPresent * lightCutoff;
    float lightAlpha = 0.0;
    if (lightMask > 0.0) {
      float lightIndex = floor(lightTone * glyphMax + 0.5);
      lightAlpha = 0.85 * lightMask * glyphCoverage(lightIndex, local) *
          mix(1.0, 0.35 + 0.65 * level, 0.55);
    }
    outc = mix(base, cellVis * 0.72, lightAlpha);
  } else {
    float tone = clamp(pow(luma, 0.75) + wobble, 0.0, 1.0);
    float present = step(pick, 0.8 * mix(1.0, 0.3 + tone * 1.1, 0.55));
    float cutoff = smoothstep(0.03, 0.1, luma);
    float mask = present * cutoff;
    float alpha = 0.0;
    if (mask > 0.0) {
      float index = floor(tone * glyphMax + 0.5);
      alpha = 0.85 * mask * glyphCoverage(index, local) *
          mix(1.0, 0.35 + 0.65 * level, 0.55);
    }

    float3 base = smoothField.rgb * 0.9;
    float3 glyphRgb = (cellField.rgb * 0.55 + float3(0.03) * cellField.a) * alpha;
    float2 dCenter = (local - 0.5) * float2(1.0, 1.4);
    float3 halo = (smoothField.rgb * smoothstep(0.25, 0.95, smoothLuma) * 0.22 +
        cellField.rgb * exp(-dot(dCenter, dCenter) * 2.6) * mask * 0.35) * 0.2;
    outc = base + glyphRgb + halo;
  }

  // 24 Hz loop-periodic film grain.
  float grainTick = floor(modTime * 24.0);
  float grain = (hash12(fragCoord + float2(grainTick * 17.0, grainTick * 59.0)) +
      hash12(fragCoord * 1.31 + float2(grainTick * 7.0, 0.0)) - 1.0) * 0.08;
  outc += grain * (0.25 + smoothField.a) * 0.5;

  return half4(half3(clamp(outc, 0.0, 1.0)), 1.0);
}
