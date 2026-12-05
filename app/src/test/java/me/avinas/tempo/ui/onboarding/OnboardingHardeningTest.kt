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
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.analytics.OnboardingAction
import me.avinas.tempo.ui.permissions.PermissionScreen
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Assert.assertEquals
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
            compose.onNodeWithText("Every listen,").assertIsDisplayed()
            compose.onNodeWithText("a little more you").assertIsDisplayed()
            compose.onNodeWithText(
                "Automatic listening stats for Spotify, YouTube Music, and 20+ apps — 100% on your device.",
            ).assertIsDisplayed()
            compose.onNodeWithContentDescription("Step 1 of 6").assertIsDisplayed()
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test
    fun howItWorksRendersBackAndProgressAt130PercentFontScale() {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                TempoTheme {
                    HowItWorksScreen(onNext = {}, onBack = {}, onSkip = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Step 2 of 6").assertIsDisplayed()
        compose.onNodeWithText("Here's How It Works").assertIsDisplayed()
        compose.onNodeWithText("Next").assertIsDisplayed()
    }

    @Test
    fun privacyScreenRendersChrome() {
        compose.setContent {
            TempoTheme {
                PrivacyExplainerScreen(onNext = {}, onBack = {}, onSkip = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Step 3 of 6").assertIsDisplayed()
        compose.onNodeWithText("Your Data Stays Here").assertIsDisplayed()
    }

    @Test
    fun permissionScreenRendersChrome() {
        compose.setContent {
            TempoTheme {
                PermissionScreen(onPermissionGranted = {}, onBack = {}, onSkip = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Step 4 of 6").assertIsDisplayed()
        compose.onNodeWithText("Allow Music Detection").assertIsDisplayed()
    }

    @Test
    fun batteryScreenRendersChrome() {
        compose.setContent {
            TempoTheme {
                BatteryOptimizationScreen(onOptimize = {}, onSkip = {}, onBack = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Step 5 of 6").assertIsDisplayed()
        compose.onNodeWithText("Allow Background Running").assertIsDisplayed()
    }

    @Test
    fun animatedOpacitySkipsDelayUnderReducedMotion() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            compose.setContent {
                TempoTheme {
                    AnimatedOpacity(delay = 2000, visible = false) {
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
