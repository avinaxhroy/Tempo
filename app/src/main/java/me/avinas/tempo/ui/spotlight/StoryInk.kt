package me.avinas.tempo.ui.spotlight

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import kotlin.math.max
import kotlin.math.min

internal fun wcagContrast(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val lighter = max(la, lb) + 0.05f
    val darker = min(la, lb) + 0.05f
    return lighter / darker
}

/**
 * Colour palette a Spotlight story page draws its content with.
 * Supports both dark story playback and light/dark share-card themes while
 * preserving WCAG contrast for accents, pills, and text shadows.
 */
@Immutable
data class StoryInk(
    /** Text, icons, and any ink drawn over the page background. */
    val ink: Color,
    /** Fill of the frosted content cards the pages draw. */
    val surface: Color,
    /** Border of those cards. */
    val border: Color,
    /** True when the underlying canvas is dark (playback or dark share theme). */
    val isDark: Boolean = ink.luminance() >= 0.5f,
    /** Actual light paper stock color used for WCAG contrast calculation when [isDark] is false. */
    val paperReference: Color = Color(0xFFF2EDE4),
    /** Underlying backdrop tone behind frosted glass cards (used for dark contrast floor). */
    val backdropReference: Color = if (isDark) Color(0xFF141822) else paperReference,
    /** True when the backdrop has busy texture/patterns/motion requiring stronger ink and contrast floors. */
    val overScene: Boolean = false,
    /** Optional headline weight override supplied by minimal print share themes. */
    val headlineWeight: FontWeight? = null,
    /** Optional corner scale override supplied by sharp-cornered print themes. */
    val cornerRadiusScale: Float = 1f,
    /** True when monochrome grid / ASCII share themes want tabular metadata. */
    val useMonoMeta: Boolean = false,
) {
    /**
     * Adjusts an accent colour so it maintains >= 4.6:1 contrast (5.2:1 over busy scenes)
     * against both dark glass cards and light paper themes without losing its hue.
     */
    fun adaptiveAccent(darkAccent: Color): Color {
        val minRatio = if (overScene) 5.2f else 4.6f
        if (isDark) {
            val glassRef = lerp(backdropReference, Color.White, 0.14f)
            if (wcagContrast(darkAccent, glassRef) >= minRatio) return darkAccent
            var candidate = darkAccent
            for (step in 1..14) {
                candidate = lerp(darkAccent, Color(0xFFF8FAFC), (step / 14f) * 0.72f)
                if (wcagContrast(candidate, glassRef) >= minRatio) break
            }
            return candidate
        }
        var candidate = darkAccent
        val deepAnchor = lerp(darkAccent, Color(0xFF14110F), 0.84f)
        for (step in 0..14) {
            candidate = lerp(darkAccent, deepAnchor, step / 14f)
            if (wcagContrast(candidate, paperReference) >= minRatio) break
        }
        return candidate
    }

    /**
     * Returns a soft text shadow on dark surfaces, a subtle bright halo on busy light scenes,
     * and `null` on calm light paper so light cards stay crisp.
     */
    fun adaptiveShadow(
        color: Color = Color.Black.copy(alpha = 0.32f),
        offset: Offset = Offset(0f, 4f),
        blurRadius: Float = 12f,
    ): Shadow? = when {
        isDark -> Shadow(
            color = if (overScene) Color.Black.copy(alpha = 0.50f) else color,
            offset = offset,
            blurRadius = blurRadius,
        )
        overScene -> Shadow(
            color = paperReference.copy(alpha = 0.92f),
            offset = Offset.Zero,
            blurRadius = 10f,
        )
        else -> null
    }

    /**
     * Returns (background, border, content) colors for an accented pill/chip.
     */
    fun pillColors(darkAccent: Color): Triple<Color, Color, Color> {
        val fg = adaptiveAccent(darkAccent)
        return if (isDark) {
            Triple(
                fg.copy(alpha = 0.16f),
                fg.copy(alpha = 0.38f),
                fg,
            )
        } else {
            Triple(
                fg.copy(alpha = 0.12f),
                fg.copy(alpha = 0.30f),
                fg,
            )
        }
    }

    /**
     * Returns (background, content) colors for a solid high-contrast accent tag/pill,
     * dynamically choosing dark vs light ink and nudging bg if needed to clear >= 4.8:1 contrast.
     */
    fun solidBadgeColors(darkAccent: Color): Pair<Color, Color> {
        val darkInk = Color(0xFF141210)
        val lightInk = Color.White
        val baseBg = if (isDark) darkAccent else adaptiveAccent(darkAccent)
        val fg = if (wcagContrast(baseBg, darkInk) >= wcagContrast(baseBg, lightInk)) darkInk else lightInk
        var bg = baseBg
        if (wcagContrast(bg, fg) < 4.6f) {
            val target = if (fg == darkInk) Color.White else Color(0xFF0E0C0A)
            for (step in 1..10) {
                bg = lerp(baseBg, target, (step / 10f) * 0.35f)
                if (wcagContrast(bg, fg) >= 4.8f) break
            }
        }
        return bg to fg
    }

    /**
     * Modulates [ink] with [alpha] while enforcing theme- and scene-aware readability floors
     * for text alphas (>= 0.45f) while leaving decorative strokes (< 0.45f) untouched.
     */
    fun inkWithAlpha(alpha: Float): Color {
        if (alpha < 0.45f) {
            return ink.copy(alpha = (ink.alpha * alpha).coerceIn(0f, 1f))
        }
        val floor = when {
            !isDark && overScene -> 0.86f
            !isDark -> 0.76f
            isDark && overScene -> 0.78f
            else -> 0.62f
        }
        val t = ((alpha - 0.45f) / 0.55f).coerceIn(0f, 1f)
        val mapped = floor + (1f - floor) * t
        return ink.copy(alpha = (ink.alpha * mapped).coerceIn(0f, 1f))
    }

    /** Classic editorial solid invert plaque background (ivory on dark, deep ink on light paper). */
    val plaqueBackground: Color
        get() = if (isDark) Color(0xFFFAF7F2) else Color(0xFF1C1917)

    /** Classic editorial solid invert plaque foreground. */
    val plaqueContent: Color
        get() = if (isDark) Color(0xFF161412) else Color(0xFFFAF7F2)

    /** Clean opaque matte card fill without uniform glassmorphism fog. */
    val matteSurface: Color
        get() = if (isDark) Color(0xFF141720).copy(alpha = 0.90f) else Color.White.copy(alpha = 0.96f)

    /** Crisp hairline rule border for matte/outlined editorial blocks. */
    val matteBorder: Color
        get() = if (isDark) Color.White.copy(alpha = 0.18f) else ink.copy(alpha = 0.15f)

    /** Fine typographic rule / hairline divider ink. */
    val hairline: Color
        get() = if (isDark) Color.White.copy(alpha = 0.18f) else ink.copy(alpha = 0.16f)

    companion object {
        val Dark = StoryInk(
            ink = Color.White,
            surface = Color.White.copy(alpha = 0.09f),
            border = Color.White.copy(alpha = 0.14f),
            isDark = true,
        )
    }
}

val LocalStoryInk = staticCompositionLocalOf { StoryInk.Dark }
val LocalStorySlideColors = staticCompositionLocalOf<SpotlightStoryColors?> { null }
val LocalStoryStaticPreview = staticCompositionLocalOf { false }

@Composable
fun isStoryDark(): Boolean = LocalStoryInk.current.isDark

@Composable
fun storyInk(): Color = LocalStoryInk.current.ink

@Composable
fun storyInk(alpha: Float): Color = LocalStoryInk.current.inkWithAlpha(alpha)

@Composable
fun storySurface(): Color = LocalStoryInk.current.surface

@Composable
fun storyBorder(): Color = LocalStoryInk.current.border

@Composable
fun storyAdaptiveAccent(darkAccent: Color): Color = LocalStoryInk.current.adaptiveAccent(darkAccent)

@Composable
fun storyAdaptiveShadow(
    color: Color = Color.Black.copy(alpha = 0.32f),
    offset: Offset = Offset(0f, 4f),
    blurRadius: Float = 12f,
): Shadow? = LocalStoryInk.current.adaptiveShadow(color, offset, blurRadius)

@Immutable
data class StoryCardFrame(
    val top: Dp,
    val bottom: Dp,
)

val LocalStoryCardFrame = staticCompositionLocalOf<StoryCardFrame?> { null }
