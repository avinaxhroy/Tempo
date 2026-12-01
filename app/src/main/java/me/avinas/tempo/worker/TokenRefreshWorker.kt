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
import me.avinas.tempo.data.remote.spotify.SpotifyAuthManager
import me.avinas.tempo.utils.ForegroundNotificationGuard
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class TokenRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val authManager: SpotifyAuthManager
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "TokenRefreshWorker"
        private const val WORK_NAME = "spotify_token_refresh"
        private const val NOTIFICATION_CHANNEL_ID = "token_refresh_worker"
        // 3005, not 3003: PostRestoreCacheWorker already owns 3003, and two ongoing foreground
        // notifications sharing an id overwrite each other in the shade.
        private const val NOTIFICATION_ID = 3005

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            // Refresh every 45 minutes with 10-minute flex (token expires in 60 mins)
            val request = PeriodicWorkRequestBuilder<TokenRefreshWorker>(
                45, TimeUnit.MINUTES,
                10, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    override suspend fun doWork(): Result {
        if (!authManager.isConnected()) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(WORK_NAME)
            return Result.success()
        }

        return try {
            Log.d(TAG, "Refreshing Spotify token")
            val token = authManager.getValidAccessToken()
            if (token != null) {
                Log.d(TAG, "Token refreshed successfully")
                Result.success()
            } else {
                Log.e(TAG, "Failed to refresh token")
                if (runAttemptCount < 3) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error refreshing token", e)
            Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Token Refresh",
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
        
        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Refreshing Spotify Token")
            .setContentText("Updating authentication...")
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
