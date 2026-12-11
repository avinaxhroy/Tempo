package me.avinas.tempo.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class FrostedGlassStyle(val storageKey: String) {
    WARM_BLUSH_CREAM("warm_blush_cream"),
    DUSTY_ROSE_SMOKE("dusty_rose_smoke"),
    ;

    companion object {
        val DEFAULT = WARM_BLUSH_CREAM

        fun decode(raw: String?): FrostedGlassStyle =
            entries.firstOrNull { it.storageKey == raw || it.name == raw } ?: DEFAULT
    }
}

@Immutable
data class FrostedGlassPalette(
    val blurRadius: Dp,
    val compactBlurRadius: Dp,
    val saturation: Float,
    val brightness: Float,
    val bodyTop: Color,
    val bodyMid: Color,
    val bodyBottom: Color,
    val bodyFocusedTop: Color,
    val bodyFocusedMid: Color,
    val bodyFocusedBottom: Color,
    val fallbackBodyTop: Color,
    val fallbackBodyMid: Color,
    val fallbackBodyBottom: Color,
    val fallbackFocusedTop: Color,
    val fallbackFocusedMid: Color,
    val fallbackFocusedBottom: Color,
    val cardLiveTop: Color,
    val cardLiveMid: Color,
    val cardLiveBottom: Color,
    val cardFallbackTop: Color,
    val cardFallbackMid: Color,
    val cardFallbackBottom: Color,
    val veilTop: Color,
    val veilMid: Color,
    val veilBottom: Color,
    val sheenColor: Color,
    val sheenAlpha: Float,
    val topRimColor: Color,
    val softBevelColor: Color,
    val bottomRimShadow: Color,
    val veilRimColor: Color,
    val discTop: Color,
    val discBottom: Color,
    val discActiveTop: Color,
    val discActiveBottom: Color,
    val fallbackDiscTop: Color,
    val fallbackDiscBottom: Color,
    val wellFill: Color,
    val wellFocusedFill: Color,
    val wellCardFill: Color,
    val wellTopShadow: Color,
    val wellBottomCatchLight: Color,
    val grooveDark: Color,
    val grooveLight: Color,
    val clearButtonBg: Color,
    val activeKeyTop: Color,
    val activeKeyBottom: Color,
    val activeKeyText: Color,
    val activeKeySheenAlpha: Float,
    val activeKeyTopRim: Color,
    val activeKeyBottomShadow: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val accentInk: Color,
    val cardAccentInk: Color,
    val successInk: Color,
    val goldInk: Color,
    val starGold: Color,
    val starEmpty: Color,
    val track: Color,
    val pillTextColor: Color,
    val completedCardTint: Color,
    val isDarkGlass: Boolean,
)

/** L5 · Warm Blush Cream: translucent rose-cream silk glass with dark ink and gentle glare control. */
val WarmBlushCreamPalette = FrostedGlassPalette(
    blurRadius = 18.dp,
    compactBlurRadius = 14.dp,
    saturation = 1.38f,
    brightness = 1.06f,
    bodyTop = Color(0xD0EFE1E4),
    bodyMid = Color(0xB7E2D2D6),
    bodyBottom = Color(0xCCE8D8DC),
    bodyFocusedTop = Color(0xC7F4E6E9),
    bodyFocusedMid = Color(0xB8E7D8DC),
    bodyFocusedBottom = Color(0xC0EDE0E3),
    fallbackBodyTop = Color(0xE8EADBDE),
    fallbackBodyMid = Color(0xDCD8C8CC),
    fallbackBodyBottom = Color(0xE0E0D0D4),
    fallbackFocusedTop = Color(0xF0F2E4E8),
    fallbackFocusedMid = Color(0xE6E3D4D8),
    fallbackFocusedBottom = Color(0xECEBDCE0),
    cardLiveTop = Color(0xB3EFE1E4),
    cardLiveMid = Color(0xA3E2D2D6),
    cardLiveBottom = Color(0xABE8D8DC),
    cardFallbackTop = Color(0xDCEADBDE),
    cardFallbackMid = Color(0xD1D8C8CC),
    cardFallbackBottom = Color(0xD6E0D0D4),
    veilTop = Color(0x3BEADBDE),
    veilMid = Color(0x26D8C8CC),
    veilBottom = Color(0x30E0D0D4),
    sheenColor = Color(0xFFFFF4F7),
    sheenAlpha = 0.12f,
    topRimColor = Color(0x61FFF4F7),
    softBevelColor = Color(0x1AFFF4F7),
    bottomRimShadow = Color(0x281C1016),
    veilRimColor = Color(0x42FFF4F7),
    discTop = Color(0xC7F4E7EA),
    discBottom = Color(0xB0DFCFD3),
    discActiveTop = Color(0xD9E8BFD1),
    discActiveBottom = Color(0xC7D8A3BA),
    fallbackDiscTop = Color(0xF0F4E7EA),
    fallbackDiscBottom = Color(0xE3D8C8CC),
    wellFill = Color(0x141C1016),
    wellFocusedFill = Color(0x1C1C1016),
    wellCardFill = Color(0x171C1016),
    wellTopShadow = Color(0x261C1016),
    wellBottomCatchLight = Color(0x6BFFF4F7),
    grooveDark = Color(0x281C1016),
    grooveLight = Color(0x5CFFF4F7),
    clearButtonBg = Color(0x1F1C1016),
    activeKeyTop = Color(0xF0281B22),
    activeKeyBottom = Color(0xF8170F13),
    activeKeyText = Color(0xFFF5ECEF),
    activeKeySheenAlpha = 0.14f,
    activeKeyTopRim = Color(0x38FFF4F7),
    activeKeyBottomShadow = Color(0x73000000),
    ink = Color(0xFF140C10),
    inkSecondary = Color(0xFF281B22),
    inkMuted = Color(0xFF35252D),
    accentInk = Color(0xFF6E163B),
    cardAccentInk = Color(0xFF6E163B),
    successInk = Color(0xFF0E4D31),
    goldInk = Color(0xFF6B3E06),
    starGold = Color(0xFF9E610B),
    starEmpty = Color(0x381A1116),
    track = Color(0x291A1116),
    pillTextColor = Color(0xFFF5ECEF),
    completedCardTint = Color(0xFFB8E2CC),
    isDarkGlass = false,
)

/** C2 · Dusty Rose Smoke: low-glare plum-rose dark smoked glass with soft light ink. */
val DustyRoseSmokePalette = FrostedGlassPalette(
    blurRadius = 22.dp,
    compactBlurRadius = 16.dp,
    saturation = 1.30f,
    brightness = 0.90f,
    bodyTop = Color(0xB82A1C23),
    bodyMid = Color(0xA3161014),
    bodyBottom = Color(0xB31E141A),
    bodyFocusedTop = Color(0xCC35222C),
    bodyFocusedMid = Color(0xBA1E151B),
    bodyFocusedBottom = Color(0xC4281A22),
    fallbackBodyTop = Color(0xE82A1C23),
    fallbackBodyMid = Color(0xDE181115),
    fallbackBodyBottom = Color(0xE320151C),
    fallbackFocusedTop = Color(0xF035232C),
    fallbackFocusedMid = Color(0xE822171D),
    fallbackFocusedBottom = Color(0xEC2B1C24),
    cardLiveTop = Color(0xB82A1C23),
    cardLiveMid = Color(0xA3161014),
    cardLiveBottom = Color(0xB31E141A),
    cardFallbackTop = Color(0xDE2B1D24),
    cardFallbackMid = Color(0xD41A1217),
    cardFallbackBottom = Color(0xDA22171E),
    veilTop = Color(0x781C1318),
    veilMid = Color(0x61100B0E),
    veilBottom = Color(0x6B160F13),
    sheenColor = Color(0xFFF4D4E2),
    sheenAlpha = 0.065f,
    topRimColor = Color(0x2EECC4D4),
    softBevelColor = Color(0x0AECC4D4),
    bottomRimShadow = Color(0x5C080406),
    veilRimColor = Color(0x24ECC4D4),
    discTop = Color(0xC7422C36),
    discBottom = Color(0xB826191F),
    discActiveTop = Color(0xCC6B3A4E),
    discActiveBottom = Color(0xBA4E2738),
    fallbackDiscTop = Color(0xE63E2933),
    fallbackDiscBottom = Color(0xDE26191F),
    wellFill = Color(0x660E080B),
    wellFocusedFill = Color(0x880B0609),
    wellCardFill = Color(0x660E080B),
    wellTopShadow = Color(0x47000000),
    wellBottomCatchLight = Color(0x24ECC4D4),
    grooveDark = Color(0x4D080406),
    grooveLight = Color(0x24ECC4D4),
    clearButtonBg = Color(0x2EF0EAEC),
    activeKeyTop = Color(0xF0472D39),
    activeKeyBottom = Color(0xF8311E27),
    activeKeyText = Color(0xFFF5ECF0),
    activeKeySheenAlpha = 0.10f,
    activeKeyTopRim = Color(0x38ECC4D4),
    activeKeyBottomShadow = Color(0x73000000),
    ink = Color(0xFFF6F0F2),
    inkSecondary = Color(0xFFDDD2D7),
    inkMuted = Color(0xFFC4B6BC),
    accentInk = Color(0xFFF0B7CE),
    cardAccentInk = Color(0xFFF0B7CE),
    successInk = Color(0xFF73D6A4),
    goldInk = Color(0xFFF2C572),
    starGold = Color(0xFFF5C76B),
    starEmpty = Color(0x38F0EAEC),
    track = Color(0x26F0EAEC),
    pillTextColor = Color(0xFF161014),
    completedCardTint = Color(0xFF234D3A),
    isDarkGlass = true,
)

fun FrostedGlassStyle.palette(): FrostedGlassPalette =
    when (this) {
        FrostedGlassStyle.WARM_BLUSH_CREAM -> WarmBlushCreamPalette
        FrostedGlassStyle.DUSTY_ROSE_SMOKE -> DustyRoseSmokePalette
    }

val LocalFrostedGlassStyle = compositionLocalOf { FrostedGlassStyle.DEFAULT }
val LocalFrostedGlassPalette = compositionLocalOf { nightGlassPalette(Appearance.Default.colors()) }

/**
 * Night Studio's glass: dark ink body over the moving background, the accent only on the
 * selected key. With [TempoColors.useGlass] off every body is opaque, so no blur shows.
 */
fun nightGlassPalette(c: TempoColors): FrostedGlassPalette {
    val glass = c.useGlass
    fun body(alpha: Float) = if (glass) c.bg.copy(alpha = alpha) else c.surface1
    fun card(alpha: Float) = if (glass) c.surface1.copy(alpha = alpha) else c.surface1
    val keyTop = c.accent.copy(alpha = 0.22f).compositeOver(c.surface2)
    val keyBottom = c.accent.copy(alpha = 0.16f).compositeOver(c.surface2)
    return FrostedGlassPalette(
        blurRadius = 24.dp,
        compactBlurRadius = 18.dp,
        saturation = 1.15f,
        brightness = 0.92f,
        bodyTop = body(0.74f),
        bodyMid = body(0.68f),
        bodyBottom = body(0.76f),
        bodyFocusedTop = if (glass) c.surface2.copy(alpha = 0.86f) else c.surface2,
        bodyFocusedMid = if (glass) c.surface2.copy(alpha = 0.80f) else c.surface2,
        bodyFocusedBottom = if (glass) c.surface2.copy(alpha = 0.86f) else c.surface2,
        fallbackBodyTop = c.surface1.copy(alpha = 0.97f),
        fallbackBodyMid = c.surface1.copy(alpha = 0.95f),
        fallbackBodyBottom = c.surface1.copy(alpha = 0.97f),
        fallbackFocusedTop = c.surface2,
        fallbackFocusedMid = c.surface2,
        fallbackFocusedBottom = c.surface2,
        cardLiveTop = card(0.84f),
        cardLiveMid = card(0.78f),
        cardLiveBottom = card(0.84f),
        cardFallbackTop = c.surface1,
        cardFallbackMid = c.surface1,
        cardFallbackBottom = c.surface1,
        veilTop = c.surface1.copy(alpha = 0.50f),
        veilMid = c.surface1.copy(alpha = 0.40f),
        veilBottom = c.surface1.copy(alpha = 0.46f),
        sheenColor = Color.White,
        sheenAlpha = 0.03f,
        topRimColor = c.hairlineStrong,
        softBevelColor = Color.White.copy(alpha = 0.03f),
        bottomRimShadow = Color.Black.copy(alpha = 0.35f),
        veilRimColor = c.hairline,
        discTop = c.surface3,
        discBottom = c.surface2,
        discActiveTop = keyTop,
        discActiveBottom = keyBottom,
        fallbackDiscTop = c.surface3,
        fallbackDiscBottom = c.surface2,
        wellFill = c.sunken.copy(alpha = 0.55f),
        wellFocusedFill = c.sunken.copy(alpha = 0.72f),
        wellCardFill = c.sunken.copy(alpha = 0.50f),
        wellTopShadow = Color.Black.copy(alpha = 0.30f),
        wellBottomCatchLight = c.hairline,
        grooveDark = Color.Black.copy(alpha = 0.35f),
        grooveLight = c.hairline,
        clearButtonBg = Color.White.copy(alpha = 0.08f),
        activeKeyTop = keyTop,
        activeKeyBottom = keyBottom,
        activeKeyText = c.accent,
        activeKeySheenAlpha = 0.05f,
        activeKeyTopRim = c.accent.copy(alpha = 0.20f),
        activeKeyBottomShadow = Color.Black.copy(alpha = 0.40f),
        ink = c.textPrimary,
        inkSecondary = c.textSecondary,
        inkMuted = c.textTertiary,
        accentInk = c.accent,
        cardAccentInk = c.accent,
        successInk = c.positive,
        goldInk = c.accent,
        starGold = c.accent,
        starEmpty = Color.White.copy(alpha = 0.14f),
        track = c.surface3,
        pillTextColor = c.onAccent,
        completedCardTint = c.positive.copy(alpha = 0.22f).compositeOver(c.surface1),
        isDarkGlass = true,
    )
}

/** The glass recipe every floating bar, pill and key reads, for the active appearance. */
fun Appearance.glassPalette(c: TempoColors): FrostedGlassPalette =
    if (isFrosted) frostedVariant.palette() else nightGlassPalette(c)

/**
 * The tokens for content drawn on this glass body. Dark glass keeps the page tokens; a light glass
 * (Warm Blush Cream) swaps in its dark inks, so text, icons and fields inside a bar stay readable.
 */
fun TempoColors.onGlass(palette: FrostedGlassPalette): TempoColors {
    if (palette.isDarkGlass) return this
    val glass = palette.fallbackBodyTop.copy(alpha = 1f)
    return copy(
        bg = glass,
        surface1 = palette.ink.copy(alpha = 0.06f).compositeOver(glass),
        surface2 = palette.ink.copy(alpha = 0.10f).compositeOver(glass),
        surface3 = palette.ink.copy(alpha = 0.16f).compositeOver(glass),
        sunken = palette.ink.copy(alpha = 0.08f).compositeOver(glass),
        hairline = palette.ink.copy(alpha = 0.12f),
        hairlineStrong = palette.ink.copy(alpha = 0.20f),
        textPrimary = palette.ink,
        textSecondary = palette.inkSecondary,
        textTertiary = palette.inkMuted,
        textDisabled = palette.inkMuted.copy(alpha = 0.55f).compositeOver(glass),
        accent = palette.accentInk,
        onAccent = palette.pillTextColor,
        accentContainer = palette.accentInk.copy(alpha = 0.14f).compositeOver(glass),
        accentMuted = palette.accentInk.copy(alpha = 0.7f).compositeOver(glass),
        accentDeep = palette.accentInk,
        accentGlow = palette.accentInk.copy(alpha = 0.08f),
        positive = palette.successInk,
    )
}
