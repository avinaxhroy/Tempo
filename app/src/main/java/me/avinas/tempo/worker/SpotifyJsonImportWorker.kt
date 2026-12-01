package me.avinas.tempo.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.avinas.tempo.MainActivity
import me.avinas.tempo.R
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FailureClass
import me.avinas.tempo.data.analytics.FailureClassifier
import me.avinas.tempo.data.analytics.ImportProvider
import me.avinas.tempo.data.analytics.ImportRun
import me.avinas.tempo.data.analytics.RunPhase
import me.avinas.tempo.data.spotify.SpotifyJsonImportService
import me.avinas.tempo.utils.ForegroundNotificationGuard
import java.util.concurrent.TimeUnit

@HiltWorker
class SpotifyJsonImportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val spotifyJsonImportService: SpotifyJsonImportService,
    private val tracker: AnalyticsTracker,
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "SpotifyJsonImportWorker"

        private const val NOTIFICATION_CHANNEL_ID = "spotify_json_import_channel"
        private const val NOTIFICATION_ID = 9100
        private const val NOTIFICATION_COMPLETION_ID = 9101

        private const val WORK_NAME = "spotify_json_import"

        const val KEY_FILE_URIS = "file_uris"
        const val KEY_MANIFEST_PATH = "manifest_path"
        const val KEY_SUCCESS = "success"
        const val KEY_TRACKS_IMPORTED = "tracks_imported"
        const val KEY_EVENTS_CREATED = "events_created"
        const val KEY_DUPLICATES_SKIPPED = "duplicates_skipped"
        const val KEY_PODCASTS_SKIPPED = "podcasts_skipped"
        const val KEY_NON_MUSIC_SKIPPED = "non_music_skipped"
        const val KEY_LOW_QUALITY_SKIPPED = "low_quality_skipped"
        const val KEY_FILES_PROCESSED = "files_processed"
        const val KEY_TOTAL_ENTRIES = "total_entries"
        const val KEY_ERROR_MESSAGE = "error_message"

        private const val MAX_ERROR_MESSAGE_CHARS = 2_000

        private fun isActiveWork(info: WorkInfo): Boolean =
            info.state == WorkInfo.State.ENQUEUED ||
                info.state == WorkInfo.State.RUNNING ||
                info.state == WorkInfo.State.BLOCKED

        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Spotify Data Import",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Progress notifications for Spotify data export import"
                }
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.createNotificationChannel(channel)
            }
        }

        private fun hasNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }

        suspend fun enqueueImportManifest(
            context: Context,
            manifestPath: String,
        ): Boolean = withContext(Dispatchers.IO) {
            val workManager = WorkManager.getInstance(context)
            val existing = workManager.getWorkInfosForUniqueWork(WORK_NAME).get().firstOrNull(::isActiveWork)
            if (existing != null) {
                Log.i(TAG, "Spotify import already active; keeping ${existing.id}")
                return@withContext false
            }

            val workRequest = OneTimeWorkRequestBuilder<SpotifyJsonImportWorker>()
                .setInputData(workDataOf(KEY_MANIFEST_PATH to manifestPath))
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    30,
                    TimeUnit.SECONDS,
                )
                .addTag("spotify_json_import")
                .build()

            workManager
                .enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    workRequest,
                ).result
                .get()

            val accepted = workManager
                .getWorkInfosForUniqueWork(WORK_NAME)
                .get()
                .any { it.id == workRequest.id }
            Log.i(TAG, "Enqueued Spotify JSON import from manifest (accepted=$accepted)")
            accepted
        }

        suspend fun enqueueImport(
            context: Context,
            fileUris: List<String>,
        ): java.util.UUID? = withContext(Dispatchers.IO) {
            if (isRunning(context)) {
                Log.w(TAG, "Import already in progress, ignoring enqueue request")
                return@withContext null
            }

            // ponytail: WorkManager input Data caps at ~10KB — bound the URI list.
            if (fileUris.size > 50) {
                Log.w(TAG, "Too many files (${fileUris.size}), refusing to enqueue directly; use manifest")
                return@withContext null
            }

            val inputData = workDataOf(
                KEY_FILE_URIS to fileUris.toTypedArray(),
            )

            val workRequest = OneTimeWorkRequestBuilder<SpotifyJsonImportWorker>()
                .setInputData(inputData)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    30,
                    TimeUnit.SECONDS,
                )
                .addTag("spotify_json_import")
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                workRequest,
            )

            Log.i(TAG, "Enqueued Spotify JSON import (${fileUris.size} files)")
            workRequest.id
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            Log.i(TAG, "Cancelled Spotify JSON import")
        }

        suspend fun isRunning(context: Context): Boolean = withContext(Dispatchers.IO) {
            val workManager = WorkManager.getInstance(context)
            val workInfos = workManager.getWorkInfosForUniqueWork(WORK_NAME).get()
            workInfos.any(::isActiveWork)
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Log.i(TAG, "Starting Spotify JSON import worker")
        val startedAt = System.currentTimeMillis()

        createNotificationChannel(applicationContext)
        try {
            setForeground(createForegroundInfo("Preparing import...", 0))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Foreground start not allowed; continuing Spotify import in background", e)
        }

        val progressJob = launch {
            var lastNotifyAt = 0L
            spotifyJsonImportService.importState.collect { state ->
                val now = System.currentTimeMillis()
                if (now - lastNotifyAt < 1_000L) return@collect
                when (state) {
                    is SpotifyJsonImportService.ImportState.Parsing -> {
                        val label = state.detail
                            ?: "Parsing ${state.fileName.ifBlank { "files" }} (${state.filesProcessed + 1}/${state.totalFiles.coerceAtLeast(1)})"
                        val frac = state.progressFraction
                        if (frac != null) {
                            showProgressNotification(label, (frac * 1000).toInt().coerceIn(0, 1000), 1000)
                        } else {
                            showProgressNotification(label, state.filesProcessed, state.totalFiles)
                        }
                    }
                    is SpotifyJsonImportService.ImportState.Importing -> {
                        val label = "Importing ${state.current} plays (${state.eventsCreated} events)"
                        val frac = state.progressFraction
                        if (frac != null) {
                            showProgressNotification(label, (frac * 1000).toInt().coerceIn(0, 1000), 1000)
                        } else {
                            showProgressNotification(label, state.current, state.total)
                        }
                    }
                    else -> return@collect
                }
                lastNotifyAt = now
            }
        }

        val manifestPath = inputData.getString(KEY_MANIFEST_PATH)
        val uriStrings = inputData.getNullableStringArray(KEY_FILE_URIS)?.filterNotNull()

        if (manifestPath.isNullOrBlank() && uriStrings.isNullOrEmpty()) {
            Log.e(TAG, "No file URIs or manifest provided")
            spotifyJsonImportService.reportError("No files selected")
            reportImport(RunPhase.FAILED, records = 0, failure = FailureClass.UNKNOWN, startedAt = startedAt)
            progressJob.cancel()
            cancelProgressNotification()
            return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to "No files selected"))
        }

        try {
            val result = if (!manifestPath.isNullOrBlank()) {
                spotifyJsonImportService.importFromManifest(applicationContext, manifestPath)
            } else {
                val uris = uriStrings.orEmpty().mapNotNull {
                    try {
                        Uri.parse(it)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse URI", e)
                        null
                    }
                }
                if (uris.isEmpty()) {
                    spotifyJsonImportService.reportError("No valid files found")
                    reportImport(RunPhase.FAILED, records = 0, failure = FailureClass.UNKNOWN, startedAt = startedAt)
                    return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to "No valid files found"))
                }
                spotifyJsonImportService.importFromUris(applicationContext, uris)
            }

            if (result.isSuccess) {
                reportImport(RunPhase.COMPLETED, records = result.tracksImported, failure = null, startedAt = startedAt)
                showCompletionNotification(result)
                Result.success(
                    workDataOf(
                        KEY_SUCCESS to true,
                        KEY_TRACKS_IMPORTED to result.tracksImported,
                        KEY_EVENTS_CREATED to result.eventsCreated,
                        KEY_DUPLICATES_SKIPPED to result.duplicatesSkipped,
                        KEY_PODCASTS_SKIPPED to result.podcastsSkipped,
                        KEY_NON_MUSIC_SKIPPED to result.nonMusicSkipped,
                        KEY_LOW_QUALITY_SKIPPED to result.lowQualitySkipped,
                        KEY_FILES_PROCESSED to result.filesProcessed,
                        KEY_TOTAL_ENTRIES to result.totalEntries,
                    ),
                )
            } else {
                // ponytail: errors list is user-file-derived — truncate for the notification
                // and the WorkManager output Data (Binder limit).
                val errorMsg = result.errors.take(5).joinToString("; ").take(MAX_ERROR_MESSAGE_CHARS)
                    .ifBlank { "Spotify import failed" }
                reportImport(RunPhase.FAILED, records = result.tracksImported, failure = FailureClass.UNKNOWN, startedAt = startedAt)
                showFailureNotification(errorMsg)
                Result.failure(
                    workDataOf(
                        KEY_SUCCESS to false,
                        KEY_ERROR_MESSAGE to errorMsg,
                    ),
                )
            }
        } catch (e: CancellationException) {
            Log.i(TAG, "Spotify JSON import cancelled or preempted by WorkManager")
            throw e
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "Spotify import ran out of memory", e)
            val msg = "Not enough memory for this export. Try fewer files at once."
            spotifyJsonImportService.reportError(msg)
            reportImport(RunPhase.FAILED, records = 0, failure = FailureClass.OUT_OF_MEMORY, startedAt = startedAt)
            showFailureNotification(msg)
            Result.failure(
                workDataOf(
                    KEY_SUCCESS to false,
                    KEY_ERROR_MESSAGE to msg,
                ),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Spotify import failed with exception", e)
            // ponytail: never expose raw exception text (paths/SQL internals) to notifications/UI.
            val msg = "Spotify import failed. Please try selecting your files again."
            spotifyJsonImportService.reportError(msg)
            reportImport(RunPhase.FAILED, records = 0, failure = FailureClassifier.of(e), startedAt = startedAt)
            showFailureNotification(msg)
            Result.failure(
                workDataOf(
                    KEY_SUCCESS to false,
                    KEY_ERROR_MESSAGE to msg,
                ),
            )
        } finally {
            progressJob.cancel()
            cancelProgressNotification()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        createForegroundInfo("Importing Spotify Data...", 0)

    private fun createForegroundInfo(message: String, progress: Int): ForegroundInfo {
        createNotificationChannel(applicationContext)

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Importing Spotify Data")
            .setContentText(message)
            .setContentIntent(pendingIntent)
            .setSmallIcon(R.drawable.ic_notification)
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return ForegroundNotificationGuard.postableForegroundInfo(
            context = applicationContext,
            notificationId = NOTIFICATION_ID,
            requestedChannelId = NOTIFICATION_CHANNEL_ID,
            notification = notification,
            logTag = TAG,
        )
    }

    private fun reportImport(
        phase: RunPhase,
        records: Int,
        failure: FailureClass?,
        startedAt: Long,
    ) {
        tracker.track(
            ImportRun(
                provider = ImportProvider.SPOTIFY_JSON,
                phase = phase,
                records = records,
                failure = failure,
                durationMillis = System.currentTimeMillis() - startedAt,
            ),
        )
    }

    private fun showProgressNotification(message: String, current: Int, total: Int) {
        if (!hasNotificationPermission(applicationContext)) return
        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Importing Spotify Data")
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_notification)
            .setProgress(total, current, current == 0 || total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun showCompletionNotification(result: SpotifyJsonImportService.ImportResult) {
        if (!hasNotificationPermission(applicationContext)) return
        val message = buildString {
            append("${result.tracksImported} tracks imported, ")
            append("${result.eventsCreated} listening events created")
            if (result.podcastsSkipped > 0) {
                append(", ${result.podcastsSkipped} podcasts skipped")
            }
            if (result.nonMusicSkipped > 0) {
                append(", ${result.nonMusicSkipped} non-music skipped")
            }
        }

        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Spotify Import Complete")
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
        notificationManager.notify(NOTIFICATION_COMPLETION_ID, notification)
    }

    private fun showFailureNotification(error: String) {
        if (!hasNotificationPermission(applicationContext)) return
        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Spotify Import Failed")
            .setContentText(error.take(200))
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
        notificationManager.notify(NOTIFICATION_COMPLETION_ID, notification)
    }

    private fun cancelProgressNotification() {
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
    }
}
