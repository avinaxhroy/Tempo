package me.avinas.tempo.ui.spotlight

import androidx.compose.runtime.Immutable
import me.avinas.tempo.data.stats.TimeRange

/**
 * Sealed interface representing different pages in the Spotlight story flow.
 * All implementations are marked @Immutable to optimize Compose recomposition.
 */
@Immutable
sealed interface SpotlightStoryPage {
    val id: String
    val conversationalText: String
    val previewUrl: String?
    val previewTrackLabel: String?

    @Immutable
    data class ListeningMinutes(
        override val id: String = "listening_minutes",
        override val conversationalText: String,
        val totalMinutes: Int,
        val userName: String = "User",
        val year: Int,
        val timeRange: TimeRange = TimeRange.THIS_YEAR,
        val comparativeText: String? = null,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class TopArtist(
        override val id: String = "top_artist",
        override val conversationalText: String,
        val topArtistName: String,
        val topArtistImageUrl: String?,
        val topArtistPercentage: Int,
        val topArtists: List<ArtistEntry>,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage {
        @Immutable
        data class ArtistEntry(
            val rank: Int,
            val name: String,
            val hoursListened: Int,
            val imageUrl: String? = null,
        )
    }

    @Immutable
    data class TopTrackSetup(
        override val id: String = "top_track_setup",
        override val conversationalText: String,
        val topSongTitle: String,
        val topSongArtist: String,
        val topSongImageUrl: String?,
        val timeRange: TimeRange,
        override val previewUrl: String?,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class TopSongs(
        override val id: String = "top_songs",
        override val conversationalText: String,
        val topSongTitle: String,
        val topSongArtist: String,
        val topSongImageUrl: String?,
        val playCount: Int,
        val totalTimeMs: Long = 0L,
        val topSongs: List<SongEntry>,
        override val previewUrl: String?,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage {
        @Immutable
        data class SongEntry(
            val rank: Int,
            val title: String,
            val artist: String,
            val playCount: Int,
            val imageUrl: String? = null,
        )
    }

    @Immutable
    data class TopGenres(
        override val id: String = "top_genres",
        override val conversationalText: String,
        val topGenre: String,
        val topGenrePercentage: Int,
        val genres: List<GenreEntry>,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage {
        @Immutable
        data class GenreEntry(
            val rank: Int,
            val name: String,
            val percentage: Int,
        )
    }

    @Immutable
    data class Personality(
        override val id: String = "personality",
        override val conversationalText: String,
        val personalityType: String,
        val personalityKey: String = "The Melophile",
        val description: String,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class ListeningStreak(
        override val id: String = "listening_streak",
        override val conversationalText: String,
        val currentStreakDays: Int,
        val longestStreakDays: Int,
        val totalActiveDays: Int,
        val comparativeText: String? = null,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class ListeningClock(
        override val id: String = "listening_clock",
        override val conversationalText: String,
        val hourlyLevels: List<Int>,
        val peakHour: Int,
        val peakHourLabel: String,
        val listenerType: String,
        val listenerKey: String = "",
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class TopAlbum(
        override val id: String = "top_album",
        override val conversationalText: String,
        val albumName: String,
        val artistName: String,
        val albumArtUrl: String?,
        val playCount: Int,
        val totalTimeMs: Long,
        val uniqueTracksPlayed: Int,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class DiscoveryCount(
        override val id: String = "discovery_count",
        override val conversationalText: String,
        val uniqueArtists: Int,
        val uniqueTracks: Int,
        val newArtistsThisPeriod: Int,
        val timeRangeLabel: String,
        val comparativeText: String? = null,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class AudioMood(
        override val id: String = "audio_mood",
        override val conversationalText: String,
        val energyPercent: Int,
        val valencePercent: Int,
        val danceabilityPercent: Int,
        val acousticnessPercent: Int,
        val dominantMood: String,
        val moodKey: String = dominantMood,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class WeekdayVsWeekend(
        override val id: String = "weekday_vs_weekend",
        override val conversationalText: String,
        val weekdayAvgMinutes: Int,
        val weekendAvgMinutes: Int,
        val weekdayLabel: String,
        val weekendLabel: String,
        val dominantSide: String, // "weekday" | "weekend" | "balanced"
        val dailyIntensity: List<Int>,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class BingeSession(
        override val id: String = "binge_session",
        override val conversationalText: String,
        val artistName: String,
        val bingeCount: Int,
        val totalBingeMinutes: Int,
        val artistImageUrl: String? = null,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class TimeOfDayVibes(
        override val id: String = "time_of_day_vibes",
        override val conversationalText: String,
        val morningPercent: Int,
        val afternoonPercent: Int,
        val eveningPercent: Int,
        val nightPercent: Int,
        val dominantPeriod: String,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class BadgesEarned(
        override val id: String = "badges_earned",
        override val conversationalText: String,
        val badges: List<BadgeEntry>,
        val totalEarned: Int,
        val totalPossible: Int,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage {
        @Immutable
        data class BadgeEntry(
            val name: String,
            val description: String,
            val iconName: String,
            val category: String,
            val stars: Int,
            val isNewThisPeriod: Boolean,
            val badgeId: String = "",
        )
    }

    @Immutable
    data class LevelUp(
        override val id: String = "level_up",
        override val conversationalText: String,
        val currentLevel: Int,
        val currentTitle: String,
        val totalXp: Long,
        val xpForNextLevel: Long,
        val levelProgress: Float,
        val xpEarnedThisPeriod: Long,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
        val xpForCurrentLevel: Long = 0L,
    ) : SpotlightStoryPage

    @Immutable
    data class TitleEarned(
        override val id: String = "title_earned",
        override val conversationalText: String,
        val newTitle: String,
        val previousTitle: String,
        val currentLevel: Int,
        val uniqueArtists: Int,
        val titleKey: String = newTitle,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage

    @Immutable
    data class Conclusion(
        override val id: String = "conclusion",
        override val conversationalText: String,
        val totalMinutes: Int,
        val personalityType: String,
        val personalityKey: String = "The Melophile",
        val topArtists: List<ArtistEntry>,
        val topSongs: List<SongEntry>,
        val topGenres: List<String>,
        val timeRange: TimeRange = TimeRange.THIS_YEAR,
        override val previewUrl: String? = null,
        override val previewTrackLabel: String? = null,
    ) : SpotlightStoryPage {
        @Immutable
        data class ArtistEntry(val name: String, val imageUrl: String?)

        @Immutable
        data class SongEntry(val title: String, val imageUrl: String?)
    }
}

/**
 * Filters optional user-preference-gated slides out of [pages] without needing story
 * regeneration when settings toggle.
 */
fun filterVisibleStoryPages(
    pages: List<SpotlightStoryPage>,
    hideStreaks: Boolean,
    isGamificationEnabled: Boolean,
): List<SpotlightStoryPage> {
    if (!hideStreaks && isGamificationEnabled) return pages
    return pages.filterNot { page ->
        (hideStreaks && page is SpotlightStoryPage.ListeningStreak) ||
            (!isGamificationEnabled && (
                page is SpotlightStoryPage.BadgesEarned ||
                    page is SpotlightStoryPage.LevelUp ||
                    page is SpotlightStoryPage.TitleEarned
                ))
    }
}
