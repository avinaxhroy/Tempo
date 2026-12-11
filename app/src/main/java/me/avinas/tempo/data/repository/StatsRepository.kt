package me.avinas.tempo.data.repository

import kotlinx.coroutines.flow.Flow
import me.avinas.tempo.data.local.dao.*
import me.avinas.tempo.data.stats.AlbumDetails
import me.avinas.tempo.data.stats.ArtistDetails
import me.avinas.tempo.data.stats.ArtistLoyalty
import me.avinas.tempo.data.stats.AudioFeaturesStats
import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.data.stats.DayOfWeekDistribution
import me.avinas.tempo.data.stats.DiscoveryStats
import me.avinas.tempo.data.stats.EngagementOverview
import me.avinas.tempo.data.stats.EngagementStats
import me.avinas.tempo.data.stats.FirstListen
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.HourlyEngagement
import me.avinas.tempo.data.stats.InsightCardData
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.ListeningStreak
import me.avinas.tempo.data.stats.MonthlyListening
import me.avinas.tempo.data.stats.MoodTrend
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.PeriodComparison
import me.avinas.tempo.data.stats.TempoBucket
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopAlbum
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopGenre
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.data.stats.TrackCompletion
import me.avinas.tempo.data.stats.TrackDetails
import me.avinas.tempo.data.stats.TrackEngagement
import me.avinas.tempo.data.stats.YearOverYearComparison

/**
 * Repository interface for listening statistics.
 * Serves cached, offline-first computations from Room without blocking on remote APIs.
 *
 * Mood and genre metrics rely on local metadata and MusicBrainz tags following
 * Spotify audio-features deprecation (Nov 2024).
 */
interface StatsRepository {
    // Overview Stats

    /**
     * Get listening overview for a time range.
     */
    suspend fun getListeningOverview(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): ListeningOverview

    /**
     * Get listening overview as a Flow for real-time updates.
     */
    fun observeListeningOverview(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): Flow<ListeningOverview>

    /**
     * Observe metadata updates (e.g., album art from enrichment).
     * Emits a Unit when any track metadata is updated.
     */
    fun observeMetadataUpdates(): Flow<Unit>

    /**
     * Notify observers that metadata has been updated.
     * Should be called after enrichment updates that affect UI.
     */
    fun notifyMetadataUpdate()

    // Top Charts

    /**
     * Get top tracks with pagination.
     */
    suspend fun getTopTracks(
        timeRange: TimeRange,
        sortBy: SortBy = SortBy.PLAY_COUNT,
        page: Int = 0,
        pageSize: Int = 20,
        withLeeway: Boolean = true,
    ): PaginatedResult<TopTrack>

    /**
     * Get top artists with pagination.
     */
    suspend fun getTopArtists(
        timeRange: TimeRange,
        sortBy: SortBy = SortBy.PLAY_COUNT,
        page: Int = 0,
        pageSize: Int = 20,
        withLeeway: Boolean = true,
    ): PaginatedResult<TopArtist>

    /**
     * Get top albums with pagination.
     */
    suspend fun getTopAlbums(
        timeRange: TimeRange,
        sortBy: SortBy = SortBy.PLAY_COUNT,
        page: Int = 0,
        pageSize: Int = 20,
        withLeeway: Boolean = true,
    ): PaginatedResult<TopAlbum>

    /**
     * Get top genres.
     */
    suspend fun getTopGenres(
        timeRange: TimeRange,
        limit: Int = 10,
    ): List<TopGenre>

    // Ranking Search

    /**
     * Search the track ranking by title/artist/album.
     * Returns matches ordered by their GLOBAL rank in the current ranking
     * (rank = position + 1), so callers can show "where they are".
     */
    suspend fun searchTopTracks(
        timeRange: TimeRange,
        sortBy: SortBy,
        query: String,
        limit: Int = 100,
        withLeeway: Boolean = true,
    ): List<TopTrack>

    /**
     * Search the artist ranking by name.
     * Returns matches ordered by their GLOBAL rank in the current ranking.
     */
    suspend fun searchTopArtists(
        timeRange: TimeRange,
        sortBy: SortBy,
        query: String,
        limit: Int = 100,
        withLeeway: Boolean = true,
    ): List<TopArtist>

    /**
     * Search the album ranking by album/artist.
     * Returns matches ordered by their GLOBAL rank in the current ranking.
     */
    suspend fun searchTopAlbums(
        timeRange: TimeRange,
        sortBy: SortBy = SortBy.PLAY_COUNT,
        query: String,
        limit: Int = 100,
        withLeeway: Boolean = true,
    ): List<TopAlbum>

    // Temporal Analysis

    /**
     * Get hourly listening distribution.
     */
    suspend fun getHourlyDistribution(timeRange: TimeRange): List<HourlyDistribution>

    /**
     * Get day of week distribution.
     */
    suspend fun getDayOfWeekDistribution(timeRange: TimeRange): List<DayOfWeekDistribution>

    /**
     * Get daily listening trends.
     */
    suspend fun getDailyListening(
        timeRange: TimeRange,
        limit: Int = 30,
        withLeeway: Boolean = true,
    ): List<DailyListening>

    /**
     * Get active days count in a time range.
     */
    suspend fun getActiveDaysCount(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): Int

    /**
     * Get peak daily listening duration in milliseconds within a time range.
     */
    suspend fun getPeakDayListeningMs(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): Long

    /**
     * Get monthly listening trends.
     */
    suspend fun getMonthlyListening(timeRange: TimeRange): List<MonthlyListening>

    /**
     * Get listening streak information.
     */
    suspend fun getListeningStreak(): ListeningStreak

    /**
     * Get most active hour.
     */
    suspend fun getMostActiveHour(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): HourlyDistribution?

    /**
     * Get most active day.
     */
    suspend fun getMostActiveDay(timeRange: TimeRange): DayOfWeekDistribution?

    // Discovery Metrics

    /**
     * Get discovery stats for a time range.
     */
    suspend fun getDiscoveryStats(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): DiscoveryStats

    /**
     * Get artist loyalty metrics.
     */
    suspend fun getArtistLoyalty(
        timeRange: TimeRange,
        minPlays: Int = 5,
        limit: Int = 10,
    ): List<ArtistLoyalty>

    /**
     * Get first listen dates for artists.
     */
    suspend fun getArtistFirstListens(): List<FirstListen>

    /**
     * Calculate variety/diversity score (Shannon entropy).
     */
    suspend fun getVarietyScore(timeRange: TimeRange): Double

    // Engagement Metrics

    /**
     * Get engagement stats.
     */
    suspend fun getEngagementStats(timeRange: TimeRange): EngagementStats

    /**
     * Get engagement metrics for a specific track based on user behavior.
     * This replaces audio features with behavior-based insights.
     */
    suspend fun getTrackEngagement(trackId: Long, timeRange: TimeRange = TimeRange.ALL_TIME): TrackEngagement?

    /**
     * Get engagement overview for a time period.
     */
    suspend fun getEngagementOverview(timeRange: TimeRange): EngagementOverview

    /**
     * Get hourly engagement breakdown.
     */
    suspend fun getHourlyEngagement(timeRange: TimeRange): List<HourlyEngagement>

    /**
     * Get track completion statistics.
     */
    suspend fun getTrackCompletionStats(
        timeRange: TimeRange,
        minPlays: Int = 3,
        limit: Int = 20,
    ): List<TrackCompletion>

    /**
     * Get most skipped tracks.
     */
    suspend fun getMostSkippedTracks(
        timeRange: TimeRange,
        limit: Int = 10,
    ): List<TrackCompletion>

    // Spotify Audio Features

    /**
     * Get audio features stats (requires Spotify connection).
     */
    suspend fun getAudioFeaturesStats(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): AudioFeaturesStats?

    /**
     * Get mood trends over time.
     */
    suspend fun getMoodTrends(timeRange: TimeRange): List<MoodTrend>

    /**
     * Get tempo distribution.
     */
    suspend fun getTempoDistribution(timeRange: TimeRange): List<TempoBucket>

    // Comparisons

    /**
     * Get year-over-year comparison.
     */
    suspend fun getYearOverYearComparison(currentYear: Int): YearOverYearComparison

    /**
     * Get period comparison (this week vs last week, etc.).
     */
    suspend fun getPeriodComparison(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): PeriodComparison

    // Cache Management

    /**
     * Invalidate all cached stats.
     */
    fun invalidateCache()

    /** Compute listening insights for a time range. */
    suspend fun getInsights(
        timeRange: TimeRange,
        withLeeway: Boolean = true,
    ): List<InsightCardData>

    fun invalidateCache(timeRange: TimeRange)

    // History

    /**
     * Get listening history with pagination.
     *
     * `filterPodcasts` and `filterAudiobooks` exclude those content types when true.
     */
    suspend fun getHistory(
        timeRange: TimeRange? = null, // Made nullable to support custom ranges if needed, or handle inside implementation
        searchQuery: String? = null,
        startTime: Long? = null,
        endTime: Long? = null,
        includeSkips: Boolean = true,
        filterPodcasts: Boolean = true,
        filterAudiobooks: Boolean = true,
        page: Int = 0,
        pageSize: Int = 20,
    ): PaginatedResult<HistoryItem>

    /**
     * Get listening history EXCLUDING Last.fm imported events.
     * Shows only "live" activity from Spotify/notification tracking.
     */
    suspend fun getHistoryExcludingLastFm(
        searchQuery: String? = null,
        startTime: Long? = null,
        endTime: Long? = null,
        includeSkips: Boolean = true,
        filterPodcasts: Boolean = true,
        filterAudiobooks: Boolean = true,
        page: Int = 0,
        pageSize: Int = 20,
    ): PaginatedResult<HistoryItem>

    /**
     * Get listening history ONLY from Last.fm imported events (active set).
     */
    suspend fun getHistoryLastFmOnly(
        searchQuery: String? = null,
        startTime: Long? = null,
        endTime: Long? = null,
        includeSkips: Boolean = true,
        filterPodcasts: Boolean = true,
        filterAudiobooks: Boolean = true,
        page: Int = 0,
        pageSize: Int = 20,
    ): PaginatedResult<HistoryItem>

    // Detail Screens

    /**
     * Get detailed stats for a track.
     */
    suspend fun getTrackDetails(trackId: Long, timeRange: TimeRange = TimeRange.ALL_TIME): TrackDetails

    /**
     * Get detailed stats for an artist by ID.
     */
    suspend fun getArtistDetails(artistId: Long, timeRange: TimeRange = TimeRange.ALL_TIME): ArtistDetails

    /**
     * Get detailed stats for an artist by name.
     * This supports individual artists from split multi-artist entries.
     */
    suspend fun getArtistDetailsByName(artistName: String, timeRange: TimeRange = TimeRange.ALL_TIME): ArtistDetails?

    /**
     * Get all tracks played for an artist by ID within [timeRange], ordered by play count.
     */
    suspend fun getAllTracksForArtist(artistId: Long, timeRange: TimeRange = TimeRange.ALL_TIME): List<TopTrack> = emptyList()

    /**
     * Get all tracks played for an artist by name within [timeRange], ordered by play count.
     */
    suspend fun getAllTracksForArtistByName(artistName: String, timeRange: TimeRange = TimeRange.ALL_TIME): List<TopTrack> = emptyList()

    /**
     * Get detailed stats for an album.
     */
    suspend fun getAlbumDetails(albumId: Long, timeRange: TimeRange = TimeRange.ALL_TIME): AlbumDetails

    /**
     * Get listening history for a specific track (for trends chart).
     */
    suspend fun getTrackListeningHistory(
        trackId: Long,
        timeRange: TimeRange,
    ): List<DailyListening>

    /**
     * Get artist ID by name. Returns null if not found.
     */
    suspend fun getArtistIdByName(artistName: String): Long?

    /**
     * Get album ID by title and artist name. Returns null if not found.
     */
    suspend fun getAlbumIdByTitleAndArtist(
        albumTitle: String,
        artistName: String,
    ): Long?

    /** Reassign a track's album column to this album's title. Only tracks whose
     *  primary artist matches the album's artist are affected. */
    suspend fun addTrackToAlbum(
        albumId: Long,
        trackId: Long,
    )

    /** Clear a track's album association. Listening history is preserved. */
    suspend fun removeTrackFromAlbum(
        albumId: Long,
        trackId: Long,
    )

    /** Tracks by the album's artist that are not currently on the album. */
    suspend fun getCandidateTracksForAlbum(
        albumId: Long,
        query: String,
    ): List<me.avinas.tempo.data.local.entities.Track>

    /**
     * Get artist image URL by name. Returns null if not found.
     */
    suspend fun getArtistImageUrl(artistName: String): String?

    /**
     * Clear the artist image search cache to allow retrying failed image fetches.
     * Useful when explicitly viewing artist details to retry image loading.
     */
    fun clearArtistImageSearchCache()

    /**
     * Clear all artist image URLs from enriched metadata for a specific artist.
     * This forces re-enrichment of artist images when triggered.
     */
    suspend fun clearArtistImagesForArtist(artistId: Long)

    /**
     * Refresh artist image by directly searching for the specific artist via API.
     * Unlike track-based enrichment, this fetches the image for THIS specific artist,
     * not the primary artist of a track. Returns the new image URL, or null if not found.
     */
    suspend fun refreshArtistImageDirectly(artistId: Long): String?

    /**
     * Get audio features for a specific track.
     * Returns null if Spotify not connected or features not available.
     */
    suspend fun getTrackAudioFeatures(trackId: Long): TrackAudioFeatures?

    /**
     * Get artist rank percentile based on play count (Local Percentile).
     * Returns a value between 0.0 (Top 0%) and 100.0 (Top 100%).
     * Lower is better (e.g. 1.0 means Top 1%).
     */
    suspend fun getArtistRankPercentile(
        playCount: Int,
        timeRange: TimeRange,
    ): Double

    /**
     * Get the exact timestamp of when an artist was first discovered (first listen).
     */
    suspend fun getArtistDiscoveryDate(artistId: Long): Long?

    // Batch Operations (Spotlight Performance)

    /**
     * Get play counts for multiple artists in a single batch query.
     * Used by Spotlight card generators to avoid N+1 query problems.
     */
    suspend fun getArtistPlayCountsBatch(artistNames: List<String>): Map<String, Int>

    /**
     * Get image URLs for multiple artists in a single batch query.
     * Used by Spotlight card generators to avoid N+1 query problems.
     */
    suspend fun getArtistImageUrlsBatch(artistNames: List<String>): Map<String, String?>

    /**
     * Fetch missing artist images via network APIs in the background.
     * Persists results to DB so future getArtistImageUrlsBatch calls hit the fast path.
     * Fire-and-forget — call after cards are displayed.
     */
    suspend fun enrichMissingArtistImagesInBackground(artistNames: List<String>)

    /**
     * Get the timestamp of the earliest data point in the repository.
     * Used for determining if "All Time" stats are mature enough to show.
     */
    suspend fun getEarliestDataTimestamp(): Long?
}

/**
 * Audio features for a single track (from Spotify).
 */
data class TrackAudioFeatures(
    val energy: Float,
    val danceability: Float,
    val valence: Float, // Mood/happiness
    val tempo: Float, // BPM
    val acousticness: Float,
    val instrumentalness: Float,
    val speechiness: Float,
    val liveness: Float,
    val loudness: Float,
    val key: Int,
    val mode: Int, // 1 = major, 0 = minor
    val timeSignature: Int,
) {
    // Human-readable descriptions
    val energyDescription: String
        get() =
            when {
                energy >= 0.8f -> "Very High"
                energy >= 0.6f -> "High"
                energy >= 0.4f -> "Moderate"
                energy >= 0.2f -> "Low"
                else -> "Very Low"
            }

    val moodDescription: String
        get() =
            when {
                valence >= 0.8f -> "Very Happy"
                valence >= 0.6f -> "Happy"
                valence >= 0.4f -> "Neutral"
                valence >= 0.2f -> "Melancholic"
                else -> "Sad"
            }

    val danceabilityDescription: String
        get() =
            when {
                danceability >= 0.8f -> "Very Danceable"
                danceability >= 0.6f -> "Danceable"
                danceability >= 0.4f -> "Moderate"
                else -> "Not Danceable"
            }

    val tempoDescription: String
        get() =
            when {
                tempo >= 140f -> "Very Fast"
                tempo >= 120f -> "Fast"
                tempo >= 100f -> "Moderate"
                tempo >= 80f -> "Slow"
                else -> "Very Slow"
            }

    /**
     * True if the key represents a valid pitch class (0..11). Missing or invalid keys map to -1.
     */
    val hasValidKey: Boolean
        get() = key in 0..11

    val keyName: String?
        get() =
            when (key) {
                0 -> "C"
                1 -> "C♯/D♭"
                2 -> "D"
                3 -> "D♯/E♭"
                4 -> "E"
                5 -> "F"
                6 -> "F♯/G♭"
                7 -> "G"
                8 -> "G♯/A♭"
                9 -> "A"
                10 -> "A♯/B♭"
                11 -> "B"
                else -> null
            }

    val modeName: String
        get() = if (mode == 1) "Major" else "Minor"

    val musicalKey: String?
        get() = keyName?.let { "$it $modeName" }

    val isAcoustic: Boolean
        get() = acousticness > 0.5f

    val isInstrumental: Boolean
        get() = instrumentalness > 0.5f

    val isLive: Boolean
        get() = liveness > 0.8f

    // Percentage values for UI display
    val energyPercent: Int get() = (energy * 100).toInt()
    val danceabilityPercent: Int get() = (danceability * 100).toInt()
    val valencePercent: Int get() = (valence * 100).toInt()
    val acousticnessPercent: Int get() = (acousticness * 100).toInt()
    val instrumentalnessPercent: Int get() = (instrumentalness * 100).toInt()
    val speechinessPercent: Int get() = (speechiness * 100).toInt()
    val livenessPercent: Int get() = (liveness * 100).toInt()
}

/**
 * Sort order for charts.
 */
enum class SortBy {
    PLAY_COUNT,
    TOTAL_TIME,
    COMBINED_SCORE, // Weighted combination of play count + total time (50/50)
}
