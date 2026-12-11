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
@Config(sdk = [35], qualifiers = "ru", application = Application::class)
class RussianLocalizationTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `russian strings are packaged and resolve in russian`() {
        val res = context.resources

        assertEquals("Настройки", res.getString(R.string.home_settings))
        assertEquals("Главная", res.getString(R.string.nav_home))
        assertEquals("Статистика", res.getString(R.string.nav_stats))
        assertEquals("История", res.getString(R.string.nav_history))
        assertEquals("Вы", res.getString(R.string.nav_you))
        assertEquals("Данные и конфиденциальность", res.getString(R.string.settings_group_data_privacy))
        assertEquals("Русский", res.getString(R.string.settings_language_russian))
        assertEquals("Считать Artist подкастом", res.getString(R.string.history_artist_is_podcast, "Artist"))
        assertEquals("Считать Author аудиокнигой", res.getString(R.string.history_artist_is_audiobook, "Author"))
        assertEquals("Это 1 час музыки", res.getQuantityString(R.plurals.story_hours_of_music, 1, 1))
        assertEquals("Меломан", res.getString(R.string.personality_melophile_title))
        assertTrue(
            res.getString(R.string.analytics_disclosure_settings_hint)
                .contains("Данные и конфиденциальность"),
        )
    }

    @Test
    fun `russian plurals select one few and many forms accurately`() {
        val res = context.resources

        assertEquals("1 прослушивание", res.getQuantityString(R.plurals.stats_play_count, 1, 1))
        assertEquals("2 прослушивания", res.getQuantityString(R.plurals.stats_play_count, 2, 2))
        assertEquals("5 прослушиваний", res.getQuantityString(R.plurals.stats_play_count, 5, 5))
        assertEquals("11 прослушиваний", res.getQuantityString(R.plurals.stats_play_count, 11, 11))
        assertEquals("21 прослушивание", res.getQuantityString(R.plurals.stats_play_count, 21, 21))

        assertEquals("1 трек", res.getQuantityString(R.plurals.today_tracks_count, 1, 1))
        assertEquals("3 трека", res.getQuantityString(R.plurals.today_tracks_count, 3, 3))
        assertEquals("12 треков", res.getQuantityString(R.plurals.today_tracks_count, 12, 12))

        assertEquals("+1 новый исполнитель · За всё время", res.getQuantityString(R.plurals.story_new_artists_chip, 1, 1, "За всё время"))
        assertEquals("+4 новых исполнителя · За всё время", res.getQuantityString(R.plurals.story_new_artists_chip, 4, 4, "За всё время"))
        assertEquals("+7 новых исполнителей · За всё время", res.getQuantityString(R.plurals.story_new_artists_chip, 7, 7, "За всё время"))
    }

    @Test
    fun `formatted russian strings interpolate positional arguments without error`() {
        val res = context.resources

        val monthlyLock = res.getString(R.string.spotlight_lock_monthly, "Октябрь", "окт.", 31)
        assertTrue(monthlyLock.contains("Октябрь"))
        assertTrue(monthlyLock.contains("31"))
        assertNotEquals("Your Октябрь Wrapped arrives on окт. 31", monthlyLock)

        val todayCount = res.getQuantityString(R.plurals.today_plays_recorded, 14, 14)
        assertEquals("Сегодня записано 14 прослушиваний", todayCount)
    }
}
