package me.avinas.tempo.ui.spotlight

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.navigation.Screen
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion

@Composable
fun SpotlightScreen(
    navController: NavController,
    viewModel: SpotlightViewModel = hiltViewModel(),
    initialTimeRange: TimeRange? = null,
    directLaunch: Boolean = false
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // For direct launches, show the story overlay immediately so the
    // dashboard never flashes underneath before the story is ready to play.
    // Saveable so rotation neither re-opens a story the user closed (directLaunch) nor drops an open one.
    var showStory by rememberSaveable { mutableStateOf(directLaunch) }

    // System Back closes the active story overlay instead of popping the whole Spotlight screen.
    BackHandler(enabled = showStory) { showStory = false }

    // Apply initial time range if provided (e.g., from reminder)
    LaunchedEffect(initialTimeRange) {
        if (initialTimeRange != null && initialTimeRange != uiState.selectedTimeRange) {
            viewModel.onTimeRangeSelected(initialTimeRange)
        }
    }

    // While a direct launch is still switching from the ViewModel's default range to
    // initialTimeRange, don't treat the previous range's lock/page state as final.
    // This only applies until the requested range has been reached once; afterwards the user
    // may pick any other period without the story overlay waiting for the old one forever.
    var initialRangeReached by rememberSaveable(initialTimeRange) { mutableStateOf(initialTimeRange == null) }
    LaunchedEffect(initialTimeRange, uiState.selectedTimeRange) {
        if (uiState.selectedTimeRange == initialTimeRange) initialRangeReached = true
    }
    val awaitingInitialRange = !initialRangeReached && uiState.selectedTimeRange != initialTimeRange

    // Fallback: dismiss the overlay only if the period itself is locked.
    LaunchedEffect(
        showStory,
        awaitingInitialRange,
        uiState.storyLoading,
        uiState.isStoryLocked,
    ) {
        if (!showStory) return@LaunchedEffect
        if (awaitingInitialRange || uiState.storyLoading) return@LaunchedEffect
        if (uiState.isStoryLocked) {
            showStory = false
        }
    }

    val onShareCard: (SpotlightCardData) -> Unit = { card ->
        navController.navigate(Screen.ShareCanvas.createRoute(card.id))
    }

    val periodLabel = remember(uiState.selectedTimeRange, context) {
        SpotlightPeriodFormatter.periodLabel(context, uiState.selectedTimeRange)
    }

    // Lead artwork thumbnail URL for the story ring preview
    val leadArtUrl: String? = remember(uiState.cards, uiState.storyPages) {
        val storyArt: String? = uiState.storyPages.firstNotNullOfOrNull { page ->
            when (page) {
                is SpotlightStoryPage.TopSongs -> page.topSongImageUrl?.takeIf { it.isNotBlank() }
                is SpotlightStoryPage.TopTrackSetup -> page.topSongImageUrl?.takeIf { it.isNotBlank() }
                is SpotlightStoryPage.TopAlbum -> page.albumArtUrl?.takeIf { it.isNotBlank() }
                is SpotlightStoryPage.TopArtist -> page.topArtistImageUrl?.takeIf { it.isNotBlank() }
                is SpotlightStoryPage.Conclusion -> page.topSongs.firstOrNull()?.imageUrl?.takeIf { it.isNotBlank() }
                    ?: page.topArtists.firstOrNull()?.imageUrl?.takeIf { it.isNotBlank() }
                else -> null
            }
        }
        storyArt ?: uiState.cards.firstNotNullOfOrNull { card ->
            when (card) {
                is SpotlightCardData.ForgottenFavorite -> card.albumArtUrl?.takeIf { it.isNotBlank() }
                is SpotlightCardData.NewObsession -> card.artistImageUrl?.takeIf { it.isNotBlank() }
                is SpotlightCardData.EarlyAdopter -> card.artistImageUrl?.takeIf { it.isNotBlank() }
                is SpotlightCardData.ArtistLoyalty -> card.artistImageUrl?.takeIf { it.isNotBlank() }
                else -> null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SpotlightContent(
            state = uiState,
            periodLabel = periodLabel,
            leadArtUrl = leadArtUrl,
            onBack = { navController.popBackStack() },
            onPlayStory = { if (!uiState.isStoryLocked) showStory = true },
            onRetryStory = viewModel::retryStory,
            onPeriodSelected = viewModel::onTimeRangeSelected,
            onShareCard = onShareCard,
            onOpenArtist = { name -> navController.navigate(Screen.ArtistDetails.createRouteByName(name)) },
        )

        // Fullscreen Story Overlay
        // Trigger analytics once when story playback starts.
        val hideStreaks = me.avinas.tempo.ui.components.LocalHideStreaks.current
        val visibleStoryPages = remember(uiState.storyPages, hideStreaks, uiState.isGamificationEnabled) {
            filterVisibleStoryPages(
                pages = uiState.storyPages,
                hideStreaks = hideStreaks,
                isGamificationEnabled = uiState.isGamificationEnabled,
            )
        }
        val storyPlaying = showStory && !awaitingInitialRange && !uiState.storyLoading && visibleStoryPages.isNotEmpty()
        LaunchedEffect(storyPlaying) {
            if (storyPlaying) {
                viewModel.trackStoryOpened(markMilestones = uiState.isGamificationEnabled)
            }
        }
        val reducedMotion = rememberReducedMotion()
        AnimatedVisibility(
            visible = showStory,
            enter = if (reducedMotion) EnterTransition.None else fadeIn(animationSpec = tween(260)),
            exit = if (reducedMotion) ExitTransition.None else fadeOut(animationSpec = tween(200)),
        ) {
            when {
                awaitingInitialRange || uiState.storyLoading -> StoryOverlayMessage(onClose = { showStory = false }) {
                    CircularProgressIndicator(color = Tempo.colors.accent, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(stringResource(R.string.spotlight_preparing), style = TempoType.title, color = Color.White)
                }
                uiState.storyError || visibleStoryPages.isEmpty() -> StoryOverlayMessage(onClose = { showStory = false }) {
                    Text(stringResource(R.string.story_error_title), style = TempoType.title, color = Color.White, textAlign = TextAlign.Center)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.story_error_subtitle),
                        style = TempoType.body,
                        color = Color.White.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    PrimaryButton(stringResource(R.string.story_retry), onClick = { viewModel.retryStory() })
                }
                else -> SpotlightStoryScreen(
                    storyPages = visibleStoryPages,
                    onClose = { showStory = false }
                )
            }
        }
    }
}

/** Black story stage with a close button, for the moments before or instead of the story. */
@Composable
private fun StoryOverlayMessage(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f))
            .pointerInput(Unit) {},
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(16.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            FrostedIconButton(
                icon = Icons.Default.Close,
                contentDescription = stringResource(R.string.spotlight_recap_close),
                onClick = onClose
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
            content = content,
        )
    }
}
