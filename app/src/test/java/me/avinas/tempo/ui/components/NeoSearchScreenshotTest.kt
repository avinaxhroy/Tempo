package me.avinas.tempo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Off-device render check for [NeoSearchBar] and [NeoSearchEmptyState].
 *
 * ./gradlew :app:testDebugUnitTest --tests "*NeoSearchScreenshotTest*" \
 *     -Proborazzi.test.record=true
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class NeoSearchScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val caseTag = "neo_search_case"

    @Test
    fun searchStatesOnDark() {
        val focusRequester = FocusRequester()
        compose.setContent {
            TempoTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .height(300.dp)
                        .testTag(caseTag),
                ) {
                    DeepOceanBackground {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            // 1. Idle History unified console bar
                            NeoSearchBar(
                                query = "",
                                onQueryChange = {},
                                placeholder = "Search history...",
                                trailingActionIcon = Icons.Rounded.Tune,
                                trailingActionContentDescription = "Filter",
                                trailingActionActive = false,
                                onTrailingActionClick = {},
                            )

                            // 2. Active History unified console bar with query + docked filter keycap
                            NeoSearchBar(
                                query = "Radiohead",
                                onQueryChange = {},
                                placeholder = "Search history...",
                                trailingActionIcon = Icons.Rounded.Tune,
                                trailingActionContentDescription = "Filter",
                                trailingActionActive = true,
                                onTrailingActionClick = {},
                            )

                            // 3. Focused standalone NeoSearchBar
                            NeoSearchBar(
                                query = "",
                                onQueryChange = {},
                                placeholder = "Search history...",
                                focusRequester = focusRequester,
                            )

                            // 4. StatsScreen drawer mode with Back bay + recessed seam
                            NeoSearchBar(
                                query = "Daft Punk",
                                onQueryChange = {},
                                placeholder = "Search top songs...",
                                onBack = {},
                            )
                        }
                    }
                }
            }
            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(350)
        compose.waitForIdle()
        compose.onNodeWithTag(caseTag).captureRoboImage("build/outputs/roborazzi/neo_search_states_on_dark.png")
    }

    @Test
    fun searchInDialog() {
        compose.setContent {
            TempoTheme {
                Box(
                    modifier = Modifier
                        .width(328.dp)
                        .background(Color(0xFF0A0E0E))
                        .padding(12.dp)
                        .testTag(caseTag),
                ) {
                    TempoDialogSurface {
                        NeoSearchBar(
                            query = "",
                            onQueryChange = {},
                            placeholder = "Search for the correct version...",
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        NeoSearchBar(
                            query = "Midnight City",
                            onQueryChange = {},
                            placeholder = "Search for the correct version...",
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        NeoSearchEmptyState(
                            title = "No tracks found",
                            compact = true,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(caseTag).captureRoboImage("build/outputs/roborazzi/neo_search_in_dialog.png")
    }
}
