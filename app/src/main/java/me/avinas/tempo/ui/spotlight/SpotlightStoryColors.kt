package me.avinas.tempo.ui.spotlight

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The three hues a story page is told in.
 *
 * Act 1: cool indigo / deep ember setup
 * Act 2: warm discoveries (magenta, amber, emerald, cyan)
 * Act 3: rich violet & gold climax
 * Act 4: serene teal / royal indigo / slate resolution
 */
@Immutable
data class SpotlightStoryColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
)

fun spotlightStoryColors(page: SpotlightStoryPage?): SpotlightStoryColors =
    when (page) {
        // ACT 1: SETUP
        is SpotlightStoryPage.ListeningMinutes ->
            SpotlightStoryColors(Color(0xFF6366F1), Color(0xFF818CF8), Color(0xFF4F46E5))
        is SpotlightStoryPage.ListeningStreak ->
            SpotlightStoryColors(Color(0xFFEA580C), Color(0xFFF97316), Color(0xFF9A3412))
        is SpotlightStoryPage.ListeningClock ->
            SpotlightStoryColors(Color(0xFF312E81), Color(0xFF4F46E5), Color(0xFF1E1B4B))
        // ACT 2: DISCOVERIES
        is SpotlightStoryPage.TopArtist ->
            SpotlightStoryColors(Color(0xFFEC4899), Color(0xFFF472B6), Color(0xFFBE185D))
        is SpotlightStoryPage.TopAlbum ->
            SpotlightStoryColors(Color(0xFFD97706), Color(0xFFF59E0B), Color(0xFFB45309))
        is SpotlightStoryPage.TopTrackSetup ->
            SpotlightStoryColors(Color(0xFFEA580C), Color(0xFFF97316), Color(0xFF9A3412))
        is SpotlightStoryPage.TopSongs ->
            SpotlightStoryColors(Color(0xFFF59E0B), Color(0xFFFBBF24), Color(0xFFD97706))
        is SpotlightStoryPage.TopGenres ->
            SpotlightStoryColors(Color(0xFF059669), Color(0xFF34D399), Color(0xFF065F46))
        is SpotlightStoryPage.DiscoveryCount ->
            SpotlightStoryColors(Color(0xFF06B6D4), Color(0xFF22D3EE), Color(0xFF0891B2))
        is SpotlightStoryPage.WeekdayVsWeekend ->
            SpotlightStoryColors(Color(0xFF0284C7), Color(0xFF38BDF8), Color(0xFF0369A1))
        is SpotlightStoryPage.BingeSession ->
            SpotlightStoryColors(Color(0xFFE11D48), Color(0xFFFB7185), Color(0xFFBE123C))
        is SpotlightStoryPage.TimeOfDayVibes ->
            SpotlightStoryColors(Color(0xFF7C3AED), Color(0xFFA78BFA), Color(0xFF5B21B6))
        // ACT 3: CLIMAX
        is SpotlightStoryPage.AudioMood ->
            SpotlightStoryColors(Color(0xFF7C3AED), Color(0xFFEC4899), Color(0xFF4C1D95))
        is SpotlightStoryPage.Personality ->
            SpotlightStoryColors(Color(0xFFD97706), Color(0xFFFBBF24), Color(0xFF92400E))
        is SpotlightStoryPage.BadgesEarned ->
            SpotlightStoryColors(Color(0xFFD97706), Color(0xFFF59E0B), Color(0xFFB45309))
        // ACT 4: RESOLUTION
        is SpotlightStoryPage.LevelUp ->
            SpotlightStoryColors(Color(0xFF0D9488), Color(0xFF2DD4BF), Color(0xFF115E59))
        is SpotlightStoryPage.TitleEarned ->
            SpotlightStoryColors(Color(0xFF4338CA), Color(0xFF818CF8), Color(0xFF1E1B4B))
        is SpotlightStoryPage.Conclusion ->
            SpotlightStoryColors(Color(0xFF475569), Color(0xFF64748B), Color(0xFF1E293B))
        null -> SpotlightStoryColors(Color(0xFF6366F1), Color(0xFF818CF8), Color(0xFF4F46E5))
    }
