package me.avinas.tempo.ui.spotlight

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R

/**
 * One story slide, drawn.
 *
 * Shared by the playback pager, the share sheet carousel, and the offscreen capture source.
 */
@Composable
fun SpotlightStoryPageContent(
    page: SpotlightStoryPage,
    showWatermark: Boolean = true,
    conclusionItemCount: Int = 5,
) {
    val slideColors = LocalStorySlideColors.current ?: remember(page) { spotlightStoryColors(page) }
    CompositionLocalProvider(LocalStorySlideColors provides slideColors) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (page) {
                is SpotlightStoryPage.ListeningMinutes -> ListeningMinutesPage(page)
                is SpotlightStoryPage.ListeningStreak -> ListeningStreakPage(page)
                is SpotlightStoryPage.ListeningClock -> ListeningClockPage(page)
                is SpotlightStoryPage.TopArtist -> TopArtistPage(page)
                is SpotlightStoryPage.TopAlbum -> TopAlbumPage(page)
                is SpotlightStoryPage.TopTrackSetup -> TopTrackSetupPage(page)
                is SpotlightStoryPage.TopSongs -> TopSongsPage(page)
                is SpotlightStoryPage.DiscoveryCount -> DiscoveryCountPage(page)
                is SpotlightStoryPage.AudioMood -> AudioMoodPage(page)
                is SpotlightStoryPage.WeekdayVsWeekend -> WeekdayVsWeekendPage(page)
                is SpotlightStoryPage.BingeSession -> BingeSessionPage(page)
                is SpotlightStoryPage.TimeOfDayVibes -> TimeOfDayVibesPage(page)
                is SpotlightStoryPage.BadgesEarned -> BadgesEarnedPage(page)
                is SpotlightStoryPage.LevelUp -> LevelUpPage(page)
                is SpotlightStoryPage.TitleEarned -> TitleEarnedPage(page)
                is SpotlightStoryPage.TopGenres -> TopGenresPage(page)
                is SpotlightStoryPage.Personality -> PersonalityPage(page)
                is SpotlightStoryPage.Conclusion -> ConclusionPage(page, itemCount = conclusionItemCount)
            }

            if (showWatermark) {
                StoryWatermark(modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
            }
        }
    }
}

/**
 * The story's credit line, rendered with theme-aware ink and no dark smudge shadow on light themes.
 */
@Composable
fun StoryWatermark(modifier: Modifier = Modifier) {
    val shadow = storyAdaptiveShadow(
        color = Color.Black.copy(alpha = 0.45f),
        offset = Offset(0f, 2f),
        blurRadius = 4f,
    )
    Text(
        text = stringResource(R.string.spotlight_story_watermark),
        style = MaterialTheme.typography.labelMedium.copy(
            fontWeight = FontWeight.Bold,
            shadow = shadow,
        ),
        color = storyInk(0.62f),
        modifier = modifier,
    )
}
