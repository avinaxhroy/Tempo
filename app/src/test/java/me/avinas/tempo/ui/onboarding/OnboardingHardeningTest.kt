package me.avinas.tempo.ui.onboarding

import android.app.Application
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.analytics.OnboardingAction
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class OnboardingHardeningTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun onboardingViewModelRestoresStepFromSavedStateHandle() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val savedState =
            SavedStateHandle(
                mapOf(OnboardingViewModel.KEY_CURRENT_STEP to OnboardingStep.PERMISSION.name),
            )
        val vm = OnboardingViewModel(context, NoOpAnalyticsTracker(), savedState)
        assertEquals(OnboardingStep.PERMISSION, vm.uiState.value.currentStep)

        vm.goToStep(OnboardingStep.BATTERY, OnboardingAction.NEXT)
        assertEquals(OnboardingStep.BATTERY, vm.uiState.value.currentStep)
        assertEquals(
            OnboardingStep.BATTERY.name,
            savedState.get<String>(OnboardingViewModel.KEY_CURRENT_STEP),
        )

        vm.resetToOnboarding()
        assertEquals(OnboardingStep.WELCOME, vm.uiState.value.currentStep)
    }

    @Test
    fun welcomeScreenDisplaysBrandAndDescription() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        // Disable infinite frame-clock orbit loop so Robolectric trace stays bounded
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            compose.setContent {
                TempoTheme {
                    WelcomeScreen(onGetStarted = {}, onSkip = {})
                }
            }
            compose.waitForIdle()
            compose.onNodeWithText("Tempo").assertIsDisplayed()
            compose.onNodeWithText("Every listen, a little more you").assertIsDisplayed()
            compose.onNodeWithText(
                "Automatic listening stats for Spotify, YouTube Music and 20+ other apps. Your history stays on this phone.",
            ).assertIsDisplayed()
            compose.onNodeWithText("Get started").assertIsDisplayed()
            compose.onNodeWithText("Skip intro").assertIsDisplayed()
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test
    fun howItWorksRendersBackAndProgressAt130PercentFontScale() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        // The now-playing scene loops forever unless motion is reduced.
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            howItWorksAt130()
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    private fun howItWorksAt130() {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                TempoTheme {
                    HowItWorksScreen(onNext = {}, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Step 1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Tempo reads what's playing").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsDisplayed()
    }

    @Test
    fun setupAsksForNotificationAccessFirst() {
        compose.setContent {
            TempoTheme {
                SetupContent(SetupStep.Notifications, notificationsOn = false, backgroundAllowed = false, problem = null, onBack = {}, onPrimary = {}, onSecondary = {}, onTurnOnNotifications = {}, onFixProblem = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Step 2 of 3").assertIsDisplayed()
        compose.onNodeWithText("Turn on notification access").assertIsDisplayed()
        compose.onNodeWithText("Do this later").assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertDoesNotExist()
    }

    @Test
    fun setupKeepsSkippedNotificationAccessReachable() {
        var turnedOn = false
        compose.setContent {
            TempoTheme {
                SetupContent(SetupStep.Background, notificationsOn = false, backgroundAllowed = false, problem = null, onBack = {}, onPrimary = {}, onSecondary = {}, onTurnOnNotifications = { turnedOn = true }, onFixProblem = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Allow background running").assertIsDisplayed()
        compose.onNodeWithText("Off. Tap to turn on").assertIsDisplayed().performClick()
        assertTrue(turnedOn)
    }

    @Test
    fun revealShowsContentAtOnceUnderReducedMotion() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            compose.setContent {
                TempoTheme {
                    Reveal(order = 40) {
                        Text("Immediate content")
                    }
                }
            }
            compose.onNodeWithText("Immediate content").assertIsDisplayed()
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }
}
