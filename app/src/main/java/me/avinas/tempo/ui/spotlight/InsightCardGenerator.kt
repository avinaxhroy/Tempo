package me.avinas.tempo.ui.spotlight

import android.util.Log
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.UserLevel
import me.avinas.tempo.data.repository.GamificationRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.stats.ArtistLoyalty
import me.avinas.tempo.data.stats.DayOfWeekDistribution
import me.avinas.tempo.data.stats.DiscoveryStats
import me.avinas.tempo.data.stats.FirstListen
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.ListeningStreak
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopGenre
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.domain.insights.MusicalPersonality
import me.avinas.tempo.data.stats.GamificationEngine
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import me.avinas.tempo.R
import kotlin.random.Random
import kotlin.math.roundToInt
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import me.avinas.tempo.ui.onboarding.dataStore
import kotlinx.coroutines.flow.first

/**
 * Result types for card generation to replace silent failures.
 */
private sealed class CardGenerationResult {
    data class Success(val card: SpotlightCardData) : CardGenerationResult()
    data class InsufficientData(val cardType: String, val reason: String) : CardGenerationResult()
    data class Error(val cardType: String, val exception: Exception) : CardGenerationResult()
}

/**
 * Pre-fetched data used by multiple card generators.
 * Fetching this once before parallel card generation reduces duplicate DB queries
 * and significantly improves Spotlight screen loading time.
 *
 * Performance Optimization v2: Now includes batch-fetched artist data to eliminate
 * N+1 query problems in generateEarlyAdopter, generateNewObsession, and generateArtistLoyalty.
 */
private data class PrefetchedData(
    val overview: ListeningOverview,
    val hourlyDist: List<HourlyDistribution>,
    val dayOfWeekDist: List<DayOfWeekDistribution>,
    val discoveryStats: DiscoveryStats,
    val topTracks: PaginatedResult<TopTrack>,
    val artistFirstListens: List<FirstListen>,
    val artistLoyalty: List<ArtistLoyalty>,
    val topGenres: List<TopGenre>,
    // Batch-fetched data to avoid N+1 queries
    val discoveryArtistPlayCounts: Map<String, Int>,  // Play counts for all first-listen artists
    val allArtistImageUrls: Map<String, String?>,  // Image URLs for ALL artists (discovery + loyalty + topNew)
    val topNewArtistPlayCount: Int,  // Play count for the top new artist
    // All-time top tracks: their last_played is the real last play, which is what "forgotten" needs.
    val allTimeTopTracks: List<TopTrack>,
    // The artist first heard in this period that was played most; null for All time, where everyone is "new".
    val topNewArtist: String?,
)

class InsightCardGenerator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: StatsRepository,
    private val gamificationRepository: GamificationRepository
) {
    companion object {
        private const val TAG = "InsightCardGenerator"
        private val LAST_STORY_LEVEL_KEY = intPreferencesKey("spotlight_last_level")
        private val LAST_STORY_TITLE_KEY = stringPreferencesKey("spotlight_last_title")
    }

    /**
     * Generate all insight cards in parallel for faster loading.
     *
     * Performance optimization: Pre-fetches all commonly needed data in parallel
     * BEFORE card generation. This eliminates duplicate repository calls
     * (e.g., getHourlyDistribution was called twice) and reduces cold cache overhead.
     *
     * v2: Now pre-fetches artist play counts and image URLs in batch to eliminate
     * N+1 query problems in individual card generators.
     */
    suspend fun generateCards(timeRange: TimeRange): List<SpotlightCardData> = coroutineScope {
        // PHASE 1: Batch pre-fetch all shared data in parallel
        // This replaces individual calls within each generator, reducing DB round-trips
        val overviewDeferred = async { repository.getListeningOverview(timeRange) }
        val hourlyDistDeferred = async { repository.getHourlyDistribution(timeRange) }
        val dayOfWeekDistDeferred = async { repository.getDayOfWeekDistribution(timeRange) }
        val discoveryStatsDeferred = async { repository.getDiscoveryStats(timeRange) }
        val topTracksDeferred = async { repository.getTopTracks(timeRange, SortBy.PLAY_COUNT, pageSize = 20) }
        val artistFirstListensDeferred = async { repository.getArtistFirstListens() }
        val artistLoyaltyDeferred = async { repository.getArtistLoyalty(timeRange, minPlays = 10, limit = 5) }
        val topGenresDeferred = async { repository.getTopGenres(timeRange, limit = 5) }

        // Wait for base data first (needed to determine batch fetch targets)
        val discoveryStats = discoveryStatsDeferred.await()
        val artistFirstListens = artistFirstListensDeferred.await()
        val artistLoyalty = artistLoyaltyDeferred.await()

        // PHASE 1.5: Batch pre-fetch artist data to eliminate N+1 queries
        // Collect all artist names we'll need play counts for (from first listens)
        val startTs = timeRange.getStartTimestamp()
        val recentDiscoveryArtistNames = if (timeRange == TimeRange.ALL_TIME) emptyList() else artistFirstListens
            .filter { it.firstListenTimestamp >= startTs && it.type == "artist" && it.name.isNotBlank() }
            .map { it.name }
            .take(50)  // Limit to avoid excessive queries

        // Collect loyalty candidate names for image URL fetching
        val loyaltyArtistNames = artistLoyalty.map { it.artist }

        // Combine all artist names that need image URLs (discovery + loyalty + topNewArtist)
        // DiscoveryStats.topNewArtist is the most-played artist first heard in this period (null for All time).
        val topNewArtistName = discoveryStats.topNewArtist?.takeIf { it.isNotBlank() }
        val allArtistNamesForImages = (recentDiscoveryArtistNames + loyaltyArtistNames + listOfNotNull(topNewArtistName)).distinct()

        // Batch fetch in parallel
        val discoveryPlayCountsDeferred = async {
            repository.getArtistPlayCountsBatch(recentDiscoveryArtistNames)
        }
        // Now fetches images for ALL artists who need them (discovery + loyalty)
        val allArtistImagesDeferred = async {
            repository.getArtistImageUrlsBatch(allArtistNamesForImages)
        }
        val topNewArtistPlayCountDeferred = async {
            topNewArtistName?.let { repository.getArtistPlayCountsBatch(listOf(it))[it] } ?: 0
        }
        val allTimeTopTracksDeferred = async {
            if (timeRange == TimeRange.ALL_TIME) emptyList()
            else repository.getTopTracks(TimeRange.ALL_TIME, SortBy.PLAY_COUNT, pageSize = 50).items
        }

        val discoveryPlayCounts = discoveryPlayCountsDeferred.await()

        // Await all pre-fetched data
        val prefetchedData = PrefetchedData(
            overview = overviewDeferred.await(),
            hourlyDist = hourlyDistDeferred.await(),
            dayOfWeekDist = dayOfWeekDistDeferred.await(),
            discoveryStats = discoveryStats,
            topTracks = topTracksDeferred.await(),
            artistFirstListens = artistFirstListens,
            artistLoyalty = artistLoyalty,
            topGenres = topGenresDeferred.await(),
            // Batch-fetched data
            discoveryArtistPlayCounts = discoveryPlayCounts,
            allArtistImageUrls = allArtistImagesDeferred.await(),  // Now includes all artists
            topNewArtistPlayCount = topNewArtistPlayCountDeferred.await(),
            allTimeTopTracks = allTimeTopTracksDeferred.await(),
            topNewArtist = topNewArtistName,
        )

        Log.d(TAG, "Pre-fetched all data for card generation (including ${recentDiscoveryArtistNames.size} discovery artists)")

        // PHASE 2: Launch all card generators in parallel with pre-fetched data
        val deferreds = listOf(
            async { generateCosmicClock(timeRange, prefetchedData) },
            async { generateWeekendWarrior(timeRange, prefetchedData) },
            async { generateForgottenFavorite(timeRange, prefetchedData) },
            async { generateDeepDive(timeRange, prefetchedData) },
            async { generateNewObsession(timeRange, prefetchedData) },
            async { generateEarlyAdopter(timeRange, prefetchedData) },
            async { generateArtistLoyalty(timeRange, prefetchedData) },
            async { generateDiscovery(timeRange, prefetchedData) }
        )

        // Await all results
        val results = deferreds.awaitAll()

        // Log failures for debugging
        results.forEach { result ->
            when (result) {
                is CardGenerationResult.InsufficientData ->
                    Log.d(TAG, "Card skipped: ${result.cardType} - ${result.reason}")
                is CardGenerationResult.Error ->
                    Log.e(TAG, "Card generation failed: ${result.cardType}", result.exception)
                is CardGenerationResult.Success ->
                    Log.d(TAG, "Card generated: ${result.card.id}")
            }
        }

        // Extract successful cards and shuffle
        results
            .filterIsInstance<CardGenerationResult.Success>()
            .map { it.card }
            .shuffled()
    }


    // Individual Card Generators with Validation

    private fun generateCosmicClock(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            val hourlyDist = data.hourlyDist
            var dayPlays = 0
            var nightPlays = 0

            hourlyDist.forEach {
                if (it.hour in 6..17) dayPlays += it.playCount
                else nightPlays += it.playCount
            }

            val total = dayPlays + nightPlays
            val hoursWithData = hourlyDist.count { it.playCount > 0 }

            // Time-range-specific thresholds (Phase 2)
            val minPlays = when (timeRange) {
                TimeRange.THIS_WEEK -> 3
                TimeRange.THIS_MONTH -> 5  // More lenient for new users
                TimeRange.THIS_YEAR -> 8
                else -> 10
            }

            val minHours = when (timeRange) {
                TimeRange.THIS_WEEK -> 2
                TimeRange.THIS_MONTH -> 2
                else -> 3
            }

            // Validation: Minimum plays across distinct hours
            if (total < minPlays) {
                return CardGenerationResult.InsufficientData(
                    "cosmic_clock",
                    "Need at least $minPlays plays for $timeRange (has $total)"
                )
            }

            if (hoursWithData < minHours) {
                return CardGenerationResult.InsufficientData(
                    "cosmic_clock",
                    "Need activity across at least $minHours hours (has $hoursWithData)"
                )
            }

            // Get top genre from pre-fetched data
            val genre = data.topGenres.firstOrNull()?.genre ?: "Music"

            // Create 24-hour distribution array with better normalization
            // Calculate confidence score based on data amount (Phase 3)
            val confidence = when {
                total >= 50 && hoursWithData >= 6 -> "HIGH"
                total >= 20 && hoursWithData >= 4 -> "MEDIUM"
                else -> "LOW"
            }

            val maxCount = hourlyDist.maxOfOrNull { it.playCount } ?: 1
            val hourlyLevels = List(24) { hour ->
                val count = hourlyDist.find { it.hour == hour }?.playCount ?: 0
                if (maxCount < 5) {
                    // If max is very small, use absolute scaling to avoid noise
                    (count * 20).coerceAtMost(100)
                } else {
                    ((count.toDouble() / maxCount) * 100).toInt()
                }
            }

            val dayPct = ((dayPlays.toDouble() / total) * 100).roundToInt()
            val nightPct = 100 - dayPct

            CardGenerationResult.Success(
                SpotlightCardData.CosmicClock(
                    dayPercentage = dayPct,
                    nightPercentage = nightPct,
                    dayTopGenre = "Music",
                    nightTopGenre = "Music",
                    sunListenerType = if (dayPct > nightPct) context.getString(R.string.insight_sun_chaser) else context.getString(R.string.insight_moon_owl),
                    hourlyLevels = hourlyLevels,
                    confidence = confidence // Phase 3: Data quality indicator
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("cosmic_clock", e)
        }
    }

    private fun generateWeekendWarrior(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            val dailyDist = data.dayOfWeekDist
            var weekdayPlays = 0
            var weekendPlays = 0

            dailyDist.forEach {
                if (it.dayOfWeek in 1..5) weekdayPlays += it.playCount
                else weekendPlays += it.playCount
            }

            // Count actual days with data (not theoretical 5/2)
            val weekdayDaysWithData = dailyDist.count { it.dayOfWeek in 1..5 && it.playCount > 0 }
            val weekendDaysWithData = dailyDist.count { it.dayOfWeek in 6..7 && it.playCount > 0 }

            // Validation: Require minimum data
            if (weekdayDaysWithData < 2 && weekendDaysWithData < 1) {
                return CardGenerationResult.InsufficientData(
                    "weekend_warrior",
                    "Need at least 2 weekdays and 1 weekend day with activity"
                )
            }

            // Use actual days with data for averaging
            val weekdayAvg = if (weekdayDaysWithData > 0) (weekdayPlays.toDouble() / weekdayDaysWithData).roundToInt() else 0
            val weekendAvg = if (weekendDaysWithData > 0) (weekendPlays.toDouble() / weekendDaysWithData).roundToInt() else 0

            // Time-range-specific pattern strength (Phase 2)
            val minDifference = when (timeRange) {
                TimeRange.THIS_WEEK -> 2
                TimeRange.THIS_MONTH -> 3  // More lenient for new users
                else -> 5
            }

            // Require significant difference
            if (kotlin.math.abs(weekendAvg - weekdayAvg) < minDifference) {
                return CardGenerationResult.InsufficientData(
                    "weekend_warrior",
                    "Pattern not strong enough (difference < $minDifference plays/day)"
                )
            }

            // Better warrior type logic with edge case handling
            val warriorType = when {
                weekdayAvg == 0 && weekendAvg > 10 -> context.getString(R.string.insight_pure_weekend_warrior)
                weekendAvg == 0 && weekdayAvg > 10 -> context.getString(R.string.insight_weekday_only)
                weekendAvg > (weekdayAvg * 1.5) -> context.getString(R.string.insight_weekend_warrior)
                weekdayAvg > (weekendAvg * 1.5) -> context.getString(R.string.insight_daily_grinder)
                else -> context.getString(R.string.insight_consistent_vibez)
            }

            // Safe percentage calculation
            // Calculate confidence based on data spread (Phase 3)
            val totalDaysWithData = weekdayDaysWithData + weekendDaysWithData
            val confidence = when {
                totalDaysWithData >= 14 && weekdayDaysWithData >= 8 && weekendDaysWithData >= 4 -> "HIGH"
                totalDaysWithData >= 7 && weekdayDaysWithData >= 4 && weekendDaysWithData >= 2 -> "MEDIUM"
                else -> "LOW"
            }

            val weekdayPct = if (weekdayPlays + weekendPlays > 0) {
                (weekdayPlays.toDouble() / (weekdayPlays + weekendPlays) * 100).toInt()
            } else {
                50
            }
            val weekendPct = 100 - weekdayPct

            CardGenerationResult.Success(
                SpotlightCardData.WeekendWarrior(
                    weekdayAverage = weekdayAvg,
                    weekendAverage = weekendAvg,
                    warriorType = warriorType,
                    percentageDifference = kotlin.math.abs(weekdayPct - weekendPct),
                    confidence = confidence // Phase 3: Data quality indicator
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("weekend_warrior", e)
        }

    }

    private fun generateForgottenFavorite(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            // Only show for time ranges where "forgetting" makes sense
            if (timeRange == TimeRange.ALL_TIME) {
                return CardGenerationResult.InsufficientData(
                    "forgotten_favorite",
                    "Not applicable for ALL_TIME range"
                )
            }

            // All-time top tracks: a period's own top tracks were all played inside it, so none could be "forgotten".
            val allTimeTop = data.allTimeTopTracks
            val currentThresholdDate = timeRange.getStartTimestamp()

            // Time-range-specific requirements  (Phase 2)
            val minPlayCount = when (timeRange) {
                TimeRange.THIS_WEEK -> 5
                TimeRange.THIS_MONTH -> 8
                else -> 10
            }

            val minRelationshipDays = when (timeRange) {
                TimeRange.THIS_WEEK -> 3L   // 3 days
                TimeRange.THIS_MONTH -> 7L  // 1 week
                else -> 14L  // 2 weeks
            }

            val forgotten = allTimeTop.firstOrNull { track ->
                track.playCount >= minPlayCount &&
                track.lastPlayed < currentThresholdDate &&
                (track.lastPlayed - track.firstPlayed) > minRelationshipDays * 24 * 60 * 60 * 1000
            }

            if (forgotten == null) {
                return CardGenerationResult.InsufficientData(
                    "forgotten_favorite",
                    "No qualifying forgotten tracks found"
                )
            }

            val daysSince = ((System.currentTimeMillis() - forgotten.lastPlayed) / (1000 * 60 * 60 * 24)).toInt()

            // More gradual peak date descriptions (Phase 2)
            val peakDate = when {
                daysSince < 30 -> context.getString(R.string.insight_last_month)
                daysSince < 60 -> context.getString(R.string.insight_couple_months_ago)
                daysSince < 90 -> context.getString(R.string.insight_few_months_ago)
                daysSince < 180 -> context.getString(R.string.insight_earlier_year)
                daysSince < 365 -> context.getString(R.string.insight_last_year)
                else -> context.getString(R.string.insight_while_ago)
            }

            CardGenerationResult.Success(
                SpotlightCardData.ForgottenFavorite(
                    songTitle = forgotten.title,
                    artistName = forgotten.artist,
                    albumArtUrl = forgotten.albumArtUrl ?: "",
                    peakDate = peakDate,
                    daysSinceLastPlay = daysSince,
                    playCount = forgotten.playCount,
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("forgotten_favorite", e)
        }
    }

    private fun generateDeepDive(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            if (data.overview.longestSessionMs < 30 * 60 * 1000) {
                return CardGenerationResult.InsufficientData(
                    "deep_dive",
                    "Longest session too short (< 30 mins)"
                )
            }

            CardGenerationResult.Success(
                SpotlightCardData.DeepDive(
                    durationMinutes = (data.overview.longestSessionMs / 60000).toInt(),
                    date = context.getString(R.string.insight_recently),
                    timeOfDay = context.getString(R.string.insight_the_zone),
                    topArtist = null
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("deep_dive", e)
        }
    }

    /**
     * Generate New Obsession card - Optimized to use pre-fetched play count.
     * No longer calls getArtistDetailsByName during parallel execution.
     */
    private suspend fun generateNewObsession(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            if (timeRange == TimeRange.ALL_TIME) {
                return CardGenerationResult.InsufficientData("new_obsession", "Everyone is new in All time")
            }
            val topNewArtist = data.topNewArtist

            if (topNewArtist == null) {
                return CardGenerationResult.InsufficientData(
                    "new_obsession",
                    "No new artists discovered in period"
                )
            }

            // Use pre-fetched play count instead of expensive getArtistDetailsByName call
            val playCount = data.topNewArtistPlayCount
            val minPlays = when (timeRange) {
                TimeRange.THIS_WEEK -> 2
                TimeRange.THIS_MONTH -> 3
                TimeRange.THIS_YEAR -> 6
                else -> 12
            }

            if (playCount < minPlays) {
                return CardGenerationResult.InsufficientData(
                    "new_obsession",
                    "Artist doesn't meet minimum play count ($minPlays)"
                )
            }

            val totalPlaysInPeriod = data.overview.totalPlayCount
            val percentOfListening = if (totalPlaysInPeriod > 0) {
                (playCount.toDouble() / totalPlaysInPeriod * 100).roundToInt().coerceAtMost(100)
            } else {
                0
            }

            if (percentOfListening < 3) {
                return CardGenerationResult.InsufficientData(
                    "new_obsession",
                    "Artist isn't significant enough (< 3% of listening)"
                )
            }

            // Get image URL from batch-fetched data or fallback
            val imageUrl = data.allArtistImageUrls[topNewArtist]
                ?: repository.getArtistImageUrl(topNewArtist) ?: ""

            // Estimate days known from first listen data
            val firstListen = data.artistFirstListens.find { it.name == topNewArtist }
            val daysKnown = if (firstListen != null) {
                ((System.currentTimeMillis() - firstListen.firstListenTimestamp) / (1000 * 60 * 60 * 24)).toInt().coerceAtLeast(1)
            } else {
                1
            }

            val confidence = when {
                playCount >= 30 && percentOfListening >= 10 -> "HIGH"
                playCount >= 10 && percentOfListening >= 5 -> "MEDIUM"
                else -> "LOW"
            }

            CardGenerationResult.Success(
                SpotlightCardData.NewObsession(
                    artistName = topNewArtist,
                    artistImageUrl = imageUrl,
                    playCount = playCount,
                    daysKnown = daysKnown,
                    percentOfListening = percentOfListening,
                    confidence = confidence
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("new_obsession", e)
        }
    }

    /**
     * Generate Early Adopter card - Optimized with pre-fetched play counts.
     * Eliminated N+1 query problem by using batch-fetched discoveryArtistPlayCounts.
     */
    private fun generateEarlyAdopter(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            if (timeRange == TimeRange.ALL_TIME) {
                return CardGenerationResult.InsufficientData(
                    "early_adopter",
                    "Not applicable for ALL_TIME range"
                )
            }

            val firstListens = data.artistFirstListens
            val startTs = timeRange.getStartTimestamp()
            val recentDiscoveries = firstListens.filter {
                it.firstListenTimestamp >= startTs && it.type == "artist"
            }

            if (recentDiscoveries.isEmpty()) {
                return CardGenerationResult.InsufficientData(
                    "early_adopter",
                    "No new artists discovered in this period"
                )
            }

            // Use pre-fetched play counts to find qualifying discovery (NO N+1 QUERIES!)
            // The first artist you met this period who stuck (8+ plays); the list is newest first.
            val discovery = recentDiscoveries.filter { disc ->
                (data.discoveryArtistPlayCounts[disc.name] ?: 0) >= 8
            }.minByOrNull { it.firstListenTimestamp }

            if (discovery == null) {
                return CardGenerationResult.InsufficientData(
                    "early_adopter",
                    "No discoveries with significant engagement"
                )
            }

            // Use pre-fetched image URL from batch data
            val artistImageUrl = data.discoveryArtistPlayCounts[discovery.name]?.let {
                data.allArtistImageUrls[discovery.name] ?: ""
            } ?: ""

            CardGenerationResult.Success(
                SpotlightCardData.EarlyAdopter(
                    artistName = discovery.name,
                    artistImageUrl = artistImageUrl,
                    // Local date: FirstListen.firstListenDate is UTC, a day off for late-night plays.
                    discoveryDate = java.time.Instant.ofEpochMilli(discovery.firstListenTimestamp)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(),
                    daysBeforeMainstream = 0,
                    playCount = data.discoveryArtistPlayCounts[discovery.name] ?: 0,
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("early_adopter", e)
        }
    }

    private fun generateListeningPeak(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            val hourlyDist = data.hourlyDist
            val maxHour = hourlyDist.maxByOrNull { it.playCount }
            // Validation: Minimum threshold (lowered for new users)
            if (maxHour == null || maxHour.playCount < 5) {
                return CardGenerationResult.InsufficientData(
                    "listening_peak",
                    "Peak hour doesn't meet minimum threshold"
                )
            }

            val peakHourData = hourlyDist.filter { dist ->
                val h = dist.hour
                when {
                    maxHour.hour < 2 -> h >= maxHour.hour + 22 || h <= maxHour.hour + 2
                    maxHour.hour > 21 -> h >= maxHour.hour - 2 || h <= (maxHour.hour + 2) % 24
                    else -> h in (maxHour.hour - 2)..(maxHour.hour + 2)
                }
            }

            val totalMinutes = (peakHourData.sumOf { it.totalTimeMs } / 60000).toInt()
            val start = peakHourData.minOfOrNull { it.hour } ?: maxHour.hour
            val end = peakHourData.maxOfOrNull { it.hour } ?: maxHour.hour

            CardGenerationResult.Success(
                SpotlightCardData.ListeningPeak(
                    peakTime = "%02d:00".format(maxHour.hour),
                    peakTimeRange = "%02d:00 - %02d:00".format(start, end),
                    totalMinutes = totalMinutes
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("listening_peak", e)
        }
    }


    private suspend fun generateArtistLoyalty(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            // "The Deep Cut" - Focus on Catalog Depth (Unique Tracks)
            // We want artists where the user explores deeply, not just plays hits.

            val loyaltyStats = data.artistLoyalty

            if (loyaltyStats.isEmpty()) {
                return CardGenerationResult.InsufficientData(
                    "artist_loyalty",
                    "No artists meet minimum play threshold for loyalty analysis"
                )
            }

            // Filter for "Deep Cut" candidates: High unique track count
            // We prioritize breadth (unique tracks) over raw volume.
            val candidate = loyaltyStats.maxByOrNull { it.uniqueTracksPlayed }

            if (candidate == null || candidate.uniqueTracksPlayed < 5) { // Minimum 5 unique tracks to be a "deep cut" fan
                 return CardGenerationResult.InsufficientData(
                    "artist_loyalty",
                    "No artist with sufficient catalog depth (> 4 unique tracks)"
                )
            }

            // Use pre-fetched artist image from batch data (no DB call during parallel execution)
            val artistImageUrl = data.allArtistImageUrls[candidate.artist]

            // Calculate "Loyalty Score" based on depth
            // 20+ unique tracks = 100%
            // 5 unique tracks = 25% represents start
            val loyaltyScore = ((candidate.uniqueTracksPlayed / 20.0) * 100).toInt().coerceAtMost(100)

            val confidence = when {
                candidate.uniqueTracksPlayed >= 20 -> "HIGH"
                candidate.uniqueTracksPlayed >= 10 -> "MEDIUM"
                else -> "LOW"
            }

            CardGenerationResult.Success(
                SpotlightCardData.ArtistLoyalty(
                    artistName = candidate.artist,
                    artistImageUrl = artistImageUrl,
                    uniqueTrackCount = candidate.uniqueTracksPlayed,
                    topTrackName = "Unknown Track",
                    loyaltyScore = loyaltyScore,
                    confidence = confidence,
                    totalPlays = candidate.totalPlays,
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("artist_loyalty", e)
        }
    }

    private fun generateDiscovery(timeRange: TimeRange, data: PrefetchedData): CardGenerationResult {
        return try {
            // "The Sonic Horizon" - Focus on New vs Repeat (Discovery)
            val discoveryStats = data.discoveryStats

            if (timeRange == TimeRange.ALL_TIME) {
                return CardGenerationResult.InsufficientData("discovery", "Every song is new in All time")
            }
            // Share of the songs you played this period that you had never played before. (The old
            // ratio added "new tracks" to "tracks played twice", which overlap.)
            val uniqueTracks = maxOf(data.overview.uniqueTracksCount, discoveryStats.newTracksCount)
            if (uniqueTracks < 5) {
                 return CardGenerationResult.InsufficientData(
                    "discovery",
                    "Too few songs for a split ($uniqueTracks)"
                )
            }
            val newPercent = (discoveryStats.newTracksCount * 100.0 / uniqueTracks).roundToInt().coerceIn(0, 100)
            val topNewArtist = data.topNewArtist

            // Determine Type
            val type = when {
                newPercent >= 70 -> context.getString(R.string.insight_explorer)
                newPercent <= 30 -> context.getString(R.string.insight_time_traveler)
                else -> context.getString(R.string.insight_orbiter)
            }

            val description = when {
                newPercent >= 70 -> {
                    if (topNewArtist != null)
                        context.getString(R.string.insight_desc_explorer_with_artist, newPercent, topNewArtist)
                    else
                        context.getString(R.string.insight_desc_explorer_no_artist, newPercent)
                }
                newPercent <= 30 -> {
                    if (topNewArtist != null)
                        context.getString(R.string.insight_desc_time_traveler_with_artist, 100 - newPercent, topNewArtist)
                    else
                        context.getString(R.string.insight_desc_time_traveler_no_artist, 100 - newPercent)
                }
                else -> {
                    if (topNewArtist != null)
                        context.getString(R.string.insight_desc_orbiter_with_artist, topNewArtist, 100 - newPercent)
                    else
                        context.getString(R.string.insight_desc_orbiter_no_artist, 100 - newPercent)
                }
            }

            CardGenerationResult.Success(
                SpotlightCardData.Discovery(
                    discoveryType = type,
                    newContentPercentage = newPercent,
                    varietyScore = (discoveryStats.varietyScore * 10).toInt().coerceIn(0, 100),
                    topNewArtist = topNewArtist,
                    description = description,
                    newTracks = discoveryStats.newTracksCount.coerceAtMost(uniqueTracks),
                    uniqueTracks = uniqueTracks,
                )
            )
        } catch (e: Exception) {
            CardGenerationResult.Error("discovery", e)
        }
    }

    // Story Generation (Optimized with parallel data fetching)

    suspend fun generateStory(
        timeRange: TimeRange,
        hideStreaks: Boolean = false,
        isGamificationEnabled: Boolean = true,
        now: java.time.LocalDate = java.time.LocalDate.now(),
    ): List<SpotlightStoryPage> = kotlinx.coroutines.coroutineScope {
        val storyPages = mutableListOf<SpotlightStoryPage>()
        // Collects eligible optional slides; 2–4 are selected per session via seeded random.
        // LevelUp / TitleEarned are inserted directly into storyPages (milestone-triggered permanent).
        val optionalPool = mutableListOf<SpotlightStoryPage>()

        val nowDateTime = if (now == java.time.LocalDate.now()) {
            java.time.LocalDateTime.now()
        } else {
            now.atTime(23, 59, 59)
        }
        val zone = java.time.ZoneId.systemDefault()
        val periodStartMs = timeRange.getStartTimestamp(now = nowDateTime, zone = zone)
        val periodEndMs = timeRange.getEndTimestamp(now = nowDateTime, zone = zone)

        // PARALLEL DATA FETCH: All repository calls run concurrently
        val topTracksDeferred = async {
            repository.getTopTracks(timeRange, sortBy = me.avinas.tempo.data.repository.SortBy.COMBINED_SCORE, pageSize = 20)
        }
        val overviewDeferred = async { repository.getListeningOverview(timeRange) }
        val topArtistsDeferred = async {
            repository.getTopArtists(timeRange, sortBy = me.avinas.tempo.data.repository.SortBy.COMBINED_SCORE, pageSize = 10)
        }
        val topGenresDeferred = async { repository.getTopGenres(timeRange, limit = 5) }
        // NEW: Additional parallel fetches for new pages
        val streakDeferred = if (!hideStreaks) async { repository.getListeningStreak() } else null
        val hourlyDistDeferred = async { repository.getHourlyDistribution(timeRange) }
        val topAlbumsDeferred = async { repository.getTopAlbums(timeRange, pageSize = 5) }
        val discoveryStatsDeferred = async { repository.getDiscoveryStats(timeRange) }
        val audioFeaturesDeferred = async { repository.getAudioFeaturesStats(timeRange) }
        val dayOfWeekDistDeferred = async { repository.getDayOfWeekDistribution(timeRange) }
        val earliestTimestampDeferred = async {
            try { repository.getEarliestDataTimestamp() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
        val dailyListeningDeferred = async {
            @Suppress("UNCHECKED_CAST", "USELESS_CAST")
            try { (repository.getDailyListening(timeRange, limit = 2000) as List<me.avinas.tempo.data.stats.DailyListening>?).orEmpty() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        }
        val periodComparisonDeferred = async {
            if (timeRange == TimeRange.ALL_TIME) null
            else try { repository.getPeriodComparison(timeRange) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
        val engagementStatsDeferred = async {
            try { repository.getEngagementStats(timeRange) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
        val bingeHistoryDeferred = async {
            @Suppress("UNCHECKED_CAST", "USELESS_CAST")
            try {
                (repository.getHistory(timeRange = timeRange, includeSkips = false, page = 0, pageSize = 500) as PaginatedResult<me.avinas.tempo.data.local.dao.HistoryItem>?)?.items.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }

        // Await all data in parallel
        val topTracksResult = topTracksDeferred.await()
        val overview = overviewDeferred.await()
        val topArtistsResult = topArtistsDeferred.await()
        val topGenres = topGenresDeferred.await()
        // NEW: Await additional data
        val streak = try { streakDeferred?.await() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val hourlyDist = try { hourlyDistDeferred.await() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        val topAlbumsList = try { topAlbumsDeferred.await().items } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        val discoveryStats = try { discoveryStatsDeferred.await() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val audioFeatures = try { audioFeaturesDeferred.await() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val dayOfWeekDist = try { dayOfWeekDistDeferred.await() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        val earliestTimestamp = earliestTimestampDeferred.await()
        val dailyListening = dailyListeningDeferred.await()
        val periodComparison = periodComparisonDeferred.await()
        val engagementStats = engagementStatsDeferred.await()
        val bingeHistory = bingeHistoryDeferred.await()

        if (overview.totalPlayCount == 0 && overview.totalListeningTimeMs == 0L) {
            return@coroutineScope emptyList()
        }

        val topTracksList = topTracksResult.items

        // "Soundtrack Pool": Tracks that strictly HAVE a non-blank previewUrl.
        // Prioritize iTunes (stable URLs) over Deezer (expire quickly with auth tokens).
        val soundtrackList = topTracksList
            .filter { !it.previewUrl.isNullOrBlank() }
            .sortedBy { if (it.previewUrl!!.contains("itunes.apple.com")) 0 else 1 }

        // Critical: The "Reveal" MUST be the actual #1 track (visuals), even if it has no audio.
        val trueTopTrack = topTracksList.firstOrNull()

        // 1. Listening Minutes (using pre-fetched overview)
        val totalMinutes = (overview.totalListeningTimeMs / 60000).toInt()

        val minutesText = when {
            totalMinutes > 100000 -> context.getString(R.string.spotlight_story_minutes_1)
            totalMinutes > 50000 -> context.getString(R.string.spotlight_story_minutes_2)
            totalMinutes > 20000 -> context.getString(R.string.spotlight_story_minutes_3)
            totalMinutes > 5000 -> context.getString(R.string.spotlight_story_minutes_4)
            else -> context.getString(R.string.spotlight_story_minutes_5)
        }

        val activeDaysCount = dailyListening.count { it.totalTimeMs > 0 }
            .takeIf { it > 0 } ?: streak?.totalActiveDays ?: 0
        val minutesComparativeText = buildMinutesComparativeText(
            context = context,
            totalMinutes = totalMinutes,
            activeDaysCount = activeDaysCount,
            periodComparison = periodComparison,
        )

        storyPages.add(
            SpotlightStoryPage.ListeningMinutes(
                conversationalText = minutesText,
                totalMinutes = totalMinutes,
                userName = "",
                year = SpotlightPeriodFormatter.effectivePeriodStart(timeRange, now).year,
                timeRange = timeRange,
                comparativeText = minutesComparativeText,
                previewUrl = null
            )
        )

        // 1b. Listening Streak (fire-themed, right after minutes)
        if (!hideStreaks && streak != null && streak.currentStreakDays >= 1) {
            val streakText = when {
                streak.currentStreakDays >= 30 -> context.getString(R.string.story_streak_text_30)
                streak.currentStreakDays >= 14 -> context.getString(R.string.story_streak_text_14)
                streak.currentStreakDays >= 7 -> context.getString(R.string.story_streak_text_7)
                streak.currentStreakDays >= 3 -> context.getString(R.string.story_streak_text_3)
                else -> context.getString(R.string.story_streak_text_default)
            }
            val streakComparative = when {
                streak.longestStreakDays > streak.currentStreakDays && streak.longestStreakDays >= 3 -> {
                    val pctOfBest = ((streak.currentStreakDays * 100f) / streak.longestStreakDays).toInt().coerceIn(1, 99)
                    context.getString(R.string.spotlight_streak_of_best, pctOfBest, streak.longestStreakDays)
                }
                streak.totalActiveDays >= 7 ->
                    context.getString(R.string.spotlight_streak_active_rate, streak.totalActiveDays)
                else -> null
            }
            optionalPool.add(
                SpotlightStoryPage.ListeningStreak(
                    conversationalText = streakText,
                    currentStreakDays = streak.currentStreakDays,
                    longestStreakDays = streak.longestStreakDays,
                    totalActiveDays = streak.totalActiveDays,
                    comparativeText = streakComparative,
                    previewUrl = null
                )
            )
        }

        // 1b-extra. Binge Session (real consecutive-play detection; omit when no true marathon exists)
        val detectedBinge = detectLongestConsecutiveBinge(
            historyItems = bingeHistory,
            engagementStats = engagementStats,
            topArtists = topArtistsResult.items,
        )
        if (detectedBinge != null && detectedBinge.trackCount >= 4) {
            val bingeText = when {
                detectedBinge.trackCount >= 20 -> context.getString(R.string.story_binge_text_30)
                detectedBinge.trackCount >= 10 -> context.getString(R.string.story_binge_text_15)
                else -> context.getString(R.string.story_binge_text_default)
            }
            optionalPool.add(
                SpotlightStoryPage.BingeSession(
                    conversationalText = bingeText,
                    artistName = detectedBinge.artist,
                    bingeCount = detectedBinge.trackCount,
                    totalBingeMinutes = detectedBinge.totalMinutes,
                    artistImageUrl = detectedBinge.artistImageUrl,
                    previewUrl = null
                )
            )
        }

        // 1c. Listening Clock (24h radial visualization)
        if (hourlyDist.isNotEmpty() && hourlyDist.any { it.playCount > 0 }) {
            val maxCount = hourlyDist.maxOfOrNull { it.playCount } ?: 1
            val hourlyLevels = List(24) { hour ->
                val count = hourlyDist.find { it.hour == hour }?.playCount ?: 0
                ((count.toDouble() / maxCount) * 100).toInt()
            }
            val peakHour = hourlyDist.maxByOrNull { it.playCount }?.hour ?: 20
            val peakHourLabel = formatStoryHour(context, peakHour)
            val listenerKey = when {
                peakHour >= 22 || peakHour < 4 -> "night_owl"
                peakHour in 4..8 -> "early_bird"
                peakHour in 9..12 -> "morning_listener"
                peakHour in 13..17 -> "afternoon_groover"
                else -> "evening_vibes"
            }
            val listenerType = when (listenerKey) {
                "night_owl" -> context.getString(R.string.story_clock_night_owl)
                "early_bird" -> context.getString(R.string.story_clock_early_bird)
                "morning_listener" -> context.getString(R.string.story_clock_morning_listener)
                "afternoon_groover" -> context.getString(R.string.story_clock_afternoon_groover)
                else -> context.getString(R.string.story_clock_evening_vibes)
            }
            val clockText = when (peakHour) {
                in 22..23, in 0..3 -> context.getString(R.string.story_clock_text_night)
                in 4..8 -> context.getString(R.string.story_clock_text_early)
                in 9..12 -> context.getString(R.string.story_clock_text_morning)
                in 13..17 -> context.getString(R.string.story_clock_text_afternoon)
                else -> context.getString(R.string.story_clock_text_evening)
            }
            optionalPool.add(
                SpotlightStoryPage.ListeningClock(
                    conversationalText = clockText,
                    hourlyLevels = hourlyLevels,
                    peakHour = peakHour,
                    peakHourLabel = peakHourLabel,
                    listenerType = listenerType,
                    listenerKey = listenerKey,
                    previewUrl = null
                )
            )
        }

        // 1d. Weekday vs Weekend (from pre-fetched day-of-week distribution)
        if (dayOfWeekDist.isNotEmpty()) {
            val rangeEndDate = java.time.Instant.ofEpochMilli(periodEndMs).atZone(zone).toLocalDate()
            val earliestDate = earliestTimestamp?.let {
                java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
            }
            val rangeStartDate = if (timeRange == TimeRange.ALL_TIME) {
                earliestDate ?: rangeEndDate
            } else {
                java.time.Instant.ofEpochMilli(periodStartMs).atZone(zone).toLocalDate()
            }
            val spanStart = if (earliestDate != null && earliestDate.isAfter(rangeStartDate) && !earliestDate.isAfter(rangeEndDate)) {
                earliestDate
            } else {
                rangeStartDate
            }
            val dayCounts = countDaysByDayOfWeek(spanStart, rangeEndDate)
            val weekdayEntries = dayOfWeekDist.filter { it.dayOfWeek in 1..5 }
            val weekendEntries = dayOfWeekDist.filter { it.dayOfWeek in 6..7 }
            val weekdayTotalMins = weekdayEntries.sumOf { it.totalTimeMs } / 60_000L
            val weekendTotalMins = weekendEntries.sumOf { it.totalTimeMs } / 60_000L
            val weekdayDenom = maxOf(
                (1..5).sumOf { dayCounts[it] },
                weekdayEntries.count { it.playCount > 0 },
            )
            val weekendDenom = maxOf(
                (6..7).sumOf { dayCounts[it] },
                weekendEntries.count { it.playCount > 0 },
            )
            val weekdayAvg = if (weekdayDenom > 0) (weekdayTotalMins / weekdayDenom).toInt() else 0
            val weekendAvg = if (weekendDenom > 0) (weekendTotalMins / weekendDenom).toInt() else 0
            if (weekdayAvg > 0 || weekendAvg > 0) {
                val dailyAvgByDay = (1..7).map { d ->
                    val entry = dayOfWeekDist.find { it.dayOfWeek == d }
                    val mins = (entry?.totalTimeMs ?: 0L) / 60_000.0
                    val denom = maxOf(dayCounts[d], if ((entry?.playCount ?: 0) > 0) 1 else 0)
                    if (denom > 0) mins / denom else 0.0
                }
                val maxDailyAvg = dailyAvgByDay.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
                val intensities = dailyAvgByDay.map { avg -> ((avg / maxDailyAvg) * 100.0).toInt() }
                val peakAvg = maxOf(weekdayAvg, weekendAvg)
                val diff = kotlin.math.abs(weekendAvg - weekdayAvg)
                val isBalanced = peakAvg == 0 || diff <= 4 || diff.toFloat() / peakAvg < 0.12f
                val dominant = when {
                    isBalanced -> "balanced"
                    weekendAvg > weekdayAvg -> "weekend"
                    else -> "weekday"
                }
                val wkdLabel = when {
                    weekdayAvg > 60 -> context.getString(R.string.story_weekday_grinder)
                    weekdayAvg > 30 -> context.getString(R.string.story_weekday_soundtrack)
                    else -> context.getString(R.string.story_weekday_casual)
                }
                val wkndLabel = when {
                    weekendAvg > 90 -> context.getString(R.string.story_weekend_binger)
                    weekendAvg > 45 -> context.getString(R.string.story_weekend_relaxed)
                    else -> context.getString(R.string.story_weekend_balanced)
                }
                val wkText = when (dominant) {
                    "weekend" -> context.getString(R.string.story_weekday_text_weekend)
                    "weekday" -> context.getString(R.string.story_weekday_text_weekday)
                    else -> context.getString(R.string.story_weekday_text_balanced)
                }
                optionalPool.add(
                    SpotlightStoryPage.WeekdayVsWeekend(
                        conversationalText = wkText,
                        weekdayAvgMinutes = weekdayAvg,
                        weekendAvgMinutes = weekendAvg,
                        weekdayLabel = wkdLabel,
                        weekendLabel = wkndLabel,
                        dominantSide = dominant,
                        dailyIntensity = intensities,
                        previewUrl = null
                    )
                )
            }
        }

        // 2. Top Artists (using pre-fetched data)
        val topArtistsList = topArtistsResult.items

        if (topArtistsList.isNotEmpty()) {
            val topArtist = topArtistsList.first()

            val artistText = when (timeRange) {
                TimeRange.THIS_WEEK -> context.getString(R.string.spotlight_story_artist_week)
                TimeRange.THIS_MONTH -> context.getString(R.string.spotlight_story_artist_month)
                TimeRange.ALL_TIME -> context.getString(R.string.spotlight_story_artist_all_time)
                else -> context.getString(R.string.spotlight_story_artist_year)
            }
            val topArtistPercentage = if (overview.totalListeningTimeMs > 0) {
                ((topArtist.totalTimeMs.toDouble() / overview.totalListeningTimeMs) * 100).toInt().coerceIn(0, 100)
            } else {
                0
            }

            val topArtistEntry = SpotlightStoryPage.TopArtist(
                conversationalText = artistText,
                topArtistName = topArtist.artist,
                topArtistImageUrl = topArtist.imageUrl,
                topArtistPercentage = topArtistPercentage,
                topArtists = topArtistsList.mapIndexed { index, artist ->
                    SpotlightStoryPage.TopArtist.ArtistEntry(
                        rank = index + 1,
                        name = artist.artist,
                        hoursListened = (artist.totalTimeMs / 3600000).toInt(),
                        imageUrl = artist.imageUrl
                    )
                },
                previewUrl = null
            )
            storyPages.add(topArtistEntry)
        }

        // 2b. Top Album (cinematic reveal) — skip single-track albums (they're just songs)
        val topAlbumCandidate = topAlbumsList.firstOrNull { it.uniqueTracks > 1 }
        if (topAlbumCandidate != null) {
            val albumText = when {
                topAlbumCandidate.playCount > 50 -> context.getString(R.string.story_album_text_50)
                topAlbumCandidate.playCount > 20 -> context.getString(R.string.story_album_text_20)
                else -> context.getString(R.string.story_album_text_default)
            }
            optionalPool.add(
                SpotlightStoryPage.TopAlbum(
                    conversationalText = albumText,
                    albumName = topAlbumCandidate.album,
                    artistName = topAlbumCandidate.artist,
                    albumArtUrl = topAlbumCandidate.albumArtUrl,
                    playCount = topAlbumCandidate.playCount,
                    totalTimeMs = topAlbumCandidate.totalTimeMs,
                    uniqueTracksPlayed = topAlbumCandidate.uniqueTracks,
                    previewUrl = null
                )
            )
        }

        // 3. Top Songs
        if (topTracksList.isNotEmpty() && trueTopTrack != null) {
            val topTrack = trueTopTrack

            // 3a. Top Track Setup (Slide 1: Audio starts gently)
            val setupText = context.getString(R.string.spotlight_story_track_setup)
            val setupEntry = SpotlightStoryPage.TopTrackSetup(
                conversationalText = setupText,
                topSongTitle = topTrack.title,
                topSongArtist = topTrack.artist,
                topSongImageUrl = topTrack.albumArtUrl,
                timeRange = timeRange,
                previewUrl = null // Assigned in smart song pass
            )
            storyPages.add(setupEntry)

            // 3b. Top Songs Highlight (Slide 2: Volume ramps up)
            val songText = if (topTrack.playCount > 50)
                context.getString(R.string.spotlight_story_track_obsessed)
            else
                context.getString(R.string.spotlight_story_track_stuck)

            val topSongsEntry = SpotlightStoryPage.TopSongs(
                conversationalText = songText,
                topSongTitle = topTrack.title,
                topSongArtist = topTrack.artist,
                topSongImageUrl = topTrack.albumArtUrl,
                playCount = topTrack.playCount,
                totalTimeMs = topTrack.totalTimeMs,
                topSongs = topTracksList.take(10).mapIndexed { index, track ->
                    SpotlightStoryPage.TopSongs.SongEntry(
                        rank = index + 1,
                        title = track.title,
                        artist = track.artist,
                        playCount = track.playCount,
                        imageUrl = track.albumArtUrl
                    )
                },
                previewUrl = trueTopTrack.previewUrl
            )
            storyPages.add(topSongsEntry)
        }

        // 4. Top Genres (using pre-fetched data)
        if (topGenres.isNotEmpty()) {
            val topGenre = topGenres.first()
            val topGenrePercentage = if (overview.totalListeningTimeMs > 0)
                (topGenre.totalTimeMs.toDouble() / overview.totalListeningTimeMs * 100).toInt()
            else 0

            val genreText = context.getString(R.string.spotlight_story_genre_base)

            val genreEntry = SpotlightStoryPage.TopGenres(
                conversationalText = genreText,
                topGenre = topGenre.genre,
                topGenrePercentage = topGenrePercentage,
                genres = topGenres.mapIndexed { index, genre ->
                    SpotlightStoryPage.TopGenres.GenreEntry(
                        rank = index + 1,
                        name = genre.genre,
                        percentage = if (overview.totalListeningTimeMs > 0)
                            (genre.totalTimeMs.toDouble() / overview.totalListeningTimeMs * 100).toInt()
                        else 0
                    )
                },
                previewUrl = null
            )
            storyPages.add(genreEntry)
        }

        // 4b. Discovery Count (unique universe page)
        if (overview.uniqueArtistsCount > 0 || overview.uniqueTracksCount > 0) {
            val timeRangeLabel = when (timeRange) {
                TimeRange.THIS_WEEK -> context.getString(R.string.period_this_week)
                TimeRange.THIS_MONTH -> context.getString(R.string.period_this_month)
                TimeRange.THIS_YEAR -> context.getString(R.string.period_this_year)
                TimeRange.ALL_TIME -> context.getString(R.string.story_new_artists_all_time)
                else -> context.getString(R.string.insight_recently).lowercase(Locale.getDefault())
            }
            val discoveryText = when {
                overview.uniqueArtistsCount > 200 -> context.getString(R.string.story_discovery_text_200)
                overview.uniqueArtistsCount > 100 -> context.getString(R.string.story_discovery_text_100)
                overview.uniqueArtistsCount > 50 -> context.getString(R.string.story_discovery_text_50)
                else -> context.getString(R.string.story_discovery_text_default)
            }
            val newArtists = discoveryStats?.newArtistsCount ?: 0
            val discoveryComparative = when {
                overview.uniqueArtistsCount >= 10 && newArtists in 1..overview.uniqueArtistsCount -> {
                    val sharePct = ((newArtists * 100f) / overview.uniqueArtistsCount).toInt().coerceIn(1, 100)
                    context.getString(R.string.spotlight_discovery_new_share, sharePct)
                }
                overview.uniqueArtistsCount > 0 && overview.uniqueTracksCount >= overview.uniqueArtistsCount * 2 -> {
                    context.getString(
                        R.string.spotlight_discovery_tracks_per_artist,
                        overview.uniqueTracksCount / overview.uniqueArtistsCount,
                    )
                }
                else -> null
            }
            optionalPool.add(
                SpotlightStoryPage.DiscoveryCount(
                    conversationalText = discoveryText,
                    uniqueArtists = overview.uniqueArtistsCount,
                    uniqueTracks = overview.uniqueTracksCount,
                    newArtistsThisPeriod = newArtists,
                    timeRangeLabel = timeRangeLabel,
                    comparativeText = discoveryComparative,
                    previewUrl = null
                )
            )
        }

        // 4c. Time of Day Vibes (derived from hourlyDist already fetched)
        if (hourlyDist.isNotEmpty() && hourlyDist.any { it.playCount > 0 }) {
            val totalPlays = hourlyDist.sumOf { it.playCount }.coerceAtLeast(1)
            fun pctForHours(hours: IntRange) = ((hourlyDist
                .filter { it.hour in hours }.sumOf { it.playCount }.toDouble() / totalPlays) * 100).toInt()
            val morningPct   = pctForHours(5..11)
            val afternoonPct = pctForHours(12..17)
            val eveningPct   = pctForHours(18..21)
            val nightPct     = (100 - morningPct - afternoonPct - eveningPct).coerceAtLeast(0)
            val domMap = mapOf(
                "morning" to morningPct, "afternoon" to afternoonPct,
                "evening" to eveningPct, "night" to nightPct
            )
            val dominantPeriod = domMap.maxByOrNull { it.value }?.key ?: "evening"
            val vibeText = when (dominantPeriod) {
                "morning"   -> context.getString(R.string.story_vibe_text_morning)
                "afternoon" -> context.getString(R.string.story_vibe_text_afternoon)
                "evening"   -> context.getString(R.string.story_vibe_text_evening)
                else        -> context.getString(R.string.story_vibe_text_night)
            }
            optionalPool.add(
                SpotlightStoryPage.TimeOfDayVibes(
                    conversationalText = vibeText,
                    morningPercent = morningPct,
                    afternoonPercent = afternoonPct,
                    eveningPercent = eveningPct,
                    nightPercent = nightPct,
                    dominantPeriod = dominantPeriod,
                    previewUrl = null
                )
            )
        }

        // 5. Personality (reuses pre-fetched audioFeatures and discoveryStats — no redundant queries)
        val varietyScore = discoveryStats?.varietyScore ?: 0.0
        val topGenreNames = topGenres.map { it.genre }

        // Pair<stable English key, localized (name, description, tag)>
        val personalityResult = if (audioFeatures != null) {
            determineMusicalPersonality(
                energy = audioFeatures.averageEnergy,
                valence = audioFeatures.averageValence,
                danceability = audioFeatures.averageDanceability,
                topGenres = topGenreNames,
                newArtistCount = discoveryStats?.newArtistsCount ?: 0,
                varietyScore = varietyScore
            )
        } else {
            if (topGenreNames.isNotEmpty()) {
                 determineMusicalPersonality(0.5f, 0.5f, 0.5f, topGenreNames, discoveryStats?.newArtistsCount ?: 0, varietyScore)
            } else {
                 "The Melophile" to getDynamicPersonalityText("The Melophile")
            }
        }

        // 5a. Audio Mood page (only if Spotify audio features are available)
        if (audioFeatures != null && audioFeatures.tracksWithFeatures >= 3) {
            val moodKey = when {
                audioFeatures.averageValence >= 0.65f && audioFeatures.averageEnergy >= 0.65f -> "Euphoric"
                audioFeatures.averageValence >= 0.6f && audioFeatures.averageDanceability >= 0.6f -> "Joyful"
                audioFeatures.averageEnergy >= 0.7f && audioFeatures.averageValence < 0.4f -> "Intense"
                audioFeatures.averageValence < 0.35f && audioFeatures.averageEnergy < 0.4f -> "Melancholic"
                audioFeatures.averageAcousticness >= 0.5f -> "Acoustic Soul"
                audioFeatures.averageDanceability >= 0.65f -> "Rhythm-Driven"
                audioFeatures.averageEnergy >= 0.6f -> "High Energy"
                audioFeatures.averageValence >= 0.5f -> "Positive Vibes"
                else -> "Deeply Emotive"
            }
            val dominantMood = when (moodKey) {
                "Euphoric" -> context.getString(R.string.story_mood_euphoric)
                "Joyful" -> context.getString(R.string.story_mood_joyful)
                "Intense" -> context.getString(R.string.story_mood_intense)
                "Melancholic" -> context.getString(R.string.story_mood_melancholic)
                "Acoustic Soul" -> context.getString(R.string.story_mood_acoustic_soul)
                "Rhythm-Driven" -> context.getString(R.string.story_mood_rhythm_driven)
                "High Energy" -> context.getString(R.string.story_mood_high_energy)
                "Positive Vibes" -> context.getString(R.string.story_mood_positive_vibes)
                else -> context.getString(R.string.story_mood_deeply_emotive)
            }
            val moodText = when (moodKey) {
                "Euphoric" -> context.getString(R.string.story_mood_text_euphoric)
                "Joyful" -> context.getString(R.string.story_mood_text_joyful)
                "Intense" -> context.getString(R.string.story_mood_text_intense)
                "Melancholic" -> context.getString(R.string.story_mood_text_melancholic)
                "Acoustic Soul" -> context.getString(R.string.story_mood_text_acoustic_soul)
                "Rhythm-Driven" -> context.getString(R.string.story_mood_text_rhythm_driven)
                "High Energy" -> context.getString(R.string.story_mood_text_high_energy)
                else -> context.getString(R.string.story_mood_text_default)
            }
            optionalPool.add(
                SpotlightStoryPage.AudioMood(
                    conversationalText = moodText,
                    energyPercent = (audioFeatures.averageEnergy * 100).toInt(),
                    valencePercent = (audioFeatures.averageValence * 100).toInt(),
                    danceabilityPercent = (audioFeatures.averageDanceability * 100).toInt(),
                    acousticnessPercent = (audioFeatures.averageAcousticness * 100).toInt(),
                    dominantMood = dominantMood,
                    moodKey = moodKey,
                    previewUrl = null
                )
            )
        }

        storyPages.add(
            SpotlightStoryPage.Personality(
                conversationalText = personalityResult.second.third,
                personalityType = personalityResult.second.first,
                personalityKey = personalityResult.first,
                description = personalityResult.second.second,
                previewUrl = null
            )
        )

        // 5b. Gamification Pages (Badges, Level, Title)
        if (isGamificationEnabled) {
        try {
            // Parallelize gamification + DataStore reads
            val userLevelDeferred = async { gamificationRepository.getUserLevel() }
            val allBadgesDeferred = async { try { gamificationRepository.getAllBadgesSnapshot() } catch (_: Exception) { emptyList() } }
            val uniqueArtistsDeferred = async { try { gamificationRepository.getUniqueArtistCount() } catch (_: Exception) { 0 } }
            val prefsDeferred = async { context.dataStore.data.first() }

            val userLevel = userLevelDeferred.await()
            val allBadges = allBadgesDeferred.await()
            val uniqueArtists = uniqueArtistsDeferred.await()
            val prefs = prefsDeferred.await()
            val lastSeenLevel = prefs[LAST_STORY_LEVEL_KEY] ?: -1
            val lastSeenTitle = prefs[LAST_STORY_TITLE_KEY] ?: ""
            val currentTitle = GamificationEngine.computeTitle(userLevel.currentLevel, uniqueArtists)

            val newBadgeCutoffMs = if (timeRange == TimeRange.ALL_TIME) {
                periodEndMs - 30L * 24 * 60 * 60 * 1000
            } else {
                periodStartMs
            }

            val recentlyEarned = allBadges
                .filter { it.isEarned }
                .sortedByDescending { it.earnedAt }
                .take(6)
            if (recentlyEarned.isNotEmpty()) {
                val totalEarned = allBadges.count { it.isEarned }
                val totalPossible = allBadges.size
                val badgeText = when {
                    totalEarned >= totalPossible -> context.getString(R.string.story_badges_text_all)
                    totalEarned > 10 -> context.getString(R.string.story_badges_text_10)
                    totalEarned > 5 -> context.getString(R.string.story_badges_text_5)
                    else -> context.getString(R.string.story_badges_text_default)
                }
                optionalPool.add(
                    SpotlightStoryPage.BadgesEarned(
                        conversationalText = badgeText,
                        badges = recentlyEarned.map { badge ->
                            SpotlightStoryPage.BadgesEarned.BadgeEntry(
                                name = badge.name,
                                description = badge.description,
                                iconName = badge.iconName,
                                category = badge.category,
                                stars = badge.stars,
                                isNewThisPeriod = badge.earnedAt in newBadgeCutoffMs..periodEndMs,
                                badgeId = badge.badgeId,
                            )
                        },
                        totalEarned = totalEarned,
                        totalPossible = totalPossible,
                        previewUrl = null
                    )
                )
            }

            val isNewLevel = userLevel.currentLevel > lastSeenLevel && lastSeenLevel >= 0
            if (isNewLevel) {
                val xpSpan = (userLevel.xpForNextLevel - userLevel.xpForCurrentLevel).coerceAtLeast(1L)
                val xpInCurrentLevel = (userLevel.totalXp - userLevel.xpForCurrentLevel).coerceIn(0L, xpSpan)
                val levelText = when {
                    userLevel.currentLevel >= 50 -> context.getString(R.string.story_level_text_50)
                    userLevel.currentLevel >= 25 -> context.getString(R.string.story_level_text_25)
                    userLevel.currentLevel >= 10 -> context.getString(R.string.story_level_text_10)
                    userLevel.currentLevel >= 5 -> context.getString(R.string.story_level_text_5, userLevel.currentLevel)
                    else -> context.getString(R.string.story_level_text_default, userLevel.currentLevel)
                }
                storyPages.add(
                    SpotlightStoryPage.LevelUp(
                        conversationalText = levelText,
                        currentLevel = userLevel.currentLevel,
                        currentTitle = localizedStoryTitle(context, currentTitle),
                        totalXp = userLevel.totalXp,
                        xpForNextLevel = userLevel.xpForNextLevel,
                        levelProgress = (xpInCurrentLevel.toFloat() / xpSpan.toFloat()).coerceIn(0f, 1f),
                        xpEarnedThisPeriod = (userLevel.xpForNextLevel - userLevel.totalXp).coerceAtLeast(0L),
                        previewUrl = null,
                        xpForCurrentLevel = userLevel.xpForCurrentLevel,
                    )
                )
            }

            val isTitleNew = currentTitle != lastSeenTitle && lastSeenTitle.isNotEmpty() && currentTitle != "Newcomer"
            if (isTitleNew) {
                val titleText = when (currentTitle) {
                    "Sound God" -> context.getString(R.string.story_title_text_sound_god)
                    "Audiophile" -> context.getString(R.string.story_title_text_audiophile)
                    "Music Legend" -> context.getString(R.string.story_title_text_music_legend)
                    "Music Connoisseur" -> context.getString(R.string.story_title_text_music_connoisseur)
                    "Dedicated Listener" -> context.getString(R.string.story_title_text_dedicated_listener)
                    "Music Enthusiast" -> context.getString(R.string.story_title_text_music_enthusiast)
                    "Music Fan" -> context.getString(R.string.story_title_text_music_fan)
                    else -> context.getString(R.string.story_title_text_default)
                }
                storyPages.add(
                    SpotlightStoryPage.TitleEarned(
                        conversationalText = titleText,
                        newTitle = localizedStoryTitle(context, currentTitle),
                        previousTitle = localizedStoryTitle(context, lastSeenTitle),
                        currentLevel = userLevel.currentLevel,
                        uniqueArtists = uniqueArtists,
                        titleKey = currentTitle,
                        previewUrl = null
                    )
                )
            }

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Gamification pages skipped: ${e.message}")
        }
        }

        // 6. Conclusion
        storyPages.add(
            SpotlightStoryPage.Conclusion(
                conversationalText = context.getString(R.string.spotlight_story_conclusion),
                totalMinutes = totalMinutes,
                personalityType = personalityResult.second.first,
                personalityKey = personalityResult.first,
                // The closing slide prints three, five or ten entries; the page trims to
                // the chosen count, so the data has to carry the widest deck.
                topArtists = topArtistsList.take(10).map {
                    SpotlightStoryPage.Conclusion.ArtistEntry(it.artist, it.imageUrl)
                },
                topSongs = topTracksList.take(10).map {
                    SpotlightStoryPage.Conclusion.SongEntry(it.title, it.albumArtUrl)
                },
                topGenres = topGenres.take(3).map { it.genre },
                timeRange = timeRange,
                previewUrl = null
            )
        )

        // Deterministic slide selection seeded by effective period key: consistent across
        // leeway windows, avoids ISO week-year collisions, and rotates ALL_TIME monthly.
        val seed = computeStorySeed(timeRange, now)
        val rng = kotlin.random.Random(seed)
        val maxOptionalCount = rng.nextInt(3) + 2
        val selectedOptional = optionalPool.shuffled(rng).take(maxOptionalCount)
        // Merge selected slides into storyPages at their natural narrative positions
        mergeOptionalIntoStory(storyPages, selectedOptional)

        // SMART SONG ASSIGNMENT PASS
        // Assign audio previews:
        // - Contextual tracks for special slides
        // - Pairs of adjacent slides cycle through remaining tracks
        assignPreviewUrlsDynamically(storyPages, soundtrackList, trueTopTrack, topTracksList)

        storyPages  // Implicit return for coroutineScope
    }

    /**
     * Persists the user's current level and title as seen when they actually open the story,
     * rather than during background story pre-generation (which runs even while locked or on
     * silent scrobble refreshes).
     */
    suspend fun markStoryMilestonesSeen() {
        try {
            val userLevel = gamificationRepository.getUserLevel()
            val uniqueArtists = gamificationRepository.getUniqueArtistCount()
            val currentTitle = GamificationEngine.computeTitle(userLevel.currentLevel, uniqueArtists)
            context.dataStore.edit { settings ->
                settings[LAST_STORY_LEVEL_KEY] = userLevel.currentLevel
                settings[LAST_STORY_TITLE_KEY] = currentTitle
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist seen story milestones: ${e.message}")
        }
    }

    internal fun computeStorySeed(
        timeRange: TimeRange,
        now: java.time.LocalDate = java.time.LocalDate.now(),
    ): Long {
        val effectiveStart = SpotlightPeriodFormatter.effectivePeriodStart(timeRange, now)
        val periodKey: Long = when (timeRange) {
            TimeRange.THIS_WEEK ->
                effectiveStart.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) * 100L +
                    effectiveStart.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            TimeRange.THIS_MONTH -> effectiveStart.year * 100L + effectiveStart.monthValue
            TimeRange.THIS_YEAR -> effectiveStart.year.toLong()
            else -> effectiveStart.year * 100L + effectiveStart.monthValue
        }
        return timeRange.ordinal * 1_000_000L + periodKey
    }

    /**
     * Returns the best available anchor id present in [presentIds] so optional slides are
     * placed at their natural narrative position and never silently dropped when an optional
     * permanent slide (e.g. `top_genres` or `top_artist`) is absent.
     */
    private fun resolveOptionalSlideAnchorId(
        page: SpotlightStoryPage,
        presentIds: Set<String>,
    ): String {
        val candidates = when (page) {
            // Intro-zone: right after the listening-minutes opener
            is SpotlightStoryPage.ListeningStreak,
            is SpotlightStoryPage.BingeSession,
            is SpotlightStoryPage.ListeningClock,
            is SpotlightStoryPage.WeekdayVsWeekend -> listOf("listening_minutes")
            // Artist-zone: after the TopArtist reveal (fall back to opener if artist slide absent)
            is SpotlightStoryPage.TopAlbum -> listOf("top_artist", "listening_minutes")
            // Discovery-zone: after TopGenres (fall back right before Personality if genres absent)
            is SpotlightStoryPage.DiscoveryCount,
            is SpotlightStoryPage.TimeOfDayVibes,
            is SpotlightStoryPage.AudioMood -> listOf("top_genres", "top_songs", "top_artist", "listening_minutes")
            // Gamification-zone: after Personality (reward / celebration moment)
            is SpotlightStoryPage.BadgesEarned -> listOf("personality", "listening_minutes")
            else -> listOf("personality", "listening_minutes")
        }
        return candidates.firstOrNull { it in presentIds } ?: presentIds.first()
    }

    /**
     * Inserts [selectedOptional] slides in-place into [permanentPages] immediately after their
     * designated (or fallback) anchor slide. Multiple slides sharing an anchor preserve their
     * selection order from [selectedOptional].
     */
    internal fun mergeOptionalIntoStory(
        permanentPages: MutableList<SpotlightStoryPage>,
        selectedOptional: List<SpotlightStoryPage>
    ) {
        if (selectedOptional.isEmpty() || permanentPages.isEmpty()) return
        val presentIds = permanentPages.map { it.id }.toSet()
        // Group by resolved anchor id, preserving selection order within each group
        val byAnchor = selectedOptional.groupBy { resolveOptionalSlideAnchorId(it, presentIds) }
        // Walk forward; track a running offset as earlier insertions shift later indices
        var offset = 0
        val originalSize = permanentPages.size
        for (i in 0 until originalSize) {
            val page = permanentPages[i + offset]
            val toInsert = byAnchor[page.id] ?: continue
            permanentPages.addAll(i + offset + 1, toInsert)
            offset += toInsert.size
        }
    }

    // Returns Pair<stable English key, localized (name, description, tag)>
    private fun determineMusicalPersonality(
        energy: Float,
        valence: Float,
        danceability: Float,
        topGenres: List<String> = emptyList(),
        newArtistCount: Int = 0,
        varietyScore: Double = 0.0
    ): Pair<String, Triple<String, String, String>> {
        // Genre affinity, then audio features, then discovery — the same rules the Insights feed
        // uses, so one listening history never yields two different personalities.
        val personality = MusicalPersonality.classify(
            energy = energy,
            valence = valence,
            danceability = danceability,
            topGenres = topGenres,
            newArtistCount = newArtistCount,
            varietyScore = varietyScore,
        )
        return personality.stableKey to getDynamicPersonalityText(personality.stableKey)
    }

    private fun getDynamicPersonalityText(type: String): Triple<String, String, String> {
        return when (type) {
            "Hip Hop Head" -> Triple(context.getString(R.string.personality_hip_hop_head_name), context.getString(R.string.pers_desc_hip_hop), context.getString(R.string.pers_tag_hip_hop))
            "Pop Icon" -> Triple(context.getString(R.string.personality_pop_icon_name), context.getString(R.string.pers_desc_pop), context.getString(R.string.pers_tag_pop))
            "Rock Star" -> Triple(context.getString(R.string.personality_rock_star_name), context.getString(R.string.pers_desc_rock), context.getString(R.string.pers_tag_rock))
            "Metalhead" -> Triple(context.getString(R.string.personality_metalhead_name), context.getString(R.string.pers_desc_metal), context.getString(R.string.pers_tag_metal))
            "R&B Soul" -> Triple(context.getString(R.string.personality_rb_soul_name), context.getString(R.string.pers_desc_rb), context.getString(R.string.pers_tag_rb))
            "Electronic Voyager" -> Triple(context.getString(R.string.personality_electronic_voyager_name), context.getString(R.string.pers_desc_electronic), context.getString(R.string.pers_tag_electronic))
            "Jazz Cat" -> Triple(context.getString(R.string.personality_jazz_cat_name), context.getString(R.string.pers_desc_jazz), context.getString(R.string.pers_tag_jazz))
            "Maestro" -> Triple(context.getString(R.string.personality_maestro_name), context.getString(R.string.pers_desc_maestro), context.getString(R.string.pers_tag_maestro))
            "Indie Spirit" -> Triple(context.getString(R.string.personality_indie_spirit_name), context.getString(R.string.pers_desc_indie), context.getString(R.string.pers_tag_indie))
            "Party Starter" -> Triple(context.getString(R.string.personality_party_starter_name), context.getString(R.string.pers_desc_party), context.getString(R.string.pers_tag_party))
            "Intense Soul" -> Triple(context.getString(R.string.personality_intense_soul_name), context.getString(R.string.pers_desc_intense), context.getString(R.string.pers_tag_intense))
            "Peaceful Optimist" -> Triple(context.getString(R.string.personality_peaceful_optimist_name), context.getString(R.string.pers_desc_peaceful), context.getString(R.string.pers_tag_peaceful))
            "Deep Thinker" -> Triple(context.getString(R.string.personality_deep_thinker_name), context.getString(R.string.pers_desc_deep_thinker), context.getString(R.string.pers_tag_deep_thinker))
            "Dance Floor Regular" -> Triple(context.getString(R.string.personality_dance_floor_regular_name), context.getString(R.string.pers_desc_dance), context.getString(R.string.pers_tag_dance))
            "Balanced Enthusiast" -> Triple(context.getString(R.string.personality_balanced_enthusiast_name), context.getString(R.string.pers_desc_balanced), context.getString(R.string.pers_tag_balanced))
            "The Explorer" -> Triple(context.getString(R.string.personality_the_explorer_name), context.getString(R.string.pers_desc_explorer), context.getString(R.string.pers_tag_explorer))
            "The Melophile" -> Triple(context.getString(R.string.personality_the_melophile_name), context.getString(R.string.pers_desc_melophile), context.getString(R.string.pers_tag_melophile))
            else -> Triple(type, context.getString(R.string.pers_desc_default), context.getString(R.string.pers_tag_default))
        }
    }

    private fun getCurrentSeason(): String {
        val month = java.time.LocalDate.now().monthValue

        if (isTropical()) {
            return getTropicalSeason(month)
        }

        val isSouthern = isSouthernHemisphere()

        return when (month) {
            in 3..5 -> if (isSouthern) "Autumn" else "Spring"
            in 6..8 -> if (isSouthern) "Winter" else "Summer"
            in 9..11 -> if (isSouthern) "Spring" else "Autumn"
            else -> if (isSouthern) "Summer" else "Winter"
        }
    }

    private fun getTropicalSeason(month: Int): String {
        return when (month) {
            in 3..5 -> "Early Year"
            in 6..8 -> "Mid-Year"
            in 9..11 -> "Late Year"
            else -> "Year-End"
        }
    }

    private fun isTropical(): Boolean {
        val country = java.util.Locale.getDefault().country.uppercase()
        val tropicalCodes = setOf(
            "ID", "SG", "MY", "TH", "VN", "PH", "BR", "CO", "VE", "EC", "PE",
            "NG", "GH", "KE", "TZ", "LK", "BD", "MX", "JM", "DO", "PR"
        )
        return tropicalCodes.contains(country)
    }

    private fun isSouthernHemisphere(): Boolean {
        val country = java.util.Locale.getDefault().country.uppercase()
        val southernCodes = setOf(
            "AR", "AU", "CL", "NZ", "ZA", "UY"
        )
        return southernCodes.contains(country)
    }

    /**
     * Smart song assignment: rebuilds pages with preview URLs.
     * - Special slides (TopTrackSetup, TopSongs) use their contextual song (#1 track)
     *   If #1 has no preview, finds another track from the same artist
     *   If that artist also has no previews, finds the highest-ranked artist that does
     * - TopArtist uses a song from that artist if available, otherwise uses reveal song
     * - TopAlbum uses a song from that album if available, otherwise uses reveal song
     * - Remaining slides pair 2-per-song from the pool, cycling through
     * - Every slide gets a song (fallback to pool[0] if pool is empty)
     * - The #1 track is NEVER used outside TopTrackSetup/TopSongs (protects the reveal)
     * - No song repeats unless the pool is exhausted
     */
    internal fun assignPreviewUrlsDynamically(
        pages: MutableList<SpotlightStoryPage>,
        soundtrackPool: List<TopTrack>,
        trueTopTrack: TopTrack?,
        allTopTracks: List<TopTrack>
    ) {
        if (pages.isEmpty()) return

        val validSoundtrackPool = soundtrackPool.filter { !it.previewUrl.isNullOrBlank() }

        fun isTrueTopTrack(track: TopTrack): Boolean =
            trueTopTrack != null &&
                track.title.equals(trueTopTrack.title, ignoreCase = true) &&
                track.artist.equals(trueTopTrack.artist, ignoreCase = true)

        // Compute the reveal song ONCE for TopTrackSetup/TopSongs:
        // 1. #1 track's own preview
        // 2. Another track from #1's artist
        // 3. Highest-ranked artist (from top tracks list) that has a preview
        // 4. Fallback to first valid soundtrack
        val revealSongUrl = trueTopTrack?.previewUrl?.takeIf { it.isNotBlank() }
            ?: validSoundtrackPool.firstOrNull {
                !isTrueTopTrack(it) && it.artist.equals(trueTopTrack?.artist ?: "", ignoreCase = true)
            }?.previewUrl
            ?: allTopTracks.firstOrNull {
                !it.artist.equals(trueTopTrack?.artist, ignoreCase = true) && !it.previewUrl.isNullOrBlank()
            }?.previewUrl
            ?: validSoundtrackPool.firstOrNull()?.previewUrl

        // Pool for general slides: EXCLUDE the #1 track (and the exact reveal URL) to protect the reveal
        val generalPool = validSoundtrackPool.filter {
            !isTrueTopTrack(it) && it.previewUrl != revealSongUrl
        }

        // Fallback URL: first track from the general pool (never the #1 track unless no other track exists)
        val fallbackUrl = generalPool.firstOrNull()?.previewUrl
            ?: validSoundtrackPool.firstOrNull()?.previewUrl

        // Build a map of artist -> general-pool tracks with previews (never leaks #1 track)
        val tracksByArtist = generalPool.groupBy { it.artist.lowercase() }

        // Helper: find a preview URL for a given artist, skipping already-used URLs.
        fun findPreviewForArtist(artistName: String, skipUrls: Set<String?>): String? {
            return tracksByArtist[artistName.lowercase()]
                ?.firstOrNull { it.previewUrl !in skipUrls }
                ?.previewUrl
        }

        // Track used URLs to avoid repetition and keep revealSongUrl reserved for reveal slides
        val usedUrls = mutableSetOf<String?>()
        if (revealSongUrl != null) {
            usedUrls.add(revealSongUrl)
        }

        // Identify special vs normal pages
        val specialIndices = mutableListOf<Int>()
        for (i in pages.indices) {
            when (pages[i]) {
                is SpotlightStoryPage.TopTrackSetup,
                is SpotlightStoryPage.TopSongs,
                is SpotlightStoryPage.TopArtist,
                is SpotlightStoryPage.TopAlbum -> specialIndices.add(i)
                else -> Unit
            }
        }
        val specialIndicesSet = specialIndices.toSet()

        // Track URL -> "Title · Artist" label so the Story player can display what's playing
        val labelByUrl = buildMap<String, String> {
            trueTopTrack?.previewUrl?.takeIf { it.isNotBlank() }?.let {
                put(it, "${trueTopTrack.title} · ${trueTopTrack.artist}")
            }
            validSoundtrackPool.forEach { track ->
                val url = track.previewUrl
                if (!url.isNullOrBlank()) {
                    putIfAbsent(url, "${track.title} · ${track.artist}")
                }
            }
            allTopTracks.forEach { track ->
                val url = track.previewUrl
                if (!url.isNullOrBlank()) {
                    putIfAbsent(url, "${track.title} · ${track.artist}")
                }
            }
        }

        // STEP 1: Assign reveal slides first, then contextual TopArtist / TopAlbum
        val orderedSpecial = specialIndices.sortedBy { i ->
            when (pages[i]) {
                is SpotlightStoryPage.TopTrackSetup,
                is SpotlightStoryPage.TopSongs -> 0
                else -> 1
            }
        }
        for (i in orderedSpecial) {
            val page = pages[i]
            val assignedUrl = when (page) {
                is SpotlightStoryPage.TopTrackSetup -> revealSongUrl
                is SpotlightStoryPage.TopSongs -> revealSongUrl
                is SpotlightStoryPage.TopArtist -> {
                    findPreviewForArtist(page.topArtistName, usedUrls)
                        ?: generalPool.firstOrNull { it.previewUrl !in usedUrls }?.previewUrl
                        ?: fallbackUrl
                }
                is SpotlightStoryPage.TopAlbum -> {
                    val albumSpecific = generalPool.firstOrNull {
                        it.album.equals(page.albumName, ignoreCase = true) &&
                            it.artist.equals(page.artistName, ignoreCase = true) &&
                            it.previewUrl !in usedUrls
                    }?.previewUrl
                    albumSpecific
                        ?: findPreviewForArtist(page.artistName, usedUrls)
                        ?: generalPool.firstOrNull { it.previewUrl !in usedUrls }?.previewUrl
                        ?: fallbackUrl
                }
                else -> null
            }
            if (!assignedUrl.isNullOrBlank()) {
                pages[i] = pages[i].copyWithPreview(assignedUrl, labelByUrl[assignedUrl])
                usedUrls.add(assignedUrl)
            }
        }

        // STEP 2: Assign normal pages in contiguous pairs between special slides so a track
        // never splits across special slides and restarts from 0:00 later.
        val availablePool = generalPool.filter { it.previewUrl !in usedUrls }
        val normalPlaylist = if (availablePool.isNotEmpty()) {
            availablePool + generalPool.filter { it.previewUrl in usedUrls }
        } else {
            generalPool
        }
        var songCursor = 0
        var runCount = 0

        for (i in pages.indices) {
            if (i in specialIndicesSet) {
                if (runCount > 0) {
                    songCursor++
                    runCount = 0
                }
                continue
            }
            val url = if (normalPlaylist.isNotEmpty()) {
                normalPlaylist[songCursor % normalPlaylist.size].previewUrl
            } else {
                fallbackUrl
            }
            pages[i] = pages[i].copyWithPreview(url, url?.let { labelByUrl[it] })
            runCount++
            if (runCount >= 2) {
                songCursor++
                runCount = 0
            }
        }
    }

    /** Recreates [SpotlightStoryPage] variants with the updated [previewUrl] and [previewTrackLabel]. */
    private fun SpotlightStoryPage.copyWithPreview(
        newPreviewUrl: String?,
        newTrackLabel: String? = null,
    ): SpotlightStoryPage {
        return when (this) {
            is SpotlightStoryPage.ListeningMinutes -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TopArtist -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TopTrackSetup -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TopSongs -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TopGenres -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.Personality -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.ListeningStreak -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.ListeningClock -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TopAlbum -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.DiscoveryCount -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.AudioMood -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.WeekdayVsWeekend -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.BingeSession -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TimeOfDayVibes -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.BadgesEarned -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.LevelUp -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.TitleEarned -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
            is SpotlightStoryPage.Conclusion -> copy(previewUrl = newPreviewUrl, previewTrackLabel = newTrackLabel)
        }
    }

    private fun formatStoryHour(context: Context, hour: Int): String {
        val clamped = hour.coerceIn(0, 23)
        if (android.text.format.DateFormat.is24HourFormat(context)) {
            return String.format(java.util.Locale.getDefault(), "%02d:00", clamped)
        }
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, clamped)
            set(java.util.Calendar.MINUTE, 0)
        }
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "ha")
        return android.text.format.DateFormat.format(pattern, cal).toString()
    }

    private data class TrueBingeSummary(
        val artist: String,
        val trackCount: Int,
        val totalMinutes: Int,
        val artistImageUrl: String?,
    )

    private fun buildMinutesComparativeText(
        context: Context,
        totalMinutes: Int,
        activeDaysCount: Int,
        periodComparison: me.avinas.tempo.data.stats.PeriodComparison?,
    ): String? {
        if (periodComparison != null && periodComparison.previousPeriodTimeMs > 0L) {
            val changePct = periodComparison.timeChangePercent.toInt()
            if (changePct >= 10) {
                return context.getString(R.string.spotlight_minutes_up_vs_prev, changePct)
            }
            if (changePct in -5..9) {
                return context.getString(R.string.spotlight_minutes_steady_vs_prev)
            }
        }
        if (activeDaysCount > 0) {
            val dailyPace = (totalMinutes / activeDaysCount)
            if (dailyPace >= 15) {
                return context.getString(R.string.spotlight_minutes_daily_pace, dailyPace)
            }
        }
        return null
    }

    private fun computeTrueWeekdayWeekendAverages(
        dailyListening: List<me.avinas.tempo.data.stats.DailyListening>,
        dayOfWeekDist: List<DayOfWeekDistribution>,
        timeRange: TimeRange,
    ): Pair<Int, Int> {
        val parsed = dailyListening.mapNotNull { entry ->
            val date = runCatching { LocalDate.parse(entry.date) }.getOrNull() ?: return@mapNotNull null
            date to (entry.totalTimeMs / 60_000L)
        }
        if (parsed.isNotEmpty()) {
            val minDate = parsed.minOf { it.first }
            val maxDate = maxOf(parsed.maxOf { it.first }, minDate)
            val spanDays = (ChronoUnit.DAYS.between(minDate, maxDate) + 1L).coerceAtLeast(1L)
            var weekdayTotalMin = 0L
            var weekendTotalMin = 0L
            var activeWeekdayDates = 0
            var activeWeekendDates = 0
            parsed.forEach { (date, mins) ->
                if (date.dayOfWeek.value in 1..5) {
                    weekdayTotalMin += mins
                    if (mins > 0L) activeWeekdayDates++
                } else {
                    weekendTotalMin += mins
                    if (mins > 0L) activeWeekendDates++
                }
            }
            val (elapsedWeekdays, elapsedWeekends) = if (spanDays <= 730L) {
                var wkds = 0
                var wknds = 0
                var cur = minDate
                while (!cur.isAfter(maxDate)) {
                    if (cur.dayOfWeek.value in 1..5) wkds++ else wknds++
                    cur = cur.plusDays(1)
                }
                maxOf(wkds, activeWeekdayDates, 1) to maxOf(wknds, activeWeekendDates, 1)
            } else {
                val approxWeekdays = ((spanDays * 5L) / 7L).toInt()
                val approxWeekends = (spanDays - approxWeekdays).toInt()
                maxOf(approxWeekdays, activeWeekdayDates, 1) to maxOf(approxWeekends, activeWeekendDates, 1)
            }
            return (weekdayTotalMin / elapsedWeekdays).toInt().coerceAtMost(1440) to
                (weekendTotalMin / elapsedWeekends).toInt().coerceAtMost(1440)
        }

        // Fallback when daily breakdown isn't populated (e.g. unit tests with day-of-week stubs)
        val weekdayEntries = dayOfWeekDist.filter { it.dayOfWeek in 1..5 }
        val weekendEntries = dayOfWeekDist.filter { it.dayOfWeek in 6..7 }
        val weeksFactor = when (timeRange) {
            TimeRange.THIS_WEEK, TimeRange.TODAY -> 1L
            TimeRange.THIS_MONTH -> 4L
            TimeRange.THIS_YEAR -> 26L
            TimeRange.ALL_TIME -> 52L
        }
        val rawWeekday = if (weekdayEntries.isNotEmpty()) {
            (weekdayEntries.sumOf { it.totalTimeMs / 60_000L } / weekdayEntries.size).toInt()
        } else 0
        val rawWeekend = if (weekendEntries.isNotEmpty()) {
            (weekendEntries.sumOf { it.totalTimeMs / 60_000L } / weekendEntries.size).toInt()
        } else 0
        val scaledWeekday = if (rawWeekday > 1440) (rawWeekday / weeksFactor).toInt().coerceAtMost(1440) else rawWeekday
        val scaledWeekend = if (rawWeekend > 1440) (rawWeekend / weeksFactor).toInt().coerceAtMost(1440) else rawWeekend
        return scaledWeekday to scaledWeekend
    }

    private fun detectLongestConsecutiveBinge(
        historyItems: List<me.avinas.tempo.data.local.dao.HistoryItem>,
        engagementStats: me.avinas.tempo.data.stats.EngagementStats?,
        topArtists: List<me.avinas.tempo.data.stats.TopArtist>,
    ): TrueBingeSummary? {
        val sorted = historyItems
            .asSequence()
            .filter { it.content_type.equals("MUSIC", ignoreCase = true) && it.artist.isNotBlank() }
            .sortedBy { it.timestamp }
            .toList()
        if (sorted.isNotEmpty()) {
            val maxGapMs = 25L * 60_000L
            var bestArtist = ""
            var bestCount = 0
            var bestDurationMs = 0L
            var bestArt: String? = null

            var curArtist = sorted.first().artist.trim()
            var curCount = 1
            var curDurationMs = sorted.first().playDuration.coerceAtLeast(30_000L)
            var curArt = sorted.first().album_art_url
            var prevEndTs = sorted.first().timestamp + curDurationMs

            for (i in 1 until sorted.size) {
                val item = sorted[i]
                val artist = item.artist.trim()
                val sameArtist = artist.equals(curArtist, ignoreCase = true)
                val withinSession = (item.timestamp - prevEndTs) <= maxGapMs
                val dur = item.playDuration.coerceAtLeast(30_000L)
                if (sameArtist && withinSession) {
                    curCount++
                    curDurationMs += dur
                    if (curArt.isNullOrBlank()) curArt = item.album_art_url
                } else {
                    if (curCount > bestCount || (curCount == bestCount && curDurationMs > bestDurationMs)) {
                        bestCount = curCount
                        bestArtist = curArtist
                        bestDurationMs = curDurationMs
                        bestArt = curArt
                    }
                    curArtist = artist
                    curCount = 1
                    curDurationMs = dur
                    curArt = item.album_art_url
                }
                prevEndTs = item.timestamp + dur
            }
            if (curCount > bestCount || (curCount == bestCount && curDurationMs > bestDurationMs)) {
                bestCount = curCount
                bestArtist = curArtist
                bestDurationMs = curDurationMs
                bestArt = curArt
            }
            if (bestCount >= 4 && bestArtist.isNotBlank()) {
                val matchedArtist = topArtists.firstOrNull { it.artist.equals(bestArtist, ignoreCase = true) }
                return TrueBingeSummary(
                    artist = matchedArtist?.artist ?: bestArtist,
                    trackCount = bestCount,
                    totalMinutes = (bestDurationMs / 60_000L).toInt().coerceAtLeast(bestCount * 2),
                    artistImageUrl = matchedArtist?.imageUrl ?: bestArt,
                )
            }
        }

        val fallbackArtist = engagementStats?.longestBingeArtist
        val fallbackCount = engagementStats?.longestBingeCount ?: 0
        if (!fallbackArtist.isNullOrBlank() && fallbackCount >= 4) {
            val matchedArtist = topArtists.firstOrNull { it.artist.equals(fallbackArtist, ignoreCase = true) }
            val avgTrackMin = if (matchedArtist != null && matchedArtist.playCount > 0) {
                (matchedArtist.totalTimeMs / 60_000f / matchedArtist.playCount).coerceIn(2f, 8f)
            } else 3.5f
            return TrueBingeSummary(
                artist = matchedArtist?.artist ?: fallbackArtist,
                trackCount = fallbackCount,
                totalMinutes = (fallbackCount * avgTrackMin).toInt().coerceAtLeast(fallbackCount * 2),
                artistImageUrl = matchedArtist?.imageUrl,
            )
        }
        return null
    }

    private fun localizedStoryTitle(context: Context, key: String): String = when (key) {
        "Sound God" -> context.getString(R.string.story_title_sound_god)
        "Audiophile" -> context.getString(R.string.story_title_audiophile)
        "Music Legend" -> context.getString(R.string.story_title_music_legend)
        "Music Connoisseur" -> context.getString(R.string.story_title_music_connoisseur)
        "Dedicated Listener" -> context.getString(R.string.story_title_dedicated_listener)
        "Music Enthusiast" -> context.getString(R.string.story_title_music_enthusiast)
        "Music Fan" -> context.getString(R.string.story_title_music_fan)
        "Casual Listener" -> context.getString(R.string.story_title_casual_listener)
        "Newcomer" -> context.getString(R.string.story_title_newcomer)
        else -> key
    }
}

/**
 * Counts how many calendar occurrences of each ISO day-of-week (`1..7`, Monday..Sunday)
 * appear within the inclusive date span `[startDate, endDate]`. Index 0 is unused.
 */
internal fun countDaysByDayOfWeek(
    startDate: java.time.LocalDate,
    endDate: java.time.LocalDate,
): IntArray {
    val counts = IntArray(8)
    if (endDate.isBefore(startDate)) return counts
    val totalDays = java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) + 1L
    val fullWeeks = (totalDays / 7L).toInt()
    val remainder = (totalDays % 7L).toInt()
    val startDow = startDate.dayOfWeek.value
    for (d in 1..7) {
        val offset = (d - startDow + 7) % 7
        counts[d] = fullWeeks + if (offset < remainder) 1 else 0
    }
    return counts
}
