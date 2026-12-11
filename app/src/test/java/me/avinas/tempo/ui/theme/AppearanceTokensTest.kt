package me.avinas.tempo.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/** Every appearance a user can pick must keep text and the accent readable. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppearanceTokensTest {
    private fun contrast(fg: Color, bg: Color): Double {
        val a = fg.compositeOver(bg).luminance() + 0.05
        val b = bg.luminance() + 0.05
        return maxOf(a, b) / minOf(a, b)
    }

    private fun allAppearances(): List<Appearance> =
        BaseTheme.entries.flatMap { base ->
            AccentChoice.entries.filter { it.color != null }.map { accent -> Appearance(base = base, accent = accent) }
        } + FrostedGlassStyle.entries.map { Appearance(style = AppearanceStyle.FROSTED, frostedVariant = it) }

    @Test
    fun textAndAccentMeetContrastOnEveryAppearance() {
        allAppearances().forEach { a ->
            val c = a.colors()
            val name = "${a.style}/${a.base}/${a.accent}"
            listOf(c.bg, c.surface1, c.surface2).forEach { surface ->
                assertTrue("$name primary", contrast(c.textPrimary, surface) >= 7.0)
                assertTrue("$name secondary", contrast(c.textSecondary, surface) >= 4.5)
                assertTrue("$name tertiary", contrast(c.textTertiary, surface) >= 4.5)
                assertTrue("$name accent", contrast(c.accent, surface) >= 4.5)
            }
            assertTrue("$name onAccent", contrast(c.onAccent, c.accent) >= 4.5)
            assertTrue("$name accent on container", contrast(c.accent, c.accentContainer) >= 4.5)
        }
    }

    @Test
    fun musicAccentStaysReadableForAnyArtwork() {
        val random = Random(42)
        repeat(300) {
            val raw = Color(random.nextFloat(), random.nextFloat(), random.nextFloat())
            BaseTheme.entries.forEach { base ->
                val c = Appearance(base = base, accent = AccentChoice.FROM_MUSIC).colors(musicAccent = raw)
                assertTrue("$raw on $base", contrast(c.accent, c.bg) >= 4.5)
                assertTrue("$raw onAccent", contrast(c.onAccent, c.accent) >= 4.5)
            }
        }
    }

    /** Text and icons inside a bar, pill or tab bar must read on that glass, light or dark. */
    @Test
    fun contentOnGlassMeetsContrastOnEveryAppearance() {
        allAppearances().forEach { a ->
            val page = a.colors()
            val glass = a.glassPalette(page)
            val on = page.onGlass(glass)
            val name = "${a.style}/${a.base}/${a.frostedVariant}"
            // The opaque fallback body, and the live body over the darkest and lightest page surface.
            val bodies = listOf(glass.fallbackBodyTop, glass.fallbackBodyMid, glass.fallbackBodyBottom).map { it.compositeOver(page.bg) } +
                listOf(glass.bodyTop, glass.bodyMid, glass.bodyBottom).flatMap { listOf(it.compositeOver(page.bg), it.compositeOver(page.surface2)) }
            bodies.forEach { body ->
                assertTrue("$name primary on glass ${contrast(on.textPrimary, body)}", contrast(on.textPrimary, body) >= 7.0)
                assertTrue("$name tertiary on glass", contrast(on.textTertiary, body) >= 4.5)
                assertTrue("$name accent on glass", contrast(on.accent, body) >= 3.0)
            }
        }
    }
}
