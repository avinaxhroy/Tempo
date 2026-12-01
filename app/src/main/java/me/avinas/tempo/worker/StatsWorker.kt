package me.avinas.tempo.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import me.avinas.tempo.R
import me.avinas.tempo.data.repository.RoomStatsRepository
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.utils.ForegroundNotificationGuard
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Periodically pre-computes stats cache for common time ranges ahead of user navigation.
 */
@HiltWorker
class StatsPrecomputeWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted private val workerParams: WorkerParameters,
    private val statsRepository: RoomStatsRepository
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "StatsPrecomputeWorker"
        const val WORK_NAME = "stats_precompute_work"
        private const val NOTIFICATION_CHANNEL_ID = "stats_precompute_worker"
        // 3009, not 3006: NotificationWorker's daily challenge notification already owns 3006,
        // and two ongoing foreground notifications sharing an id overwrite each other.
        private const val NOTIFICATION_ID = 3009
        private val lastPrecomputedGeneration = AtomicLong(-1L)

        /**
         * Schedule periodic precomputation of stats.
         */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

            val workRequest = PeriodicWorkRequestBuilder<StatsPrecomputeWorker>(
                12, TimeUnit.HOURS,
                1, TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                workRequest
            )

            Log.d(TAG, "Stats precompute work scheduled (12h / 1h flex)")
        }

        /**
         * Trigger immediate one-time precomputation.
         */
        fun runNow(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<StatsPrecomputeWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "stats_precompute_now",
                ExistingWorkPolicy.KEEP,
                workRequest
            )
            Log.d(TAG, "One-time stats precompute triggered")
        }
    }

    override suspend fun doWork(): Result {
        val currentGen = statsRepository.currentListeningGeneration()
        if (lastPrecomputedGeneration.get() == currentGen) {
            Log.d(TAG, "Skipping stats precompute — no new listening events since last run (gen=$currentGen)")
            return Result.success()
        }

        Log.d(TAG, "Starting stats precomputation (gen=$currentGen)")

        return try {
            // Precompute overview stats for common time ranges
            val timeRanges = listOf(
                TimeRange.TODAY,
                TimeRange.THIS_WEEK,
                TimeRange.THIS_MONTH,
                TimeRange.THIS_YEAR
            )

            for (timeRange in timeRanges) {
                Log.d(TAG, "Precomputing stats for $timeRange")
                
                statsRepository.getListeningOverview(timeRange)
                statsRepository.getTopArtists(timeRange, page = 0, pageSize = 10)
                statsRepository.getTopTracks(timeRange, page = 0, pageSize = 10)
                statsRepository.getHourlyDistribution(timeRange)
                statsRepository.getDayOfWeekDistribution(timeRange)
                statsRepository.getDiscoveryStats(timeRange)
                
                setProgress(workDataOf("timeRange" to timeRange.name))
            }

            // Also precompute streak (time range independent)
            statsRepository.getListeningStreak()
            lastPrecomputedGeneration.set(currentGen)

            Log.d(TAG, "Stats precomputation completed successfully")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Stats precomputation failed", e)
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Stats Processing",
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
        
        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Computing Statistics")
            .setContentText("Updating your music stats...")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        
        return ForegroundNotificationGuard.postableForegroundInfo(
            context = context,
            notificationId = NOTIFICATION_ID,
            requestedChannelId = NOTIFICATION_CHANNEL_ID,
            notification = notification,
            logTag = TAG,
        )
    }
}

/**
 * Worker that invalidates stats cache when new listening events are detected.
 * Triggered by the MusicTrackingService when new tracks are logged.
 */
@HiltWorker
class StatsCacheInvalidationWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted private val workerParams: WorkerParameters,
    private val statsRepository: RoomStatsRepository
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "StatsCacheInvalidation"
        const val WORK_NAME = "stats_cache_invalidation"
        const val KEY_EVENT_TIMESTAMP = "event_timestamp"
        private const val NOTIFICATION_CHANNEL_ID = "stats_cache_worker"
        // 3010, not 3007: ServiceHealthWorker owns 3007. (This worker is not currently scheduled
        // from anywhere — see docs/PERFORMANCE_AUDIT.md #9 — so the clash was latent rather than
        // live, but leaving a duplicate id in the tree invites a real one later.)
        private const val NOTIFICATION_ID = 3010

        /**
         * Trigger cache invalidation after a new listening event.
         */
        fun trigger(context: Context, eventTimestamp: Long) {
            val workRequest = OneTimeWorkRequestBuilder<StatsCacheInvalidationWorker>()
                .setInputData(workDataOf(KEY_EVENT_TIMESTAMP to eventTimestamp))
                .setInitialDelay(1, TimeUnit.SECONDS) // Small delay to batch events
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                workRequest
            )
        }
    }

    override suspend fun doWork(): Result {
        val eventTimestamp = inputData.getLong(KEY_EVENT_TIMESTAMP, System.currentTimeMillis())
        
        Log.d(TAG, "Invalidating stats cache for event at $eventTimestamp")
        
        // Notify repository of new event (triggers smart cache invalidation)
        statsRepository.onNewListeningEvent(eventTimestamp)
        
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Cache Update",
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
        
        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Updating Cache")
            .setContentText("Refreshing stats...")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        
        return ForegroundNotificationGuard.postableForegroundInfo(
            context = context,
            notificationId = NOTIFICATION_ID,
            requestedChannelId = NOTIFICATION_CHANNEL_ID,
            notification = notification,
            logTag = TAG,
        )
    }
}
