package me.avinas.tempo.ui.onboarding

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.ui.permissions.PermissionScreen
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Visual captures for onboarding steps 1-5 at phone viewport size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class OnboardingScreensScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "onboarding_screen_capture"

    private fun captureWithReducedMotion(
        outputPath: String,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            compose.setContent {
                TempoTheme {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .testTag(tag),
                    ) {
                        content()
                    }
                }
            }
            compose.waitForIdle()
            compose.onNodeWithTag(tag).captureRoboImage(outputPath)
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test
    fun captureWelcomeScreen() {
        captureWithReducedMotion("build/outputs/roborazzi/onboarding_01_welcome.png") {
            WelcomeScreen(onGetStarted = {}, onSkip = {})
        }
    }

    @Test
    fun captureHowItWorksScreen() {
        captureWithReducedMotion("build/outputs/roborazzi/onboarding_02_how_it_works.png") {
            HowItWorksScreen(onNext = {}, onBack = {}, onSkip = {})
        }
    }

    @Test
    fun capturePrivacyExplainerScreen() {
        captureWithReducedMotion("build/outputs/roborazzi/onboarding_03_privacy.png") {
            PrivacyExplainerScreen(onNext = {}, onBack = {}, onSkip = {})
        }
    }

    @Test
    fun capturePermissionScreen() {
        captureWithReducedMotion("build/outputs/roborazzi/onboarding_04_permission.png") {
            PermissionScreen(onPermissionGranted = {}, onBack = {}, onSkip = {})
        }
    }

    @Test
    fun captureBatteryOptimizationScreen() {
        captureWithReducedMotion("build/outputs/roborazzi/onboarding_05_battery.png") {
            BatteryOptimizationScreen(onOptimize = {}, onSkip = {}, onBack = {})
        }
    }
}
