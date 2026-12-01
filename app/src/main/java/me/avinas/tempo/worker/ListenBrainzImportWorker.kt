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
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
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
import me.avinas.tempo.data.listenbrainz.ListenBrainzImportService
import me.avinas.tempo.data.local.dao.ListenBrainzImportMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.ListenBrainzImportMetadata
import me.avinas.tempo.utils.ForegroundNotificationGuard
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Background worker for ListenBrainz imports (API pagination and offline export files).
 */
@HiltWorker
class ListenBrainzImportWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val importService: ListenBrainzImportService,
        private val importMetadataDao: ListenBrainzImportMetadataDao,
        private val userPreferencesDao: UserPreferencesDao,
    ) : CoroutineWorker(appContext, workerParams) {
        companion object {
            private const val TAG = "ListenBrainzImportWorker"

            private const val NOTIFICATION_CHANNEL_ID = "listenbrainz_import_channel"
            private const val NOTIFICATION_ID = 9011
            private const val NOTIFICATION_COMPLETION_ID = 9012

            private const val UNIQUE_IMPORT_WORK = "listenbrainz_import_work"
            private const val INCREMENTAL_SYNC_WORK = "listenbrainz_incremental_sync"
            private const val WORK_TAG = "listenbrainz_import"

            private const val MAX_IMPORT_ATTEMPTS = 3

            const val KEY_MODE = "mode"
            const val MODE_API = "API"
            const val MODE_FILE = "FILE"

            const val KEY_USERNAME = "username"
            const val KEY_TIER = "tier"
            const val KEY_TOTAL_LISTENS = "total_listens"
            const val KEY_STAGED_FILE_PATH = "staged_file_path"
            const val KEY_DISPLAY_NAME = "display_name"

            const val KEY_SUCCESS = "success"
            const val KEY_EVENTS_IMPORTED = "events_imported"
            const val KEY_TRACKS_CREATED = "tracks_created"
            const val KEY_LISTENS_ARCHIVED = "listens_archived"
            const val KEY_ERROR_MESSAGE = "error_message"

            fun ensureNotificationChannel(context: Context): Boolean {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
                return try {
                    val nm =
                        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                            ?: return false
                    if (nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                        val channel =
                            NotificationChannel(
                                NOTIFICATION_CHANNEL_ID,
                                "ListenBrainz Import",
                                NotificationManager.IMPORTANCE_LOW,
                            ).apply {
                                description = "Progress notifications for ListenBrainz history import"
                                setShowBadge(false)
                            }
                        nm.createNotificationChannel(channel)
                    }
                    nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to create ListenBrainz notification channel", e)
                    false
                }
            }

            fun enqueueApiImport(
                context: Context,
                username: String,
                tier: String,
                totalListens: Long,
            ): UUID {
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
                        KEY_TOTAL_LISTENS to totalListens,
                    )

                val request =
                    OneTimeWorkRequestBuilder<ListenBrainzImportWorker>()
                        .setConstraints(constraints)
                        .setInputData(inputData)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                        .addTag(WORK_TAG)
                        .build()

                WorkManager
                    .getInstance(context)
                    .enqueueUniqueWork(UNIQUE_IMPORT_WORK, ExistingWorkPolicy.KEEP, request)
                return request.id
            }

            fun enqueueFileImport(
                context: Context,
                stagedFilePath: String,
                displayName: String,
                tier: String,
            ): UUID {
                val inputData =
                    workDataOf(
                        KEY_MODE to MODE_FILE,
                        KEY_STAGED_FILE_PATH to stagedFilePath,
                        KEY_DISPLAY_NAME to displayName,
                        KEY_TIER to tier,
                    )

                val request =
                    OneTimeWorkRequestBuilder<ListenBrainzImportWorker>()
                        .setInputData(inputData)
                        .addTag(WORK_TAG)
                        .build()

                WorkManager
                    .getInstance(context)
                    .enqueueUniqueWork(UNIQUE_IMPORT_WORK, ExistingWorkPolicy.KEEP, request)
                return request.id
            }

            fun scheduleIncrementalSync(
                context: Context,
                frequency: String,
            ) {
                val intervalHours =
                    when (frequency.uppercase()) {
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

                val request =
                    PeriodicWorkRequestBuilder<ListenBrainzSyncWorker>(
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

                WorkManager
                    .getInstance(context)
                    .enqueueUniquePeriodicWork(
                        INCREMENTAL_SYNC_WORK,
                        ExistingPeriodicWorkPolicy.UPDATE,
                        request,
                    )
            }

            fun cancelIncrementalSync(context: Context) {
                WorkManager.getInstance(context).cancelUniqueWork(INCREMENTAL_SYNC_WORK)
            }

            fun cancelAll(context: Context) {
                WorkManager.getInstance(context).cancelAllWorkByTag(WORK_TAG)
                WorkManager.getInstance(context).cancelUniqueWork(INCREMENTAL_SYNC_WORK)
            }

            suspend fun isImportRunning(context: Context): Boolean =
                withContext(Dispatchers.IO) {
                    try {
                        val infos =
                            WorkManager
                                .getInstance(context)
                                .getWorkInfosForUniqueWork(UNIQUE_IMPORT_WORK)
                                .awaitResult()
                        infos.any { it.state == WorkInfo.State.RUNNING }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                }
        }

        override suspend fun getForegroundInfo(): ForegroundInfo {
            ensureNotificationChannel(applicationContext)
            return createForegroundInfo("Importing ListenBrainz history...", 0)
        }

        override suspend fun doWork(): Result {
            if (runAttemptCount >= MAX_IMPORT_ATTEMPTS) {
                val reason = "ListenBrainz import stopped after $runAttemptCount failed attempts"
                closeAbandonedImport(reason)
                importService.reportFailed(reason)
                importService.deleteStagedImportFile(inputData.getString(KEY_STAGED_FILE_PATH))
                return Result.failure(workDataOf(KEY_SUCCESS to false, KEY_ERROR_MESSAGE to reason))
            }

            promoteToForegroundSafely("Preparing ListenBrainz import...")
            val mode = inputData.getString(KEY_MODE) ?: MODE_API
            val tierName = inputData.getString(KEY_TIER)
            val tier = ListenBrainzImportService.Companion.Tiers.fromName(tierName)

            return coroutineScope {
                val progressJob =
                    launch {
                        var lastNotifyMs = 0L
                        importService.progress.collect { state ->
                            val now = System.currentTimeMillis()
                            if (now - lastNotifyMs < 2_000L) return@collect
                            when (state) {
                                is ListenBrainzImportService.ImportProgress.ScanningFile -> {
                                    lastNotifyMs = now
                                    promoteToForegroundSafely(state.message, 0)
                                }
                                is ListenBrainzImportService.ImportProgress.Importing -> {
                                    lastNotifyMs = now
                                    val pct =
                                        if (state.total > 0L) {
                                            ((state.current * 100L) / state.total).toInt().coerceIn(0, 100)
                                        } else {
                                            0
                                        }
                                    promoteToForegroundSafely(
                                        "${state.current} / ${state.total} listens",
                                        pct,
                                    )
                                }
                                is ListenBrainzImportService.ImportProgress.RateLimited -> {
                                    lastNotifyMs = now
                                    promoteToForegroundSafely("Rate limited, waiting to resume...", 0)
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

        private suspend fun runFileImport(tier: ListenBrainzImportService.TierConfig): Result {
            val stagedPath =
                inputData.getString(KEY_STAGED_FILE_PATH)
                    ?: return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "No file provided"))
            val displayName = inputData.getString(KEY_DISPLAY_NAME) ?: "listenbrainz-export"

            return try {
                val result = importService.startFileImport(stagedPath, displayName, tier)
                result.fold(
                    onSuccess = { importResult ->
                        if (importResult.totalImported > 0L) {
                            showCompletionNotification(importResult.eventsImported, importResult.tracksCreated)
                        }
                        Result.success(
                            workDataOf(
                                KEY_SUCCESS to true,
                                KEY_EVENTS_IMPORTED to importResult.eventsImported,
                                KEY_TRACKS_CREATED to importResult.tracksCreated,
                                KEY_LISTENS_ARCHIVED to importResult.listensArchived,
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
                importService.deleteStagedImportFile(stagedPath)
                throw e
            } catch (e: Exception) {
                importService.deleteStagedImportFile(stagedPath)
                val msg = e.message ?: "Export import failed"
                importService.reportFailed(msg)
                Result.failure(workDataOf(KEY_SUCCESS to false, KEY_ERROR_MESSAGE to msg))
            }
        }

        private suspend fun runApiImport(tier: ListenBrainzImportService.TierConfig): Result {
            val username =
                inputData.getString(KEY_USERNAME)
                    ?: return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "No username provided"))
            val totalListens = inputData.getLong(KEY_TOTAL_LISTENS, 0L)

            val latest = importMetadataDao.getLatestForUsername(username)
            val expectedTierName =
                if (totalListens > ListenBrainzImportService.ARCHIVE_THRESHOLD) {
                    tier.name
                } else {
                    ListenBrainzImportMetadata.TIER_ALL_ACTIVE
                }
            val resumeFrom =
                latest?.takeIf {
                    it.isResumable &&
                        it.importMode == ListenBrainzImportMetadata.MODE_API &&
                        it.importTier == expectedTierName
                }
            if (latest != null && resumeFrom == null && latest.status == ListenBrainzImportMetadata.STATUS_IN_PROGRESS) {
                importMetadataDao.markFailed(
                    id = latest.id,
                    failedAt = System.currentTimeMillis(),
                    errorMessage = "Superseded by a new import",
                )
            }

            return try {
                val result = importService.startApiImport(username, tier, totalListens, resumeFrom)
                result.fold(
                    onSuccess = { importResult ->
                        if (importResult.totalImported > 0L) {
                            showCompletionNotification(importResult.eventsImported, importResult.tracksCreated)
                        }
                        val prefs = userPreferencesDao.getSync()
                        if (prefs?.listenbrainzSyncFrequency != null && prefs.listenbrainzSyncFrequency != "NONE") {
                            scheduleIncrementalSync(applicationContext, prefs.listenbrainzSyncFrequency)
                        }
                        Result.success(
                            workDataOf(
                                KEY_SUCCESS to true,
                                KEY_EVENTS_IMPORTED to importResult.eventsImported,
                                KEY_TRACKS_CREATED to importResult.tracksCreated,
                                KEY_LISTENS_ARCHIVED to importResult.listensArchived,
                            ),
                        )
                    },
                    onFailure = { error ->
                        Result.failure(
                            workDataOf(
                                KEY_SUCCESS to false,
                                KEY_ERROR_MESSAGE to (error.message ?: "Import failed"),
                            ),
                        )
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val attempts = runAttemptCount + 1
                if (attempts >= MAX_IMPORT_ATTEMPTS) {
                    val msg = "ListenBrainz import failed after $attempts attempts"
                    closeAbandonedImport(msg)
                    importService.reportFailed(msg)
                    Result.failure(workDataOf(KEY_SUCCESS to false, KEY_ERROR_MESSAGE to msg))
                } else {
                    Result.retry()
                }
            }
        }

        private suspend fun closeAbandonedImport(reason: String) {
            runCatching {
                val username = inputData.getString(KEY_USERNAME)
                val row =
                    (username?.let { importMetadataDao.getLatestForUsername(it) })
                        ?: importMetadataDao.getActiveImport()
                val neverProgressed =
                    row != null &&
                        row.pagesFetched <= 1 &&
                        row.eventsImported == 0L &&
                        row.listensArchived == 0L
                if (row != null && row.isResumable && neverProgressed) {
                    importMetadataDao.markFailed(row.id, System.currentTimeMillis(), reason)
                }
            }
        }

        private suspend fun promoteToForegroundSafely(
            message: String,
            progress: Int = 0,
        ) {
            if (!ensureNotificationChannel(applicationContext)) return
            try {
                setForeground(createForegroundInfo(message, progress))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not update foreground notification", e)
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

            val builder =
                NotificationCompat
                    .Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("ListenBrainz Import")
                    .setContentText(message)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOngoing(true)
                    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                    .setOnlyAlertOnce(true)

            if (progress > 0) {
                builder.setProgress(100, progress, false)
            } else {
                builder.setProgress(0, 0, true)
            }

            return ForegroundNotificationGuard.postableForegroundInfo(
                context = applicationContext,
                notificationId = NOTIFICATION_ID,
                requestedChannelId = NOTIFICATION_CHANNEL_ID,
                notification = builder.build(),
                logTag = TAG,
            )
        }

        private fun showCompletionNotification(
            eventsImported: Long,
            tracksCreated: Long,
        ) {
            if (!ensureNotificationChannel(applicationContext)) return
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

            val notification =
                NotificationCompat
                    .Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("ListenBrainz Import Complete!")
                    .setContentText("Imported $eventsImported listens across $tracksCreated new tracks")
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .build()

            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_COMPLETION_ID, notification)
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
 * Periodic & foreground catch-up sync worker for ListenBrainz.
 */
@HiltWorker
class ListenBrainzSyncWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val importService: ListenBrainzImportService,
        private val userPreferencesDao: UserPreferencesDao,
        private val listeningEventDao: ListeningEventDao,
    ) : CoroutineWorker(appContext, workerParams) {
        companion object {
            private const val TAG = "ListenBrainzSyncWorker"
            private const val CATCH_UP_WORK = "listenbrainz_catchup_on_open"
            private const val KEY_FOREGROUND_CATCH_UP = "foreground_catch_up"
            private const val CATCH_UP_GAP_MS = 30 * 60_000L

            fun enqueueCatchUp(context: Context) {
                val request =
                    OneTimeWorkRequestBuilder<ListenBrainzSyncWorker>()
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
            val username = prefs.listenbrainzUsername
            if (username.isNullOrBlank() || !prefs.listenbrainzConnected) {
                return Result.success()
            }
            if (prefs.listenbrainzSyncFrequency == "NONE") {
                ListenBrainzImportWorker.cancelIncrementalSync(applicationContext)
                return Result.success()
            }

            if (inputData.getBoolean(KEY_FOREGROUND_CATCH_UP, false)) {
                val newestEvent = listeningEventDao.getLatestEventTimestamp()
                val gap = newestEvent?.let { System.currentTimeMillis() - it }
                if (gap == null || gap < CATCH_UP_GAP_MS) {
                    return Result.success()
                }
            }

            return try {
                importService.syncNewListens().fold(
                    onSuccess = { newCount ->
                        Log.i(TAG, "Incremental ListenBrainz sync imported $newCount listens")
                        Result.success()
                    },
                    onFailure = { error ->
                        Log.w(TAG, "Incremental ListenBrainz sync failed: ${error.message}")
                        Result.success()
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ListenBrainz sync threw unexpectedly", e)
                Result.success()
            }
        }
    }
