package me.avinas.tempo.ui.components

import androidx.compose.ui.graphics.Color
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.share.ArtworkPalette
import me.avinas.tempo.ui.components.share.luma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotlightRecapPaletteTest {

    private val warmSienna = ArtworkPalette(
        darkest = Color(0xFF28100A),
        lightest = Color(0xFFE0A488),
        vivid = Color(0xFFC85A2C),
        dominant = Color(0xFF7B3F2A),
        hue = 18f,
        saturation = 0.65f,
    )
    private val deepCobalt = ArtworkPalette(
        darkest = Color(0xFF0A1422),
        lightest = Color(0xFF8DB4CC),
        vivid = Color(0xFF1E56A0),
        dominant = Color(0xFF2E4A62),
        hue = 212f,
        saturation = 0.55f,
    )
    private val ochreGold = ArtworkPalette(
        darkest = Color(0xFF241608),
        lightest = Color(0xFFE6C58E),
        vivid = Color(0xFFC98A32),
        dominant = Color(0xFF8A5A2B),
        hue = 32f,
        saturation = 0.68f,
    )

    @Test
    fun emptyArtworkFallsBackToDistinctPeriodPalettes() {
        val weekly = deriveRecapMeshPalette(emptyList(), TimeRange.THIS_WEEK)
        val monthly = deriveRecapMeshPalette(emptyList(), TimeRange.THIS_MONTH)
        val yearly = deriveRecapMeshPalette(emptyList(), TimeRange.THIS_YEAR)
        val allTime = deriveRecapMeshPalette(emptyList(), TimeRange.ALL_TIME)

        assertEquals(fallbackRecapMeshPalette(TimeRange.THIS_WEEK), weekly)
        assertEquals(fallbackRecapMeshPalette(TimeRange.THIS_MONTH), monthly)
        assertEquals(fallbackRecapMeshPalette(TimeRange.THIS_YEAR), yearly)
        assertEquals(fallbackRecapMeshPalette(TimeRange.ALL_TIME), allTime)

        assertNotEquals(weekly.primary, monthly.primary)
        assertNotEquals(monthly.primary, yearly.primary)
        assertNotEquals(yearly.primary, allTime.primary)
    }

    @Test
    fun singleAndTwoCoverArtworkDeriveDistinctHarmonicStops() {
        val singleCover = deriveRecapMeshPalette(listOf(warmSienna), TimeRange.THIS_WEEK)
        assertTrue(luma(singleCover.base) < 0.08f)
        assertTrue(luma(singleCover.primary) in 0.12f..0.46f)
        assertTrue(luma(singleCover.secondary) in 0.14f..0.52f)
        assertTrue(luma(singleCover.glow) in 0.16f..0.56f)
        assertNotEquals(singleCover.primary, singleCover.secondary)
        assertNotEquals(singleCover.secondary, singleCover.glow)

        val twoCovers = deriveRecapMeshPalette(listOf(warmSienna, deepCobalt), TimeRange.THIS_WEEK)
        assertNotEquals(singleCover.secondary, twoCovers.secondary)
        assertTrue(luma(twoCovers.secondary) in 0.14f..0.52f)
        assertTrue(luma(twoCovers.glow) in 0.16f..0.56f)
    }

    @Test
    fun multiCoverArtworkDrivesDistinctDynamicGradientStops() {
        val derived = deriveRecapMeshPalette(
            artPalettes = listOf(warmSienna, deepCobalt, ochreGold),
            timeRange = TimeRange.THIS_WEEK,
        )
        val fallback = fallbackRecapMeshPalette(TimeRange.THIS_WEEK)

        assertNotEquals(fallback, derived)
        assertTrue("Base corner anchor must stay dark for contrast", luma(derived.base) < 0.08f)
        assertTrue("Primary lobe must stay readable under light text", luma(derived.primary) in 0.12f..0.46f)
        assertTrue("Secondary lobe must stay readable", luma(derived.secondary) in 0.14f..0.52f)
        assertTrue("Glow lobe must stay conditioned", luma(derived.glow) in 0.16f..0.56f)
        assertNotEquals(derived.primary, derived.secondary)
        assertNotEquals(derived.secondary, derived.glow)
    }

    @Test
    fun blindingWhiteCoverIsConditionedToKeepLightTextLegible() {
        val blownOutWhite = ArtworkPalette(
            darkest = Color(0xFFEAEAEA),
            lightest = Color(0xFFFFFFFF),
            vivid = Color(0xFFFBFBFB),
            dominant = Color(0xFFF5F5F5),
            hue = 0f,
            saturation = 0.01f,
        )

        val derived = deriveRecapMeshPalette(listOf(blownOutWhite), TimeRange.THIS_MONTH)

        assertTrue("Even white album art keeps dark base", luma(derived.base) < 0.10f)
        assertTrue("Primary tone is capped below 0.46 luma", luma(derived.primary) <= 0.46f)
        assertTrue("Glow tone is capped below 0.56 luma", luma(derived.glow) <= 0.56f)
    }

    @Test
    fun pitchBlackCoverIsLiftedSoLobesDoNotCollapse() {
        val pureBlack = ArtworkPalette(
            darkest = Color(0xFF000000),
            lightest = Color(0xFF0A0A0A),
            vivid = Color(0xFF080808),
            dominant = Color(0xFF050505),
            hue = 220f,
            saturation = 0.05f,
        )

        val derived = deriveRecapMeshPalette(listOf(pureBlack), TimeRange.THIS_YEAR)

        assertTrue("Primary tone lifts out of pitch black", luma(derived.primary) >= 0.12f)
        assertTrue("Glow tone lifts out of pitch black", luma(derived.glow) >= 0.16f)
    }
}
