package me.avinas.tempo.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Share
import me.avinas.tempo.ui.design.PillBarAction
import me.avinas.tempo.ui.design.PillBarTitle
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.StickyPillBar
import me.avinas.tempo.ui.navigation.TempoBottomNavigation
import me.avinas.tempo.ui.theme.AccentChoice
import me.avinas.tempo.ui.theme.Appearance
import me.avinas.tempo.ui.theme.AppearanceStyle
import me.avinas.tempo.ui.theme.BackgroundMotion
import me.avinas.tempo.ui.theme.BackgroundStyle
import me.avinas.tempo.ui.theme.BaseTheme
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import androidx.compose.runtime.mutableStateOf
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class AppearanceSettingsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val appearances = RedesignAppearances + listOf(
        "frosted_smoke" to Appearance(style = AppearanceStyle.FROSTED, frostedVariant = FrostedGlassStyle.DUSTY_ROSE_SMOKE, motion = BackgroundMotion.OFF),
        "nebula_lilac_gradient" to Appearance(base = BaseTheme.NEBULA, accent = AccentChoice.LILAC, background = BackgroundStyle.GRADIENT, motion = BackgroundMotion.OFF),
    )

    @Test
    fun appearancePage() {
        val current = mutableStateOf(RedesignAppearances.first())
        compose.setContent {
            RedesignTestHost(current.value.second, "appearance") {
                Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    AppearanceSettingsContent(appearance = current.value.second, onChange = {}, onPickPhoto = {}, onReset = {})
                }
            }
        }
        appearances.forEach { entry ->
            current.value = entry
            compose.waitForIdle()
            compose.onNodeWithTag("appearance").captureRoboImage("build/outputs/roborazzi/redesign_appearance_${entry.first}.png")
        }
    }

    /** The sticky pill and the tab bar, collapsed onto their glass: content must take that glass's ink. */
    @Test
    fun barsOnGlass() {
        val current = mutableStateOf(appearances.first())
        compose.setContent {
            RedesignTestHost(current.value.second, "bars") {
                Column(Modifier.fillMaxSize()) {
                    StickyPillBar(collapseProgressProvider = { 1f }) {
                        PillBarAction(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { 1f }, {})
                        PillBarTitle("Blinding Lights", { 1f }, subtitle = "The Weeknd")
                        PillBarAction(Icons.Rounded.Share, "Share", { 1f }, {})
                    }
                    StickyPillBar(collapseProgressProvider = { 1f }) {
                        SearchField(query = "", onQueryChange = {}, placeholder = "Search your history", clearDescription = "Clear", bare = true, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.weight(1f))
                    TempoBottomNavigation(null, {}, {}, {}, {})
                }
            }
        }
        appearances.forEach { entry ->
            current.value = entry
            compose.waitForIdle()
            compose.onNodeWithTag("bars").captureRoboImage("build/outputs/roborazzi/redesign_glass_bars_${entry.first}.png")
        }
    }
}
