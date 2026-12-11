package me.avinas.tempo.ui.spotlight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.design.ArtBackdrop
import me.avinas.tempo.ui.design.Artwork
import me.avinas.tempo.ui.design.CardShapes
import me.avinas.tempo.ui.design.FloatingPeriodPill
import me.avinas.tempo.ui.design.FloatingPillClearance
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.Masthead
import me.avinas.tempo.ui.design.MastheadAction
import me.avinas.tempo.ui.design.PillBarAction
import me.avinas.tempo.ui.design.PillBarTitle
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.ProgressLine
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.SectionTitle
import me.avinas.tempo.ui.design.SkeletonBox
import me.avinas.tempo.ui.design.StickyPillBar
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.currentLocale
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.design.rememberContentBottomPadding
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.home.HomePeriods
import me.avinas.tempo.ui.home.periodTabLabel
import me.avinas.tempo.ui.theme.Tempo

/**
 * Spotlight, read like the sleeve of the period's record: the story is the cover and leads the
 * page; the findings under it are its liner notes, each drawn as a real-world object
 * (SpotlightCards.kt), in a fixed reading order.
 */
@Composable
fun SpotlightContent(
    state: SpotlightUiState,
    periodLabel: String,
    leadArtUrl: String?,
    onBack: () -> Unit,
    onPlayStory: () -> Unit,
    onRetryStory: () -> Unit,
    onPeriodSelected: (TimeRange) -> Unit,
    onShareCard: (SpotlightCardData) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
    countdown: StoryCountdown? = remember(state.selectedTimeRange) { storyCountdown(state.selectedTimeRange) },
    listState: LazyListState = rememberLazyListState(),
) {
    val margin = TempoSpace.screenMargin()
    val bottomInset = rememberContentBottomPadding(withNavBar = false, extra = 16.dp)
    val findings = remember(state.cards) { spotlightReadingOrder(state.cards) }
    val storyFailed = !state.isStoryLocked && !state.storyLoading && state.storyError
    val nothingToTell = storyFailed && findings.isEmpty()
    val backdropState = rememberFrostedBackdropState()

    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().frostedBackdropSource(backdropState)) {
            ArtBackdrop(leadArtUrl, Modifier.fillMaxSize(), drift = true, fullScreen = true)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(bottom = bottomInset + FloatingPillClearance),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "top") {
                    val (headline, serif) = spotlightHeadline(state.selectedTimeRange)
                    Column(Modifier.readingColumn(margin)) {
                        MastheadAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), onBack, Modifier.offset(x = (-12).dp))
                        Masthead(headline = serifHeadline(headline, serif), kicker = stringResource(R.string.spotlight_title), modifier = Modifier.padding(top = 0.dp))
                    }
                }

                if (state.isLoading) {
                    item(key = "skeleton") { SpotlightSkeleton(Modifier.readingColumn(margin).padding(top = 20.dp)) }
                    return@LazyColumn
                }

                if (!nothingToTell) {
                    item(key = "story") {
                        StoryCover(
                            state = state,
                            periodLabel = periodLabel,
                            artUrl = leadArtUrl,
                            countdown = countdown,
                            onPlay = onPlayStory,
                            onRetry = onRetryStory,
                            modifier = Modifier.readingColumn(margin).padding(top = 20.dp),
                        )
                    }
                }

                if (!nothingToTell) {
                    item(key = "findings_title") {
                        SectionTitle(stringResource(R.string.ln_spotlight_findings), Modifier.readingColumn(margin).padding(top = 28.dp))
                    }
                }

                if (findings.isEmpty()) {
                    item(key = "findings_empty") {
                        InlineMessage(
                            icon = Icons.Rounded.Headphones,
                            text = stringResource(R.string.ln_spotlight_findings_empty),
                            modifier = Modifier.readingColumn(margin).padding(top = if (nothingToTell) 24.dp else 8.dp),
                        )
                    }
                } else {
                    items(findings, key = { it.id }) { card ->
                        FindingCard(
                            card = card,
                            onShare = { onShareCard(card) },
                            onOpenArtist = onOpenArtist,
                            modifier = Modifier.readingColumn(margin).padding(top = 16.dp).animateItem(),
                        )
                    }
                    item(key = "footer") {
                        Text(
                            stringResource(R.string.ln_spotlight_footer),
                            style = TempoType.phrase,
                            color = Tempo.colors.textTertiary,
                            modifier = Modifier.readingColumn(margin).padding(top = 28.dp),
                        )
                    }
                }
            }
        }

        val density = LocalDensity.current
        val collapseStartPx = with(density) { 56.dp.toPx() }
        val collapseRangePx = with(density) { 40.dp.toPx() }
        val collapseState = remember(listState, collapseStartPx, collapseRangePx) {
            derivedStateOf {
                if (listState.firstVisibleItemIndex > 0) 1f
                else ((listState.firstVisibleItemScrollOffset - collapseStartPx) / collapseRangePx).coerceIn(0f, 1f)
            }
        }
        val collapseProgress: () -> Float = { collapseState.value }
        val showPill by remember(collapseState) { derivedStateOf { collapseState.value > 0f } }
        if (showPill) {
            CompositionLocalProvider(LocalFrostedBackdrop provides backdropState) {
                StickyPillBar(collapseProgress, Modifier.align(Alignment.TopCenter).widthIn(max = TempoSpace.contentMaxWidth + 16.dp)) {
                    PillBarAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), collapseProgress, onBack)
                    PillBarTitle(
                        title = stringResource(R.string.spotlight_title),
                        subtitle = periodLabel,
                        collapseProgressProvider = collapseProgress,
                        leading = { Artwork(leadArtUrl, 28.dp, fallbackText = "♪") },
                    )
                    Spacer(Modifier.width(48.dp))
                }
            }
        }

        CompositionLocalProvider(LocalFrostedBackdrop provides backdropState) {
            FloatingPeriodPill(
                options = HomePeriods,
                selected = state.selectedTimeRange,
                label = { periodTabLabel(it) },
                onSelect = onPeriodSelected,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = margin).padding(bottom = bottomInset),
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// The cover: the story, as the first print of the series
// ──────────────────────────────────────────────────────────────

@Composable
private fun StoryCover(
    state: SpotlightUiState,
    periodLabel: String,
    artUrl: String?,
    countdown: StoryCountdown?,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cover = when {
        state.isStoryLocked -> CoverState.Locked(state.storyLockMessage.ifBlank { stringResource(R.string.spotlight_unlocks_end_of_period) }, countdown)
        state.storyLoading -> CoverState.Composing
        state.storyError -> CoverState.Failed(onRetry)
        else -> CoverState.Ready(onPlay)
    }
    SpotlightCoverScene(
        title = periodLabel,
        kicker = stringResource(R.string.sp_p_story),
        artUrl = artUrl,
        state = cover,
        modifier = modifier,
    )
}

// ──────────────────────────────────────────────────────────────
// Findings: each one a real-world object (SpotlightCards.kt)
// ──────────────────────────────────────────────────────────────

@Composable
private fun FindingCard(
    card: SpotlightCardData,
    onShare: () -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        when (card) {
            is SpotlightCardData.CosmicClock -> DashboardCosmicClockCard(card, onShareClick = onShare)
            is SpotlightCardData.WeekendWarrior -> DashboardWeekendWarriorCard(card, onShareClick = onShare)
            is SpotlightCardData.ForgottenFavorite -> DashboardForgottenFavoriteCard(card, onShareClick = onShare)
            is SpotlightCardData.DeepDive -> DashboardDeepDiveCard(card, onShareClick = onShare)
            is SpotlightCardData.NewObsession -> DashboardNewObsessionCard(card, onShareClick = onShare, onOpen = { onOpenArtist(card.artistName) })
            is SpotlightCardData.EarlyAdopter -> DashboardEarlyAdopterCard(card, onShareClick = onShare, onOpen = { onOpenArtist(card.artistName) })
            is SpotlightCardData.ArtistLoyalty -> DashboardArtistLoyaltyCard(card, onShareClick = onShare, onOpen = { onOpenArtist(card.artistName) })
            is SpotlightCardData.Discovery -> DashboardDiscoveryCard(card, onShareClick = onShare)
            is SpotlightCardData.ListeningPeak -> DashboardListeningPeakCard(card, onShareClick = onShare)
        }
    }
}

@Composable
private fun SpotlightSkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonBox(Modifier.fillMaxWidth().height(124.dp), CardShapes.hero)
        Spacer(Modifier.height(36.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.4f).heightIn(min = 22.dp), TempoShapes.sm)
        Spacer(Modifier.height(16.dp))
        repeat(2) {
            SkeletonBox(Modifier.fillMaxWidth().height(260.dp), CardShapes.card)
            Spacer(Modifier.height(12.dp))
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Copy helpers
// ──────────────────────────────────────────────────────────────

/** The masthead uses Home's headline, so the serif word is the period, as on Home and Stats. */
@Composable
private fun spotlightHeadline(range: TimeRange): Pair<String, String> = when (range) {
    TimeRange.THIS_MONTH -> stringResource(R.string.ln_home_headline_month) to stringResource(R.string.ln_home_headline_month_serif)
    TimeRange.THIS_YEAR -> stringResource(R.string.ln_home_headline_year) to stringResource(R.string.ln_home_headline_year_serif)
    TimeRange.ALL_TIME -> stringResource(R.string.ln_home_headline_all) to stringResource(R.string.ln_home_headline_all_serif)
    else -> stringResource(R.string.ln_home_headline_week) to stringResource(R.string.ln_home_headline_week_serif)
}
