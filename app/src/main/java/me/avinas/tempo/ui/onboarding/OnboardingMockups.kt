package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.annotation.DrawableRes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.clay.ClayTokens
import me.avinas.tempo.ui.clay.clay
import me.avinas.tempo.ui.clay.mix
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.cos
import kotlin.math.sin

// ──────────────────────────────────────────────────────────────
// Full-clay onboarding mockups — pure Compose, zero image assets.
//
// Both cards read as the real Android surfaces they preview
// (notification-access list / background-run dialog) but every
// element is molded clay: card lump, inset search, icon lumps,
// clay toggles, carved groove dividers, puffy Allow pill. No
// Material3 Switch / divider / flat tiles left inside — that mix
// was the patchwork. One rim + light system throughout:
// top-left light, down-right outset, flat faces.
// Radii scale: 12 icon / 28 card+dialog — chunky, like the
// CSS default 32px. Tight radii + shadow = flat Material; big radii
// + directional insets = inflated clay.
// Motion: one cue each, frozen when reduced motion is on.
// ──────────────────────────────────────────────────────────────

// Warm-clay surface tokens: one warm off-white face, everything else
// derived from it — no cool grays dirtying the clay.
private val LightCard = ClayTokens.Cream
private val LightSearchBg = mix(LightCard, Color.Black, 0.05f)
private val LightDivider = mix(LightCard, Color.Black, 0.10f)
private val LightTitle = Color(0xFF191C1C)
private val LightBody = Color(0xFF3A3D3D)
private val LightFaint = Color(0xFF595E5E)

/** Frameless light card floating on the dark background — molded in clay. */
@Composable
private fun LightMockCard(content: @Composable () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clay(
                    background = LightCard,
                    cornerRadius = 28.dp,
                    outset = Color.Black.copy(alpha = 0.45f),
                    outsetElevation = 14.dp,
                    // Shallow inset: wide card, so even the default depth
                    // would band — keep the blur to the edges.
                    rimFraction = 0.015f,
                ).clip(RoundedCornerShape(28.dp))
                .padding(vertical = 8.dp),
    ) {
        content()
    }
}

private val TempoIconBg = Color(0xFF0E7C6B)

/** Flat brand tile: real mark on its brand color, plain rounded clip like the
 *  system list — icons stay unmolded. */
@Composable
private fun MockBrandTile(
    @DrawableRes markRes: Int,
    brand: Color,
) {
    androidx.compose.foundation.layout.Box(
        modifier =
            Modifier
                .size(34.dp)
                .background(brand, RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = markRes),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Real Tempo launcher art, flat full-bleed tile. The adaptive foreground
 *  carries 1/6 transparent safe-zone padding per side, so zoom 1.5x. */
@Composable
private fun MockTempoIcon() {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = R.mipmap.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().scale(1.5f),
            contentScale = ContentScale.Fit,
        )
    }
}

/**
 * Smooth demo loop for the guided switch: slides OFF → ON → OFF…
 * with easing so it reads as a touch demo. 1f = fully ON.
 */
@Composable
private fun rememberDemoSwitch(): Boolean {
    if (rememberReducedMotion()) return true
    val t = rememberInfiniteTransition(label = "demoSwitch")
    val frac by t.animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "demoFrac",
    )
    return frac > 0.5f
}

/**
 * Guide pulse for the dialog's Allow button, returned as unread State so only the
 * leaves that draw the pulse subscribe and the static dialog text stops
 * recomposing at 60fps. No loop under reduced motion.
 */
@Composable
private fun rememberGuidePulseState(): State<Float> {
    if (rememberReducedMotion()) return remember { mutableFloatStateOf(0.55f) }
    val t = rememberInfiniteTransition(label = "guide")
    return t.animateFloat(
        0.3f,
        0.75f,
        infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
}

@Composable
private fun TempoSwitch(
    checked: Boolean,
) {
    val track = if (checked) TempoPrimary else Color(0xFFDDE3E3)
    androidx.compose.foundation.layout.Box(
        modifier =
            Modifier
                .size(width = 46.dp, height = 28.dp)
                .clay(
                    background = track,
                    cornerRadius = 14.dp,
                    outsetElevation = 3.dp,
                    rimFraction = 0.10f,
                ).clip(RoundedCornerShape(14.dp)),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        androidx.compose.foundation.layout.Box(
            modifier =
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            contentAlignment = Alignment.BottomEnd,
        ) {
            androidx.compose.foundation.layout.Box(
                modifier =
                    Modifier
                        .padding(end = 4.dp, bottom = 3.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFB9C2C2).copy(alpha = 0.55f)),
            )
        }
    }
}

/** Carved groove divider: dark cut + light lip = chiseled, not printed. */
@Composable
private fun GrooveDivider() {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxWidth().height(1.dp).background(LightDivider),
        )
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxWidth().height(1.dp).background(LightCard),
        )
    }
}

/**
 * Stages a mockup like a product shot: the ambient glow anchors the light card
 * to the dark stage, and `onClick` makes the preview openable when desired.
 */
@Composable
fun MockupStage(
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(280.dp).background(
                    brush =
                        Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.04f), Color.Transparent),
                        ),
                    shape = CircleShape,
                ),
            )
            androidx.compose.foundation.layout.Box(
                Modifier.then(
                    if (onClick != null) {
                        Modifier
                            .semantics { role = Role.Button }
                            .premiumClickable(onClick)
                    } else {
                        Modifier
                    },
                ),
            ) {
                content()
            }
        }
    }
}

// ── 1 · Notification access ────────────────────────────────────
// Exactly what "Enable Notification Access" opens.

@Composable
fun NotificationAccessMockup(modifier: Modifier = Modifier) {
    val tempoOn = rememberDemoSwitch()
    val a11yDesc = stringResource(R.string.mockup_notif_a11y)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = a11yDesc },
    ) {
        LightMockCard {
            // Inset search pill — recessed into the card face: darker
            // fill + carved top hairline, content painted flat on top.
            Column(
                modifier =
                    Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(LightSearchBg),
            ) {
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxWidth().height(1.dp).background(LightDivider),
                )
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = LightFaint, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.mockup_search_settings), color = LightFaint, fontSize = 11.5.sp)
                }
            }
            Text(
                stringResource(R.string.mockup_notif_access),
                color = LightTitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
            // ★ Guided target — no container: same flat row as the rest,
            // guidance comes from the animated toggle + status line below.
            Row(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MockTempoIcon()
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.onboarding_brand_name), color = LightTitle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (tempoOn) stringResource(R.string.mockup_allowed) else stringResource(R.string.mockup_tap_to_allow),
                        color = if (tempoOn) Color(0xFF0E7C6B) else LightFaint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                TempoSwitch(checked = tempoOn)
            }
            GrooveDivider()
            listOf(
                Triple("Spotify", R.drawable.ic_spotify_mark, Color(0xFF1DB954)),
                Triple("YouTube Music", R.drawable.ic_ytmusic_mark, Color(0xFFE53935)),
            ).forEach { (name, markRes, brand) ->
                Row(
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MockBrandTile(markRes, brand)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = LightBody, fontSize = 12.5.sp)
                        Text(stringResource(R.string.mockup_not_allowed), color = LightFaint, fontSize = 10.5.sp)
                    }
                    TempoSwitch(checked = false)
                }
            }
            Spacer(Modifier.height(2.dp))
        }
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(TempoPrimary.copy(alpha = if (tempoOn) 0.9f else 0.4f)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.mockup_notif_caption),
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

// ── 2 · Battery dialog ─────────────────────────────────────────
// Exactly what "Allow Background Running" opens: the system dialog.

@Composable
fun BatteryUsageMockup(modifier: Modifier = Modifier) {
    // Held unread — AllowPill + GuidePulseDot subscribe alone.
    val pulseState = rememberGuidePulseState()
    val a11yDesc = stringResource(R.string.mockup_battery_a11y)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = a11yDesc },
    ) {
        // The dialog itself, floating directly on the stage glow —
        // molded in clay, same content.
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clay(
                        background = LightCard,
                        cornerRadius = 28.dp,
                        outset = Color.Black.copy(alpha = 0.35f),
                        outsetElevation = 8.dp,
                        rimFraction = 0.015f,
                    ).clip(RoundedCornerShape(28.dp))
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MockTempoIcon()
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.onboarding_brand_name), color = LightTitle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.mockup_battery_prompt_title),
                color = LightTitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.mockup_battery_prompt_body),
                color = LightBody,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.mockup_dont_allow),
                    color = LightFaint,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(4.dp))
                // ★ Guided target — puffy clay pill on its own pulse halo.
                // The halo is paint behind the lump (one molded lump only).
                AllowPill(pulseState)
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GuidePulseDot(pulseState)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.mockup_battery_caption),
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

// Only these two nodes re-enter composition on every pulse frame — the dialog
// copy around them composes once.
@Composable
private fun AllowPill(pulse: State<Float>) {
    val p = pulse.value
    Text(
        stringResource(R.string.mockup_allow),
        color = Color.White,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Bold,
        modifier =
            Modifier
                .drawBehind {
                    drawRoundRect(
                        color = TempoIconBg.copy(alpha = p * 0.30f),
                        topLeft = Offset(-6f, -4f),
                        size = Size(size.width + 12f, size.height + 8f),
                        cornerRadius = CornerRadius(size.height / 2f + 4f, size.height / 2f + 4f),
                    )
                }.clay(
                    background = TempoIconBg.copy(alpha = 0.55f + p * 0.45f),
                    cornerRadius = 20.dp,
                    outsetElevation = 6.dp,
                ).clip(CircleShape)
                .padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
private fun GuidePulseDot(pulse: State<Float>) {
    val p = pulse.value
    androidx.compose.foundation.layout.Box(
        Modifier.size(7.dp).clip(CircleShape).background(TempoPrimary.copy(alpha = p + 0.25f)),
    )
}

// ── 4 · Welcome backdrop ─────────────────────────────────────────
// One composable owns both layers so they share geometry. welcome_hero is
// fitted without zoom (Fit + BottomCenter) and two concentric rings of
// calligraphic music notation revolve behind the head — inner clockwise
// (54 glyphs), outer counter-clockwise (68 glyphs). Frozen under reduced motion.

// welcome_hero is 941×1672.
private const val WelcomeArtAspect = 941f / 1672f

private enum class NoteKind {
    Quarter, // ♩
    Eighth, // ♪
    Beamed, // ♫
    Beamed16, // ♬
    Half, // 𝅗𝅥
    Sharp, // ♯
    Flat, // ♭
    Natural, // ♮
}

private data class OrbitNote(
    val phaseDeg: Float,
    val size: Dp,
    val alpha: Float,
    val tint: Color,
    val kind: NoteKind,
    val radiusScale: Float,
)

private val RingTints = listOf(TextPrimary, HomeAccentMuted)

private fun buildHaloRing(
    count: Int,
    phaseOffsetDeg: Float,
    minSizeDp: Float,
    maxSizeDp: Float,
    minAlpha: Float,
    maxAlpha: Float,
    kindStride: Int,
    kindOffset: Int,
): List<OrbitNote> {
    val kinds = NoteKind.entries
    val stepDeg = 360f / count
    return List(count) { i ->
        val tSize = ((i * 5 + kindOffset) % 7) / 6f
        val tAlpha = ((i * 3 + kindOffset) % 5) / 4f
        val jitter = 0.985f + (((i * 7 + kindOffset) % 11) / 10f) * 0.03f
        val tint =
            if (i % 5 == 2) {
                RingTints[1] // Quiet muted dusty rose accent
            } else {
                RingTints[0] // Archival ivory anchor
            }
        OrbitNote(
            phaseDeg = phaseOffsetDeg + i * stepDeg,
            size = (minSizeDp + (maxSizeDp - minSizeDp) * tSize).dp,
            alpha = minAlpha + (maxAlpha - minAlpha) * tAlpha,
            tint = tint,
            kind = kinds[(i * kindStride + kindOffset) % kinds.size],
            radiusScale = jitter,
        )
    }
}

// 54 symbols on the inner ring, 74 symbols on the outer ring (128 total).
private val InnerOrbitNotes =
    buildHaloRing(
        count = 54,
        phaseOffsetDeg = 0f,
        minSizeDp = 3.2f,
        maxSizeDp = 4.1f,
        minAlpha = 0.44f,
        maxAlpha = 0.72f,
        kindStride = 3,
        kindOffset = 0,
    )

private val OuterOrbitNotes =
    buildHaloRing(
        count = 74,
        phaseOffsetDeg = 2.43f,
        minSizeDp = 2.7f,
        maxSizeDp = 3.5f,
        minAlpha = 0.26f,
        maxAlpha = 0.50f,
        kindStride = 5,
        kindOffset = 2,
    )

private class HaloGlyphPaths {
    val eighthFlag: Path =
        Path().apply {
            moveTo(0.30f, -1.55f)
            cubicTo(1.18f, -1.20f, 1.18f, -0.55f, 0.85f, -0.15f)
            cubicTo(0.95f, -0.58f, 0.72f, -0.92f, 0.30f, -1.04f)
            close()
        }

    val flatLobe: Path =
        Path().apply {
            moveTo(-0.30f, 0.05f)
            cubicTo(0.55f, -0.25f, 0.62f, 0.55f, -0.30f, 0.95f)
        }
}

private fun DrawScope.drawTiltedHead(
    cx: Float,
    cy: Float,
    color: Color,
    hollow: Boolean = false,
) {
    val headW = 1.05f
    val headH = 0.72f
    rotate(-24f, Offset(cx, cy)) {
        if (hollow) {
            drawOval(
                color = color,
                topLeft = Offset(cx - headW / 2f, cy - headH / 2f),
                size = Size(headW, headH),
                style = Stroke(width = 0.18f),
            )
        } else {
            drawOval(
                color = color,
                topLeft = Offset(cx - headW / 2f, cy - headH / 2f),
                size = Size(headW, headH),
            )
        }
    }
}

// Unit-space calligraphic music glyph centered near (0, 0). Zero allocations per frame.
private fun DrawScope.drawCalligraphicGlyph(
    color: Color,
    kind: NoteKind,
    paths: HaloGlyphPaths,
) {
    when (kind) {
        NoteKind.Quarter -> {
            drawTiltedHead(-0.15f, 0.75f, color)
            drawLine(color, Offset(0.30f, 0.65f), Offset(0.30f, -1.55f), strokeWidth = 0.16f, cap = StrokeCap.Round)
        }
        NoteKind.Half -> {
            drawTiltedHead(-0.15f, 0.75f, color, hollow = true)
            drawLine(color, Offset(0.30f, 0.60f), Offset(0.30f, -1.55f), strokeWidth = 0.15f, cap = StrokeCap.Round)
        }
        NoteKind.Eighth -> {
            drawTiltedHead(-0.15f, 0.75f, color)
            drawLine(color, Offset(0.30f, 0.65f), Offset(0.30f, -1.55f), strokeWidth = 0.16f, cap = StrokeCap.Round)
            drawPath(paths.eighthFlag, color)
        }
        NoteKind.Beamed, NoteKind.Beamed16 -> {
            drawTiltedHead(-0.62f, 0.85f, color)
            drawTiltedHead(0.58f, 0.60f, color)
            drawLine(color, Offset(-0.18f, 0.75f), Offset(-0.18f, -1.35f), strokeWidth = 0.15f, cap = StrokeCap.Round)
            drawLine(color, Offset(1.02f, 0.50f), Offset(1.02f, -1.60f), strokeWidth = 0.15f, cap = StrokeCap.Round)
            drawLine(color, Offset(-0.18f, -1.35f), Offset(1.02f, -1.60f), strokeWidth = 0.36f, cap = StrokeCap.Butt)
            if (kind == NoteKind.Beamed16) {
                drawLine(color, Offset(-0.18f, -0.85f), Offset(1.02f, -1.10f), strokeWidth = 0.28f, cap = StrokeCap.Butt)
            }
        }
        NoteKind.Sharp -> {
            drawLine(color, Offset(-0.26f, -1.10f), Offset(-0.26f, 1.10f), strokeWidth = 0.14f, cap = StrokeCap.Round)
            drawLine(color, Offset(0.26f, -1.25f), Offset(0.26f, 0.95f), strokeWidth = 0.14f, cap = StrokeCap.Round)
            drawLine(color, Offset(-0.60f, -0.25f), Offset(0.60f, -0.55f), strokeWidth = 0.26f, cap = StrokeCap.Butt)
            drawLine(color, Offset(-0.60f, 0.45f), Offset(0.60f, 0.15f), strokeWidth = 0.26f, cap = StrokeCap.Butt)
        }
        NoteKind.Flat -> {
            drawLine(color, Offset(-0.30f, -1.35f), Offset(-0.30f, 0.95f), strokeWidth = 0.15f, cap = StrokeCap.Round)
            drawPath(
                paths.flatLobe,
                color,
                style = Stroke(width = 0.18f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        NoteKind.Natural -> {
            drawLine(color, Offset(-0.26f, -1.25f), Offset(-0.26f, 0.65f), strokeWidth = 0.14f, cap = StrokeCap.Round)
            drawLine(color, Offset(0.26f, -0.65f), Offset(0.26f, 1.25f), strokeWidth = 0.14f, cap = StrokeCap.Round)
            drawLine(color, Offset(-0.26f, -0.28f), Offset(0.26f, -0.48f), strokeWidth = 0.24f, cap = StrokeCap.Butt)
            drawLine(color, Offset(-0.26f, 0.44f), Offset(0.26f, 0.24f), strokeWidth = 0.24f, cap = StrokeCap.Butt)
        }
    }
}

private fun DrawScope.drawHaloRing(
    notes: List<OrbitNote>,
    origin: Offset,
    radiusPx: Float,
    revolveDeg: Float,
    paths: HaloGlyphPaths,
) {
    notes.forEach { note ->
        val deg = revolveDeg + note.phaseDeg
        val rad = Math.toRadians(deg.toDouble())
        val rr = radiusPx * note.radiusScale
        val center =
            origin +
                Offset(
                    rr * cos(rad).toFloat(),
                    rr * sin(rad).toFloat(),
                )
        val sPx = note.size.toPx()
        translate(left = center.x, top = center.y) {
            rotate(deg + 90f, Offset.Zero) {
                scale(sPx, sPx, Offset.Zero) {
                    drawCalligraphicGlyph(note.tint.copy(alpha = note.alpha), note.kind, paths)
                }
            }
        }
    }
}

@Composable
private fun OrbitNotesCanvas(
    cx: Dp,
    cy: Dp,
    innerRadius: Dp,
    outerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    var elapsedNs by remember { mutableLongStateOf(0L) }
    if (!reducedMotion) {
        LaunchedEffect(Unit) {
            val start = withFrameNanos { it }
            while (true) {
                elapsedNs = withFrameNanos { it } - start
            }
        }
    }
    val elapsedSec = elapsedNs / 1_000_000_000.0
    val innerRevolve =
        if (reducedMotion) {
            12f
        } else {
            ((elapsedSec * (360.0 / 36.0)) % 360.0).toFloat()
        }
    val outerRevolve =
        if (reducedMotion) {
            -18f
        } else {
            ((-elapsedSec * (360.0 / 50.0)) % 360.0).toFloat()
        }
    val paths = remember { HaloGlyphPaths() }
    val box = (outerRadius + 24.dp) * 2
    Canvas(modifier.offset(x = cx - box / 2, y = cy - box / 2).size(box)) {
        val origin = Offset(size.width, size.height) / 2f
        drawHaloRing(OuterOrbitNotes, origin, outerRadius.toPx(), outerRevolve, paths)
        drawHaloRing(InnerOrbitNotes, origin, innerRadius.toPx(), innerRevolve, paths)
    }
}

@Composable
fun WelcomeBackdrop(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier) {
        val dims =
            remember(maxWidth, maxHeight) {
                if (maxWidth / maxHeight < WelcomeArtAspect) {
                    val w = maxWidth
                    w to w / WelcomeArtAspect
                } else {
                    val h = maxHeight
                    (h * WelcomeArtAspect) to h
                }
            }
        val (imgW, imgH) = dims
        val offX = (maxWidth - imgW) / 2
        val offY = maxHeight - imgH
        val cx = offX + imgW * 0.52f
        val cy = offY + imgH * 0.232f
        val innerRadius = imgH * 0.148f
        val outerRadius = imgH * 0.204f
        // BACK first so the art occludes the lower half of both concentric rings.
        OrbitNotesCanvas(cx = cx, cy = cy, innerRadius = innerRadius, outerRadius = outerRadius)
        Image(
            painter = painterResource(id = R.drawable.welcome_hero),
            contentDescription = null,
            modifier = Modifier.offset(x = offX, y = offY).size(width = imgW, height = imgH),
            contentScale = ContentScale.Fit,
        )
    }
}
