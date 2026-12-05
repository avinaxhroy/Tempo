package me.avinas.tempo.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary

enum class StudioIconKind {
    VinylMusic,
    MediaNotif,
    LocalPulse,
    AppsGrid,
    Padlock,
    PulseBolt,
    ShieldVault,
    DeviceVault,
    NoCloud,
    MusicFilter,
    OpenCode,
    ReadyEmblem,
}

private val MatteTileBg = Color(0xFF1A1F1F)
private val MatteHairline = Color(0xFF2D3434)
private val MatteStrokePrimary = TextPrimary.copy(alpha = 0.90f)
private val MatteStrokeMuted = TextSecondary.copy(alpha = 0.72f)
private val MatteDarkInk = Color(0xFF0E1212)

/**
 * Matte archival-ink and dark-stone studio icons for onboarding.
 * Drawn in a 48×48 unit canvas with solid muted accents used only as
 * small focal details — zero neon wireframe outlines and zero glow halos.
 */
@Composable
fun StudioOnboardingIcon(
    kind: StudioIconKind,
    accent: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 48f
        scale(u, u, Offset.Zero) {
            when (kind) {
                StudioIconKind.VinylMusic -> drawVinylMusic(accent)
                StudioIconKind.MediaNotif -> drawMediaNotif(accent)
                StudioIconKind.LocalPulse -> drawLocalPulse(accent)
                StudioIconKind.AppsGrid -> drawAppsGrid(accent)
                StudioIconKind.Padlock -> drawPadlock(accent)
                StudioIconKind.PulseBolt -> drawPulseBolt(accent)
                StudioIconKind.ShieldVault -> drawShieldVault(accent)
                StudioIconKind.DeviceVault -> drawDeviceVault(accent)
                StudioIconKind.NoCloud -> drawNoCloud(accent)
                StudioIconKind.MusicFilter -> drawMusicFilter(accent)
                StudioIconKind.OpenCode -> drawOpenCode(accent)
                StudioIconKind.ReadyEmblem -> drawReadyEmblem(accent)
            }
        }
    }
}

private fun DrawScope.drawVinylMusic(accent: Color) {
    val c = Offset(22f, 25f)
    // Matte dark-stone vinyl disc with crisp pewter rim and subtle grooves
    drawCircle(MatteTileBg, radius = 17f, center = c)
    drawCircle(MatteStrokeMuted, radius = 17f, center = c, style = Stroke(width = 1.6f))

    drawArc(
        color = MatteHairline,
        startAngle = 200f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = c - Offset(12.2f, 12.2f),
        size = Size(24.4f, 24.4f),
        style = Stroke(width = 1.2f, cap = StrokeCap.Round),
    )
    drawArc(
        color = MatteHairline,
        startAngle = 25f,
        sweepAngle = 100f,
        useCenter = false,
        topLeft = c - Offset(12.2f, 12.2f),
        size = Size(24.4f, 24.4f),
        style = Stroke(width = 1.2f, cap = StrokeCap.Round),
    )

    // Solid muted focal center label
    drawCircle(accent, radius = 6.0f, center = c)
    drawCircle(MatteDarkInk, radius = 1.7f, center = c)

    // Solid archival-ivory beamed eighth note
    rotate(-18f, Offset(32.5f, 20.5f)) {
        drawOval(
            color = MatteStrokePrimary,
            topLeft = Offset(29.8f, 18.6f),
            size = Size(5.4f, 3.8f),
        )
    }
    rotate(-18f, Offset(40.5f, 17.5f)) {
        drawOval(
            color = MatteStrokePrimary,
            topLeft = Offset(37.8f, 15.6f),
            size = Size(5.4f, 3.8f),
        )
    }
    drawLine(MatteStrokePrimary, Offset(34.6f, 19.8f), Offset(34.6f, 8.5f), strokeWidth = 1.7f, cap = StrokeCap.Round)
    drawLine(MatteStrokePrimary, Offset(42.6f, 16.8f), Offset(42.6f, 5.8f), strokeWidth = 1.7f, cap = StrokeCap.Round)
    drawLine(MatteStrokePrimary, Offset(34.6f, 8.5f), Offset(42.6f, 5.8f), strokeWidth = 2.6f, cap = StrokeCap.Round)
}

private fun DrawScope.drawMediaNotif(accent: Color) {
    // Matte dark-stone card + pewter border
    drawRoundRect(
        color = MatteTileBg,
        topLeft = Offset(5f, 10f),
        size = Size(38f, 28f),
        cornerRadius = CornerRadius(8f, 8f),
    )
    drawRoundRect(
        color = MatteStrokeMuted,
        topLeft = Offset(5f, 10f),
        size = Size(38f, 28f),
        cornerRadius = CornerRadius(8f, 8f),
        style = Stroke(width = 1.6f),
    )

    // Solid muted accent album-art tile with dark glyph
    drawRoundRect(
        color = accent,
        topLeft = Offset(10f, 16f),
        size = Size(13f, 13f),
        cornerRadius = CornerRadius(3.5f, 3.5f),
    )
    drawCircle(MatteDarkInk, radius = 2.0f, center = Offset(16.0f, 24.0f))
    drawLine(MatteDarkInk, Offset(17.6f, 24.0f), Offset(17.6f, 18.8f), strokeWidth = 1.5f, cap = StrokeCap.Round)

    // Metadata lines + matte equalizer bars
    drawLine(MatteStrokePrimary, Offset(26.5f, 19f), Offset(38f, 19f), strokeWidth = 2.1f, cap = StrokeCap.Round)
    drawLine(MatteStrokeMuted, Offset(26.5f, 23.5f), Offset(35f, 23.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)

    drawLine(MatteStrokeMuted, Offset(10f, 33f), Offset(26f, 33f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(MatteHairline, Offset(26f, 33f), Offset(33f, 33f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(MatteStrokeMuted, Offset(35.5f, 33f), Offset(35.5f, 30f), strokeWidth = 1.5f, cap = StrokeCap.Round)
    drawLine(MatteStrokePrimary, Offset(38.0f, 33f), Offset(38.0f, 28f), strokeWidth = 1.5f, cap = StrokeCap.Round)
    drawLine(MatteStrokeMuted, Offset(40.5f, 33f), Offset(40.5f, 30.8f), strokeWidth = 1.5f, cap = StrokeCap.Round)
}

private fun DrawScope.drawLocalPulse(accent: Color) {
    drawLine(MatteHairline, Offset(7f, 39f), Offset(41f, 39f), strokeWidth = 1.6f, cap = StrokeCap.Round)

    // Two matte stone bars + tallest bar in solid muted accent
    listOf(Triple(10f, 26f, 13f), Triple(20.5f, 20f, 19f)).forEach { (x, y, h) ->
        drawRoundRect(
            color = MatteTileBg,
            topLeft = Offset(x, y),
            size = Size(7f, h),
            cornerRadius = CornerRadius(3f, 3f),
        )
        drawRoundRect(
            color = MatteStrokeMuted,
            topLeft = Offset(x, y),
            size = Size(7f, h),
            cornerRadius = CornerRadius(3f, 3f),
            style = Stroke(width = 1.5f),
        )
    }
    drawRoundRect(
        color = accent,
        topLeft = Offset(31f, 14f),
        size = Size(7f, 25f),
        cornerRadius = CornerRadius(3f, 3f),
    )

    val curve =
        Path().apply {
            moveTo(10f, 21f)
            cubicTo(18f, 20f, 23f, 12f, 34.5f, 8.5f)
        }
    drawPath(
        curve,
        MatteStrokePrimary,
        style = Stroke(width = 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawCircle(accent, radius = 2.8f, center = Offset(34.5f, 8.5f))
}

private fun DrawScope.drawAppsGrid(accent: Color) {
    val cells = listOf(Offset(10f, 10f), Offset(26f, 10f), Offset(10f, 26f))
    cells.forEach { pos ->
        drawRoundRect(MatteTileBg, pos, Size(12f, 12f), CornerRadius(3.5f, 3.5f))
        drawRoundRect(MatteStrokeMuted, pos, Size(12f, 12f), CornerRadius(3.5f, 3.5f), style = Stroke(2.0f))
    }
    // Fourth tile uses the muted accent cleanly without glowing
    drawRoundRect(accent, Offset(26f, 26f), Size(12f, 12f), CornerRadius(3.5f, 3.5f))
}

private fun DrawScope.drawPadlock(accent: Color) {
    val shackle =
        Path().apply {
            moveTo(16f, 22f)
            lineTo(16f, 16f)
            cubicTo(16f, 10.5f, 19.5f, 7.5f, 24f, 7.5f)
            cubicTo(28.5f, 7.5f, 32f, 10.5f, 32f, 16f)
            lineTo(32f, 22f)
        }
    drawPath(shackle, MatteStrokeMuted, style = Stroke(width = 2.3f, cap = StrokeCap.Round))
    drawRoundRect(MatteTileBg, Offset(11f, 21.5f), Size(26f, 19f), CornerRadius(5f, 5f))
    drawRoundRect(MatteStrokePrimary, Offset(11f, 21.5f), Size(26f, 19f), CornerRadius(5f, 5f), style = Stroke(2.0f))
    drawCircle(accent, radius = 2.6f, center = Offset(24f, 29.5f))
    drawLine(accent, Offset(24f, 31f), Offset(24f, 35.5f), strokeWidth = 2.2f, cap = StrokeCap.Round)
}

private fun DrawScope.drawPulseBolt(accent: Color) {
    val bolt =
        Path().apply {
            moveTo(26.5f, 7.5f)
            lineTo(13.5f, 25.5f)
            lineTo(23f, 25.5f)
            lineTo(20.5f, 40.5f)
            lineTo(34.5f, 21.5f)
            lineTo(25f, 21.5f)
            close()
        }
    drawPath(bolt, MatteTileBg)
    drawPath(bolt, MatteStrokePrimary, style = Stroke(width = 2.1f, join = StrokeJoin.Round, cap = StrokeCap.Round))
    drawCircle(accent, radius = 2.2f, center = Offset(24f, 24f))
}

private fun DrawScope.drawShieldVault(accent: Color) {
    // Matte dark-stone architectural crest — zero radial glow
    val outer =
        Path().apply {
            moveTo(24f, 5.5f)
            lineTo(39.5f, 11.2f)
            lineTo(38.2f, 25.2f)
            cubicTo(37.4f, 33.4f, 31.8f, 39.2f, 24f, 42.5f)
            cubicTo(16.2f, 39.2f, 10.6f, 33.4f, 9.8f, 25.2f)
            lineTo(8.5f, 11.2f)
            close()
        }
    drawPath(outer, MatteTileBg)
    drawPath(outer, MatteHairline, style = Stroke(width = 1.8f, join = StrokeJoin.Round))

    val inner =
        Path().apply {
            moveTo(24f, 9.5f)
            lineTo(35.8f, 13.8f)
            lineTo(34.8f, 24.8f)
            cubicTo(34.1f, 31.2f, 29.8f, 35.8f, 24f, 38.4f)
            cubicTo(18.2f, 35.8f, 13.9f, 31.2f, 13.2f, 24.8f)
            lineTo(12.2f, 13.8f)
            close()
        }
    drawPath(inner, MatteStrokeMuted.copy(alpha = 0.45f), style = Stroke(width = 1.1f, join = StrokeJoin.Round))

    // Solid muted center disc + crisp dark checkmark
    drawCircle(accent, radius = 8.8f, center = Offset(24f, 24.2f))
    val check =
        Path().apply {
            moveTo(20.0f, 24.4f)
            lineTo(22.9f, 27.3f)
            lineTo(28.5f, 21.1f)
        }
    drawPath(check, MatteDarkInk, style = Stroke(width = 2.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawDeviceVault(accent: Color) {
    drawRoundRect(
        color = MatteTileBg,
        topLeft = Offset(13.5f, 6f),
        size = Size(21f, 36f),
        cornerRadius = CornerRadius(5f, 5f),
    )
    drawRoundRect(
        color = MatteStrokeMuted,
        topLeft = Offset(13.5f, 6f),
        size = Size(21f, 36f),
        cornerRadius = CornerRadius(5f, 5f),
        style = Stroke(width = 1.6f),
    )
    drawRoundRect(
        color = MatteHairline,
        topLeft = Offset(16.8f, 11.5f),
        size = Size(14.4f, 22f),
        cornerRadius = CornerRadius(2.5f, 2.5f),
        style = Stroke(width = 1.1f),
    )
    drawLine(MatteStrokePrimary, Offset(20.2f, 29.5f), Offset(20.2f, 23.5f), strokeWidth = 2.2f, cap = StrokeCap.Round)
    drawLine(MatteStrokePrimary, Offset(24.0f, 29.5f), Offset(24.0f, 19.5f), strokeWidth = 2.2f, cap = StrokeCap.Round)
    drawLine(accent, Offset(27.8f, 29.5f), Offset(27.8f, 15.8f), strokeWidth = 2.2f, cap = StrokeCap.Round)
    drawLine(MatteStrokeMuted, Offset(21f, 37.8f), Offset(27f, 37.8f), strokeWidth = 1.5f, cap = StrokeCap.Round)
}

private fun DrawScope.drawNoCloud(accent: Color) {
    val cloud =
        Path().apply {
            moveTo(14.5f, 33.5f)
            lineTo(34f, 33.5f)
            cubicTo(39f, 33.5f, 41.5f, 29.8f, 41.5f, 26f)
            cubicTo(41.5f, 22.4f, 38.8f, 19.4f, 35.2f, 19.1f)
            cubicTo(34.1f, 13.8f, 29.5f, 10.5f, 24.2f, 10.5f)
            cubicTo(19f, 10.5f, 14.8f, 14.1f, 13.8f, 19.1f)
            cubicTo(9.8f, 19.5f, 7f, 22.8f, 7f, 26.6f)
            cubicTo(7f, 30.5f, 10.2f, 33.5f, 14.5f, 33.5f)
            close()
        }
    drawPath(cloud, MatteTileBg)
    drawPath(cloud, MatteStrokeMuted, style = Stroke(width = 1.6f, join = StrokeJoin.Round, cap = StrokeCap.Round))
    drawLine(MatteStrokePrimary, Offset(11f, 11f), Offset(37f, 37f), strokeWidth = 2.1f, cap = StrokeCap.Round)
    drawCircle(accent, radius = 2.0f, center = Offset(24f, 24f))
}

private fun DrawScope.drawMusicFilter(accent: Color) {
    val bell =
        Path().apply {
            moveTo(15f, 31f)
            lineTo(15f, 21f)
            cubicTo(15f, 15.2f, 18.8f, 11.5f, 24f, 11.5f)
            cubicTo(29.2f, 11.5f, 33f, 15.2f, 33f, 21f)
            lineTo(33f, 31f)
            lineTo(36.5f, 34f)
            lineTo(11.5f, 34f)
            close()
        }
    drawPath(bell, MatteTileBg)
    drawPath(bell, MatteStrokeMuted, style = Stroke(width = 1.6f, join = StrokeJoin.Round, cap = StrokeCap.Round))
    drawLine(MatteStrokeMuted, Offset(24f, 8.5f), Offset(24f, 11.5f), strokeWidth = 1.7f, cap = StrokeCap.Round)
    drawArc(
        color = MatteStrokeMuted,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(20.8f, 32f),
        size = Size(6.4f, 5.5f),
        style = Stroke(width = 1.6f, cap = StrokeCap.Round),
    )
    // Solid muted accent miniature note inside
    drawCircle(accent, radius = 2.3f, center = Offset(22.2f, 26.2f))
    drawLine(accent, Offset(23.9f, 26.2f), Offset(23.9f, 19.2f), strokeWidth = 1.7f, cap = StrokeCap.Round)
    drawLine(accent, Offset(23.9f, 19.2f), Offset(27.2f, 20.4f), strokeWidth = 1.8f, cap = StrokeCap.Round)
}

private fun DrawScope.drawOpenCode(accent: Color) {
    val left =
        Path().apply {
            moveTo(17.5f, 16.5f)
            lineTo(9.5f, 24f)
            lineTo(17.5f, 31.5f)
        }
    val right =
        Path().apply {
            moveTo(30.5f, 16.5f)
            lineTo(38.5f, 24f)
            lineTo(30.5f, 31.5f)
        }
    drawPath(left, MatteStrokePrimary, style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(right, MatteStrokePrimary, style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(accent, Offset(26.5f, 14.5f), Offset(21.5f, 33.5f), strokeWidth = 2.0f, cap = StrokeCap.Round)
}

private fun DrawScope.drawReadyEmblem(accent: Color) {
    val c = Offset(24f, 24f)
    // Matte architectural double-ring disc — zero radial glow
    drawCircle(MatteHairline, radius = 20f, center = c, style = Stroke(width = 1.2f))
    drawCircle(MatteTileBg, radius = 15.8f, center = c)
    drawCircle(MatteStrokeMuted, radius = 15.8f, center = c, style = Stroke(width = 1.5f))

    drawCircle(accent, radius = 9.2f, center = c)
    val check =
        Path().apply {
            moveTo(20.0f, 24.3f)
            lineTo(22.9f, 27.2f)
            lineTo(28.6f, 21.0f)
        }
    drawPath(check, MatteDarkInk, style = Stroke(width = 2.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
