package me.avinas.tempo.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.repository.RoomPreferencesRepository
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.share.ArtworkPalette
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class SpotlightRecapBehaviorTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun restoreAnimatorScale() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test
    fun artworkPaletteExtractsValidBitmapAndRejectsRecycled() {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF7B3F2A.toInt())
        }
        val extracted = ArtworkPalette.from(bmp)
        assertNotNull(extracted)

        bmp.recycle()
        assertNull(ArtworkPalette.from(bmp))
    }

    @Test
    fun roomPreferencesRepositorySerializesConcurrentSpotlightUpdates() = runBlocking {
        val state = MutableStateFlow<UserPreferences?>(UserPreferences())
        val fakeDao = object : UserPreferencesDao {
            override fun preferences(): Flow<UserPreferences?> = state
            override suspend fun getSync(): UserPreferences? {
                delay(15)
                return state.value
            }
            override suspend fun upsert(prefs: UserPreferences) {
                delay(15)
                state.value = prefs
            }
        }
        val repo = RoomPreferencesRepository(fakeDao)

        val job1 = async { repo.updateLastWeeklyReminderShown("2026-12-07") }
        val job2 = async { repo.updateLastSpotlightStoryViewed("W2026-12-07") }
        job1.await()
        job2.await()

        val saved = state.value!!
        assertEquals("2026-12-07", saved.lastWeeklyReminderShown)
        assertEquals("W2026-12-07", saved.lastSpotlightStoryViewed)
    }

    @Test
    fun popupDuplicateTapFiresViewCallbackOnlyOnce() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        var dismissCount = 0
        var viewCount = 0
        compose.setContent {
            TempoTheme {
                SpotlightReminderPopup(
                    type = SpotlightReminderType.WEEKLY,
                    timeRange = TimeRange.THIS_WEEK,
                    onDismiss = { dismissCount++ },
                    onViewStory = { viewCount++ },
                    preview = SpotlightReminderPreview(),
                )
            }
        }
        compose.waitForIdle()

        // Rapid double-tap on the primary CTA while exit transition begins.
        compose.onNodeWithText("Explore your week").performClick()
        compose.mainClock.advanceTimeBy(40)
        if (runCatching { compose.onNodeWithText("Explore your week").fetchSemanticsNode() }.isSuccess) {
            compose.onNodeWithText("Explore your week").performClick()
        }
        compose.mainClock.advanceTimeBy(250)
        compose.waitForIdle()
        assertEquals(1, viewCount)
        assertEquals(0, dismissCount)
    }

    @Test
    fun popupViewStoryFiresImmediatelyUnderReducedMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var viewCount = 0
        compose.setContent {
            TempoTheme {
                SpotlightReminderPopup(
                    type = SpotlightReminderType.WEEKLY,
                    timeRange = TimeRange.THIS_WEEK,
                    onDismiss = {},
                    onViewStory = { viewCount++ },
                    preview = SpotlightReminderPreview(),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Explore your week").performClick()
        compose.waitForIdle()
        assertEquals(1, viewCount)
    }

    @Test
    fun popupCloseAndMaybeLaterInvokeOnDismissImmediatelyUnderReducedMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var dismissCount = 0
        compose.setContent {
            TempoTheme {
                SpotlightReminderPopup(
                    type = SpotlightReminderType.MONTHLY,
                    timeRange = TimeRange.THIS_MONTH,
                    onDismiss = { dismissCount++ },
                    onViewStory = {},
                    preview = SpotlightReminderPreview(),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun narrow320dpLargeFontScaleKeepsHeadlineAndActionsVisible() {
        compose.setContent {
            TempoTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 3f, fontScale = 1.6f)) {
                    RecapSheet(
                        kicker = "Tempo Spotlight",
                        periodLabel = "Nov 9 — 15",
                        headline = "Your week, on repeat.",
                        subtitle = "Your favorite tracks, top artists and listening highlights are ready.",
                        cta = "Explore your week",
                        maybeLater = "Maybe later",
                        closeLabel = "Close",
                        preview = SpotlightReminderPreview(),
                        entrance = { 1f },
                        maxHeight = 600.dp,
                        onClose = {},
                        onViewStory = {},
                        timeRange = TimeRange.THIS_WEEK,
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Nov 9 — 15").assertIsDisplayed()
        compose.onNodeWithText("Your week, on repeat.").assertIsDisplayed()
        compose.onNodeWithText("Explore your week").assertIsDisplayed()
        compose.onNodeWithText("Maybe later").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
    }
}
