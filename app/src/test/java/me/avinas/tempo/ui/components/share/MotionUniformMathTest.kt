package me.avinas.tempo.ui.components.share

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MotionUniformMathTest {

    @Test
    fun `ditheringStops produces bounded clamped stops for dark and light pages`() {
        val darkPalette =
            MotionPalette(
                isDark = true,
                background = Color(0xFF0B0B0C),
                primary = Color(0xFFF43F5E),
                secondary = Color(0xFFFDA4AF),
                crest = Color(0xFFFFFFFF),
                horizon = Color(0xFF6D28D9),
                deep = Color(0xFF1E1B4B),
                source = MotionPalette.Source.ARTWORK,
            )
        val darkStops = MotionUniformMath.ditheringStops(darkPalette)
        assertEquals(9, darkStops.size)
        darkStops.forEach { assertTrue("Stop channel out of [0,1]: $it", it in 0f..1f) }
        val l2 = 0.2126f * darkStops[3] + 0.7152f * darkStops[4] + 0.0722f * darkStops[5]
        val l3 = 0.2126f * darkStops[6] + 0.7152f * darkStops[7] + 0.0722f * darkStops[8]
        assertTrue("Dark page stop 2 luma must be capped <= 0.45 (was $l2)", l2 <= 0.451f)
        assertTrue("Dark page stop 3 luma must be capped <= 0.58 (was $l3)", l3 <= 0.581f)

        val lightPalette = darkPalette.copy(isDark = false, background = Color(0xFFF8F6F2))
        val lightStops = MotionUniformMath.ditheringStops(lightPalette)
        assertEquals(9, lightStops.size)
        lightStops.forEach { assertTrue("Light stop channel out of [0,1]: $it", it in 0f..1f) }
    }

    @Test
    fun `oklabChord produces exact target lightness and chroma for saturated and gray primaries`() {
        val chord = MotionUniformMath.oklabChord(Color(0xFF5227FF))
        assertEquals(12, chord.size)
        val expectedL = floatArrayOf(0.44f, 0.97f, 0.86f, 0.74f)
        val expectedC = floatArrayOf(0.21f, 0.018f, 0.085f, 0.155f)
        for (i in 0 until 4) {
            assertEquals(expectedL[i], chord[i * 3], 1e-5f)
            assertEquals(expectedC[i], hypot(chord[i * 3 + 1], chord[i * 3 + 2]), 1e-4f)
        }

        // Neutral gray falls back cleanly to unit +a axis with non-NaN values.
        val grayChord = MotionUniformMath.oklabChord(Color(0xFF808080))
        grayChord.forEach { assertTrue("Expected finite OKLab value", it.isFinite()) }
        for (i in 0 until 4) {
            assertEquals(expectedC[i], hypot(grayChord[i * 3 + 1], grayChord[i * 3 + 2]), 1e-4f)
        }
    }
}
