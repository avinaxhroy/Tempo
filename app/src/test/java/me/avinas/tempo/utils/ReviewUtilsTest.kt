package me.avinas.tempo.utils

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity
import com.google.android.gms.common.api.Status
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.android.play.core.review.ReviewException
import com.google.android.play.core.review.ReviewInfo
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.testing.FakeReviewManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReviewUtilsTest {

    private fun activeComponentActivity() =
        Robolectric.buildActivity(ComponentActivity::class.java).setup()

    private suspend fun realReviewInfo(context: Context): ReviewInfo =
        FakeReviewManager(context).requestReviewFlow().await()

    @Test
    fun launchInAppReviewFlow_succeedsAndMarksDispatched() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        var dispatched = false

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            onFlowDispatched = { dispatched = true },
            createManager = { ctx -> FakeReviewManager(ctx) },
        )

        assertEquals(InAppReviewResult.COMPLETED, result)
        assertTrue(dispatched)
    }

    @Test
    fun launchInAppReviewFlow_propagatesCancellationDuringRequest() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        val pending = TaskCompletionSource<ReviewInfo>()
        var dispatched = false

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> = pending.task
            override fun launchReviewFlow(a: Activity, info: ReviewInfo): Task<Void> =
                Tasks.forResult(null)
        }

        val job = async {
            ReviewUtils.launchInAppReviewFlow(
                activity = activity,
                onFlowDispatched = { dispatched = true },
                createManager = { manager },
            )
        }
        testSchedulerYield()
        job.cancel()

        val caught = runCatching { job.await() }.exceptionOrNull()
        assertTrue("Expected CancellationException, got $caught", caught is CancellationException)
        assertFalse(dispatched)
    }

    @Test
    fun launchInAppReviewFlow_propagatesCancellationDuringLaunch() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        val info = realReviewInfo(activity)
        val launchPending = TaskCompletionSource<Void>()
        val launchStarted = CompletableDeferred<Unit>()

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> = Tasks.forResult(info)
            override fun launchReviewFlow(a: Activity, reviewInfo: ReviewInfo): Task<Void> {
                launchStarted.complete(Unit)
                return launchPending.task
            }
        }

        val job = async {
            ReviewUtils.launchInAppReviewFlow(
                activity = activity,
                createManager = { manager },
            )
        }
        launchStarted.await()
        job.cancel()

        val caught = runCatching { job.await() }.exceptionOrNull()
        assertTrue("Expected CancellationException, got $caught", caught is CancellationException)
    }

    @Test
    fun launchInAppReviewFlow_timesOutAndFallsBackToStore() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        val pending = TaskCompletionSource<ReviewInfo>()
        var dispatched = false

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> = pending.task
            override fun launchReviewFlow(a: Activity, info: ReviewInfo): Task<Void> =
                Tasks.forResult(null)
        }

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            timeoutMs = 50L,
            onFlowDispatched = { dispatched = true },
            createManager = { manager },
        )

        assertEquals(InAppReviewResult.FALLBACK_TO_STORE, result)
        assertFalse(dispatched)
    }

    @Test
    fun launchInAppReviewFlow_requestFailureFallsBackToStore() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        var dispatched = false

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> =
                Tasks.forException(RuntimeException("Play Store unavailable"))

            override fun launchReviewFlow(a: Activity, info: ReviewInfo): Task<Void> =
                Tasks.forResult(null)
        }

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            onFlowDispatched = { dispatched = true },
            createManager = { manager },
        )

        assertEquals(InAppReviewResult.FALLBACK_TO_STORE, result)
        assertFalse(dispatched)
    }

    @Test
    fun launchInAppReviewFlow_factoryExceptionFallsBackToStore() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            createManager = { throw IllegalStateException("Binder unavailable") },
        )

        assertEquals(InAppReviewResult.FALLBACK_TO_STORE, result)
    }

    @Test
    fun launchInAppReviewFlow_immediateLaunchFailureDoesNotMarkDispatched() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        val info = realReviewInfo(activity)
        var dispatched = false

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> = Tasks.forResult(info)
            override fun launchReviewFlow(a: Activity, reviewInfo: ReviewInfo): Task<Void> =
                Tasks.forException(IllegalStateException("Immediate failure"))
        }

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            onFlowDispatched = { dispatched = true },
            createManager = { manager },
        )

        assertEquals(InAppReviewResult.FALLBACK_TO_STORE, result)
        assertFalse(dispatched)
    }

    @Test
    fun launchInAppReviewFlow_asyncLaunchFailureFallsBackToStore() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        val info = realReviewInfo(activity)

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> = Tasks.forResult(info)
            override fun launchReviewFlow(a: Activity, reviewInfo: ReviewInfo): Task<Void> =
                TaskCompletionSource<Void>().apply {
                    setException(ReviewException(Status.RESULT_INTERNAL_ERROR.statusCode))
                }.task
        }

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            createManager = { manager },
        )

        assertEquals(InAppReviewResult.FALLBACK_TO_STORE, result)
    }

    @Test
    fun launchInAppReviewFlow_finishingActivityAbortsWithoutCallingManager() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        activity.finish()
        var managerCreated = false

        val result = ReviewUtils.launchInAppReviewFlow(
            activity = activity,
            createManager = {
                managerCreated = true
                FakeReviewManager(it)
            },
        )

        assertEquals(InAppReviewResult.ABORTED_INACTIVE, result)
        assertFalse(managerCreated)
    }

    @Test
    fun launchInAppReviewFlow_activityStoppedMidRequestAbortsWithoutLaunching() = runBlocking {
        val controller = activeComponentActivity()
        val activity = controller.get()
        val info = realReviewInfo(activity)
        val pending = TaskCompletionSource<ReviewInfo>()
        var launchCalled = false
        var dispatched = false

        val manager = object : ReviewManager {
            override fun requestReviewFlow(): Task<ReviewInfo> = pending.task
            override fun launchReviewFlow(a: Activity, reviewInfo: ReviewInfo): Task<Void> {
                launchCalled = true
                return Tasks.forResult(null)
            }
        }

        val deferred = async {
            ReviewUtils.launchInAppReviewFlow(
                activity = activity,
                onFlowDispatched = { dispatched = true },
                createManager = { manager },
            )
        }
        testSchedulerYield()
        controller.pause().stop()
        pending.setResult(info)

        val result = deferred.await()
        assertEquals(InAppReviewResult.ABORTED_INACTIVE, result)
        assertFalse(launchCalled)
        assertFalse(dispatched)
    }

    @Test
    fun openPlayStoreListing_targetsVendingFirstAndOmitsNewTaskForActivity() {
        val launched = mutableListOf<Intent>()
        val activity = object : Activity() {
            override fun startActivity(intent: Intent) {
                launched += intent
            }

            override fun getPackageName(): String = "me.avinas.tempo"
        }

        val opened = ReviewUtils.openPlayStoreListing(activity)

        assertTrue(opened)
        assertEquals(1, launched.size)
        assertEquals("com.android.vending", launched[0].`package`)
        assertEquals("market://details?id=me.avinas.tempo", launched[0].dataString)
        assertEquals(0, launched[0].flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun openPlayStoreListing_fallsBackToWebThenGenericMarketAndReturnsFalseWhenAllUnavailable() {
        val attempts = mutableListOf<Intent>()
        val context = object : ContextWrapper(
            androidx.test.core.app.ApplicationProvider.getApplicationContext()
        ) {
            override fun startActivity(intent: Intent) {
                attempts += intent
                when {
                    intent.`package` == "com.android.vending" ->
                        throw SecurityException("Play Store disabled")
                    intent.data?.scheme == "https" ->
                        throw ActivityNotFoundException("No browser")
                }
            }
        }

        val openedGenericMarket = ReviewUtils.openPlayStoreListing(context)
        assertTrue(openedGenericMarket)
        assertEquals(3, attempts.size)
        assertEquals("com.android.vending", attempts[0].`package`)
        assertEquals("https://play.google.com/store/apps/details?id=${context.packageName}", attempts[1].dataString)
        assertEquals("market://details?id=${context.packageName}", attempts[2].dataString)
        assertEquals(null, attempts[2].`package`)
        attempts.forEach { intent ->
            assertNotEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val allMissingContext = object : ContextWrapper(
            androidx.test.core.app.ApplicationProvider.getApplicationContext()
        ) {
            override fun startActivity(intent: Intent) {
                throw ActivityNotFoundException("Nothing installed")
            }
        }
        assertFalse(ReviewUtils.openPlayStoreListing(allMissingContext))
    }

    @Test
    fun openPlayStoreListing_finishingActivityReturnsFalseWithoutLaunching() {
        val controller = activeComponentActivity()
        val activity = controller.get()
        activity.finish()

        assertFalse(ReviewUtils.openPlayStoreListing(activity))
    }

    private suspend fun testSchedulerYield() {
        kotlinx.coroutines.delay(10)
    }
}
