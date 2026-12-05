package me.avinas.tempo.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.google.common.util.concurrent.ListenableFuture
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.avinas.tempo.MainActivity
import me.avinas.tempo.R
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.local.dao.LastFmImportMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.LastFmImportMetadata
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.utils.ForegroundNotificationGuard
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Background worker for Last.fm history imports (API pagination and offline CSV/JSON/ZIP exports).
 *
 * 1. INITIAL IMPORT (one-time): runs in the foreground with live progress updates, survives
 *    process death and Android 15/16 `dataSync` foreground time limits by resuming from the
 *    persisted timestamp cursor (`earliest_scrobble`).
 * 2. INCREMENTAL SYNC (periodic, [LastFmSyncWorker]): new scrobbles since the last sync, every
 *    24 hours by default.
 */
@HiltWorker
class LastFmImportWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val lastFmImportService: LastFmImportService,
        private val importMetadataDao: LastFmImportMetadataDao,
        private val userPreferencesDao: UserPreferencesDao,
    ) : CoroutineWorker(appContext, workerParams) {
        companion object {
            private const val TAG = "LastFmImportWorker"

            // Notification constants
            private const val NOTIFICATION_CHANNEL_ID = "lastfm_import_channel"
            private const val NOTIFICATION_ID = 9001
            private const val NOTIFICATION_COMPLETION_ID = 9002

            // Work names
            private const val INITIAL_IMPORT_WORK = "lastfm_initial_import"
            private const val INCREMENTAL_SYNC_WORK = "lastfm_incremental_sync"

            /**
             * Retry ceiling when the import has made zero progress (stops crash loops fast).
             */
            private const val MAX_ZERO_PROGRESS_ATTEMPTS = 3

            /**
             * Higher retry ceiling when the import has persisted real forward progress
             * (lets 10+ year / 300K+ scrobble imports survive network switches and Android 15/16
             * foreground service timeouts without abandoning the run).
             */
            private const val MAX_PROGRESSING_ATTEMPTS = 15

            // Input keys
            const val KEY_MODE = "mode"
            const val MODE_API = "API"
            const val MODE_FILE = "FILE"

            const val KEY_USERNAME = "username"
            const val KEY_TIER = "tier"
            const val KEY_TOTAL_SCROBBLES = "total_scrobbles"
            const val KEY_STAGED_FILE_PATH = "staged_file_path"
            const val KEY_DISPLAY_NAME = "display_name"

            // Output keys
            const val KEY_SUCCESS = "success"
            const val KEY_EVENTS_IMPORTED = "events_imported"
            const val KEY_TRACKS_CREATED = "tracks_created"
            const val KEY_SKIPPED_PAGES = "skipped_pages"
            const val KEY_ERROR_MESSAGE = "error_message"

            fun ensureNotificationChannel(context: Context): Boolean {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true

                return try {
                    val notificationManager =
                        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                            ?: return false

                    if (notificationManager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                        val channel =
                            NotificationChannel(
                                NOTIFICATION_CHANNEL_ID,
                                "Last.fm Import",
                                NotificationManager.IMPORTANCE_LOW,
                            ).apply {
                                description = "Progress notifications for Last.fm history import"
                                setShowBadge(false)
                            }
                        notificationManager.createNotificationChannel(channel)
                    }

                    notificationManager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null
                } catch (e: Exception) {
                    Log.e(TAG, "Could not create the '$NOTIFICATION_CHANNEL_ID' notification channel", e)
                    false
                }
            }

            /** Enqueues the one-time API import, which promotes itself to the foreground while it runs. */
            fun enqueueInitialImport(
                context: Context,
                username: String,
                tier: String,
                totalScrobbles: Long,
            ): java.util.UUID {
                val constraints =
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()

                val inputData =
                    workDataOf(
                        KEY_MODE to MODE_API,
                        KEY_USERNAME to username,
                        KEY_TIER to tier,
                        KEY_TOTAL_SCROBBLES to totalScrobbles,
                    )

                val workRequest =
                    OneTimeWorkRequestBuilder<LastFmImportWorker>()
                        .setConstraints(constraints)
                        .setInputData(inputData)
                        .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            30,
                            TimeUnit.SECONDS,
                        ).addTag("lastfm_import")
                        .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    INITIAL_IMPORT_WORK,
                    ExistingWorkPolicy.KEEP,
                    workRequest,
                )

                Log.i(TAG, "Enqueued initial Last.fm API import for $username (tier=$tier)")
                return workRequest.id
            }

            /** Enqueues an offline CSV/JSON/ZIP Last.fm export file import (no network needed). */
            fun enqueueFileImport(
                context: Context,
                stagedFilePath: String,
                displayName: String,
                tier: String,
            ): java.util.UUID {
                val inputData =
                    workDataOf(
                        KEY_MODE to MODE_FILE,
                        KEY_STAGED_FILE_PATH to stagedFilePath,
                        KEY_DISPLAY_NAME to displayName,
                        KEY_TIER to tier,
                    )

                val workRequest =
                    OneTimeWorkRequestBuilder<LastFmImportWorker>()
                        .setInputData(inputData)
                        .addTag("lastfm_import")
                        .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    INITIAL_IMPORT_WORK,
                    ExistingWorkPolicy.KEEP,
                    workRequest,
                )

                Log.i(TAG, "Enqueued offline Last.fm file import: $displayName (tier=$tier)")
                return workRequest.id
            }

            fun scheduleIncrementalSync(
                context: Context,
                frequency: String,
            ) {
                val intervalHours =
                    when (frequency.uppercase(Locale.ROOT)) {
                        "DAILY" -> 24L
                        "WEEKLY" -> 168L
                        else -> return
                    }

                val constraints =
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()

                val workRequest =
                    PeriodicWorkRequestBuilder<LastFmSyncWorker>(
                        intervalHours,
                        TimeUnit.HOURS,
                        1,
                        TimeUnit.HOURS,
                    ).setConstraints(constraints)
                        .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            WorkRequest.MIN_BACKOFF_MILLIS,
                            TimeUnit.MILLISECONDS,
                        ).build()

                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    INCREMENTAL_SYNC_WORK,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    workRequest,
                )

                Log.i(TAG, "Scheduled Last.fm incremental sync (every $intervalHours hours)")
            }

            fun cancelIncrementalSync(context: Context) {
                WorkManager.getInstance(context).cancelUniqueWork(INCREMENTAL_SYNC_WORK)
                Log.i(TAG, "Cancelled Last.fm incremental sync")
            }

            fun cancelAll(context: Context) {
                WorkManager.getInstance(context).cancelAllWorkByTag("lastfm_import")
                WorkManager.getInstance(context).cancelUniqueWork(INCREMENTAL_SYNC_WORK)
                Log.i(TAG, "Cancelled all Last.fm work")
            }

            suspend fun isImportRunning(context: Context): Boolean =
                withContext(Dispatchers.IO) {
                    try {
                        val workInfos =
                            WorkManager
                                .getInstance(context)
                                .getWorkInfosForUniqueWork(INITIAL_IMPORT_WORK)
                                .awaitResult()
                        workInfos.any { it.state == WorkInfo.State.RUNNING }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                }
        }

        override suspend fun getForegroundInfo(): ForegroundInfo {
            ensureNotificationChannel(applicationContext)
            return createForegroundInfo("Importing Last.fm history...", 0)
        }

        private suspend fun promoteToForegroundSafely(
            message: String,
            progress: Int = 0,
        ) {
            if (!ensureNotificationChannel(applicationContext)) {
                Log.e(TAG, "No usable notification channel; running the import without a foreground promotion")
                return
            }

            try {
                setForeground(createForegroundInfo(message, progress))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Could not promote the import worker to the foreground; continuing in the background", e)
            }
        }

        private fun createForegroundInfo(
            message: String,
            progress: Int,
        ): ForegroundInfo {
            ensureNotificationChannel(applicationContext)

            val intent =
                Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            val pendingIntent =
                PendingIntent.getActivity(
                    applicationContext,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

            val notificationBuilder =
                NotificationCompat
                    .Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Last.fm Import")
                    .setContentText(message)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOngoing(true)
                    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                    .setOnlyAlertOnce(true)

            if (progress in 1..100) {
                notificationBuilder.setProgress(100, progress, false)
            } else {
                notificationBuilder.setProgress(0, 0, true)
            }

            val notification = notificationBuilder.build()
            return ForegroundNotificationGuard.postableForegroundInfo(
                context = applicationContext,
                notificationId = NOTIFICATION_ID,
                requestedChannelId = NOTIFICATION_CHANNEL_ID,
                notification = notification,
                logTag = TAG,
            )
        }

        private fun showCompletionNotification(
            eventsImported: Long,
            archived: Long,
            tracksCreated: Long,
        ) {
            if (!ensureNotificationChannel(applicationContext)) {
                Log.w(TAG, "Skipping completion notification: no usable notification channel")
                return
            }

            val intent =
                Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            val pendingIntent =
                PendingIntent.getActivity(
                    applicationContext,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

            val nf = NumberFormat.getNumberInstance(Locale.getDefault())
            val summaryText =
                if (archived > 0L) {
                    "Imported ${nf.format(eventsImported)} active and ${nf.format(archived)} archived scrobbles"
                } else {
                    "Imported ${nf.format(eventsImported)} scrobbles across ${nf.format(tracksCreated)} tracks"
                }

            val notification =
                NotificationCompat
                    .Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Last.fm Import Complete!")
                    .setContentText(summaryText)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .build()

            val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify(NOTIFICATION_COMPLETION_ID, notification)
        }

        private suspend fun maxAttemptsForCurrentRun(): Int {
            val mode = inputData.getString(KEY_MODE) ?: MODE_API
            if (mode == MODE_FILE) return MAX_ZERO_PROGRESS_ATTEMPTS
            val username = inputData.getString(KEY_USERNAME)
            val row =
                runCatching {
                    (username?.let { importMetadataDao.getLatestForUsername(it) })
                        ?: importMetadataDao.getActiveImport()
                }.getOrNull()
            val hasRealProgress =
                row != null &&
                    row.isResumable &&
                    (row.earliestScrobble != null || row.scrobblesProcessed > 0L || row.currentPage > 1)
            return if (hasRealProgress) MAX_PROGRESSING_ATTEMPTS else MAX_ZERO_PROGRESS_ATTEMPTS
        }

        override suspend fun doWork(): Result {
            val maxAttempts = maxAttemptsForCurrentRun()
            if (runAttemptCount >= maxAttempts) {
                val reason = "Last.fm import stopped after $runAttemptCount interrupted attempts"
                Log.e(TAG, reason)
                closeAbandonedImport(reason)
                lastFmImportService.reportFailed(reason)
                lastFmImportService.deleteStagedImportFile(inputData.getString(KEY_STAGED_FILE_PATH))
                return Result.failure(
                    workDataOf(
                        KEY_SUCCESS to false,
                        KEY_ERROR_MESSAGE to reason,
                    ),
                )
            }

            promoteToForegroundSafely("Preparing Last.fm import...")

            val mode = inputData.getString(KEY_MODE) ?: MODE_API
            val tier = LastFmImportService.Companion.Tiers.fromName(inputData.getString(KEY_TIER))

            return coroutineScope {
                val progressJob =
                    launch {
                        var lastNotifyMs = 0L
                        val nf = NumberFormat.getNumberInstance(Locale.getDefault())
                        lastFmImportService.progress.collect { state ->
                            val now = System.currentTimeMillis()
                            if (now - lastNotifyMs < 2_500L) return@collect
                            when (state) {
                                is LastFmImportService.ImportProgress.Discovering -> {
                                    lastNotifyMs = now
                                    promoteToForegroundSafely(state.message, 0)
                                }
                                is LastFmImportService.ImportProgress.ScanningFile -> {
                                    lastNotifyMs = now
                                    promoteToForegroundSafely(state.message, 0)
                                }
                                is LastFmImportService.ImportProgress.Importing -> {
                                    lastNotifyMs = now
                                    val pct =
                                        if (state.total > 0L) {
                                            ((state.current * 100L) / state.total).toInt().coerceIn(0, 100)
                                        } else {
                                            0
                                        }
                                    val msg =
                                        if (state.total > 0L) {
                                            "${nf.format(state.current)} / ${nf.format(state.total)} scrobbles ($pct%)"
                                        } else {
                                            "Imported ${nf.format(state.current)} scrobbles..."
                                        }
                                    promoteToForegroundSafely(msg, pct)
                                }
                                is LastFmImportService.ImportProgress.RateLimited -> {
                                    lastNotifyMs = now
                                    promoteToForegroundSafely("Last.fm rate limit — pausing briefly...", 0)
                                }
                                else -> Unit
                            }
                        }
                    }

                try {
                    when (mode) {
                        MODE_FILE -> runFileImport(tier)
                        else -> runApiImport(tier)
                    }
                } finally {
                    progressJob.cancel()
                }
            }
        }

        private suspend fun closeAbandonedImport(reason: String) {
            try {
                val username = inputData.getString(KEY_USERNAME)
                val row =
                    (username?.let { importMetadataDao.getLatestForUsername(it) })
                        ?: importMetadataDao.getActiveImport()
                val neverProgressed =
                    row != null &&
                        row.earliestScrobble == null &&
                        row.currentPage <= 1 &&
                        row.eventsImported == 0L &&
                        row.scrobblesArchived == 0L
                if (row != null && row.isResumable && neverProgressed) {
                    importMetadataDao.markFailed(
                        id = row.id,
                        failedAt = System.currentTimeMillis(),
                        errorMessage = reason,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not close out the abandoned import row", e)
            }
        }

        private suspend fun runFileImport(tier: LastFmImportService.TierConfig): Result {
            val stagedPath =
                inputData.getString(KEY_STAGED_FILE_PATH)
                    ?: return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "No export file provided"))
            val displayName = inputData.getString(KEY_DISPLAY_NAME) ?: "lastfm-export"

            return try {
                val result = lastFmImportService.startFileImport(stagedPath, displayName, tier)
                result.fold(
                    onSuccess = { importResult ->
                        if (!importResult.success) {
                            return Result.failure(
                                workDataOf(
                                    KEY_SUCCESS to false,
                                    KEY_ERROR_MESSAGE to (importResult.errorMessage ?: "Export import failed"),
                                ),
                            )
                        }
                        if (importResult.totalImported > 0L) {
                            showCompletionNotification(
                                eventsImported = importResult.eventsImported,
                                archived = importResult.scrobblesArchived,
                                tracksCreated = importResult.tracksCreated,
                            )
                        }
                        Result.success(
                            workDataOf(
                                KEY_SUCCESS to true,
                                KEY_EVENTS_IMPORTED to importResult.eventsImported,
                                KEY_TRACKS_CREATED to importResult.tracksCreated,
                                KEY_SKIPPED_PAGES to importResult.skippedPages,
                            ),
                        )
                    },
                    onFailure = { error ->
                        Result.failure(
                            workDataOf(
                                KEY_SUCCESS to false,
                                KEY_ERROR_MESSAGE to (error.message ?: "Export import failed"),
                            ),
                        )
                    },
                )
            } catch (e: CancellationException) {
                lastFmImportService.deleteStagedImportFile(stagedPath)
                throw e
            } catch (e: Exception) {
                lastFmImportService.deleteStagedImportFile(stagedPath)
                val msg = e.message ?: "Export import failed"
                lastFmImportService.reportFailed(msg)
                Result.failure(workDataOf(KEY_SUCCESS to false, KEY_ERROR_MESSAGE to msg))
            }
        }

        private suspend fun runApiImport(tier: LastFmImportService.TierConfig): Result {
            val username =
                inputData.getString(KEY_USERNAME)
                    ?: return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "No username provided"))
            val totalScrobbles = inputData.getLong(KEY_TOTAL_SCROBBLES, 0L)

            Log.i(TAG, "Starting Last.fm import: username=$username, tier=${tier.name}, scrobbles=$totalScrobbles")

            val latest = importMetadataDao.getLatestForUsername(username)
            val resumeFrom = latest?.takeIf { it.isResumable && it.importTier == tier.name }
            if (latest != null && resumeFrom == null && latest.isResumable) {
                Log.i(TAG, "Closing out stale import ${latest.id} (tier=${latest.importTier}, wanted ${tier.name})")
                importMetadataDao.markFailed(
                    id = latest.id,
                    failedAt = System.currentTimeMillis(),
                    errorMessage = "Superseded by a new import",
                )
            }
            if (resumeFrom != null) {
                Log.i(TAG, "Resuming import ${resumeFrom.id} (earliest=${resumeFrom.earliestScrobble}, page=${resumeFrom.currentPage})")
            }

            return try {
                val result = lastFmImportService.startImport(username, tier, totalScrobbles, resumeFrom)

                result.fold(
                    onSuccess = { importResult ->
                        if (!importResult.success) {
                            return Result.failure(
                                workDataOf(
                                    KEY_SUCCESS to false,
                                    KEY_ERROR_MESSAGE to (importResult.errorMessage ?: "Import failed"),
                                ),
                            )
                        }

                        Log.i(
                            TAG,
                            "Import completed: ${importResult.eventsImported} active, " +
                                "${importResult.scrobblesArchived} archived, ${importResult.tracksCreated} tracks, ${importResult.skippedPages} skipped pages",
                        )

                        if (importResult.totalImported > 0L) {
                            showCompletionNotification(
                                eventsImported = importResult.eventsImported,
                                archived = importResult.scrobblesArchived,
                                tracksCreated = importResult.tracksCreated,
                            )
                        }

                        val prefs = userPreferencesDao.getSync()
                        if (prefs?.lastfmSyncFrequency != null && prefs.lastfmSyncFrequency != "NONE") {
                            scheduleIncrementalSync(applicationContext, prefs.lastfmSyncFrequency)
                        }

                        Result.success(
                            workDataOf(
                                KEY_SUCCESS to true,
                                KEY_EVENTS_IMPORTED to importResult.eventsImported,
                                KEY_TRACKS_CREATED to importResult.tracksCreated,
                                KEY_SKIPPED_PAGES to importResult.skippedPages,
                            ),
                        )
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Import failed", error)
                        val isTransient =
                            error is LastFmImportService.LastFmApiError && error.isTransient
                        val attempts = runAttemptCount + 1
                        val maxAttempts = maxAttemptsForCurrentRun()
                        if (isTransient && attempts < maxAttempts) {
                            Log.i(TAG, "Transient failure (attempt $attempts/$maxAttempts); scheduling WorkManager retry")
                            Result.retry()
                        } else {
                            Result.failure(
                                workDataOf(
                                    KEY_SUCCESS to false,
                                    KEY_ERROR_MESSAGE to (error.message ?: "Import failed"),
                                ),
                            )
                        }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val attempts = runAttemptCount + 1
                val maxAttempts = maxAttemptsForCurrentRun()
                Log.e(TAG, "Import threw exception (attempt $attempts/$maxAttempts)", e)
                if (attempts >= maxAttempts) {
                    val message = e.message ?: "Import failed"
                    closeAbandonedImport(message)
                    lastFmImportService.reportFailed(message)
                    Result.failure(
                        workDataOf(
                            KEY_SUCCESS to false,
                            KEY_ERROR_MESSAGE to message,
                        ),
                    )
                } else {
                    Result.retry()
                }
            }
        }
    }

private suspend fun <T> ListenableFuture<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addListener(
            {
                try {
                    continuation.resume(get())
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            },
            java.util.concurrent.Executor { command -> command.run() },
        )
        continuation.invokeOnCancellation { cancel(true) }
    }

/**
 * Separate worker for incremental sync to keep it lightweight.
 */
@HiltWorker
class LastFmSyncWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val lastFmImportService: LastFmImportService,
        private val apiKeyStorage: LastFmApiKeyStorage,
        private val importMetadataDao: LastFmImportMetadataDao,
        private val userPreferencesDao: UserPreferencesDao,
        private val listeningEventDao: ListeningEventDao,
    ) : CoroutineWorker(appContext, workerParams) {
        companion object {
            private const val TAG = "LastFmSyncWorker"
            private const val CATCH_UP_WORK = "lastfm_catchup_on_open"
            private const val KEY_FOREGROUND_CATCH_UP = "foreground_catch_up"
            private const val CATCH_UP_GAP_MS = 30 * 60_000L

            fun enqueueCatchUp(context: Context) {
                val request =
                    OneTimeWorkRequestBuilder<LastFmSyncWorker>()
                        .setConstraints(
                            Constraints
                                .Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED)
                                .setRequiresBatteryNotLow(true)
                                .build(),
                        ).setInputData(workDataOf(KEY_FOREGROUND_CATCH_UP to true))
                        .build()

                WorkManager
                    .getInstance(context)
                    .enqueueUniqueWork(CATCH_UP_WORK, ExistingWorkPolicy.KEEP, request)
            }
        }

        override suspend fun doWork(): Result {
            val prefs = userPreferencesDao.getSync() ?: return Result.success()

            val username = prefs.lastfmUsername
            if (username.isNullOrBlank() || !prefs.lastfmConnected) {
                Log.d(TAG, "Last.fm not connected, skipping sync")
                return Result.success()
            }

            if (!apiKeyStorage.hasApiKey()) {
                Log.d(TAG, "No Last.fm API key configured, skipping background sync")
                return Result.success()
            }

            if (prefs.lastfmSyncFrequency == "NONE") {
                Log.d(TAG, "Sync frequency set to NONE, cancelling")
                LastFmImportWorker.cancelIncrementalSync(applicationContext)
                return Result.success()
            }

            if (inputData.getBoolean(KEY_FOREGROUND_CATCH_UP, false)) {
                val newestEvent = listeningEventDao.getLatestEventTimestamp()
                val gap = newestEvent?.let { System.currentTimeMillis() - it }
                if (gap == null || gap < CATCH_UP_GAP_MS) {
                    Log.d(TAG, "No tracking gap suspected (last event ${gap?.div(60_000)} min ago)")
                    return Result.success()
                }
            }

            Log.i(TAG, "Running incremental Last.fm sync for $username")

            return try {
                val result = lastFmImportService.syncNewScrobbles()

                result.fold(
                    onSuccess = { newCount ->
                        Log.i(TAG, "Incremental sync completed: $newCount new scrobbles imported")
                        Result.success()
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Incremental sync failed: ${error.message}")
                        Result.success()
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Incremental sync threw exception; deferring to the next period", e)
                Result.success()
            }
        }
    }
