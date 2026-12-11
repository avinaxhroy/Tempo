package me.avinas.tempo.ui.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtPaletteTest {
    private fun hsl(c: Color) = rgbToHsl(c.red, c.green, c.blue)

    @Test
    fun neonCoversAreCalmedIntoTheBand() {
        val p = buildArtPalette(listOf(Color(0xFFFF0040), Color(0xFF00FFEE), Color(0xFFFFFF00)), Color.Gray)
        val (_, s, l) = hsl(p.glow)
        assertTrue("glow lightness $l", l in 0.33f..0.45f)
        assertTrue("glow saturation $s", s <= 0.41f)
        assertTrue(hsl(p.mid).third in 0.23f..0.33f)
        assertTrue(hsl(p.deep).third in 0.11f..0.19f)
    }

    @Test
    fun greyPhotosStayNeutralInsteadOfInventingAHue() {
        val p = buildArtPalette(listOf(Color(0xFF8A8A8A), Color(0xFF2E2E2E)), Color(0xFF9DB8FF))
        assertTrue("grey stays low saturation", hsl(p.glow).second < 0.15f)
    }

    @Test
    fun darkMuddyCoversAreLiftedSoTheyStillGlow() {
        val p = buildArtPalette(listOf(Color(0xFF1A0E06)), Color.Gray)
        assertTrue(hsl(p.glow).third >= 0.33f)
    }

    @Test
    fun hslRoundTrips() {
        val c = Color(0xFF3366CC)
        val (h, s, l) = hsl(c)
        val back = hslToColor(h, s, l)
        assertTrue(kotlin.math.abs(back.red - c.red) < 0.01f && kotlin.math.abs(back.blue - c.blue) < 0.01f)
    }
}
