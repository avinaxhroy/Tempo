package me.avinas.tempo.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils

/** Night Studio is the default look; Frosted keeps the cream / rose-smoke glass from v4.8.38+. */
enum class AppearanceStyle(val storageKey: String) {
    NIGHT_STUDIO("night_studio"),
    FROSTED("frosted"),
    ;

    companion object {
        fun decode(raw: String?) = entries.firstOrNull { it.storageKey == raw } ?: NIGHT_STUDIO
    }
}

enum class BaseTheme(
    val storageKey: String,
    val bg: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val sunken: Color,
    val hairlineAlpha: Float,
    val textTertiary: Color,
) {
    INK("ink", Color(0xFF0B0D12), Color(0xFF12151C), Color(0xFF1A1E27), Color(0xFF232834), Color(0xFF07090C), 0.08f, Color(0xFF868A95)),
    MIDNIGHT("midnight", Color(0xFF070B16), Color(0xFF0E1424), Color(0xFF141B2E), Color(0xFF1C2540), Color(0xFF04070F), 0.08f, Color(0xFF868A95)),
    GRAPHITE("graphite", Color(0xFF121212), Color(0xFF1A1A1A), Color(0xFF222222), Color(0xFF2C2C2C), Color(0xFF0C0C0C), 0.08f, Color(0xFF8E929C)),
    OBSIDIAN("obsidian", Color(0xFF000000), Color(0xFF0D0D0D), Color(0xFF161616), Color(0xFF1F1F1F), Color(0xFF000000), 0.10f, Color(0xFF868A95)),
    NEBULA("nebula", Color(0xFF0E0A16), Color(0xFF151020), Color(0xFF1E1730), Color(0xFF281F3E), Color(0xFF09060F), 0.08f, Color(0xFF868A95)),
    ;

    companion object {
        fun decode(raw: String?) = entries.firstOrNull { it.storageKey == raw } ?: OBSIDIAN
    }
}

enum class AccentChoice(val storageKey: String, val color: Color?) {
    SILVER("silver", Color(0xFFE4E4E7)),
    BRASS("brass", Color(0xFFD9B97A)),
    ICE("ice", Color(0xFF9DB8FF)),
    LILAC("lilac", Color(0xFFB9A2FF)),
    CORAL("coral", Color(0xFFFF8E78)),
    SAGE("sage", Color(0xFF9FD0AA)),
    FROM_MUSIC("from_music", null),
    ;

    companion object {
        fun decode(raw: String?) = entries.firstOrNull { it.storageKey == raw } ?: SILVER
    }
}

enum class SurfaceMaterial(val storageKey: String) {
    GLASS("glass"),
    SOLID("solid"),
    ;

    companion object {
        fun decode(raw: String?) = entries.firstOrNull { it.storageKey == raw } ?: GLASS
    }
}

enum class BackgroundStyle(val storageKey: String) {
    AURORA("aurora"),
    GRADIENT("gradient"),
    SOLID("solid"),
    PHOTO("photo"),
    ;

    companion object {
        fun decode(raw: String?) = entries.firstOrNull { it.storageKey == raw } ?: SOLID
    }
}

enum class BackgroundMotion(val storageKey: String, val amplitude: Float) {
    ON("on", 1f),
    SUBTLE("subtle", 0.5f),
    OFF("off", 0f),
    ;

    companion object {
        fun decode(raw: String?) = entries.firstOrNull { it.storageKey == raw } ?: ON
    }
}

@Immutable
data class Appearance(
    val style: AppearanceStyle = AppearanceStyle.NIGHT_STUDIO,
    val base: BaseTheme = BaseTheme.OBSIDIAN,
    val accent: AccentChoice = AccentChoice.SILVER,
    val surfaces: SurfaceMaterial = SurfaceMaterial.GLASS,
    val frostedVariant: FrostedGlassStyle = FrostedGlassStyle.WARM_BLUSH_CREAM,
    val background: BackgroundStyle = BackgroundStyle.SOLID,
    val motion: BackgroundMotion = BackgroundMotion.ON,
    val photoUri: String? = null,
) {
    val isFrosted: Boolean get() = style == AppearanceStyle.FROSTED

    companion object {
        val Default = Appearance()
    }
}

/** Every colour a screen may use. Screens read these instead of hex literals. */
@Immutable
data class TempoColors(
    val bg: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val sunken: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textDisabled: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val accentMuted: Color,
    val accentDeep: Color,
    val accentGlow: Color,
    val positive: Color,
    val negative: Color,
    val warning: Color,
    val isFrosted: Boolean,
    val useGlass: Boolean,
)

private val NightTextPrimary = Color(0xFFECE8E1)
private val NightTextSecondary = Color(0xFFA3A6B0)
private val Positive = Color(0xFF8FCB9B)
private val Negative = Color(0xFFFF7A6B)
private val Warning = Color(0xFFFFB37A)
private val WarningBesideBrass = Color(0xFFFF9A7A)
private val FrostedRose = Color(0xFFD69EB3)

/**
 * Clamps an extracted album-art colour into the same lightness / saturation band as the
 * hand-picked accents, so a muddy or neon cover still reads on every base.
 */
fun clampMusicAccent(color: Color): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    hsl[1] = hsl[1].coerceIn(0.35f, 0.75f)
    hsl[2] = hsl[2].coerceIn(0.70f, 0.80f)
    return Color(ColorUtils.HSLToColor(hsl))
}

fun Appearance.colors(musicAccent: Color? = null): TempoColors {
    if (isFrosted) {
        return TempoColors(
            bg = Color(0xFF0A0E0E),
            surface1 = Color(0xFF101414),
            surface2 = Color(0xFF141818),
            surface3 = Color(0xFF181C1C),
            sunken = Color(0xFF080A0A),
            hairline = Color(0x0FE6EAEA),
            hairlineStrong = Color(0x1FE6EAEA),
            textPrimary = Color(0xFFE6EAEA),
            textSecondary = Color(0xFF9AA2A2),
            textTertiary = Color(0xFF8B9494),
            textDisabled = Color(0xFF6B7474),
            accent = FrostedRose,
            onAccent = Color(0xFF0A0E0E),
            accentContainer = Color(0xFF3A1D29),
            accentMuted = Color(0xFFB57890),
            accentDeep = Color(0xFF7D455B),
            accentGlow = FrostedRose.copy(alpha = 0.16f),
            positive = Positive,
            negative = Negative,
            warning = Warning,
            isFrosted = true,
            useGlass = true,
        )
    }
    val accentColor = accent.color ?: musicAccent?.let(::clampMusicAccent) ?: AccentChoice.SILVER.color!!
    return TempoColors(
        bg = base.bg,
        surface1 = base.surface1,
        surface2 = base.surface2,
        surface3 = base.surface3,
        sunken = base.sunken,
        hairline = Color.White.copy(alpha = base.hairlineAlpha),
        hairlineStrong = Color.White.copy(alpha = base.hairlineAlpha + 0.06f),
        textPrimary = NightTextPrimary,
        textSecondary = NightTextSecondary,
        textTertiary = base.textTertiary,
        textDisabled = base.textTertiary.copy(alpha = 0.6f).compositeOver(base.bg),
        accent = accentColor,
        onAccent = base.bg,
        accentContainer = accentColor.copy(alpha = 0.12f).compositeOver(base.surface2),
        accentMuted = accentColor.copy(alpha = 0.6f).compositeOver(base.bg),
        accentDeep = accentColor.copy(alpha = 0.32f).compositeOver(base.bg),
        accentGlow = accentColor.copy(alpha = 0.06f),
        positive = Positive,
        negative = Negative,
        warning = if (accentColor == AccentChoice.BRASS.color) WarningBesideBrass else Warning,
        isFrosted = false,
        useGlass = surfaces == SurfaceMaterial.GLASS,
    )
}

/**
 * The active tokens, held in snapshot state so the legacy top-level colour constants in
 * Color.kt (now getters) recompose when the user changes appearance, without touching
 * their call sites. New code should read [LocalTempoColors] / [Tempo.colors].
 */
object TempoTokens {
    var appearance: Appearance by mutableStateOf(Appearance.Default)
        internal set
    var colors: TempoColors by mutableStateOf(Appearance.Default.colors())
        internal set

    fun apply(appearance: Appearance, musicAccent: Color?) {
        val next = appearance.colors(musicAccent)
        if (this.appearance != appearance) this.appearance = appearance
        if (colors != next) colors = next
    }
}

val LocalTempoColors = staticCompositionLocalOf { Appearance.Default.colors() }
val LocalAppearance = staticCompositionLocalOf { Appearance.Default }
