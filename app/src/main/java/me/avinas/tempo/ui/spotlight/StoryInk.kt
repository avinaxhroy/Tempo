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
    /** Optional headline weight override supplied by minimal print share themes. */
    val headlineWeight: FontWeight? = null,
    /** Optional corner scale override supplied by sharp-cornered print themes. */
    val cornerRadiusScale: Float = 1f,
    /** True when monochrome grid / ASCII share themes want tabular metadata. */
    val useMonoMeta: Boolean = false,
) {
    /**
     * Adjusts a bright playback [darkAccent] so it maintains >= 4.5:1 contrast
     * against light paper themes (e.g. Daylight, Minimum, Dither) without losing its hue.
     */
    fun adaptiveAccent(darkAccent: Color): Color {
        if (isDark) return darkAccent
        var candidate = darkAccent
        // Darken & enrich in small steps toward deep charcoal until contrast >= 4.55:1 against paperReference
        val deepAnchor = lerp(darkAccent, Color(0xFF171412), 0.78f)
        for (step in 0..12) {
            val t = step / 12f
            candidate = lerp(darkAccent, deepAnchor, t)
            val l1 = max(candidate.luminance(), paperReference.luminance()) + 0.05f
            val l2 = min(candidate.luminance(), paperReference.luminance()) + 0.05f
            if (l1 / l2 >= 4.55f) break
        }
        return candidate
    }

    /**
     * Returns a soft text shadow on dark surfaces and `null` on light surfaces
     * so light cards never get smeared dark halos.
     */
    fun adaptiveShadow(
        color: Color = Color.Black.copy(alpha = 0.32f),
        offset: Offset = Offset(0f, 4f),
        blurRadius: Float = 12f,
    ): Shadow? = if (isDark) Shadow(color = color, offset = offset, blurRadius = blurRadius) else null

    /**
     * Returns (background, border, content) colors for an accented pill/chip.
     */
    fun pillColors(darkAccent: Color): Triple<Color, Color, Color> {
        return if (isDark) {
            Triple(
                darkAccent.copy(alpha = 0.16f),
                darkAccent.copy(alpha = 0.36f),
                darkAccent,
            )
        } else {
            val fg = adaptiveAccent(darkAccent)
            Triple(
                fg.copy(alpha = 0.11f),
                fg.copy(alpha = 0.28f),
                fg,
            )
        }
    }

    /**
     * Returns (background, content) colors for a solid high-contrast accent tag/pill.
     */
    fun solidBadgeColors(darkAccent: Color): Pair<Color, Color> {
        val bg = if (isDark) darkAccent else adaptiveAccent(darkAccent)
        val fg = if (bg.luminance() > 0.18f) Color(0xFF141210) else Color.White
        return bg to fg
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
fun storyInk(alpha: Float): Color = LocalStoryInk.current.ink.let {
    if (it == Color.White) Color.White.copy(alpha = alpha) else it.copy(alpha = it.alpha * alpha)
}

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
