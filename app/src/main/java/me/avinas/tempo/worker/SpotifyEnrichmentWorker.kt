package me.avinas.tempo.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.SpotifyEnrichmentService
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.SpotifyEnrichmentStatus
import me.avinas.tempo.data.remote.spotify.SpotifyAuthManager
import me.avinas.tempo.utils.ForegroundNotificationGuard
import me.avinas.tempo.worker.LastFmImportWorker
import java.util.concurrent.TimeUnit

/**
 * Enriches tracks with Spotify metadata. Optional: it only runs while the user has Spotify
 * connected, and a disconnect mid-batch stops the run rather than failing it.
 */
@HiltWorker
class SpotifyEnrichmentWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val spotifyEnrichmentService: SpotifyEnrichmentService,
        private val authManager: SpotifyAuthManager,
        private val enrichedMetadataDao: EnrichedMetadataDao,
        private val trackDao: TrackDao,
    ) : CoroutineWorker(appContext, workerParams) {
        companion object {
            private const val TAG = "SpotifyEnrichWorker"
            private const val WORK_NAME = "spotify_enrichment"
            private const val WORK_NAME_IMMEDIATE = "spotify_enrichment_immediate"
            private const val NOTIFICATION_CHANNEL_ID = "spotify_enrichment_worker"
            private const val NOTIFICATION_ID = 3001

            // How many tracks to process per run
            private const val BATCH_SIZE = 10

            // Delay between processing each track (ms)
            private const val INTER_TRACK_DELAY_MS = 200L

            /**
             * Schedule periodic Spotify enrichment work.
             * Runs every 3 hours (30-minute flex) when connected and battery is not low.
             */
            fun schedulePeriodic(context: Context) {
                val constraints =
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()

                val workRequest =
                    PeriodicWorkRequestBuilder<SpotifyEnrichmentWorker>(
                        3,
                        TimeUnit.HOURS,
                        30,
                        TimeUnit.MINUTES, // Flex interval
                    ).setConstraints(constraints)
                        .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            WorkRequest.MIN_BACKOFF_MILLIS,
                            TimeUnit.MILLISECONDS,
                        ).addTag("spotify_enrichment")
                        .build()

                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    workRequest,
                )

                Log.i(TAG, "Periodic Spotify enrichment scheduled (3h / 30m flex)")
            }

            /**
             * Trigger immediate Spotify enrichment.
             * Called after user connects Spotify to quickly enrich existing tracks.
             */
            fun enqueueImmediate(context: Context) {
                val constraints =
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()

                val workRequest =
                    OneTimeWorkRequestBuilder<SpotifyEnrichmentWorker>()
                        .setConstraints(constraints)
                        .addTag("spotify_enrichment_immediate")
                        .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    WORK_NAME_IMMEDIATE,
                    ExistingWorkPolicy.REPLACE,
                    workRequest,
                )

                Log.i(TAG, "Immediate Spotify enrichment enqueued")
            }

            /**
             * Cancel all Spotify enrichment work.
             * Called when user disconnects Spotify.
             */
            fun cancel(context: Context) {
                WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
                WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME_IMMEDIATE)
                Log.i(TAG, "Spotify enrichment work cancelled")
            }
        }

        override suspend fun doWork(): Result {
            Log.i(TAG, "Starting Spotify enrichment work")

            // Check if Last.fm import is running - defer to avoid resource contention
            if (LastFmImportWorker.isImportRunning(applicationContext)) {
                Log.i(TAG, "Last.fm import in progress - deferring Spotify enrichment")
                return Result.success()
            }

            if (!authManager.isConnected()) {
                Log.i(TAG, "Spotify not connected, cancelling periodic enrichment and skipping")
                cancel(applicationContext)
                return Result.success()
            }

            return try {
                val enrichedCount = enrichBatch()
                Log.i(TAG, "Spotify enrichment completed: $enrichedCount tracks enriched")
                Result.success()
            } catch (e: Exception) {
                Log.e(TAG, "Spotify enrichment failed", e)
                if (runAttemptCount < 3) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        }

        private suspend fun enrichBatch(): Int {
            val tracksToEnrich = enrichedMetadataDao.getTracksNeedingSpotifyEnrichment(BATCH_SIZE)

            if (tracksToEnrich.isEmpty()) {
                Log.d(TAG, "No tracks need Spotify enrichment")
                return 0
            }

            Log.d(TAG, "Found ${tracksToEnrich.size} tracks to enrich with Spotify")

            // Since Spotify no longer provides audio features, we skip audio feature enrichment.
            // We only process tracks that don't have Spotify IDs yet to get basic metadata (album art).
            val withoutSpotifyId = tracksToEnrich.filter { it.spotifyId == null }

            var successCount = 0

            // Phase 1: Bulk enrichment for audio features was removed (deprecated API)
            // We now skip directly to finding missing metadata for new tracks

            // Phase 2: Search and enrich tracks without Spotify IDs
            for (metadata in withoutSpotifyId) {
                if (!authManager.isConnected()) {
                    Log.w(TAG, "Spotify disconnected during enrichment, stopping")
                    break
                }

                val track = trackDao.getTrackById(metadata.trackId)
                if (track == null) {
                    Log.w(TAG, "Track ${metadata.trackId} not found")
                    continue
                }

                when (val result = spotifyEnrichmentService.enrichTrack(track, metadata)) {
                    is SpotifyEnrichmentService.SpotifyEnrichmentResult.Success -> {
                        enrichedMetadataDao.updateSpotifyEnrichmentStatus(
                            trackId = metadata.trackId,
                            status = SpotifyEnrichmentStatus.ENRICHED,
                        )
                        successCount++
                        Log.d(TAG, "Enriched track ${track.id}: '${track.title}'")
                    }

                    is SpotifyEnrichmentService.SpotifyEnrichmentResult.TrackNotFound -> {
                        enrichedMetadataDao.updateSpotifyEnrichmentStatus(
                            trackId = metadata.trackId,
                            status = SpotifyEnrichmentStatus.NOT_FOUND,
                        )
                        Log.d(TAG, "Track not found on Spotify: '${track.title}'")
                    }

                    is SpotifyEnrichmentService.SpotifyEnrichmentResult.NotConnected -> {
                        Log.w(TAG, "Spotify not connected, stopping batch")
                        break
                    }

                    is SpotifyEnrichmentService.SpotifyEnrichmentResult.Error -> {
                        enrichedMetadataDao.updateSpotifyEnrichmentStatus(
                            trackId = metadata.trackId,
                            status = SpotifyEnrichmentStatus.FAILED,
                            error = result.message,
                        )
                        Log.e(TAG, "Error enriching track: ${result.message}")
                    }
                }

                // Rate limiting delay
                kotlinx.coroutines.delay(INTER_TRACK_DELAY_MS)
            }

            return successCount
        }

        /**
         * Required for expedited work on Android 10 (SDK 29).
         * Returns ForegroundInfo with notification when work runs as foreground service.
         */
        override suspend fun getForegroundInfo(): ForegroundInfo {
            val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val channel =
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Spotify Enrichment",
                    NotificationManager.IMPORTANCE_LOW,
                )
            notificationManager.createNotificationChannel(channel)

            val notification =
                NotificationCompat
                    .Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Enriching music data")
                    .setContentText("Adding Spotify metadata to your tracks...")
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOngoing(true)
                    .build()

            return ForegroundNotificationGuard.postableForegroundInfo(
                context = applicationContext,
                notificationId = NOTIFICATION_ID,
                requestedChannelId = NOTIFICATION_CHANNEL_ID,
                notification = notification,
                logTag = TAG,
            )
        }
    }
