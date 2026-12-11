package me.avinas.tempo.localization

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.localizedDateFormatter
import me.avinas.tempo.ui.spotlight.SpotlightPeriodFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh", application = Application::class)
class ChineseLocalizationTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `chinese strings are packaged and resolve across all resource files`() {
        val res = context.resources

        assertEquals("设置", res.getString(R.string.home_settings))
        assertEquals("主页", res.getString(R.string.nav_home))
        assertEquals("统计", res.getString(R.string.nav_stats))
        assertEquals("历史", res.getString(R.string.nav_history))
        assertEquals("我的", res.getString(R.string.nav_you))
        assertEquals("数据与隐私", res.getString(R.string.settings_group_data_privacy))
        assertEquals("中文", res.getString(R.string.settings_language_chinese))
        assertEquals("将 Artist 视为播客", res.getString(R.string.history_artist_is_podcast, "Artist"))
        assertEquals("将 Author 视为有声书", res.getString(R.string.history_artist_is_audiobook, "Author"))
        assertEquals("相当于 1 小时的音乐", res.getQuantityString(R.plurals.story_hours_of_music, 1, 1))
        assertEquals("纯粹乐迷", res.getString(R.string.personality_the_melophile_name))
        assertTrue(
            res.getString(R.string.analytics_disclosure_settings_hint)
                .contains("数据与隐私"),
        )
        assertEquals("诊断报告", res.getString(R.string.diagnostics_title))
        assertEquals("外观", res.getString(R.string.settings_appearance_title))
        assertEquals("亮眼发现", res.getString(R.string.ln_spotlight_findings))
        assertEquals("合并艺人", res.getString(R.string.le_merge_artists_title))
    }

    @Test
    fun `chinese plurals resolve cleanly`() {
        val res = context.resources

        assertEquals("1 次播放", res.getQuantityString(R.plurals.stats_play_count, 1, 1))
        assertEquals("12 次播放", res.getQuantityString(R.plurals.stats_play_count, 12, 12))
        assertEquals("1 首曲目", res.getQuantityString(R.plurals.today_tracks_count, 1, 1))
        assertEquals("5 首曲目", res.getQuantityString(R.plurals.today_tracks_count, 5, 5))
        assertEquals("+3 位新艺人 · 迄今为止", res.getQuantityString(R.plurals.story_new_artists_chip, 3, 3, "迄今为止"))
        assertEquals("还有 4 天解锁", res.getQuantityString(R.plurals.ln_spotlight_days_to_go, 4, 4))
    }

    @Test
    fun `formatted chinese strings and liner notes serif substrings resolve cleanly`() {
        val res = context.resources

        val monthlyLock = res.getString(R.string.spotlight_lock_monthly, "十月", "10月", 31)
        assertTrue(monthlyLock.contains("十月"))
        assertTrue(monthlyLock.contains("31"))
        assertNotEquals("Your 十月 Wrapped arrives on 10月 31", monthlyLock)

        val todayCount = res.getQuantityString(R.plurals.today_plays_recorded, 14, 14)
        assertEquals("今日已记录 14 次播放", todayCount)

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

    @Test
    fun `chinese date formatters produce natural CJK order`() {
        val zh = Locale.SIMPLIFIED_CHINESE
        val date = LocalDate.of(2026, 12, 11)

        assertEquals("2026年12月11日", date.format(localizedDateFormatter("MMMM d, yyyy", zh)))
        assertEquals("12月11日", date.format(localizedDateFormatter("MMM d", zh)))
        assertEquals("2026年12月", date.format(localizedDateFormatter("MMMM yyyy", zh)))
        assertEquals(
            "12月7日-13日",
            SpotlightPeriodFormatter.periodLabel(TimeRange.THIS_WEEK, LocalDate.of(2026, 12, 11), zh),
        )
        assertEquals(
            "12月",
            SpotlightPeriodFormatter.periodLabel(TimeRange.THIS_MONTH, LocalDate.of(2026, 12, 11), zh),
        )
    }
}
