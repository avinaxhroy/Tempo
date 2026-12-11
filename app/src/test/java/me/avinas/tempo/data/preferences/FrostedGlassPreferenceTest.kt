package me.avinas.tempo.data.preferences

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import me.avinas.tempo.ui.theme.DustyRoseSmokePalette
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import me.avinas.tempo.ui.theme.WarmBlushCreamPalette
import me.avinas.tempo.ui.theme.palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrostedGlassPreferenceTest {
    @Test
    fun nullLegacyOrUnknownPreferenceFallsBackToWarmBlushCreamDefault() {
        assertEquals(FrostedGlassStyle.WARM_BLUSH_CREAM, FrostedGlassPreference.decode(null))
        assertEquals(FrostedGlassStyle.WARM_BLUSH_CREAM, FrostedGlassPreference.decode(""))
        assertEquals(FrostedGlassStyle.WARM_BLUSH_CREAM, FrostedGlassPreference.decode("warm_oat_cream"))
        assertEquals(FrostedGlassStyle.WARM_BLUSH_CREAM, FrostedGlassPreference.decode("WARM_OAT_CREAM"))
        assertEquals(FrostedGlassStyle.WARM_BLUSH_CREAM, FrostedGlassPreference.decode("UNKNOWN_STYLE"))
        assertEquals(FrostedGlassStyle.WARM_BLUSH_CREAM, FrostedGlassStyle.DEFAULT)
    }

    @Test
    fun roundTripsStorageKeysAndEnumNames() {
        assertEquals(
            FrostedGlassStyle.WARM_BLUSH_CREAM,
            FrostedGlassPreference.decode(FrostedGlassStyle.WARM_BLUSH_CREAM.storageKey),
        )
        assertEquals(
            FrostedGlassStyle.DUSTY_ROSE_SMOKE,
            FrostedGlassPreference.decode(FrostedGlassStyle.DUSTY_ROSE_SMOKE.storageKey),
        )
        assertEquals(
            FrostedGlassStyle.DUSTY_ROSE_SMOKE,
            FrostedGlassPreference.decode(FrostedGlassStyle.DUSTY_ROSE_SMOKE.name),
        )
    }

    @Test
    fun styleMapsToMatchingPalette() {
        assertEquals(WarmBlushCreamPalette, FrostedGlassStyle.WARM_BLUSH_CREAM.palette())
        assertEquals(DustyRoseSmokePalette, FrostedGlassStyle.DUSTY_ROSE_SMOKE.palette())
        assertFalse(WarmBlushCreamPalette.isDarkGlass)
        assertTrue(DustyRoseSmokePalette.isDarkGlass)
    }

    @Test
    fun bothPalettesMaintainGlassyEyeComfortOpticalBounds() {
        val palettes = listOf(WarmBlushCreamPalette, DustyRoseSmokePalette)
        palettes.forEach { p ->
            assertTrue("saturation ${p.saturation} exceeds comfort bound", p.saturation <= 1.50f)
            assertTrue("brightness ${p.brightness} exceeds comfort bound", p.brightness <= 1.15f)
            assertTrue("topRim alpha ${p.topRimColor.alpha} exceeds comfort bound", p.topRimColor.alpha <= 0.45f)
            assertTrue("sheen alpha ${p.sheenAlpha} exceeds comfort bound", p.sheenAlpha <= 0.16f)
        }
        assertTrue(
            "WarmBlushCream mid alpha ${WarmBlushCreamPalette.bodyMid.alpha} should remain translucent",
            WarmBlushCreamPalette.bodyMid.alpha in 0.54f..0.72f,
        )
    }

    @Test
    fun bothPalettesMaintainAccessibleTextContrastOverDarkAndMidBackdrops() {
        val backdrops = listOf(Color(0xFF0A0E0E), Color(0xFF7A6A72))
        val palettes = listOf(WarmBlushCreamPalette, DustyRoseSmokePalette)

        backdrops.forEach { backdrop ->
            palettes.forEach { p ->
                val bodySurface = p.bodyMid.compositeOver(backdrop)
                val cardSurface = p.cardLiveMid.compositeOver(backdrop)
                val wellSurface = p.wellFill.compositeOver(bodySurface)

                listOf(bodySurface, cardSurface, wellSurface).forEach { bg ->
                    val inkRatio = contrastRatio(p.ink, bg)
                    val secondaryRatio = contrastRatio(p.inkSecondary, bg)
                    val mutedRatio = contrastRatio(p.inkMuted, bg)
                    assertTrue("ink contrast $inkRatio < 4.5 on $bg", inkRatio >= 4.5f)
                    assertTrue("inkSecondary contrast $secondaryRatio < 4.0 on $bg", secondaryRatio >= 4.0f)
                    assertTrue("inkMuted contrast $mutedRatio < 4.0 on $bg", mutedRatio >= 4.0f)
                }
            }
        }
    }

    private fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = foreground.luminance()
        val l2 = background.luminance()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }
}
