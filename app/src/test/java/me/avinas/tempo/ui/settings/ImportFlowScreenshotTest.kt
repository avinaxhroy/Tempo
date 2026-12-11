package me.avinas.tempo.ui.settings

import android.app.Application
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportErrorCard
import me.avinas.tempo.ui.components.importflow.ImportFileHeroCard
import me.avinas.tempo.ui.components.importflow.ImportHowToCard
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.design.BodyText
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import me.avinas.tempo.ui.design.SettingsPageScaffold
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1800dp-xxhdpi", application = Application::class)
class ImportFlowScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun flow() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "flow") {
                val icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(R.drawable.ic_spotify_mark)
                SettingsPageScaffold(title = "Spotify import", onBack = {}) {
                    Column {
                        ImportFileHeroCard(icon, "Import your Spotify history", "Pick the files from your Spotify privacy export.", "Select files", "Start import", "StreamingHistory0.json", {}, {}, {})
                        Spacer(Modifier.height(14.dp))
                        ImportHowToCard("How to get your data") { BodyText("1. Open Spotify account privacy.\n2. Request extended streaming history.") }
                        Spacer(Modifier.height(14.dp))
                        ImportProgressCard(icon, "Importing", "12,400 of 31,000", 0.4f, stats = listOf("Tracks" to "812", "Plays" to "12,400"), onCancel = {})
                        Spacer(Modifier.height(14.dp))
                        ImportCompletedCard("Import complete", listOf("Tracks" to "812", "Plays" to "31,000", "Duplicates" to "40"), {}, warningsTitle = "2 warnings", warnings = listOf("File 3 skipped"), importAnotherLabel = "Import another", onImportAnother = {})
                        Spacer(Modifier.height(14.dp))
                        ImportErrorCard("Import failed", "Could not open file", {}, {})
                    }
                }
            }
        }
        compose.onNodeWithTag("flow").captureRoboImage("build/outputs/roborazzi/liner_settings_import_flow.png")
    }
}
