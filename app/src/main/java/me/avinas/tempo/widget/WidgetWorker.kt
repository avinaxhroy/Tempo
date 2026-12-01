package me.avinas.tempo.widget

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Size
import coil3.toBitmap
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.widget.utils.WidgetHub
import me.avinas.tempo.widget.utils.markFullRefreshed
import me.avinas.tempo.widget.utils.scheduleMidnightWidgetRefresh
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@HiltWorker
class WidgetWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted workerParams: WorkerParameters,
        private val statsRepository: StatsRepository,
    ) : CoroutineWorker(context, workerParams) {
        companion object {
            private const val TAG = "WidgetWorker"
        }

        override suspend fun doWork(): Result =
            try {
                // 1. Fetch Core Data
                val weeklyOverview = statsRepository.getListeningOverview(TimeRange.THIS_WEEK)
                val dailyStats = statsRepository.getDailyListening(TimeRange.THIS_WEEK, limit = 7)

                val lastWeekOverview = statsRepository.getPeriodComparison(TimeRange.THIS_WEEK)
                val growthString = formatWeeklyGrowth(weeklyOverview.totalListeningTimeMs, lastWeekOverview.previousPeriodTimeMs)

                // Format Time
                val totalHours = weeklyOverview.totalListeningTimeMs / 1000.0 / 60.0 / 60.0
                val hoursString = String.format(Locale.US, "%.1f", totalHours)

                // Chart data: one bar per calendar day of the week window. The query omits idle
                // days, so they are zero-filled or the chart shows listening days only.
                val zone = ZoneId.systemDefault()
                val weekStart = Instant.ofEpochMilli(TimeRange.THIS_WEEK.getStartTimestamp()).atZone(zone).toLocalDate()
                val weekEnd = Instant.ofEpochMilli(TimeRange.THIS_WEEK.getEndTimestamp()).atZone(zone).toLocalDate()
                val dailyMs = zeroFilledDailyMs(dailyStats, weekStart, weekEnd)
                val chartData = dailyMs.joinToString(",")

                // Insight Calculation
                val mostActiveDay = statsRepository.getMostActiveDay(TimeRange.THIS_WEEK)
                val mostActiveHour = statsRepository.getMostActiveHour(TimeRange.THIS_WEEK)

                val insightString =
                    when {
                        mostActiveDay != null && mostActiveDay.totalTimeMs > (weeklyOverview.totalListeningTimeMs / 7 * 1.5) -> {
                            "Most active on ${mostActiveDay.dayName}s"
                        }

                        mostActiveHour != null -> {
                            "Peaking at ${formatPeakHour(mostActiveHour.hour)}"
                        }

                        else -> {
                            "${weeklyOverview.totalPlayCount} tracks played"
                        }
                    }

                // 1b. Today's figures, shared with the cheap event-driven refresh so the two
                // always format and compute them identically.
                val today = statsRepository.loadTodaySnapshot()

                // 2. Top Artist Data (for Artist Spotlight + Dashboard)
                // A page of artists, not one: the discovery card needs the listening time of
                // whichever artist it features, not just the top one.
                val topArtists = statsRepository.getTopArtists(TimeRange.THIS_WEEK, pageSize = 50)
                val topArtist = topArtists.items.firstOrNull()
                var artistImagePath: String? = null
                if (topArtist?.imageUrl != null) {
                    artistImagePath = downloadImage(context, topArtist.imageUrl, "widget_artist_bg.jpg")
                }
                val artistHours = String.format(Locale.US, "%.0f", (topArtist?.totalTimeMs ?: 0) / 3_600_000.0)

                // 3. Top Genres with Percentages (for Heatmap treemap)
                val topGenres = statsRepository.getTopGenres(TimeRange.THIS_WEEK, limit = 5)
                val totalGenrePlays = topGenres.sumOf { it.playCount }.coerceAtLeast(1)
                // org.json escapes genre names; string interpolation did not, so a genre with a
                // quote or backslash produced JSON the heatmap could not parse.
                val genreJson =
                    JSONArray()
                        .apply {
                            topGenres.forEach {
                                put(
                                    JSONObject().apply {
                                        put("genre", it.genre)
                                        put("count", it.playCount)
                                        put("percent", (it.playCount * 100) / totalGenrePlays)
                                    },
                                )
                            }
                        }.toString()

                // 4. Milestone Data (Top Track with real insights)
                val topTracks = statsRepository.getTopTracks(TimeRange.THIS_WEEK, pageSize = 1)
                val topTrack = topTracks.items.firstOrNull()

                var milestoneTrackName = "No Data"
                var milestoneArtistName = ""
                var milestonePlayCount = "0"
                var milestoneBadge = "#1 Most Played This Week"
                var milestoneImage: String? = null

                if (topTrack != null) {
                    milestoneTrackName = topTrack.title
                    milestoneArtistName = topTrack.artist
                    milestonePlayCount = topTrack.playCount.toString()

                    // Compute milestone badge
                    // The badge glyph is drawn as a real icon by BitmapGenerator; the two
                    // "Stream!" tiers used to differ only by emoji, so they are one tier now.
                    milestoneBadge =
                        when {
                            topTrack.playCount >= 50 -> "${ordinal(topTrack.playCount)} Stream!"
                            else -> "#1 Most Played This Week"
                        }

                    if (topTrack.albumArtUrl != null) {
                        milestoneImage = downloadImage(context, topTrack.albumArtUrl, "widget_milestone_art.jpg")
                    }
                }

                // 5. Discovery Data (Most-explored artist with real stats)
                val artistLoyalties = statsRepository.getArtistLoyalty(TimeRange.THIS_WEEK, minPlays = 3, limit = 5)
                val mostExploredArtist = artistLoyalties.maxByOrNull { it.uniqueTracksPlayed }

                var discoveryArtistName = topArtist?.artist ?: "artists"
                var discoveryTracksCount = weeklyOverview.uniqueTracksCount.toString()
                var discoveryHours = formatShortDuration(weeklyOverview.totalListeningTimeMs)
                var discoveryPercentile = "--"
                var discoveryText = "You've discovered $discoveryTracksCount tracks this week."

                if (mostExploredArtist != null) {
                    discoveryArtistName = mostExploredArtist.artist
                    discoveryTracksCount = mostExploredArtist.uniqueTracksPlayed.toString()
                    discoveryHours =
                        topArtists.items
                            .firstOrNull { it.artist.equals(mostExploredArtist.artist, ignoreCase = true) }
                            ?.let { formatShortDuration(it.totalTimeMs) }
                            ?: "--"

                    // Get percentile
                    try {
                        val percentile =
                            statsRepository.getArtistRankPercentile(
                                mostExploredArtist.totalPlays,
                                TimeRange.THIS_WEEK,
                            )
                        discoveryPercentile = "Top ${percentile.toInt().coerceAtLeast(1)}%"
                    } catch (_: Exception) {
                        discoveryPercentile = "Top Fan"
                    }

                    discoveryText =
                        if (mostExploredArtist.uniqueTracksPlayed >= 10) {
                            "You've explored ${mostExploredArtist.artist}'s entire catalog."
                        } else {
                            "You've discovered ${mostExploredArtist.uniqueTracksPlayed} of ${mostExploredArtist.artist}'s tracks."
                        }
                }

                // 6. Mix Widget Data
                // Daily totals drive the audio-style bars; a week with no listening gets a
                // decorative pattern so the card is not an empty strip.
                val mixChartData =
                    if (dailyMs.any { it > 0f }) {
                        chartData
                    } else {
                        "0.3,0.6,1.0,0.7,0.4,0.2,0.5,0.9,0.5,0.3,0.2,0.4"
                    }

                // 7. Update All Widget States
                val manager = GlanceAppWidgetManager(context)

                val allWidgetClasses: List<Class<out GlanceAppWidget>> =
                    listOf(
                        TempoAppWidget::class.java,
                        TempoArtistWidget::class.java,
                        TempoDashboardWidget::class.java,
                        TempoDiscoveryWidget::class.java,
                        TempoHeatmapWidget::class.java,
                        TempoMilestoneWidget::class.java,
                        TempoMixWidget::class.java,
                        TempoTodayTotalWidget::class.java,
                        TempoListeningRhythmWidget::class.java,
                    )

                for (widgetClass in allWidgetClasses) {
                    val glanceIds = manager.getGlanceIds(widgetClass)
                    glanceIds.forEach { glanceId ->
                        updateAppWidgetState(context, glanceId) { prefs ->
                            fun setStr(
                                key: String,
                                value: String,
                            ) {
                                prefs[stringPreferencesKey(key)] = value
                            }

                            // Core weekly stats
                            setStr(WidgetHub.PREF_WEEKLY_HOURS, hoursString)
                            setStr(WidgetHub.PREF_WEEKLY_GROWTH, growthString)
                            setStr(WidgetHub.PREF_WEEKLY_INSIGHT, insightString)
                            setStr(WidgetHub.PREF_WEEKLY_CHART_DATA, chartData)

                            // Today's figures (Total listening time, Listening rhythm, charts)
                            prefs.putToday(today)

                            // Artist spotlight
                            setStr(WidgetHub.PREF_TOP_ARTIST_NAME, topArtist?.artist ?: "No Data")
                            setStr(WidgetHub.PREF_TOP_ARTIST_HOURS, "${artistHours}h")
                            setStr(WidgetHub.PREF_TOP_ARTIST_TRACKS, (topArtist?.uniqueTracks ?: 0).toString())
                            // Always written: an absent path clears the previous artwork, otherwise
                            // the card keeps showing a stale artist image forever.
                            setStr(WidgetHub.PREF_TOP_ARTIST_IMAGE, artistImagePath ?: "")

                            // Genres
                            setStr(WidgetHub.PREF_TOP_GENRES_JSON, genreJson)

                            // Milestone (real track data)
                            setStr(WidgetHub.PREF_MILESTONE_TITLE, milestoneTrackName)
                            setStr(WidgetHub.PREF_MILESTONE_SUBTITLE, milestoneArtistName)
                            setStr(WidgetHub.PREF_MILESTONE_TRACK_NAME, milestoneTrackName)
                            setStr(WidgetHub.PREF_MILESTONE_ARTIST_NAME, milestoneArtistName)
                            setStr(WidgetHub.PREF_MILESTONE_PLAY_COUNT, milestonePlayCount)
                            setStr(WidgetHub.PREF_MILESTONE_BADGE, milestoneBadge)
                            setStr(WidgetHub.PREF_MILESTONE_IMAGE, milestoneImage ?: "")

                            // Discovery (real insights)
                            setStr(WidgetHub.PREF_DISCOVERY_TEXT, discoveryText)
                            setStr(WidgetHub.PREF_DISCOVERY_ARTIST_NAME, discoveryArtistName)
                            setStr(WidgetHub.PREF_DISCOVERY_TRACKS_COUNT, discoveryTracksCount)
                            setStr(WidgetHub.PREF_DISCOVERY_HOURS, discoveryHours)
                            setStr(WidgetHub.PREF_DISCOVERY_PERCENTILE, discoveryPercentile)

                            // Mix
                            setStr(WidgetHub.PREF_MIX_TITLE, "Weekly Mix")
                            setStr(WidgetHub.PREF_MIX_ARTIST, "Made for you")
                            setStr(WidgetHub.PREF_MIX_CHART_DATA, mixChartData)
                        }
                    }
                }

                // Refresh only the widget types actually on the home screen: the state written
                // above is read back by each widget's provideGlance, so an unplaced widget has
                // nothing to show. getGlanceIds maps a GlanceAppWidget class to the ids of the
                // receivers serving it; AppWidgetManager.getAppWidgetIds takes component names,
                // so passing the GlanceAppWidget classes there always returned empty and nothing
                // redrew after the stats were written.
                suspend fun refreshIfPlaced(widget: GlanceAppWidget) {
                    if (manager.getGlanceIds(widget::class.java).isNotEmpty()) widget.updateAll(context)
                }

                refreshIfPlaced(TempoAppWidget())
                refreshIfPlaced(TempoArtistWidget())
                refreshIfPlaced(TempoDashboardWidget())
                refreshIfPlaced(TempoDiscoveryWidget())
                refreshIfPlaced(TempoHeatmapWidget())
                refreshIfPlaced(TempoMilestoneWidget())
                refreshIfPlaced(TempoMixWidget())
                refreshIfPlaced(TempoTodayTotalWidget())
                refreshIfPlaced(TempoListeningRhythmWidget())

                markFullRefreshed(context)
                scheduleMidnightWidgetRefresh(context)

                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Widget update failed", e)
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }

        /** "101st", "23rd", "13th" — the badge used to print "101th". */
        private fun ordinal(n: Int): String =
            when {
                n % 100 in 11..13 -> "${n}th"
                n % 10 == 1 -> "${n}st"
                n % 10 == 2 -> "${n}nd"
                n % 10 == 3 -> "${n}rd"
                else -> "${n}th"
            }

        private suspend fun downloadImage(
            context: Context,
            url: String,
            fileName: String,
        ): String? {
            val file = File(context.filesDir, fileName)
            val prefs = context.getSharedPreferences("widget_image_cache", Context.MODE_PRIVATE)
            val lastUrl = prefs.getString(fileName, null)

            // Smart Cache: Only download if URL changed or file is missing
            if (file.exists() && url == lastUrl) {
                return file.absolutePath
            }

            // Shared app loader: a fresh ImageLoader per download opened its own OkHttp client
            // plus memory/disk caches, up to twice per run, and was never shut down.
            val loader = SingletonImageLoader.get(context)
            val request =
                ImageRequest
                    .Builder(context)
                    .data(url)
                    .size(Size(512, 512))
                    .precision(Precision.EXACT)
                    .build()

            val result = (loader.execute(request) as? SuccessResult)?.image
            val bitmap = result?.toBitmap()

            return bitmap?.let {
                FileOutputStream(file).use { out ->
                    it.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                // Update cache mapping
                prefs.edit().putString(fileName, url).apply()
                file.absolutePath
            }
        }
    }
