package me.avinas.tempo.ui.home.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    qualifiers = "w320dp-h640dp-xxhdpi",
    application = android.app.Application::class
)
class RateAppPopupBehaviorTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun restoreAnimatorScale() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test
    fun tappingReviewCallsOnRateImmediatelyWhileKeepingCardVisibleForSubmission() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        var rateCount = 0
        var dismissCount = 0
        var submitting by mutableStateOf(false)
        compose.setContent {
            TempoTheme {
                RateAppPopup(
                    isSubmitting = submitting,
                    onDismiss = { dismissCount++ },
                    onRate = {
                        rateCount++
                        submitting = true
                    }
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Leave a review").performClick()
        compose.waitForIdle()

        // Must invoke immediately so HomeScreen starts Play Review IPC while card shows spinner.
        assertEquals(1, rateCount)
        compose.onNodeWithContentDescription("Opening review…").assertIsDisplayed().assertIsNotEnabled()

        // While Play Review is launching, Close and Maybe later must not trigger dismissal.
        compose.onNodeWithContentDescription("Close").assertIsNotEnabled()
        compose.onNodeWithText("Maybe later").assertIsNotEnabled()
        assertEquals(0, dismissCount)
    }

    @Test
    fun animatedDismissFiresOnDismissOnlyOnceAcrossRapidDoubleTap() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        var dismissCount = 0
        compose.setContent {
            TempoTheme {
                RateAppPopup(
                    onDismiss = { dismissCount++ },
                    onRate = {}
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Maybe later").performClick()
        compose.mainClock.advanceTimeBy(40)
        if (runCatching { compose.onNodeWithText("Maybe later").fetchSemanticsNode() }.isSuccess) {
            compose.onNodeWithText("Maybe later").performClick()
        }
        compose.mainClock.advanceTimeBy(250)
        compose.waitForIdle()

        assertEquals(1, dismissCount)
    }

    @Test
    fun tappingReviewDuringDismissExitAnimationDoesNotInvokeOnRate() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        var dismissCount = 0
        var rateCount = 0
        compose.setContent {
            TempoTheme {
                RateAppPopup(
                    onDismiss = { dismissCount++ },
                    onRate = { rateCount++ }
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Maybe later").performClick()
        compose.mainClock.advanceTimeBy(40)
        if (runCatching { compose.onNodeWithText("Leave a review").fetchSemanticsNode() }.isSuccess) {
            compose.onNodeWithText("Leave a review").performClick()
        }
        compose.mainClock.advanceTimeBy(250)
        compose.waitForIdle()

        assertEquals(1, dismissCount)
        assertEquals(0, rateCount)
    }

    @Test
    fun closeAndMaybeLaterInvokeOnDismissImmediatelyUnderReducedMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var dismissCount = 0
        compose.setContent {
            TempoTheme {
                RateAppPopup(
                    onDismiss = { dismissCount++ },
                    onRate = {}
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()

        assertEquals(1, dismissCount)
    }

    @Test
    fun maybeLaterInvokesOnDismissImmediatelyUnderReducedMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var dismissCount = 0
        compose.setContent {
            TempoTheme {
                RateAppPopup(
                    onDismiss = { dismissCount++ },
                    onRate = {}
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Maybe later").performClick()
        compose.waitForIdle()

        assertEquals(1, dismissCount)
    }

    @Test
    fun submittingStateExposesAccessibleLabelAndBlocksActions() {
        var rateCount = 0
        compose.setContent {
            TempoTheme {
                ReviewCard(
                    compact = false,
                    maxHeight = 680.dp,
                    entrance = 1f,
                    isSubmitting = true,
                    onRate = { rateCount++ },
                    onDismiss = {}
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Leave a review").assertDoesNotExist()
        compose.onNodeWithContentDescription("Opening review…")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close").assertIsNotEnabled()
        compose.onNodeWithText("Maybe later").assertIsNotEnabled()
        assertEquals(0, rateCount)
    }

    @Test
    fun narrow320dpPhone284dpCardLargeFontScaleKeepsHeadlineBodyAndActionsVisible() {
        compose.setContent {
            TempoTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 3f, fontScale = 1.6f)) {
                    Box(Modifier.width(284.dp)) {
                        ReviewCard(
                            compact = true,
                            maxHeight = 600.dp,
                            entrance = 1f,
                            isSubmitting = false,
                            onRate = {},
                            onDismiss = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("TEMPO · GOOGLE PLAY").assertIsDisplayed()
        compose.onNodeWithText("Enjoying Tempo?").assertIsDisplayed()
        compose.onNodeWithText("Leave a quick note on Google Play.").assertIsDisplayed()
        compose.onNodeWithText("Leave a review").assertIsDisplayed()
        compose.onNodeWithText("Maybe later").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
    }
}
