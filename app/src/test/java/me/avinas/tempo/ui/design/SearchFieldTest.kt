package me.avinas.tempo.ui.design

import android.app.Application
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class SearchFieldTest {
    @get:Rule
    val compose = createComposeRule()

    private var query by mutableStateOf("")
    private var filterClicks = 0

    private fun show() = compose.setContent {
        RedesignTestHost(RedesignAppearances.first().second, "search") {
            androidx.compose.foundation.layout.Row {
                SearchField(query = query, onQueryChange = { query = it }, placeholder = "Find a play", clearDescription = "Clear search", modifier = androidx.compose.ui.Modifier.weight(1f))
                FieldButton(icon = Icons.Rounded.Tune, contentDescription = "Filters", onClick = { filterClicks++ })
            }
        }
    }

    @Test
    fun placeholderShowsUntilThereIsText() {
        show()
        compose.onNodeWithText("Find a play").assertExists()
        compose.onNode(hasSetTextAction(), useUnmergedTree = true).performTextInput("abc")
        compose.waitForIdle()
        assertEquals("abc", query)
        compose.onNodeWithText("Find a play").assertDoesNotExist()
    }

    @Test
    fun clearEmptiesTheQuery() {
        query = "karan"
        show()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.waitForIdle()
        assertEquals("", query)
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun clearIsAbsentWhenEmpty() {
        show()
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun fieldButtonClicks() {
        show()
        compose.onNodeWithContentDescription("Filters").performClick()
        assertEquals(1, filterClicks)
    }
}
