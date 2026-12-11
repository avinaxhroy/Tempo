package me.avinas.tempo.ui.onboarding

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The onboarding flow (Welcome, How it works, Setup in each state) at phone size, plus tall
 * captures of the scrolling pages so the whole page can be reviewed in one image.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class OnboardingScreensScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "onboarding_screen_capture"

    private fun capture(name: String, appearance: Int = 0, content: @Composable () -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            compose.setContent { RedesignTestHost(RedesignAppearances[appearance].second, tag) { content() } }
            compose.waitForIdle()
            compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/onboarding_$name.png")
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Composable
    private fun Setup(step: SetupStep, notificationsOn: Boolean = false, problem: SetupProblem? = null) =
        SetupContent(
            step = step,
            notificationsOn = notificationsOn,
            backgroundAllowed = false,
            problem = problem,
            onBack = {},
            onPrimary = {},
            onSecondary = {},
            onTurnOnNotifications = {},
            onFixProblem = {},
        )

    @Test
    fun welcome() = capture("01_welcome") { WelcomeScreen(onGetStarted = {}, onSkip = {}) }

    @Test
    fun welcomeObsidianSilver() = capture("01_welcome_obsidian", appearance = 1) { WelcomeScreen(onGetStarted = {}, onSkip = {}) }

    @Test
    fun howItWorks() = capture("02_how_it_works") { HowItWorksScreen(onNext = {}, onBack = {}) }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun howItWorksFull() = capture("02_how_it_works_full") { HowItWorksScreen(onNext = {}, onBack = {}) }

    @Test
    fun setupNotifications() = capture("03_setup_notifications") { Setup(SetupStep.Notifications) }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun setupNotificationsFull() = capture("03_setup_notifications_full") { Setup(SetupStep.Notifications) }

    @Test
    fun setupBackground() = capture("04_setup_background") { Setup(SetupStep.Background, notificationsOn = true) }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun setupBackgroundNotificationsSkipped() =
        capture("04_setup_background_notif_skipped", appearance = 2) { Setup(SetupStep.Background, notificationsOn = false) }

    @Test
    fun setupNotificationsStillOff() = capture("03_setup_notifications_problem") { Setup(SetupStep.Notifications, problem = SetupProblem.NotificationsStillOff) }

    @Test
    @Config(qualifiers = "de-w360dp-h800dp-xxhdpi")
    fun welcomeGermanSmall() = capture("01_welcome_de_small") { WelcomeScreen(onGetStarted = {}, onSkip = {}) }

    @Test
    @Config(qualifiers = "de-w360dp-h800dp-xxhdpi")
    fun setupGermanSmall() = capture("04_setup_background_de_small") { Setup(SetupStep.Background, notificationsOn = false) }
}
