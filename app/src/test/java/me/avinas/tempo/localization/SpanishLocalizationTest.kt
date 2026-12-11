package me.avinas.tempo.localization

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import me.avinas.tempo.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es", application = Application::class)
class SpanishLocalizationTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `spanish strings are packaged and resolve in spanish`() {
        val res = context.resources

        assertEquals("Ajustes", res.getString(R.string.home_settings))
        assertEquals("Inicio", res.getString(R.string.nav_home))
        assertEquals("Estadísticas", res.getString(R.string.nav_stats))
        assertEquals("Historial", res.getString(R.string.nav_history))
        assertEquals("Tú", res.getString(R.string.nav_you))
        assertEquals("Datos y privacidad", res.getString(R.string.settings_group_data_privacy))
        assertEquals("Español", res.getString(R.string.settings_language_spanish))
        assertEquals("Tratar a Artist como pódcast", res.getString(R.string.history_artist_is_podcast, "Artist"))
        assertEquals("Tratar a Author como audiolibro", res.getString(R.string.history_artist_is_audiobook, "Author"))
        assertEquals("Eso es 1 hora de música", res.getQuantityString(R.plurals.story_hours_of_music, 1, 1))
        assertEquals("El Melómano", res.getString(R.string.personality_the_melophile_name))
        assertTrue(
            res.getString(R.string.analytics_disclosure_settings_hint)
                .contains("Datos y privacidad"),
        )
        assertEquals("Informe de diagnóstico", res.getString(R.string.diagnostics_title))
    }

    @Test
    fun `spanish plurals select one many and other forms accurately`() {
        val res = context.resources

        assertEquals("1 reproducción", res.getQuantityString(R.plurals.stats_play_count, 1, 1))
        assertEquals("2 reproducciones", res.getQuantityString(R.plurals.stats_play_count, 2, 2))
        assertEquals("1000000 de reproducciones", res.getQuantityString(R.plurals.stats_play_count, 1_000_000, 1_000_000))

        assertEquals("1 canción", res.getQuantityString(R.plurals.today_tracks_count, 1, 1))
        assertEquals("12 canciones", res.getQuantityString(R.plurals.today_tracks_count, 12, 12))

        assertEquals("+1 artista nuevo hasta ahora", res.getQuantityString(R.plurals.story_new_artists_chip, 1, 1, "hasta ahora"))
        assertEquals("+4 artistas nuevos hasta ahora", res.getQuantityString(R.plurals.story_new_artists_chip, 4, 4, "hasta ahora"))
    }

    @Test
    fun `formatted spanish strings and liner notes serif substrings resolve cleanly`() {
        val res = context.resources

        val monthlyLock = res.getString(R.string.spotlight_lock_monthly, "octubre", "oct.", 31)
        assertTrue(monthlyLock.contains("octubre"))
        assertTrue(monthlyLock.contains("31"))
        assertNotEquals("Your octubre Wrapped arrives on oct. 31", monthlyLock)

        val todayCount = res.getQuantityString(R.plurals.today_plays_recorded, 14, 14)
        assertEquals("14 reproducciones registradas hoy", todayCount)

        val serifPairs = listOf(
            R.string.ln_home_headline_week to R.string.ln_home_headline_week_serif,
            R.string.ln_home_headline_month to R.string.ln_home_headline_month_serif,
            R.string.ln_home_headline_year to R.string.ln_home_headline_year_serif,
            R.string.ln_home_headline_all to R.string.ln_home_headline_all_serif,
            R.string.ln_home_headline_first to R.string.ln_home_headline_first_serif,
            R.string.ln_stats_headline_charts to R.string.ln_stats_headline_charts_serif,
            R.string.ln_history_headline to R.string.ln_history_headline_serif,
            R.string.ln_stats_headline_patterns to R.string.ln_stats_headline_patterns_serif,
            R.string.onb_cover_headline to R.string.onb_cover_serif,
            R.string.onb_how_headline to R.string.onb_how_serif,
            R.string.onb_setup_headline to R.string.onb_setup_serif,
            R.string.onb_ready_headline to R.string.onb_ready_serif,
        )
        for ((headlineId, serifId) in serifPairs) {
            val headline = res.getString(headlineId)
            val serif = res.getString(serifId)
            assertTrue("Expected '$serif' in '$headline'", headline.contains(serif))
        }
    }
}
