package me.avinas.tempo.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.hilt.work.HiltWorker
import androidx.work.*
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import me.avinas.tempo.MainActivity
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.repository.PreferencesRepository
import me.avinas.tempo.data.repository.RoomStatsRepository
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.onboarding.dataStore
import me.avinas.tempo.ui.spotlight.SpotlightPeriodFormatter
import me.avinas.tempo.utils.ForegroundNotificationGuard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Checks daily for Spotlight story availability milestones and posts notifications.
 */
@HiltWorker
class SpotlightUnlockWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted workerParams: WorkerParameters,
    private val statsRepository: RoomStatsRepository,
    private val preferencesRepository: PreferencesRepository
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "SpotlightUnlockWorker"
        private const val LEGACY_WORK_NAME = "spotlight_unlock_check"
        internal const val WORK_NAME = "spotlight_unlock_daily_check"
        internal const val IMMEDIATE_WORK_NAME = "spotlight_unlock_check_now"
        internal const val WORK_TAG = "spotlight_check"
        internal const val TARGET_HOUR = 9
        private const val CHANNEL_ID = "spotlight_unlocks"
        private const val NOTIFICATION_ID_WEEKLY = 4000
        private const val NOTIFICATION_ID_MONTHLY = 4001
        private const val NOTIFICATION_ID_YEARLY = 4002
        private const val NOTIFICATION_ID_ALL_TIME = 4003
        private const val NOTIFICATION_ID_FOREGROUND = 4099

        private val KEY_WEEKLY_NOTIFIED_PERIOD = stringPreferencesKey("spotlight_notif_weekly_period")
        private val KEY_MONTHLY_NOTIFIED_PERIOD = stringPreferencesKey("spotlight_notif_monthly_period")
        private val KEY_YEARLY_NOTIFIED_PERIOD = stringPreferencesKey("spotlight_notif_yearly_period")
        private val KEY_ALL_TIME_NOTIFIED = booleanPreferencesKey("spotlight_notif_all_time_sent")

        internal data class SpotlightNotifState(
            val weeklyPeriod: String? = null,
            val monthlyPeriod: String? = null,
            val yearlyPeriod: String? = null,
            val allTimeNotified: Boolean = false
        )

        internal fun calculateInitialDelayMillis(
            nowMillis: Long,
            zoneId: ZoneId = ZoneId.systemDefault(),
            targetHour: Int = TARGET_HOUR
        ): Long {
            val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
            var nextRun = now.withHour(targetHour).withMinute(0).withSecond(0).withNano(0)
            if (!nextRun.isAfter(now)) {
                nextRun = nextRun.plusDays(1)
            }
            return ChronoUnit.MILLIS.between(now, nextRun).coerceAtLeast(0L)
        }

        internal fun shouldNotifyPeriod(
            timeRange: TimeRange,
            today: LocalDate,
            lastNotifiedPeriod: String?,
            lastViewedPeriod: String?
        ): String? {
            if (!SpotlightPeriodFormatter.isStoryUnlocked(timeRange, today)) return null
            val periodKey = SpotlightPeriodFormatter.storyPeriodKey(timeRange, today)
            if (lastNotifiedPeriod == periodKey || lastViewedPeriod == periodKey) return null
            return periodKey
        }

        internal fun shouldNotifyAllTime(
            today: LocalDate,
            earliestTimestamp: Long?,
            allTimeNotified: Boolean,
            legacyLastAllTimeReminderShown: String?,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): Boolean {
            if (allTimeNotified || legacyLastAllTimeReminderShown != null || earliestTimestamp == null) {
                return false
            }
            val earliestDate = Instant.ofEpochMilli(earliestTimestamp)
                .atZone(zoneId)
                .toLocalDate()
            return !earliestDate.isAfter(today.minusMonths(6))
        }

        internal fun buildDailyWorkRequest(
            nowMillis: Long = System.currentTimeMillis(),
            zoneId: ZoneId = ZoneId.systemDefault()
        ): PeriodicWorkRequest {
            val initialDelay = calculateInitialDelayMillis(nowMillis, zoneId)
            return PeriodicWorkRequestBuilder<SpotlightUnlockWorker>(
                24, TimeUnit.HOURS,
                30, TimeUnit.MINUTES
            )
                .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                .addTag(WORK_TAG)
                .build()
        }

        /**
         * Schedules daily checks at ~9 AM local time for story milestone availability.
         * Cancels any legacy unaligned 7-day periodic work.
         */
        fun scheduleDaily(context: Context) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(LEGACY_WORK_NAME)

            val request = buildDailyWorkRequest()
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )

            Log.i(TAG, "Scheduled daily spotlight unlock checks (target ${TARGET_HOUR}:00)")
        }

        fun cancel(context: Context) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(WORK_NAME)
            workManager.cancelUniqueWork(LEGACY_WORK_NAME)
            workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
            Log.i(TAG, "Cancelled spotlight unlock checks")
        }

        /**
         * Trigger an immediate coalesced check (e.g. on app start, resume, or permission grant).
         */
        fun checkNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<SpotlightUnlockWorker>()
                .addTag(WORK_TAG)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
            Log.i(TAG, "Triggered immediate spotlight unlock check")
        }

        internal fun canPostNotifications(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return false
            }
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                return false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return false
                val channel = manager.getNotificationChannel(CHANNEL_ID)
                if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                    return false
                }
            }
            return true
        }
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "Running spotlight unlock check")

        createNotificationChannel()

        if (!canPostNotifications(context)) {
            Log.w(TAG, "Notifications are not permitted or channel is blocked; skipping without marking periods notified")
            return Result.success()
        }

        val today = LocalDate.now()
        val todayString = today.toString()

        val preferences = preferencesRepository.preferences().first() ?: UserPreferences()
        val dataStorePrefs = context.dataStore.data.first()
        val notifState = SpotlightNotifState(
            weeklyPeriod = dataStorePrefs[KEY_WEEKLY_NOTIFIED_PERIOD],
            monthlyPeriod = dataStorePrefs[KEY_MONTHLY_NOTIFIED_PERIOD],
            yearlyPeriod = dataStorePrefs[KEY_YEARLY_NOTIFIED_PERIOD],
            allTimeNotified = dataStorePrefs[KEY_ALL_TIME_NOTIFIED] ?: false
        )

        val weeklyPeriodKey = shouldNotifyPeriod(
            timeRange = TimeRange.THIS_WEEK,
            today = today,
            lastNotifiedPeriod = notifState.weeklyPeriod,
            lastViewedPeriod = preferences.lastSpotlightStoryViewed
        )
        if (weeklyPeriodKey != null) {
            val overview = statsRepository.getListeningOverview(TimeRange.THIS_WEEK, withLeeway = true)
            if (overview.totalPlayCount > 0) {
                Log.i(TAG, "Sending notification for WEEKLY story unlock ($weeklyPeriodKey)")
                sendWeeklyStoryNotification(today)
                context.dataStore.edit { it[KEY_WEEKLY_NOTIFIED_PERIOD] = weeklyPeriodKey }
            } else {
                Log.d(TAG, "Skipping WEEKLY notification: no plays in period $weeklyPeriodKey")
            }
        }

        val monthlyPeriodKey = shouldNotifyPeriod(
            timeRange = TimeRange.THIS_MONTH,
            today = today,
            lastNotifiedPeriod = notifState.monthlyPeriod,
            lastViewedPeriod = preferences.lastSpotlightStoryViewed
        )
        if (monthlyPeriodKey != null) {
            val overview = statsRepository.getListeningOverview(TimeRange.THIS_MONTH, withLeeway = true)
            if (overview.totalPlayCount > 0) {
                Log.i(TAG, "Sending notification for MONTHLY story unlock ($monthlyPeriodKey)")
                sendMonthlyStoryNotification(today)
                context.dataStore.edit { it[KEY_MONTHLY_NOTIFIED_PERIOD] = monthlyPeriodKey }
            } else {
                Log.d(TAG, "Skipping MONTHLY notification: no plays in period $monthlyPeriodKey")
            }
        }

        val yearlyPeriodKey = shouldNotifyPeriod(
            timeRange = TimeRange.THIS_YEAR,
            today = today,
            lastNotifiedPeriod = notifState.yearlyPeriod,
            lastViewedPeriod = preferences.lastSpotlightStoryViewed
        )
        if (yearlyPeriodKey != null) {
            val overview = statsRepository.getListeningOverview(TimeRange.THIS_YEAR, withLeeway = true)
            if (overview.totalPlayCount > 0) {
                Log.i(TAG, "Sending notification for YEARLY story unlock ($yearlyPeriodKey)")
                sendYearlyStoryNotification(today)
                context.dataStore.edit { it[KEY_YEARLY_NOTIFIED_PERIOD] = yearlyPeriodKey }
            } else {
                Log.d(TAG, "Skipping YEARLY notification: no plays in period $yearlyPeriodKey")
            }
        }

        if (!notifState.allTimeNotified && preferences.lastAllTimeReminderShown == null) {
            checkAllTimeStoryUnlock(
                today = today,
                todayString = todayString,
                notifState = notifState,
                legacyLastAllTimeReminderShown = preferences.lastAllTimeReminderShown
            )
        }

        return Result.success()
    }

    /**
     * Checks whether listening history has reached the 6-month All-Time story threshold.
     * Only checks earliest timestamp - SpotlightViewModel verifies data availability.
     */
    private suspend fun checkAllTimeStoryUnlock(
        today: LocalDate,
        todayString: String,
        notifState: SpotlightNotifState,
        legacyLastAllTimeReminderShown: String?
    ) {
        val earliestTimestamp = statsRepository.getEarliestDataTimestamp()
        if (earliestTimestamp == null) {
            Log.d(TAG, "No listening data yet for all-time check")
            return
        }

        if (shouldNotifyAllTime(
                today = today,
                earliestTimestamp = earliestTimestamp,
                allTimeNotified = notifState.allTimeNotified,
                legacyLastAllTimeReminderShown = legacyLastAllTimeReminderShown
            )
        ) {
            Log.i(TAG, "Sending notification for ALL-TIME story unlock (6 months milestone reached)")
            sendAllTimeStoryNotification()
            context.dataStore.edit { it[KEY_ALL_TIME_NOTIFIED] = true }
            preferencesRepository.updateLastAllTimeReminderShown(todayString)
        } else {
            val earliestDate = Instant.ofEpochMilli(earliestTimestamp)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            val unlockDate = earliestDate.plusMonths(6)
            val daysUntilUnlock = ChronoUnit.DAYS.between(today, unlockDate)
            Log.d(TAG, "All-time story still locked. Unlocks in $daysUntilUnlock days on $unlockDate")
        }
    }

    private fun sendWeeklyStoryNotification(today: LocalDate) {
        val weekLabel = SpotlightPeriodFormatter.periodLabel(TimeRange.THIS_WEEK, today, Locale.ENGLISH)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "spotlight")
            putExtra("time_range", "THIS_WEEK")
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_WEEKLY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2FDBB8.toInt())
            .setContentTitle("Your Weekly Wrapped is Ready")
            .setContentText("Your weekly listening story for $weekLabel is now available")
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText("Your $weekLabel listening story is ready. Tap to view your stats, top songs, and listening personality."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID_WEEKLY, notification)

        Log.i(TAG, "Sent weekly story notification for $weekLabel")
    }

    private fun sendMonthlyStoryNotification(today: LocalDate) {
        val monthName = SpotlightPeriodFormatter.periodLabel(TimeRange.THIS_MONTH, today, Locale.ENGLISH)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "spotlight")
            putExtra("time_range", "THIS_MONTH")
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_MONTHLY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2FDBB8.toInt())
            .setContentTitle("Your $monthName Wrapped is Ready")
            .setContentText("Your monthly listening story is now available")
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText("Your $monthName listening story is ready. Tap to view your stats, top songs, and listening personality."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID_MONTHLY, notification)

        Log.i(TAG, "Sent monthly story notification for $monthName")
    }

    private fun sendYearlyStoryNotification(today: LocalDate) {
        val year = today.year
        
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "spotlight")
            putExtra("time_range", "THIS_YEAR")
        }
        
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_YEARLY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2FDBB8.toInt())
            .setContentTitle("Your $year Wrapped is Here")
            .setContentText("Your yearly listening story is now available")
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText("Your $year listening story is ready. Discover your top artists, songs, genres, and listening personality."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID_YEARLY, notification)
        
        Log.i(TAG, "Sent yearly story notification for $year")
    }

    private fun sendAllTimeStoryNotification() {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "spotlight")
            putExtra("time_range", "ALL_TIME")
        }
        
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_ALL_TIME,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2FDBB8.toInt())
            .setContentTitle("All-Time Wrapped Unlocked")
            .setContentText("6 months of listening data — your ultimate story awaits")
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText("Congratulations! You've reached 6 months of listening. Your All-Time Wrapped story is now available with your complete listening journey."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID_ALL_TIME, notification)
        
        Log.i(TAG, "Sent all-time story notification (6 months milestone)")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Spotlight Story Unlocks"
            val descriptionText = "Notifications when new Tempo Spotlight stories are available"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
                enableLights(true)
                enableVibration(true)
            }
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        createNotificationChannel()
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Checking for Story Unlocks")
            .setContentText("Checking if new Spotlight stories are available...")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        
        return ForegroundNotificationGuard.postableForegroundInfo(
            context = context,
            notificationId = NOTIFICATION_ID_FOREGROUND,
            requestedChannelId = CHANNEL_ID,
            notification = notification,
            logTag = TAG,
        )
    }
}
