package me.avinas.tempo.ui.home.components

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.R
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PeriodComparison
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.details.conditionedAccent
import me.avinas.tempo.ui.home.TodaysOverviewUiState
import me.avinas.tempo.ui.home.TodaysOverviewViewModel
import me.avinas.tempo.ui.stats.StatsShareDialog
import me.avinas.tempo.ui.stats.StatsTab
import me.avinas.tempo.ui.theme.CaptionSmall
import me.avinas.tempo.ui.theme.DisplayFontFamily
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassBorderStrong
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.GlassShadowTeal
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/* Contrast-safe rank medal accents on dark glass */
private val RankGold = Color(0xFFFFD479)
private val RankSilver = Color(0xFFC7CCD4)
private val RankBronze = Color(0xFFE0A475)

/* Composite color of GlassFrostSoft over dark glass, used as WCAG AA contrast reference */
private val DarkPillSurfaceArgb = Color(0xFF1D2222).toArgb()

/**
 * Fullscreen Today screen route hosted in NavHost so predictive Back, drill-down
 * back stack preservation, pull-to-refresh, and midnight rollover work natively.
 */
@Composable
fun TodaysOverviewScreen(
    onNavigateBack: () -> Unit,
    onViewAllStats: () -> Unit,
    onNavigateToTrack: (Long) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onViewAllTimeStats: () -> Unit = onViewAllStats,
    viewModel: TodaysOverviewViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    TodaysOverviewContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onViewAllStats = onViewAllStats,
        onViewAllTimeStats = onViewAllTimeStats,
        onNavigateToTrack = onNavigateToTrack,
        onNavigateToArtist = onNavigateToArtist,
        onRefresh = viewModel::refresh,
        onRetry = viewModel::retry,
        onSortBySelected = viewModel::onSortBySelected,
        onToggleShowAllTracks = viewModel::onToggleShowAllTracks,
        onToggleShowAllArtists = viewModel::onToggleShowAllArtists,
        currentDate = uiState.currentDate,
        currentHour = uiState.currentHour,
    )
}

/**
 * Pure, state-driven Today screen layout. Supports single-column phone and
 * restructured two-column tablet layouts, accessible WCAG AA contrast,
 * >= 11sp typography floor, and deterministic testing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodaysOverviewContent(
    uiState: TodaysOverviewUiState,
    onNavigateBack: () -> Unit,
    onViewAllStats: () -> Unit,
    onNavigateToTrack: (Long) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onRefresh: () -> Unit,
    onSortBySelected: (SortBy) -> Unit,
    onToggleShowAllTracks: () -> Unit,
    onToggleShowAllArtists: () -> Unit,
    modifier: Modifier = Modifier,
    onViewAllTimeStats: () -> Unit = onViewAllStats,
    onRetry: () -> Unit = onRefresh,
    currentDate: LocalDate = LocalDate.now(),
    currentHour: Int = LocalTime.now().hour,
    initialAccent: Color? = null,
    scrollState: ScrollState = rememberScrollState(),
) {
    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val reducedMotion = rememberReducedMotion()
    var showShareDialog by remember { mutableStateOf(false) }

    val topArtUrl = remember(uiState.topTracks, uiState.topArtists) {
        uiState.topTracks.firstOrNull()?.albumArtUrl?.takeIf { it.isNotBlank() }
            ?: uiState.topArtists.firstOrNull()?.imageUrl?.takeIf { it.isNotBlank() }
    }
    val accent = rememberTodayAccentColor(imageUrl = topArtUrl, initialAccent = initialAccent)

    val locale = Locale.getDefault()
    val dateLabel = remember(currentDate, locale) {
        currentDate.format(DateTimeFormatter.ofPattern("MMMM d", locale))
    }
    val shortDateLabel = remember(currentDate, locale) {
        currentDate.format(DateTimeFormatter.ofPattern("MMM d", locale)).uppercase(locale)
    }

    val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val showCollapsedTitle by remember(scrollState) {
        derivedStateOf {
            headerHeightPx > 0 && scrollState.value >= (headerHeightPx * 0.55f).toInt()
        }
    }

    val headerScrimAlpha by animateFloatAsState(
        targetValue = if (showCollapsedTitle) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "overviewHeaderScrim",
    )

    val pullToRefreshState = rememberPullToRefreshState()
    val hasPlays = (uiState.overview?.totalPlayCount ?: 0) > 0

    DeepOceanBackground(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 840.dp
            val maxContentWidth = if (isExpanded) 1040.dp else 640.dp

            ArtAtmosphereLayer(
                artUrl = topArtUrl,
                tint = accent,
            )

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = onRefresh,
                state = pullToRefreshState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = uiState.isRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = statusTopDp + 64.dp),
                    )
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                // Scroll covers full viewport width so tablet gutters remain draggable/scrollable.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = maxContentWidth)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .navigationBarsPadding()
                            .padding(
                                top = statusTopDp + 66.dp,
                                bottom = 32.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (isExpanded) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { if (it.height > 0) headerHeightPx = it.height },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    TodaysEditorialHeader(
                                        shortDateLabel = shortDateLabel,
                                        accent = accent,
                                    )
                                }
                                if (uiState.topTracks.isNotEmpty() || uiState.topArtists.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(16.dp))
                                    TodaySortControlRow(
                                        sortBy = uiState.sortBy,
                                        accent = accent,
                                        onSortBySelected = onSortBySelected,
                                        modifier = Modifier.widthIn(max = 260.dp),
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { if (it.height > 0) headerHeightPx = it.height },
                            ) {
                                TodaysEditorialHeader(
                                    shortDateLabel = shortDateLabel,
                                    accent = accent,
                                )
                            }
                        }

                        if (uiState.error != null) {
                            TodaysErrorStrip(onRetry = onRetry)
                        }

                        if (!hasPlays && !uiState.isLoading) {
                            TodaysEmptyCard(
                                accent = accent,
                                onViewAllTimeStats = onViewAllTimeStats,
                            )
                        } else if (isExpanded) {
                            // Tablet / unfolded two-column dashboard layout
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    uiState.overview?.let { overview ->
                                        HeroListeningCard(
                                            overview = overview,
                                            periodComparison = uiState.periodComparison,
                                            accent = accent,
                                        )
                                    }
                                    if (uiState.hourlyDistribution.isNotEmpty()) {
                                        PeakHoursCard(
                                            hourlyDistribution = uiState.hourlyDistribution,
                                            currentHour = currentHour,
                                            is24Hour = is24Hour,
                                            accent = accent,
                                        )
                                    }
                                    FooterActions(
                                        accent = accent,
                                        onShare = { showShareDialog = true },
                                        onViewAllStats = onViewAllStats,
                                        canShare = hasPlays,
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1.05f),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    if (uiState.topTracks.isNotEmpty()) {
                                        TopTracksSection(
                                            tracks = uiState.topTracks,
                                            totalCount = uiState.totalTracksCount.coerceAtLeast(uiState.topTracks.size),
                                            sortBy = uiState.sortBy,
                                            expanded = uiState.showAllTracks,
                                            accent = accent,
                                            onToggleExpand = onToggleShowAllTracks,
                                            onTrackClick = { onNavigateToTrack(it.trackId) },
                                        )
                                    }
                                    if (uiState.topArtists.isNotEmpty()) {
                                        TopArtistsSection(
                                            artists = uiState.topArtists,
                                            totalCount = uiState.totalArtistsCount.coerceAtLeast(uiState.topArtists.size),
                                            sortBy = uiState.sortBy,
                                            expanded = uiState.showAllArtists,
                                            accent = accent,
                                            onToggleExpand = onToggleShowAllArtists,
                                            onArtistClick = { artist ->
                                                val id = artist.artistId
                                                if (id != null && id > 0) {
                                                    onNavigateToArtist("id:$id")
                                                } else {
                                                    onNavigateToArtist(artist.artist)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        } else {
                            // Phone layout: Hero listening summary first, rhythm, shared sort toggle, rankings, CTA
                            uiState.overview?.let { overview ->
                                HeroListeningCard(
                                    overview = overview,
                                    periodComparison = uiState.periodComparison,
                                    accent = accent,
                                )
                            }

                            if (uiState.hourlyDistribution.isNotEmpty()) {
                                PeakHoursCard(
                                    hourlyDistribution = uiState.hourlyDistribution,
                                    currentHour = currentHour,
                                    is24Hour = is24Hour,
                                    accent = accent,
                                )
                            }

                            if (uiState.topTracks.isNotEmpty() || uiState.topArtists.isNotEmpty()) {
                                TodaySortControlRow(
                                    sortBy = uiState.sortBy,
                                    accent = accent,
                                    onSortBySelected = onSortBySelected,
                                )
                            }

                            if (uiState.topTracks.isNotEmpty()) {
                                TopTracksSection(
                                    tracks = uiState.topTracks,
                                    totalCount = uiState.totalTracksCount.coerceAtLeast(uiState.topTracks.size),
                                    sortBy = uiState.sortBy,
                                    expanded = uiState.showAllTracks,
                                    accent = accent,
                                    onToggleExpand = onToggleShowAllTracks,
                                    onTrackClick = { onNavigateToTrack(it.trackId) },
                                )
                            }

                            if (uiState.topArtists.isNotEmpty()) {
                                TopArtistsSection(
                                    artists = uiState.topArtists,
                                    totalCount = uiState.totalArtistsCount.coerceAtLeast(uiState.topArtists.size),
                                    sortBy = uiState.sortBy,
                                    expanded = uiState.showAllArtists,
                                    accent = accent,
                                    onToggleExpand = onToggleShowAllArtists,
                                    onArtistClick = { artist ->
                                        val id = artist.artistId
                                        if (id != null && id > 0) {
                                            onNavigateToArtist("id:$id")
                                        } else {
                                            onNavigateToArtist(artist.artist)
                                        }
                                    },
                                )
                            }

                            FooterActions(
                                accent = accent,
                                onShare = { showShareDialog = true },
                                onViewAllStats = onViewAllStats,
                                canShare = hasPlays,
                            )
                        }

                        TodaysOverviewFooter()
                    }
                }
            }

            // Opaque top bar plateau + smooth fade below, preventing scrolled text bleed-through.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(statusTopDp + 100.dp)
                    .graphicsLayer { alpha = headerScrimAlpha }
                    .background(
                        Brush.verticalGradient(
                            0.0f to TempoDarkBackground,
                            0.68f to TempoDarkBackground,
                            0.85f to TempoDarkBackground.copy(alpha = 0.72f),
                            1.0f to Color.Transparent,
                        ),
                    ),
            )

            // Fixed top navigation constrained to content width
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = maxContentWidth)
                    .fillMaxWidth(),
            ) {
                TodaysTopBarNavigation(
                    showCollapsedTitle = showCollapsedTitle,
                    dateLabel = dateLabel,
                    locale = locale,
                    accent = accent,
                    canShare = hasPlays,
                    onBack = onNavigateBack,
                    onShare = { showShareDialog = true },
                )
            }
        }

        if (showShareDialog && hasPlays) {
            StatsShareDialog(
                tab = if (uiState.topTracks.isNotEmpty()) StatsTab.TOP_SONGS else StatsTab.TOP_ARTISTS,
                timeRange = TimeRange.TODAY,
                items = if (uiState.topTracks.isNotEmpty()) uiState.topTracks else uiState.topArtists,
                overview = uiState.overview,
                onDismiss = { showShareDialog = false },
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Top Bar Navigation
// ──────────────────────────────────────────────────────────────

@Composable
private fun TodaysTopBarNavigation(
    showCollapsedTitle: Boolean,
    dateLabel: String,
    locale: Locale,
    accent: Color,
    canShare: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val enterAnim = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(180)) + slideInVertically(tween(180)) { -10 }
    val exitAnim = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(140)) + slideOutVertically(tween(140)) { -10 }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FrostedIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.details_action_back),
            onClick = onBack,
            iconTint = TextPrimary,
        )

        AnimatedVisibility(
            visible = showCollapsedTitle,
            enter = enterAnim,
            exit = exitAnim,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.today_kicker_date, dateLabel.uppercase(locale)),
                    style = KickerSmall,
                    letterSpacing = 1.1.sp,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.today_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }

        if (canShare) {
            FrostedIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = stringResource(R.string.today_action_share_cd),
                onClick = onShare,
                iconTint = TextPrimary,
            )
        } else {
            Spacer(modifier = Modifier.size(48.dp))
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Editorial Header
// ──────────────────────────────────────────────────────────────

@Composable
private fun TodaysEditorialHeader(
    shortDateLabel: String,
    accent: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Text(
            text = stringResource(R.string.today_kicker_date, shortDateLabel),
            style = KickerSmall,
            letterSpacing = 1.2.sp,
            color = accent,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.today_title),
            fontFamily = DisplayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.5).sp,
            color = TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .width(32.dp)
                .height(1.dp)
                .background(GlassBorderMedium),
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Hero Listening Masthead
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroListeningCard(
    overview: ListeningOverview,
    periodComparison: PeriodComparison?,
    accent: Color,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.Obsidian,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.today_total_listening_time),
                        style = KickerSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(end = 8.dp),
                    )

                    DayOverDayChip(periodComparison = periodComparison, accent = accent)
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = formatListeningDuration(overview.totalListeningTimeMs),
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1).sp,
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 26.sp, maxFontSize = 44.sp),
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = pluralStringResource(
                        R.plurals.today_plays_recorded,
                        overview.totalPlayCount,
                        overview.totalPlayCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.8.dp)
                    .background(GlassBorderSoft),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                MastheadSecondaryStat(
                    label = stringResource(R.string.today_tracks_label),
                    value = "${overview.uniqueTracksCount}",
                    subtext = pluralStringResource(
                        R.plurals.today_albums_count,
                        overview.uniqueAlbumsCount,
                        overview.uniqueAlbumsCount,
                    ),
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(0.8.dp)
                        .background(GlassBorderSoft),
                )

                MastheadSecondaryStat(
                    label = stringResource(R.string.today_artists_label),
                    value = "${overview.uniqueArtistsCount}",
                    subtext = stringResource(R.string.today_artists_unique),
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(0.8.dp)
                        .background(GlassBorderSoft),
                )

                MastheadSecondaryStat(
                    label = stringResource(R.string.today_avg_session_label),
                    value = formatShortDuration(overview.averageSessionDurationMs),
                    subtext = stringResource(R.string.today_avg_session_sub),
                    modifier = Modifier.weight(1f),
                    valueColor = accent,
                )
            }

            if (periodComparison != null &&
                (periodComparison.currentPeriodTimeMs > 0L || periodComparison.previousPeriodTimeMs > 0L)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.8.dp)
                        .background(GlassBorderSoft),
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    TodayVsYesterdayBar(
                        periodComparison = periodComparison,
                        accent = accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun MastheadSecondaryStat(
    label: String,
    value: String,
    subtext: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = KickerSmall.copy(
                letterSpacing = 0.4.sp,
                lineHeight = 13.sp,
            ),
            color = TextTertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = DisplayFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 17.sp),
        )
        Text(
            text = subtext,
            style = CaptionSmall,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayVsYesterdayBar(
    periodComparison: PeriodComparison,
    accent: Color,
) {
    val currentMs = periodComparison.currentPeriodTimeMs.coerceAtLeast(0L)
    val previousMs = periodComparison.previousPeriodTimeMs.coerceAtLeast(0L)
    val totalMs = currentMs + previousMs
    if (totalMs <= 0L) return

    val todayFraction = when {
        previousMs == 0L -> 1f
        currentMs == 0L -> 0.04f
        else -> (currentMs.toFloat() / totalMs.toFloat()).coerceIn(0.06f, 0.94f)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.14f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(todayFraction)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.80f), accent),
                        ),
                    ),
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.today_bar_today, formatShortDuration(currentMs)),
                style = KickerSmall,
                color = accent,
                modifier = Modifier.padding(end = 8.dp),
            )

            Text(
                text = stringResource(R.string.today_bar_yesterday, formatShortDuration(previousMs)),
                style = KickerSmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun DayOverDayChip(
    periodComparison: PeriodComparison?,
    accent: Color,
) {
    if (periodComparison == null) return
    val previousMs = periodComparison.previousPeriodTimeMs
    val currentMs = periodComparison.currentPeriodTimeMs
    val change = periodComparison.timeChangePercent

    when {
        previousMs <= 0L && currentMs > 0L -> TrendChip(
            iconVector = Icons.AutoMirrored.Rounded.TrendingUp,
            text = stringResource(R.string.today_vs_yesterday_none),
            color = accent,
        )
        previousMs <= 0L -> TrendChip(
            iconVector = Icons.AutoMirrored.Rounded.TrendingFlat,
            text = stringResource(R.string.today_vs_yesterday_even),
            color = TextSecondary,
        )
        change > 0.5 -> TrendChip(
            iconVector = Icons.AutoMirrored.Rounded.TrendingUp,
            text = stringResource(R.string.today_vs_yesterday_up, change.roundToInt()),
            color = accent,
        )
        change < -0.5 -> TrendChip(
            iconVector = Icons.AutoMirrored.Rounded.TrendingDown,
            text = stringResource(R.string.today_vs_yesterday_down, abs(change.roundToInt())),
            color = TextSecondary,
        )
        else -> TrendChip(
            iconVector = Icons.AutoMirrored.Rounded.TrendingFlat,
            text = stringResource(R.string.today_vs_yesterday_even),
            color = TextSecondary,
        )
    }
}

@Composable
private fun TrendChip(iconVector: ImageVector, text: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(GlassFrostSoft)
            .border(0.5.dp, GlassBorderSoft, RoundedCornerShape(100.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(
            imageVector = iconVector,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Listening Rhythm & 24h Cadence Chart
// ──────────────────────────────────────────────────────────────

@Composable
private fun PeakHoursCard(
    hourlyDistribution: List<HourlyDistribution>,
    currentHour: Int,
    is24Hour: Boolean,
    accent: Color,
) {
    val peak = remember(hourlyDistribution) {
        hourlyDistribution.filter { it.playCount > 0 }.maxByOrNull { it.playCount }
    }
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    val isDay = peak?.let { it.hour in 6..17 } ?: true

    val peakPlaysText = peak?.let {
        pluralStringResource(R.plurals.today_plays_count, it.playCount, it.playCount)
    }
    val chartSummaryDescription = stringResource(
        R.string.today_chart_cd,
        peak?.let { formatHourLabel(it.hour, is24Hour) } ?: formatHourLabel(currentHour, is24Hour),
        peakPlaysText ?: pluralStringResource(R.plurals.today_plays_count, 0, 0),
        formatHourLabel(currentHour, is24Hour),
    )

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.Obsidian,
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.today_section_rhythm),
                    style = KickerSmall,
                    color = TextSecondary,
                    letterSpacing = 1.1.sp,
                    modifier = Modifier.weight(1f),
                )

                if (peak != null && peakPlaysText != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(0.6.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(100.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = if (isDay) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = stringResource(
                                R.string.today_peak_badge,
                                formatHourLabel(peak.hour, is24Hour),
                                peakPlaysText,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            maxLines = 1,
                        )
                    }
                }
            }

            TodaysHoursChart(
                hourlyDistribution = hourlyDistribution,
                currentHour = currentHour,
                peakHour = peak?.hour,
                selectedHour = selectedHour,
                is24Hour = is24Hour,
                onSelectHour = { hour ->
                    selectedHour = if (selectedHour == hour) null else hour
                },
                accent = accent,
            )

            val selectedEntry = selectedHour?.let { h ->
                hourlyDistribution.find { it.hour == h } ?: HourlyDistribution(h, 0, 0L)
            }
            if (selectedEntry != null) {
                val playsText = pluralStringResource(
                    R.plurals.today_plays_count,
                    selectedEntry.playCount,
                    selectedEntry.playCount,
                )
                Text(
                    text = stringResource(
                        R.string.today_chart_hour_selected,
                        formatHourLabel(selectedEntry.hour, is24Hour),
                        playsText,
                        formatListeningDuration(selectedEntry.totalTimeMs),
                    ),
                    style = CaptionSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                val peakLabel = peak?.let { formatHourLabel(it.hour, is24Hour) } ?: "—"
                val nowLegend = stringResource(
                    R.string.today_chart_now_label,
                    formatHourLabel(currentHour, is24Hour),
                )
                val peakLegend = stringResource(R.string.today_chart_peak_label, peakLabel)
                val legendText = remember(nowLegend, peakLegend, accent) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = TextPrimary)) {
                            append(nowLegend)
                        }
                        withStyle(SpanStyle(color = TextSecondary)) {
                            append(" · ")
                        }
                        withStyle(SpanStyle(color = accent)) {
                            append(peakLegend)
                        }
                    }
                }
                Text(
                    text = legendText,
                    style = CaptionSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics {
                        contentDescription = chartSummaryDescription
                    },
                )
            }

            DayQuadrantGrid(
                hourlyDistribution = hourlyDistribution,
            )
        }
    }
}

@Composable
private fun TodaysHoursChart(
    hourlyDistribution: List<HourlyDistribution>,
    currentHour: Int,
    peakHour: Int?,
    selectedHour: Int?,
    is24Hour: Boolean,
    onSelectHour: (Int) -> Unit,
    accent: Color,
) {
    val maxPlays = remember(hourlyDistribution) {
        hourlyDistribution.maxOfOrNull { it.playCount }?.coerceAtLeast(1) ?: 1
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            (0..23).forEach { hour ->
                val playCount = hourlyDistribution.find { it.hour == hour }?.playCount ?: 0
                val heightPercent = (playCount.toFloat() / maxPlays).coerceIn(0.08f, 1f)
                val isCurrentHour = hour == currentHour
                val isPeak = peakHour != null && hour == peakHour && playCount > 0
                val isSelected = selectedHour == hour

                val hourLabel = formatHourLabel(hour, is24Hour)
                val playsText = pluralStringResource(R.plurals.today_plays_count, playCount, playCount)
                val barCd = when {
                    isPeak -> stringResource(R.string.today_chart_bar_peak_cd, hourLabel, playsText)
                    isCurrentHour -> stringResource(R.string.today_chart_bar_now_cd, hourLabel, playsText)
                    else -> stringResource(R.string.today_chart_bar_cd, hourLabel, playsText)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clearAndSetSemantics {
                            role = Role.Button
                            selected = isSelected
                            contentDescription = barCd
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelectHour(hour) },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val barColor = when {
                        isSelected -> TextPrimary
                        isPeak -> accent
                        isCurrentHour && playCount > 0 -> TextPrimary.copy(alpha = 0.92f)
                        isCurrentHour -> accent.copy(alpha = 0.50f)
                        playCount > 0 -> {
                            val alpha = 0.42f + (0.42f * (playCount.toFloat() / maxPlays))
                            accent.copy(alpha = alpha)
                        }
                        else -> Color.White.copy(alpha = 0.12f)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (playCount > 0) Modifier.fillMaxHeight(heightPercent)
                                else Modifier.height(3.dp),
                            )
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(barColor)
                            .then(
                                if (isCurrentHour) {
                                    Modifier.border(
                                        width = 0.8.dp,
                                        color = TextPrimary.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }
        }

        // Exact 6-hour aligned ticks: Start-aligned inside 4 equal 6-hour buckets (bars 0, 6, 12, 18)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val axisLabels = if (is24Hour) {
                listOf("00:00", "06:00", "12:00", "18:00")
            } else {
                listOf(
                    stringResource(R.string.today_axis_12am),
                    stringResource(R.string.today_axis_6am),
                    stringResource(R.string.today_axis_12pm),
                    stringResource(R.string.today_axis_6pm),
                )
            }
            axisLabels.forEach { label ->
                Text(
                    text = label,
                    style = CaptionSmall,
                    fontWeight = FontWeight.Medium,
                    color = TextTertiary,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DayQuadrantGrid(
    hourlyDistribution: List<HourlyDistribution>,
) {
    val nightPlays = remember(hourlyDistribution) {
        hourlyDistribution.filter { it.hour in 0..5 }.sumOf { it.playCount }
    }
    val morningPlays = remember(hourlyDistribution) {
        hourlyDistribution.filter { it.hour in 6..11 }.sumOf { it.playCount }
    }
    val afternoonPlays = remember(hourlyDistribution) {
        hourlyDistribution.filter { it.hour in 12..17 }.sumOf { it.playCount }
    }
    val eveningPlays = remember(hourlyDistribution) {
        hourlyDistribution.filter { it.hour in 18..23 }.sumOf { it.playCount }
    }

    val quadrants = listOf(
        QuadrantData(
            label = stringResource(R.string.today_quadrant_night),
            window = stringResource(R.string.today_quadrant_window_night),
            plays = nightPlays,
        ),
        QuadrantData(
            label = stringResource(R.string.today_quadrant_morning),
            window = stringResource(R.string.today_quadrant_window_morning),
            plays = morningPlays,
        ),
        QuadrantData(
            label = stringResource(R.string.today_quadrant_afternoon),
            window = stringResource(R.string.today_quadrant_window_afternoon),
            plays = afternoonPlays,
        ),
        QuadrantData(
            label = stringResource(R.string.today_quadrant_evening),
            window = stringResource(R.string.today_quadrant_window_evening),
            plays = eveningPlays,
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GlassFrostSoft)
            .border(0.6.dp, GlassBorderSoft, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (rowIdx in 0..1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (colIdx in 0..1) {
                    val q = quadrants[rowIdx * 2 + colIdx]
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(TempoDarkSurfaceSunken.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = q.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = pluralStringResource(R.plurals.today_plays_count, q.plays, q.plays),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = DisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = if (q.plays > 0) TextPrimary else TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = q.window,
                            style = CaptionSmall,
                            color = TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private data class QuadrantData(val label: String, val window: String, val plays: Int)

// ──────────────────────────────────────────────────────────────
// Shared Sort Control (Plays vs Time)
// ──────────────────────────────────────────────────────────────

@Composable
private fun TodaySortControlRow(
    sortBy: SortBy,
    accent: Color,
    onSortBySelected: (SortBy) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TempoDarkSurfaceSunken)
            .border(0.8.dp, GlassBorderSoft, RoundedCornerShape(16.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val options = listOf(
            SortBy.PLAY_COUNT to stringResource(R.string.today_sort_plays),
            SortBy.TOTAL_TIME to stringResource(R.string.today_sort_time),
        )
        options.forEach { (option, label) ->
            val isSelected = sortBy == option
            val contentColor = if (isSelected) accessibleOnFill(accent) else TextSecondary
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .then(
                        if (isSelected) Modifier.background(accent)
                        else Modifier,
                    )
                    .semantics {
                        selected = isSelected
                    }
                    .premiumClickable(
                        onClick = { onSortBySelected(option) },
                        role = Role.Tab,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Top Tracks (Featured #1 Anthem + #2..N without duplication)
// ──────────────────────────────────────────────────────────────

@Composable
private fun TopTracksSection(
    tracks: List<TopTrack>,
    totalCount: Int,
    sortBy: SortBy,
    expanded: Boolean,
    accent: Color,
    onToggleExpand: () -> Unit,
    onTrackClick: (TopTrack) -> Unit,
) {
    val leadTrack = tracks.firstOrNull()
    val remainingTracks = tracks.drop(1)
    val countLabel = if (totalCount > tracks.size) {
        stringResource(R.string.today_top_slice_count, tracks.size, totalCount)
    } else {
        pluralStringResource(R.plurals.today_tracks_count, tracks.size, tracks.size)
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = accent,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.today_section_top_tracks),
                    style = KickerSmall,
                    color = TextSecondary,
                    letterSpacing = 1.1.sp,
                )

                Text(
                    text = countLabel,
                    style = CaptionSmall,
                    color = TextTertiary,
                )
            }

            if (leadTrack != null) {
                FeaturedAnthemRow(
                    track = leadTrack,
                    sortBy = sortBy,
                    accent = accent,
                    onClick = { onTrackClick(leadTrack) },
                )
            }

            if (remainingTracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .height(0.8.dp)
                        .background(GlassBorderSoft),
                )
            }

            remainingTracks.forEachIndexed { index, track ->
                key(track.trackId) {
                    TrackRankRow(
                        rank = index + 2,
                        track = track,
                        sortBy = sortBy,
                        onClick = { onTrackClick(track) },
                    )
                    if (index < remainingTracks.lastIndex) {
                        Box(
                            modifier = Modifier
                                .padding(start = 74.dp, end = 16.dp)
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(GlassBorderSoft),
                        )
                    }
                }
            }

            if (totalCount > TodaysOverviewViewModel.COLLAPSED_LIMIT) {
                ExpandListButton(
                    expanded = expanded,
                    totalCount = totalCount,
                    accent = accent,
                    onClick = onToggleExpand,
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun FeaturedAnthemRow(
    track: TopTrack,
    sortBy: SortBy,
    accent: Color,
    onClick: () -> Unit,
) {
    val anthemBadge = stringResource(R.string.today_anthem_badge)
    val playsText = pluralStringResource(R.plurals.today_plays_count, track.playCount, track.playCount)
    val durationText = formatListeningDuration(track.totalTimeMs)
    val rowDescription = stringResource(
        R.string.today_anthem_row_cd,
        anthemBadge,
        track.title,
        track.artist,
        playsText,
        durationText,
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = rowDescription
            }
            .premiumClickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Box(
            modifier = Modifier.size(64.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(14.dp),
                        ambientColor = GlassShadowTeal,
                        spotColor = accent.copy(alpha = 0.28f),
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .background(TempoDarkSurfaceSunken)
                    .border(1.dp, GlassBorderStrong, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                CachedAsyncImage(
                    imageUrl = track.albumArtUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    targetSizeDp = 128,
                    placeholder = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    },
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RankMedalOrNumeral(rank = 1)
                Text(
                    text = anthemBadge,
                    style = KickerSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = track.title,
                fontFamily = DisplayFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = if (sortBy == SortBy.TOTAL_TIME) durationText else playsText,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = DisplayFontFamily),
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
            )
            Text(
                text = if (sortBy == SortBy.TOTAL_TIME) playsText else durationText,
                style = CaptionSmall,
                color = TextTertiary,
                maxLines = 1,
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun TrackRankRow(
    rank: Int,
    track: TopTrack,
    sortBy: SortBy,
    onClick: () -> Unit,
) {
    val playsText = pluralStringResource(R.plurals.today_plays_count, track.playCount, track.playCount)
    val durationText = formatListeningDuration(track.totalTimeMs)
    val rowDescription = stringResource(
        R.string.today_track_row_cd,
        rank,
        track.title,
        track.artist,
        playsText,
        durationText,
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = rowDescription
            }
            .premiumClickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        RankMedalOrNumeral(rank = rank)

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(TempoDarkSurfaceSunken),
        ) {
            CachedAsyncImage(
                imageUrl = track.albumArtUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetSizeDp = 96,
                placeholder = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(GlassFrostSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = CaptionSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = if (sortBy == SortBy.TOTAL_TIME) durationText else playsText,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = DisplayFontFamily),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
            )
            Text(
                text = if (sortBy == SortBy.TOTAL_TIME) playsText else durationText,
                style = CaptionSmall,
                color = TextTertiary,
                maxLines = 1,
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(11.dp),
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Top Artists
// ──────────────────────────────────────────────────────────────

@Composable
private fun TopArtistsSection(
    artists: List<TopArtist>,
    totalCount: Int,
    sortBy: SortBy,
    expanded: Boolean,
    accent: Color,
    onToggleExpand: () -> Unit,
    onArtistClick: (TopArtist) -> Unit,
) {
    val countLabel = if (totalCount > artists.size) {
        stringResource(R.string.today_top_slice_count, artists.size, totalCount)
    } else {
        pluralStringResource(R.plurals.today_artists_count, artists.size, artists.size)
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = accent,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.today_section_top_artists),
                    style = KickerSmall,
                    color = TextSecondary,
                    letterSpacing = 1.1.sp,
                )

                Text(
                    text = countLabel,
                    style = CaptionSmall,
                    color = TextTertiary,
                )
            }

            artists.forEachIndexed { index, artist ->
                key(artist.artistId ?: artist.artist) {
                    ArtistRankRow(
                        rank = index + 1,
                        artist = artist,
                        sortBy = sortBy,
                        accent = accent,
                        onClick = { onArtistClick(artist) },
                    )
                    if (index < artists.lastIndex) {
                        Box(
                            modifier = Modifier
                                .padding(start = 74.dp, end = 16.dp)
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(GlassBorderSoft),
                        )
                    }
                }
            }

            if (totalCount > TodaysOverviewViewModel.COLLAPSED_LIMIT) {
                ExpandListButton(
                    expanded = expanded,
                    totalCount = totalCount,
                    accent = accent,
                    onClick = onToggleExpand,
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ArtistRankRow(
    rank: Int,
    artist: TopArtist,
    sortBy: SortBy,
    accent: Color,
    onClick: () -> Unit,
) {
    val playsText = pluralStringResource(R.plurals.today_plays_count, artist.playCount, artist.playCount)
    val durationText = formatListeningDuration(artist.totalTimeMs)
    val uniqueText = pluralStringResource(R.plurals.today_tracks_count, artist.uniqueTracks, artist.uniqueTracks)
    val rowDescription = stringResource(
        R.string.today_artist_row_cd,
        rank,
        artist.artist,
        uniqueText,
        playsText,
        durationText,
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = rowDescription
            }
            .premiumClickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        RankMedalOrNumeral(rank = rank)

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(TempoDarkSurfaceSunken)
                .border(1.dp, GlassBorderSoft, CircleShape),
        ) {
            CachedAsyncImage(
                imageUrl = artist.imageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetSizeDp = 96,
                placeholder = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = artist.artist.firstOrNull()?.uppercase() ?: "?",
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = DisplayFontFamily),
                            fontWeight = FontWeight.Bold,
                            color = accent,
                        )
                    }
                },
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = artist.artist,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = uniqueText,
                style = CaptionSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = if (sortBy == SortBy.TOTAL_TIME) durationText else playsText,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = DisplayFontFamily),
                fontWeight = FontWeight.Bold,
                color = if (rank == 1) accent else TextPrimary,
                maxLines = 1,
            )
            Text(
                text = if (sortBy == SortBy.TOTAL_TIME) playsText else durationText,
                style = CaptionSmall,
                color = TextTertiary,
                maxLines = 1,
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(11.dp),
        )
    }
}

@Composable
private fun ExpandListButton(
    expanded: Boolean,
    totalCount: Int,
    accent: Color,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = when {
                expanded -> stringResource(R.string.today_show_top_five)
                totalCount > TodaysOverviewViewModel.EXPANDED_LIMIT ->
                    stringResource(R.string.today_show_top_limit, TodaysOverviewViewModel.EXPANDED_LIMIT)
                else -> stringResource(R.string.today_show_all, totalCount)
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun RankMedalOrNumeral(rank: Int) {
    if (rank <= 3) {
        val medalColor = when (rank) {
            1 -> RankGold
            2 -> RankSilver
            else -> RankBronze
        }
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(medalColor.copy(alpha = 0.16f), CircleShape)
                .border(1.dp, medalColor.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "$rank",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = medalColor,
            )
        }
    } else {
        Text(
            text = "$rank",
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = DisplayFontFamily),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(24.dp),
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Empty / Error / Footer Actions
// ──────────────────────────────────────────────────────────────

@Composable
private fun TodaysErrorStrip(onRetry: () -> Unit) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.Obsidian,
        borderColor = TempoError.copy(alpha = 0.35f),
        borderWidth = 0.8.dp,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.today_error_title),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.today_retry),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun TodaysEmptyCard(
    accent: Color,
    onViewAllTimeStats: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.Obsidian,
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(R.string.today_empty_title),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.today_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onViewAllTimeStats,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = accessibleOnFill(accent),
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.today_empty_cta),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun FooterActions(
    accent: Color,
    onShare: () -> Unit,
    onViewAllStats: () -> Unit,
    canShare: Boolean,
) {
    val ctaContentColor = accessibleOnFill(accent)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onViewAllStats,
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = ctaContentColor,
            ),
            shape = RoundedCornerShape(25.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .weight(if (canShare) 1.5f else 1f)
                .defaultMinSize(minHeight = 50.dp),
        ) {
            Text(
                text = stringResource(R.string.today_cta_explore_stats),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
            )
        }

        if (canShare) {
            OutlinedButton(
                onClick = onShare,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = GlassFrostSoft,
                    contentColor = TextPrimary,
                ),
                border = BorderStroke(0.8.dp, GlassBorderMedium),
                shape = RoundedCornerShape(25.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 50.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.today_cta_share),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TodaysOverviewFooter() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(0.8.dp)
                .background(GlassBorderSoft),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.today_footer_brand),
            style = KickerSmall,
            color = TextTertiary,
            letterSpacing = 2.sp,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Contrast-Safe Accent Conditioning & Extraction
// ──────────────────────────────────────────────────────────────

internal fun accessibleAccentOnDark(color: Color): Color {
    val startArgb = color.toArgb()
    if (ColorUtils.calculateContrast(startArgb, DarkPillSurfaceArgb) >= 6.0) {
        return color
    }
    var low = 0f
    var high = 1f
    var bestArgb = ColorUtils.blendARGB(startArgb, android.graphics.Color.WHITE, 0.78f)
    repeat(12) {
        val mid = (low + high) * 0.5f
        val blended = ColorUtils.blendARGB(startArgb, android.graphics.Color.WHITE, mid)
        if (ColorUtils.calculateContrast(blended, DarkPillSurfaceArgb) >= 6.0) {
            bestArgb = blended
            high = mid
        } else {
            low = mid
        }
    }
    return Color(bestArgb)
}

internal fun accessibleOnFill(background: Color): Color {
    val bgArgb = background.toArgb()
    val darkContrast = ColorUtils.calculateContrast(TextOnAccent.toArgb(), bgArgb)
    val lightContrast = ColorUtils.calculateContrast(TextPrimary.toArgb(), bgArgb)
    return if (darkContrast >= lightContrast) TextOnAccent else TextPrimary
}

@Composable
private fun rememberTodayAccentColor(
    imageUrl: String?,
    initialAccent: Color? = null,
): Color {
    val fallback = remember(initialAccent) {
        accessibleAccentOnDark(initialAccent ?: TempoPrimary)
    }
    var accent by remember(fallback) { mutableStateOf(fallback) }
    val context = LocalContext.current

    LaunchedEffect(imageUrl, fallback) {
        if (imageUrl.isNullOrBlank()) {
            accent = fallback
            return@LaunchedEffect
        }
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(imageUrl)
                .size(64, 64)
                .build(),
        )
        var bitmap = (result.image as? BitmapImage)?.bitmap
        if (bitmap == null) {
            accent = fallback
            return@LaunchedEffect
        }
        if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
            bitmap = bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        }
        val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
        val extracted = palette.vibrantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
        accent = extracted?.let { accessibleAccentOnDark(conditionedAccent(Color(it))) } ?: fallback
    }
    return accent
}

// ──────────────────────────────────────────────────────────────
// Formatters
// ──────────────────────────────────────────────────────────────

private fun formatListeningDuration(ms: Long): String {
    if (ms < 1_000L) return "0m"
    val totalMinutes = ms / 60_000
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours == 0L && mins == 0L -> "${ms / 1000}s"
        hours == 0L -> "${mins}m"
        mins == 0L -> "${hours}h"
        else -> "${hours}h ${mins}m"
    }
}

private fun formatShortDuration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        ms <= 0L -> "0m"
        minutes < 1 -> "<1m"
        minutes < 60 -> "${minutes}m"
        else -> String.format(Locale.getDefault(), "%.1fh", minutes / 60.0)
    }
}

private fun formatHourLabel(hour: Int, is24Hour: Boolean = false): String {
    if (is24Hour) {
        return String.format(Locale.getDefault(), "%02d:00", hour)
    }
    val h = when (val mod = hour % 12) {
        0 -> 12
        else -> mod
    }
    return "$h ${if (hour >= 12) "PM" else "AM"}"
}
