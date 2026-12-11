package me.avinas.tempo.ui.onboarding

import android.app.Application
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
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
 * Frames from inside the onboarding motion, at fixed times on a paused clock, so the choreography
 * can be reviewed as a strip (`onboarding_motion_*_<ms>.png`) instead of only the end state.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class OnboardingMotionFramesTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "motion"

    private fun frames(name: String, times: List<Long>) {
        var last = 0L
        times.forEach { t ->
            compose.mainClock.advanceTimeBy(t - last)
            last = t
            compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/onboarding_motion_${name}_$t.png")
        }
    }

    @Test
    fun nowPlayingStory() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                Box(Modifier.fillMaxSize().padding(24.dp)) { NowPlayingScene() }
            }
        }
        frames("scene", listOf(300, 700, 1500, 2300, 2500, 3100, 4200, 5200))
    }

    @Test
    fun recordSettles() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                Box(Modifier.fillMaxSize().padding(24.dp)) { RecordScene() }
            }
        }
        frames("record", listOf(150, 350, 600, 800, 1200, 2400))
    }

    @Test
    fun stepTransition() {
        compose.mainClock.autoAdvance = false
        var screen by mutableIntStateOf(1)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                AnimatedContent(targetState = screen, transitionSpec = { EnterTransition.None togetherWith ExitTransition.None }, label = "test") { s ->
                    OnboardingStepHost(scope = this, forward = true) {
                        if (s == 1) {
                            HowItWorksScreen(onNext = {}, onBack = {})
                        } else {
                            SetupContent(SetupStep.Notifications, false, false, null, {}, {}, {}, {}, {})
                        }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(2000)
        screen = 2
        frames("transition", listOf(16, 120, 240, 360, 520, 800))
    }
}
