package me.avinas.tempo.ui.components

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

private const val DEEP_OCEAN_AGSL = """
uniform float2 uSize;
uniform float3 uTop;
uniform float3 uMid;
uniform float3 uBot;

half4 main(float2 fragCoord) {
    float t = clamp(fragCoord.y / max(uSize.y, 1.0), 0.0, 1.0);
    float3 cTop = uTop;
    float3 cMid = uMid;
    float3 cBot = uBot;
    float3 col = t < 0.5
        ? mix(cTop, cMid, t * 2.0)
        : mix(cMid, cBot, (t - 0.5) * 2.0);
    float ign = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
    col = clamp(col + (ign - 0.5) / 255.0, 0.0, 1.0);
    return half4(half3(col), half(1.0));
}
"""

/* DeepOcean — neutral depth.
 * Matte vertical gradient in the active base (surface1 -> bg -> sunken).
 *
 * Uses a single-pass AGSL RuntimeShader with 1-LSB aperiodic Interleaved
 * Gradient Noise (IGN) and isDither = false on API 33+ to avoid Skia's
 * screen-locked Bayer checkerboard aliasing when mirrored/scaled.
 */
@Composable
fun DeepOceanBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = me.avinas.tempo.ui.theme.Tempo.colors
    // Flat base: sticky bars and the status-bar area are painted in `bg`, so any
    // gradient here shows as a seam behind them.
    val top = tokens.bg
    val mid = tokens.bg
    val bot = tokens.bg
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val shaderPaint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching {
                        val runtimeShader = RuntimeShader(DEEP_OCEAN_AGSL)
                        runtimeShader.setFloatUniform("uSize", w, h)
                        runtimeShader.setFloatUniform("uTop", top.red, top.green, top.blue)
                        runtimeShader.setFloatUniform("uMid", mid.red, mid.green, mid.blue)
                        runtimeShader.setFloatUniform("uBot", bot.red, bot.green, bot.blue)
                        Paint().apply {
                            isDither = false
                            isAntiAlias = false
                            flags = flags and Paint.DITHER_FLAG.inv()
                            shader = runtimeShader
                        }
                    }.getOrNull()
                } else {
                    null
                }
                val paint = shaderPaint ?: Paint().apply {
                    isDither = false
                    isAntiAlias = true
                    flags = flags and Paint.DITHER_FLAG.inv()
                    shader = android.graphics.LinearGradient(
                        0f,
                        0f,
                        0f,
                        h,
                        intArrayOf(top.toArgb(), mid.toArgb(), bot.toArgb()),
                        floatArrayOf(0f, 0.5f, 1f),
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                }
                onDrawBehind {
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
                    }
                }
            }
    ) {
        content()
    }
}
