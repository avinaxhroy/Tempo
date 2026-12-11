package me.avinas.tempo.utils

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.avinas.tempo.ui.onboarding.dataStore

internal enum class InAppReviewResult {
    /** Play In-App Review flow completed (or launched and resolved cleanly). */
    COMPLETED,

    /** Play In-App Review failed, timed out, or is unavailable; caller should fall back to Store. */
    FALLBACK_TO_STORE,

    /** Host Activity became inactive/finishing/destroyed; do not open Store or mark rated. */
    ABORTED_INACTIVE,
}

internal object RateAppPreferences {
    val RATED_KEY = booleanPreferencesKey("rate_app_rated")
    val DISMISS_COUNT_KEY = intPreferencesKey("rate_app_dismiss_count")
    val LAST_SHOWN_KEY = longPreferencesKey("rate_app_last_shown")

    const val MAX_DISMISSALS = 2
    const val COOLDOWN_MS = 3 * 24 * 60 * 60 * 1000L
    const val MIN_INSTALL_AGE_MS = 7 * 24 * 60 * 60 * 1000L
    const val MIN_LISTENING_TIME_MS = 2 * 60 * 60 * 1000L
    const val MIN_PLAY_COUNT = 50

    suspend fun setRated(context: Context, rated: Boolean) {
        withContext(NonCancellable) {
            try {
                context.dataStore.edit { prefs ->
                    prefs[RATED_KEY] = rated
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RateAppPreferences", "Failed to persist rated=$rated: ${e.message}")
            }
        }
    }

    suspend fun recordLastShown(context: Context, timestampMs: Long = System.currentTimeMillis()) {
        withContext(NonCancellable) {
            try {
                context.dataStore.edit { prefs ->
                    prefs[LAST_SHOWN_KEY] = timestampMs
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RateAppPreferences", "Failed to persist last_shown: ${e.message}")
            }
        }
    }

    suspend fun incrementDismissCount(context: Context) {
        withContext(NonCancellable) {
            try {
                context.dataStore.edit { prefs ->
                    val current = prefs[DISMISS_COUNT_KEY] ?: 0
                    prefs[DISMISS_COUNT_KEY] = current + 1
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RateAppPreferences", "Failed to increment dismiss_count: ${e.message}")
            }
        }
    }
}

internal class RateAppCoordinator(
    private val context: Context,
    private val getRealListeningTimeMs: suspend () -> Long,
    private val getRealPlayCount: suspend () -> Int,
    private val getFirstInstallTimeMs: () -> Long = { readFirstInstallTimeMs(context) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    private var checkedThisSession = false

    @Volatile
    private var shownRecordedThisSession = false

    @Volatile
    private var flowDispatched = false

    suspend fun shouldShow(): Boolean {
        if (checkedThisSession || flowDispatched) return false
        return try {
            // Check cheapest gates first to short-circuit before hitting the DB.
            val preferences = context.dataStore.data.first()

            val hasRated = preferences[RateAppPreferences.RATED_KEY] ?: false
            if (hasRated) {
                checkedThisSession = true
                return false
            }

            val dismissCount = preferences[RateAppPreferences.DISMISS_COUNT_KEY] ?: 0
            if (dismissCount >= RateAppPreferences.MAX_DISMISSALS) {
                checkedThisSession = true
                return false
            }

            val nowMs = clockMs()
            val lastShown = preferences[RateAppPreferences.LAST_SHOWN_KEY] ?: 0L
            if (lastShown > 0L && nowMs >= lastShown && nowMs - lastShown <= RateAppPreferences.COOLDOWN_MS) {
                checkedThisSession = true
                return false
            }

            val firstInstallTimeMs = getFirstInstallTimeMs()
            if (firstInstallTimeMs > 0L &&
                nowMs >= firstInstallTimeMs &&
                nowMs - firstInstallTimeMs < RateAppPreferences.MIN_INSTALL_AGE_MS
            ) {
                checkedThisSession = true
                return false
            }

            val realListeningTimeMs = getRealListeningTimeMs()
            val realPlayCount = getRealPlayCount()
            checkedThisSession = true
            realListeningTimeMs >= RateAppPreferences.MIN_LISTENING_TIME_MS &&
                realPlayCount >= RateAppPreferences.MIN_PLAY_COUNT
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RateAppCoordinator", "Rate-app eligibility check failed: ${e.message}")
            false
        }
    }

    fun claimShownSync(): Boolean {
        if (shownRecordedThisSession) return false
        shownRecordedThisSession = true
        return true
    }

    suspend fun recordDisplayed() {
        RateAppPreferences.recordLastShown(context, clockMs())
    }

    fun markFlowDispatchedSync() {
        flowDispatched = true
    }

    fun clearDispatchedSync(): Boolean {
        val wasDispatched = flowDispatched
        flowDispatched = false
        return wasDispatched
    }

    fun consumeDispatchedOnResume(): Boolean {
        if (!flowDispatched) return false
        flowDispatched = false
        return true
    }

    companion object {
        internal fun readFirstInstallTimeMs(context: Context): Long {
            return try {
                val pm = context.packageManager
                val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        context.packageName,
                        android.content.pm.PackageManager.PackageInfoFlags.of(0L)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, 0)
                }
                packageInfo.firstInstallTime
            } catch (_: Exception) {
                0L // fail-open: don't block the prompt if we can't read package info
            }
        }
    }
}

object ReviewUtils {

    private const val TAG = "ReviewUtils"
    private const val PLAY_STORE_PACKAGE = "com.android.vending"
    internal const val REQUEST_REVIEW_TIMEOUT_MS = 8_000L

    suspend fun launchInAppReview(activity: Activity): Boolean =
        launchInAppReviewFlow(activity) == InAppReviewResult.COMPLETED

    /**
     * Runs Google Play In-App Review safely with bounded IPC wait, cancellation propagation,
     * and foreground Activity checks before launching or falling back.
     */
    internal suspend fun launchInAppReviewFlow(
        activity: Activity,
        timeoutMs: Long = REQUEST_REVIEW_TIMEOUT_MS,
        onFlowDispatched: () -> Unit = {},
        createManager: (Context) -> ReviewManager = { ctx -> ReviewManagerFactory.create(ctx) },
    ): InAppReviewResult {
        if (!isActivityActive(activity)) {
            return InAppReviewResult.ABORTED_INACTIVE
        }

        val manager = try {
            val appContext = activity.applicationContext ?: activity
            createManager(appContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to create ReviewManager: ${e.message}")
            return InAppReviewResult.FALLBACK_TO_STORE
        }

        val reviewInfo = try {
            withTimeoutOrNull(timeoutMs) {
                manager.requestReviewFlow().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "requestReviewFlow failed: ${e.message}")
            return InAppReviewResult.FALLBACK_TO_STORE
        }

        if (reviewInfo == null) {
            Log.w(TAG, "requestReviewFlow timed out after ${timeoutMs}ms")
            return if (isActivityActive(activity)) {
                InAppReviewResult.FALLBACK_TO_STORE
            } else {
                InAppReviewResult.ABORTED_INACTIVE
            }
        }

        if (!isActivityActive(activity)) {
            return InAppReviewResult.ABORTED_INACTIVE
        }

        return try {
            val launchTask = manager.launchReviewFlow(activity, reviewInfo)
            if (launchTask.isComplete && !launchTask.isSuccessful) {
                Log.w(TAG, "launchReviewFlow failed immediately: ${launchTask.exception?.message}")
                return if (isActivityActive(activity)) {
                    InAppReviewResult.FALLBACK_TO_STORE
                } else {
                    InAppReviewResult.ABORTED_INACTIVE
                }
            }
            onFlowDispatched()
            launchTask.await()
            InAppReviewResult.COMPLETED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "launchReviewFlow failed: ${e.message}")
            if (isActivityActive(activity)) {
                InAppReviewResult.FALLBACK_TO_STORE
            } else {
                InAppReviewResult.ABORTED_INACTIVE
            }
        }
    }

    /**
     * Opens Tempo's Google Play Store listing safely.
     *
     * Tries Google Play directly first (avoiding third-party OEM store choosers), then the
     * Play Store web URL in a browser, then any generic `market://` handler, adding
     * `FLAG_ACTIVITY_NEW_TASK` when called from a non-Activity context.
     *
     * @return `true` if a store or browser activity was launched, `false` if unavailable.
     */
    fun openPlayStoreListing(context: Context): Boolean {
        val packageName = context.packageName
        if (packageName.isNullOrBlank()) return false

        val rawActivity = context.findActivity()
        if (rawActivity != null && (rawActivity.isFinishing || rawActivity.isDestroyed)) {
            return false
        }
        val launchContext = rawActivity ?: context
        val needsNewTask = launchContext !is Activity

        val marketUri = "market://details?id=$packageName".toUri()
        val webUri = "https://play.google.com/store/apps/details?id=$packageName".toUri()
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, marketUri).setPackage(PLAY_STORE_PACKAGE),
            Intent(Intent.ACTION_VIEW, webUri),
            Intent(Intent.ACTION_VIEW, marketUri),
        )

        for (intent in candidates) {
            if (needsNewTask) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                launchContext.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "Store intent unavailable for ${intent.data}: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "Store intent blocked for ${intent.data}: ${e.message}")
            } catch (e: RuntimeException) {
                Log.w(TAG, "Store intent failed for ${intent.data}: ${e.message}")
            }
        }
        return false
    }

    internal fun isActivityActive(activity: Activity): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        val lifecycleOwner = activity as? LifecycleOwner ?: return true
        return lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    tailrec fun Context.findActivity(): Activity? {
        return when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.findActivity()
            else -> null
        }
    }
}
