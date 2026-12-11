package me.avinas.tempo.utils

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.ui.onboarding.dataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RateAppCoordinatorTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val nowMs = 1_700_000_000_000L
    private val eightDaysAgoMs = nowMs - (8L * 24 * 60 * 60 * 1000L)

    @Before
    fun setUp(): Unit = runBlocking {
        context.dataStore.edit { it.clear() }
    }

    @After
    fun tearDown(): Unit = runBlocking {
        context.dataStore.edit { it.clear() }
    }

    @Test
    fun eligibleUserPassesAllGatesOncePerSession() = runBlocking {
        var daoCalls = 0
        val coordinator = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = {
                daoCalls++
                RateAppPreferences.MIN_LISTENING_TIME_MS
            },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )

        assertTrue(coordinator.shouldShow())
        assertEquals(1, daoCalls)
        // Session guard avoids re-scanning DB on subsequent reloads.
        assertFalse(coordinator.shouldShow())
        assertEquals(1, daoCalls)
    }

    @Test
    fun ratedOrMaxDismissalsSuppressBeforeTouchingDb() = runBlocking {
        var daoCalls = 0
        context.dataStore.edit { it[RateAppPreferences.RATED_KEY] = true }

        val ratedCoordinator = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { daoCalls++; 999_999_999L },
            getRealPlayCount = { 999 },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )
        assertFalse(ratedCoordinator.shouldShow())
        assertEquals(0, daoCalls)

        context.dataStore.edit {
            it.clear()
            it[RateAppPreferences.DISMISS_COUNT_KEY] = RateAppPreferences.MAX_DISMISSALS
        }
        val dismissedCoordinator = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { daoCalls++; 999_999_999L },
            getRealPlayCount = { 999 },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )
        assertFalse(dismissedCoordinator.shouldShow())
        assertEquals(0, daoCalls)
    }

    @Test
    fun cooldownAndClockSkewAndInstallAgeBehavior() = runBlocking {
        // 1. Inside 3-day cooldown -> suppressed
        context.dataStore.edit {
            it[RateAppPreferences.LAST_SHOWN_KEY] = nowMs - (2L * 24 * 60 * 60 * 1000L)
        }
        val inCooldown = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { RateAppPreferences.MIN_LISTENING_TIME_MS },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )
        assertFalse(inCooldown.shouldShow())

        // 2. Never shown (0L) even on epoch clock -> allowed; future timestamp (clock skew) fails open
        context.dataStore.edit { it.clear() }
        val epochClock = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { RateAppPreferences.MIN_LISTENING_TIME_MS },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { 0L }, // unreadable install time fails open
            clockMs = { 1_000L },
        )
        assertTrue(epochClock.shouldShow())

        // 3. Install younger than 7 days -> suppressed
        val youngInstall = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { RateAppPreferences.MIN_LISTENING_TIME_MS },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { nowMs - (3L * 24 * 60 * 60 * 1000L) },
            clockMs = { nowMs },
        )
        assertFalse(youngInstall.shouldShow())

        // 4. Backward clock skew on last_shown -> does not permanently lock out
        context.dataStore.edit {
            it[RateAppPreferences.LAST_SHOWN_KEY] = nowMs + 1_000_000_000L
        }
        val skewedClock = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { RateAppPreferences.MIN_LISTENING_TIME_MS },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )
        assertTrue(skewedClock.shouldShow())
    }

    @Test
    fun cancellationMidEvaluationDoesNotBurnSessionCheck() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var attempts = 0
        val coordinator = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = {
                attempts++
                if (attempts == 1) gate.await()
                RateAppPreferences.MIN_LISTENING_TIME_MS
            },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )

        val cancelledJob = async { coordinator.shouldShow() }
        kotlinx.coroutines.delay(10)
        cancelledJob.cancel()
        val caught = runCatching { cancelledJob.await() }.exceptionOrNull()
        assertTrue(caught is CancellationException)

        // Second evaluation still runs because first was cancelled before finishing.
        assertTrue(coordinator.shouldShow())
        assertEquals(2, attempts)
    }

    @Test
    fun daoExceptionFailsSafeWithoutCrashing() = runBlocking {
        val coordinator = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { error("SQLite busy") },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )

        assertFalse(coordinator.shouldShow())
    }

    @Test
    fun displayDispatchAndResumeLifecyclePersistsCleanly() = runBlocking {
        val coordinator = RateAppCoordinator(
            context = context,
            getRealListeningTimeMs = { RateAppPreferences.MIN_LISTENING_TIME_MS },
            getRealPlayCount = { RateAppPreferences.MIN_PLAY_COUNT },
            getFirstInstallTimeMs = { eightDaysAgoMs },
            clockMs = { nowMs },
        )

        assertTrue(coordinator.claimShownSync())
        assertFalse(coordinator.claimShownSync())
        coordinator.recordDisplayed()

        coordinator.markFlowDispatchedSync()
        assertFalse(coordinator.shouldShow())
        assertTrue(coordinator.consumeDispatchedOnResume())
        assertFalse(coordinator.consumeDispatchedOnResume())

        RateAppPreferences.setRated(context, true)
        RateAppPreferences.incrementDismissCount(context)
        val prefs = context.dataStore.data.first()
        assertEquals(nowMs, prefs[RateAppPreferences.LAST_SHOWN_KEY])
        assertEquals(true, prefs[RateAppPreferences.RATED_KEY])
        assertEquals(1, prefs[RateAppPreferences.DISMISS_COUNT_KEY])
    }
}
