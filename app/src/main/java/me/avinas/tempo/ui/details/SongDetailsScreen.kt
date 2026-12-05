package me.avinas.tempo.ui.details

/* Tempo · SongDetails · Audio Features & Listening History.
 * Human-centered copy standards (behuman):
 * - Clear, concrete facts over adjectives and puffery
 * - Direct, verb-first buttons and concise microcopy
 * - Human musical translations paired with precision data
 * - Zero emojis, 100% SVG vector icons and disciplined layout tokens
 */


import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.window.Dialog
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogButtonRow
import me.avinas.tempo.ui.components.TempoDialogDangerButton
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogTextField
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoIcons
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew

import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.repository.TrackAudioFeatures
import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.data.stats.TagBasedMoodAnalyzer
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TrackDetails
import me.avinas.tempo.data.stats.TrackEngagement
import me.avinas.tempo.ui.components.AlbumArtImage
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.DetailTimeFilterBar
import me.avinas.tempo.ui.components.DetailTimeFilterContentPadding
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.SectionCatalogKicker
import me.avinas.tempo.ui.components.SongShareCard
import me.avinas.tempo.ui.components.TelemetryMiniCell
import me.avinas.tempo.ui.components.share.SingleCardShareSheet
import me.avinas.tempo.ui.theme.*
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun SongDetailsScreen(
    trackId: Long,
    onNavigateBack: () -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String, String) -> Unit,
    viewModel: SongDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val isPlayingPreview by viewModel.isPlayingPreview.collectAsState()
    val previewProgress by viewModel.previewProgress.collectAsState()
    val previewPositionMs by viewModel.previewPositionMs.collectAsState()
    val trackDetails = uiState.trackDetails

    // Clean up preview on back navigation
    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopAudioPreview()
        }
    }

    if (uiState.isLoading) {
        SongDetailsLoadingSkeleton()
    } else if (trackDetails != null) {
        SongDetailsContent(
            trackDetails = trackDetails,
            uiState = uiState,
            isPlayingPreview = isPlayingPreview,
            previewProgress = previewProgress,
            previewPositionMs = previewPositionMs,
            onTogglePreview = { viewModel.toggleAudioPreview() },
            onNavigateBack = onNavigateBack,
            onNavigateToArtist = onNavigateToArtist,
            onNavigateToAlbum = onNavigateToAlbum,
            viewModel = viewModel,
        )
    } else {
        DetailErrorState(
            icon = Icons.Rounded.MusicOff,
            message = uiState.error ?: stringResource(R.string.details_track_not_found),
            onNavigateBack = onNavigateBack,
            onRetry = { viewModel.refresh() },
        )
    }

    // Auto-return only after successful delete/merge; a load error stays put so
    // the retry button above remains reachable.
    LaunchedEffect(uiState.showDeleteDialog, uiState.trackDetails, uiState.isLoading, uiState.error) {
        if (!uiState.isLoading && !uiState.showDeleteDialog && !uiState.isDeleting &&
            uiState.trackDetails == null && uiState.error == null
        ) {
            onNavigateBack()
        }
    }
}

@Composable
private fun SongDetailsLoadingSkeleton() {
    DeepOceanBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SkeletonBlock(modifier = Modifier.size(232.dp), cornerRadius = 22.dp)
            Spacer(modifier = Modifier.height(24.dp))
            SkeletonBlock(modifier = Modifier.size(160.dp, 22.dp), cornerRadius = 8.dp)
            Spacer(modifier = Modifier.height(12.dp))
            SkeletonBlock(modifier = Modifier.size(100.dp, 14.dp), cornerRadius = 7.dp)
            Spacer(modifier = Modifier.height(30.dp))
            SkeletonBlock(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .height(152.dp),
                cornerRadius = 22.dp,
            )
        }
    }
}

// Shared with AlbumDetailsScreen (same package).
@Composable
internal fun SkeletonBlock(modifier: Modifier, cornerRadius: Dp) {
    val reducedMotion = rememberReducedMotion()
    // Layer-phase pulse: no recomposition per frame.
    val pulse = rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.40f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            tween(900, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    Box(
        modifier
            .graphicsLayer { alpha = if (reducedMotion) 0.65f else pulse.value }
            .clip(RoundedCornerShape(cornerRadius))
            .background(GlassFrostMedium)
            .border(0.8.dp, GlassBorderSoft, RoundedCornerShape(cornerRadius))
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongDetailsContent(
    trackDetails: TrackDetails,
    uiState: SongDetailsUiState,
    isPlayingPreview: Boolean,
    previewProgress: Float,
    previewPositionMs: Long,
    onTogglePreview: () -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String, String) -> Unit,
    viewModel: SongDetailsViewModel = hiltViewModel(),
) {
    var showMenu by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val dominantColor = rememberDominantColor(trackDetails)
    val listState = rememberLazyListState()

    // Collapsed header title appears when the hero title itself scrolls under
    // the top bar — anchored to its live position, not a scroll-pixel guess.
    // The callback compares against the threshold and only writes on a flip,
    // so scrolling never churns recomposition.
    val density = LocalDensity.current
    val headerBottomPx = with(density) {
        (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp).toPx()
    }
    var showCollapsedTitle by remember { mutableStateOf(false) }
    val headerScrimAlpha by animateFloatAsState(
        targetValue = if (showCollapsedTitle) 1f else 0f,
        animationSpec = tween(220),
        label = "headerScrim",
    )

    // Sections below need real playback data, not just an empty engagement row.
    val engagement = uiState.engagement
    val hasPlaybackData = engagement != null && engagement.playCount > 0
    val hasJourney = trackDetails.firstPlayed != null ||
        trackDetails.lastPlayed != null ||
        uiState.engagement?.firstPlayedTimestamp != null ||
        uiState.habitualHour != null
    val hasListeningHistory = uiState.listeningHistory.isNotEmpty()
    val hasAcousticData = uiState.audioFeatures != null

    // Assign sequential numbering for currently visible sections
    val sectionNumbers = remember(hasPlaybackData, hasJourney, hasListeningHistory, hasAcousticData) {
        var next = 0
        mapOf(
            "odyssey" to hasJourney,
            "trends" to hasListeningHistory,
            "acoustic" to hasAcousticData,
            "playback" to hasPlaybackData,
        ).mapNotNull { (id, visible) ->
            if (visible) id to "%02d".format(++next) else null
        }.toMap()
    }

    DeepOceanBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            ArtAtmosphereLayer(
                artUrl = trackDetails.track.albumArtUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
                    ?: trackDetails.localBackupArtUrl,
                tint = dominantColor,
            )

            val contentAlpha by animateFloatAsState(
                targetValue = if (uiState.isRangeLoading) 0.5f else 1f,
                animationSpec = tween(180),
                label = "rangeContentAlpha",
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = contentAlpha },
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 60.dp,
                    bottom = DetailTimeFilterContentPadding
                ),
            ) {
                // Hero stage (artwork, preview controls, metadata)
                item(key = "hero_section") {
                    SongHeroEditorialStage(
                        trackDetails = trackDetails,
                        dominantColor = dominantColor,
                        previewUrl = uiState.previewUrl,
                        isPlayingPreview = isPlayingPreview,
                        previewProgress = previewProgress,
                        previewPositionMs = previewPositionMs,
                        onTogglePreview = onTogglePreview,
                        onNavigateToArtist = onNavigateToArtist,
                        onNavigateToAlbum = onNavigateToAlbum,
                        onEditTitle = { viewModel.showEditTitleDialog() },
                        onEditCover = { viewModel.showCoverPicker() },
                        onHotlinkSuccess = {
                            viewModel.consumeLocalArtworkBackup(trackDetails.localBackupArtUrl)
                        },
                        onTitlePositioned = { top ->
                            val collapsed = top <= headerBottomPx
                            if (collapsed != showCollapsedTitle) {
                                showCollapsedTitle = collapsed
                            }
                        },
                        genre = uiState.genre,
                        releaseDate = uiState.releaseDate,
                        releaseYear = uiState.releaseYear,
                        recordLabel = uiState.recordLabel,
                    )
                }

                // Summary statistics
                item(key = "master_stats_masthead") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        MasterStatMasthead(
                            trackDetails = trackDetails,
                            engagement = uiState.engagement,
                            dominantColor = dominantColor,
                        )
                    }
                }

                if (uiState.selectedTimeRange != TimeRange.ALL_TIME && trackDetails.playCount == 0) {
                    item(key = "empty_range_banner") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                            DetailEmptyRangeBanner(
                                accent = dominantColor,
                                onResetToAllTime = { viewModel.onTimeRangeSelected(TimeRange.ALL_TIME) },
                            )
                        }
                    }
                }

                // Affinity and library ranking
                if (hasPlaybackData) {
                    item(key = "listener_affinity") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                            ListenerAffinitySection(
                                engagement = engagement,
                            )
                        }
                    }
                }

                // Listening milestones
                if (hasJourney) {
                    item(key = "chronological_odyssey") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 26.dp)) {
                            ListeningOdysseySection(
                                trackDetails = trackDetails,
                                engagement = uiState.engagement,
                                habitualHour = uiState.habitualHour,
                                habitualHourOfDay = uiState.habitualHourOfDay,
                                sectionNumber = sectionNumbers["odyssey"] ?: "01",
                            )
                        }
                    }
                }

                // Listening history trends
                if (hasListeningHistory) {
                    item(key = "temporal_rhythm") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) {
                            TemporalRhythmSection(
                                history = uiState.listeningHistory,
                                peakBinge = uiState.peakBingeDay,
                                tint = dominantColor,
                                sectionNumber = sectionNumbers["trends"] ?: "02",
                            )
                        }
                    }
                }

                // Audio features spec sheet
                if (hasAcousticData) {
                    item(key = "acoustic_dna") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                            AcousticDNASpecSheet(
                                audioFeatures = uiState.audioFeatures,
                                moodSummary = uiState.moodSummary,
                                tint = dominantColor,
                                sectionNumber = sectionNumbers["acoustic"] ?: "03",
                            )
                        }
                    }
                }

                // Playback breakdown
                if (hasPlaybackData) {
                    item(key = "playback_telemetry") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                            PlaybackFidelitySection(
                                engagement = engagement,
                                tint = dominantColor,
                                sectionNumber = sectionNumbers["playback"] ?: "04",
                            )
                        }
                    }
                }

                // External streaming links (when resolved)
                if (!uiState.spotifyTrackUrl.isNullOrBlank() || !uiState.appleMusicUrl.isNullOrBlank()) {
                    item(key = "streaming_hub") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
                            StreamingHubSection(
                                spotifyUrl = uiState.spotifyTrackUrl,
                                appleMusicUrl = uiState.appleMusicUrl,
                                onError = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                            )
                        }
                    }
                }

                // 9. Footer
                item(key = "footer") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 32.dp)) {
                        DetailFooter()
                    }
                }
            }

            DetailTimeFilterBar(
                selectedRange = uiState.selectedTimeRange,
                onRangeSelected = viewModel::onTimeRangeSelected,
            )

            DetailSnackbarHost(hostState = snackbarHostState)

            DetailHeaderScrim(headerScrimAlpha = headerScrimAlpha)

            // Fixed Top Bar with Collapsible Title
            DetailTopBar(
                showCollapsedTitle = showCollapsedTitle,
                title = trackDetails.track.title,
                subtitle = trackDetails.track.artist,
                shareContentDescription = stringResource(R.string.details_action_share_card),
                menuContentDescription = stringResource(R.string.details_action_song_options),
                onNavigateBack = onNavigateBack,
                onShare = { showShareDialog = true },
                onMenuClick = { showMenu = true },
            )

            // Overflow Menu
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 52.dp, end = 16.dp)
            ) {
            TempoDropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                TempoDropdownMenuItem(
                    title = stringResource(R.string.details_merge_duplicate),
                    leadingIcon = TempoIcons.MergeStreams,
                    onClick = {
                        showMenu = false
                        showMergeDialog = true
                    }
                )
                TempoDropdownMenuItem(
                    title = stringResource(R.string.details_delete_song),
                    leadingIcon = TempoIcons.Trash,
                    isDestructive = true,
                    onClick = {
                        showMenu = false
                        viewModel.showDeleteDialog()
                    }
                )
            }
        }
    }
    }

    if (showShareDialog) {
        SongShareSheet(
            trackDetails = trackDetails,
            uiState = uiState,
            onDismiss = { showShareDialog = false },
        )
    }

    if (showMergeDialog) {
        MergeSearchDialog(
            sourceTrackId = trackDetails.track.id,
            onDismiss = { showMergeDialog = false },
            onTrackSelected = { /* Handled in ViewModel */ },
        )
    }

    if (uiState.showCoverPicker) {
        CoverArtPickerSheet(
            state = CoverPickerUiState(
                selectedProvider = uiState.selectedCoverProvider,
                candidates = uiState.coverCandidates,
                providerStatuses = uiState.coverProviderStatuses,
                error = uiState.coverPickerError,
                isLoadingCandidates = uiState.isLoadingCoverCandidates,
                isSaving = uiState.isSavingCover,
                isResetting = uiState.isResettingCover,
                isManual = uiState.isManualCover,
            ),
            onSelect = viewModel::selectCover,
            onSelectProvider = viewModel::setSelectedCoverProvider,
            onGallerySelected = viewModel::selectCoverFromGallery,
            onResetAutomatic = viewModel::resetCoverToAutomatic,
            onRetry = { viewModel.retryCoverCandidates() },
            onRetryProvider = viewModel::retryCoverCandidates,
            onDismiss = viewModel::dismissCoverPicker,
        )
    }

    if (uiState.showDeleteDialog) {
        DeleteSongConfirmDialog(
            trackDetails = trackDetails,
            isDeleting = uiState.isDeleting,
            onConfirm = viewModel::deleteTrack,
            onDismiss = viewModel::dismissDeleteDialog,
        )
    }

    val mergeTarget = uiState.mergeTargetTrack
    if (uiState.showEditTitleDialog && mergeTarget == null) {
        EditTitleDialog(
            currentTitle = trackDetails.track.title,
            isSaving = uiState.isSavingTitle,
            error = uiState.editTitleError,
            onClearWarnings = viewModel::clearEditTitleWarnings,
            onSave = { newTitle -> viewModel.updateTrackTitle(newTitle) },
            onDismiss = viewModel::dismissEditTitleDialog,
        )
    }

    if (mergeTarget != null) {
        MergeConfirmDialog(
            target = mergeTarget,
            isMerging = uiState.isSavingTitle,
            error = uiState.editTitleError,
            onConfirm = viewModel::confirmEditTitleMerge,
            onDismiss = viewModel::cancelEditTitleMerge,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// 1. Song Hero Stage
// ──────────────────────────────────────────────────────────────

@Composable
fun SongHeroEditorialStage(
    trackDetails: TrackDetails,
    dominantColor: Color,
    previewUrl: String?,
    isPlayingPreview: Boolean,
    previewProgress: Float,
    previewPositionMs: Long,
    onTogglePreview: () -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String, String) -> Unit,
    onEditTitle: () -> Unit,
    onEditCover: () -> Unit,
    onHotlinkSuccess: () -> Unit = {},
    onTitlePositioned: (Float) -> Unit = {},
    genre: String? = null,
    releaseDate: String? = null,
    releaseYear: Int? = null,
    recordLabel: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Soft dominant-color halo — ties the extracted tint to the hero
        // and gives the art depth beyond its shadow.
        val glowBrush = remember(dominantColor) {
            Brush.radialGradient(
                colors = listOf(
                    dominantColor.copy(alpha = 0.20f),
                    dominantColor.copy(alpha = 0.0f),
                )
            )
        }
        // Artwork Box
        Box(
            modifier = Modifier.size(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(brush = glowBrush, shape = CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(232.dp)
                    .shadow(
                        elevation = 22.dp,
                        shape = RoundedCornerShape(22.dp),
                        ambientColor = GlassShadowTeal,
                        spotColor = dominantColor.copy(alpha = 0.22f),
                    )
                    .clip(RoundedCornerShape(22.dp))
                    .background(TempoDarkSurfaceSunken)
                    .border(1.dp, GlassBorderStrong, RoundedCornerShape(22.dp)),
            ) {
                AlbumArtImage(
                    albumArtUrl = trackDetails.track.albumArtUrl,
                    localArtUrl = trackDetails.localBackupArtUrl,
                    contentDescription = stringResource(
                        R.string.details_cover_artwork_cd, trackDetails.track.title
                    ),
                    modifier = Modifier.fillMaxSize(),
                    onHotlinkSuccess = { onHotlinkSuccess() },
                )

                // Favorite Badge
                if (trackDetails.isFavorite) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(TempoDarkSurface.copy(alpha = 0.85f))
                            .border(0.6.dp, GlassBorderSoft, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = stringResource(R.string.details_favorite_track_cd),
                            tint = TempoError,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Explicit affordance: artwork is editable without relying on a hidden gesture.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(TempoDarkSurface.copy(alpha = 0.90f))
                        .border(0.8.dp, GlassBorderMedium, CircleShape)
                        .premiumClickable(onClick = onEditCover),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.details_change_cover),
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 30s Audio Preview Pill
        if (!previewUrl.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(14.dp))
            AudioPreviewPill(
                isPlaying = isPlayingPreview,
                progress = previewProgress,
                positionMs = previewPositionMs,
                onToggle = onTogglePreview,
                accentColor = dominantColor,
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Title and Edit
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    onTitlePositioned(coordinates.boundsInWindow().top)
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = trackDetails.track.title,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = DisplayFontFamily,
                    letterSpacing = (-0.5).sp,
                ),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .premiumClickable(onClick = onEditTitle),
            )

            Spacer(modifier = Modifier.width(4.dp))
            val editTitleCd = stringResource(R.string.details_edit_title)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = editTitleCd
                    }
                    .premiumClickable(onClick = onEditTitle),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(GlassFrostSoft)
                        .border(0.6.dp, GlassBorderSoft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = TextTertiary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Artist link
        val artistIdentifier = if (trackDetails.track.primaryArtistId != null && trackDetails.track.primaryArtistId > 0) {
            "id:${trackDetails.track.primaryArtistId}"
        } else {
            trackDetails.track.artist
        }
        ClickableEntityRow(
            text = trackDetails.track.artist,
            style = MaterialTheme.typography.titleMedium,
            tint = TextPrimary,
            onClick = { onNavigateToArtist(artistIdentifier) },
        )

        // Album link
        if (!trackDetails.track.album.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            ClickableEntityRow(
                text = trackDetails.track.album!!,
                style = MaterialTheme.typography.bodyMedium,
                tint = TextSecondary,
                onClick = { onNavigateToAlbum(trackDetails.track.album!!, trackDetails.track.artist) },
            )
        }

        // Release date and album metadata
        val metaParts = listOfNotNull(
            releaseDate?.let { formatReleaseDate(it) } ?: releaseYear?.toString(),
            genre?.takeIf { it.isNotBlank() },
            recordLabel?.takeIf { it.isNotBlank() },
        )
        if (metaParts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(0.8.dp)
                        .background(GlassBorderMedium),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = metaParts.joinToString("  ·  ").uppercase(Locale.getDefault()),
                    style = KickerSmall,
                    color = TextTertiary,
                    letterSpacing = 1.4.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(0.8.dp)
                        .background(GlassBorderMedium),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun AudioPreviewPill(
    isPlaying: Boolean,
    progress: Float,
    positionMs: Long,
    onToggle: () -> Unit,
    accentColor: Color,
) {
    val secondsElapsed = (positionMs / 1000).toInt().coerceIn(0, 30)
    val timecode = stringResource(R.string.details_preview_timecode, secondsElapsed)
    // Position arrives at 4Hz; tween bridges the gaps so the fill glides.
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(250, easing = LinearEasing),
        label = "previewProgressFill",
    )
    val pillShape = RoundedCornerShape(14.dp)
    val pillSurface = remember(accentColor) {
        lerp(TempoDarkSurfaceElevated, accentColor, 0.16f)
    }

    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(pillShape)
            .premiumClickable(role = Role.Button, onClick = onToggle, pressedScale = 0.96f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(pillShape)
                .background(pillSurface)
                .border(0.8.dp, accentColor.copy(alpha = 0.45f), pillShape),
        ) {
            Row(
                modifier = Modifier.padding(
                    start = 14.dp,
                    end = 14.dp,
                    top = 8.dp,
                    bottom = if (isPlaying || progress > 0f) 10.dp else 8.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.details_preview_pause_cd else R.string.details_preview_play_cd
                    ),
                    tint = TextPrimary,
                    modifier = Modifier.size(15.dp),
                )

                Text(
                    text = if (isPlaying) timecode else stringResource(R.string.details_preview_label),
                    style = CaptionSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )

                if (isPlaying) {
                    MiniEqualizer(color = accentColor)
                }
            }

            // Hairline position indicator — appears only once listening has
            // started; never on the untouched idle chip.
            if (isPlaying || progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(accentColor.copy(alpha = 0.20f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress)
                            .background(accentColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniEqualizer(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    // Draw-phase animation: the bars pulse without recomposing the pill.
    val phase = rememberInfiniteTransition(label = "previewEq").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing)),
        label = "previewEqPhase",
    )

    Canvas(modifier = modifier.size(width = 12.dp, height = 12.dp)) {
        val barWidth = 2.5.dp.toPx()
        val gap = ((size.width - barWidth * 3f) / 2f).coerceAtLeast(0f)
        repeat(3) { index ->
            val level = if (reducedMotion) {
                listOf(0.40f, 0.85f, 0.60f)[index]
            } else {
                val wave = sin(phase.value * 2f * PI.toFloat() * (1.4f + index * 0.75f))
                0.30f + 0.65f * (0.5f + 0.5f * wave)
            }
            val barHeight = size.height * level
            drawRoundRect(
                color = color,
                topLeft = Offset(index * (barWidth + gap), (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
internal fun ClickableEntityRow(
    text: String,
    style: TextStyle,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .premiumClickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            style = style,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(15.dp),
        )
    }
}

// ──────────────────────────────────────────────────────────────
// 2. High-Contrast Master Stats
// ──────────────────────────────────────────────────────────────

@Composable
fun MasterStatMasthead(
    trackDetails: TrackDetails,
    engagement: TrackEngagement?,
    dominantColor: Color,
) {
    val formattedTime = if (trackDetails.totalTimeMinutes >= 60) {
        val hrs = trackDetails.totalTimeMinutes / 60
        val mins = trackDetails.totalTimeMinutes % 60
        "${hrs}h ${mins}m"
    } else {
        "${trackDetails.totalTimeMinutes}m"
    }

    val rankText = trackDetails.peakRank?.let { "#$it" } ?: "—"
    val rankSubtext = when (trackDetails.peakRank) {
        1 -> stringResource(R.string.details_rank_most_played)
        in 2..5 -> stringResource(R.string.details_rank_top_5)
        in 6..20 -> stringResource(R.string.details_rank_top_20)
        else -> stringResource(R.string.details_rank_library)
    }

    val hasEngagement = engagement != null && engagement.playCount > 0
    val loyaltyRate = if (hasEngagement) engagement.averageCompletionPercent.roundToInt() else null
    val loyaltyText = loyaltyRate?.let { "$it%" } ?: "—"
    val loyaltySubtext = when {
        loyaltyRate == null -> stringResource(R.string.details_awaiting_playback)
        loyaltyRate >= 90 -> stringResource(R.string.details_completion_to_end)
        loyaltyRate >= 70 -> stringResource(R.string.details_completion_high)
        loyaltyRate >= 50 -> stringResource(R.string.details_completion_moderate)
        else -> stringResource(R.string.details_completion_skipped)
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.Obsidian,
        borderColor = GlassBorderSoft,
        borderWidth = 0.8.dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp)) {
                MastheadHeroMetric(
                    label = stringResource(R.string.details_total_plays),
                    value = String.format(Locale.getDefault(), "%,d", trackDetails.playCount),
                    suffix = stringResource(R.string.details_together_suffix, formattedTime),
                    accentTint = dominantColor,
                )

                Spacer(modifier = Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.8.dp)
                        .background(GlassBorderSoft)
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Secondary metrics
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MastheadSecondaryStat(
                        label = stringResource(R.string.details_peak_position),
                        value = rankText,
                        subtext = rankSubtext,
                        modifier = Modifier.weight(1f),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(0.8.dp)
                            .background(GlassBorderSoft),
                    )

                    MastheadSecondaryStat(
                        label = stringResource(R.string.details_completion_rate),
                        value = loyaltyText,
                        subtext = loyaltySubtext,
                        valueColor = when {
                            loyaltyRate == null -> TextPrimary
                            loyaltyRate >= 70 -> TempoSuccess
                            else -> TempoWarning
                        },
                        modifier = Modifier.weight(1f).padding(start = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun EditorialStatBlock(
    label: String,
    value: String,
    subtext: String,
    accentTint: Color,
    modifier: Modifier = Modifier,
    isCompact: Boolean = false,
) {
    Column(
        modifier = modifier.padding(
            horizontal = 18.dp,
            vertical = if (isCompact) 14.dp else 18.dp
        ),
    ) {
        Text(
            text = label.uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextTertiary,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFamily = DisplayFontFamily,
                fontSize = if (isCompact) 22.sp else 28.sp,
                letterSpacing = (-0.5).sp,
            ),
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtext,
            style = CaptionSmall,
            color = TextTertiary,
        )
    }
}

/**
 * Hero metric header for editorial stat mastheads: kicker label over a
 * display-size value with a trailing suffix line. Shared by song, artist, and album.
 */
@Composable
internal fun MastheadHeroMetric(
    label: String,
    value: String,
    suffix: String,
    accentTint: Color = TempoPrimary,
) {
    Text(
        text = label.uppercase(Locale.getDefault()),
        style = KickerSmall,
        color = TextTertiary,
    )

    Spacer(modifier = Modifier.height(6.dp))

    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = value,
            style = MaterialTheme.typography.displaySmall.copy(
                fontFamily = DisplayFontFamily,
                letterSpacing = (-1).sp,
            ),
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = suffix,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
}

/**
 * Secondary masthead stat: kicker label over value with subtext stacked below
 * so neither clips under larger system font scales. Shared by song, artist, and album.
 */
@Composable
internal fun MastheadSecondaryStat(
    label: String,
    value: String,
    subtext: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
) {
    Column(modifier = modifier) {
        Text(
            text = label.uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextTertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = DisplayFontFamily),
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtext,
            style = CaptionSmall,
            color = TextTertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// 3. Listening Activity Over Time
// ──────────────────────────────────────────────────────────────

@Composable
fun TemporalRhythmSection(
    history: List<DailyListening>,
    peakBinge: Pair<String, Int>?,
    tint: Color = TempoPrimary,
    sectionNumber: String = "02",
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = tint,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SectionCatalogKicker(
                number = sectionNumber,
                label = stringResource(R.string.details_listening_trends),
            )

            Spacer(modifier = Modifier.height(14.dp))

            ScrubbableRhythmChart(
                history = history,
                peakBinge = peakBinge,
                tint = tint,
            )
        }
    }
}

@Composable
private fun ScrubbableRhythmChart(
    history: List<DailyListening>,
    peakBinge: Pair<String, Int>?,
    tint: Color,
) {
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    var clearJob by remember { mutableStateOf<Job?>(null) }
    val haptic = LocalHapticFeedback.current

    val maxPlays = remember(history) {
        history.maxOfOrNull { it.playCount }?.coerceAtLeast(1) ?: 1
    }
    val activeDays = remember(history) { history.count { it.playCount > 0 } }
    val totalPlays = remember(history) { history.sumOf { it.playCount } }
    val avgPerActiveDay = if (activeDays > 0) {
        String.format(Locale.getDefault(), "%.1f", totalPlays.toFloat() / activeDays)
    } else {
        "1.0"
    }

    // Bars grow in with a small stagger on first appearance
    val reducedMotion = rememberReducedMotion()
    val entrance = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(history) {
        if (entrance.value < 1f) {
            entrance.animateTo(1f, tween(750, easing = FastOutSlowInEasing))
        }
    }

    // Screen-reader summary of the currently inspected day
    val inspectedItem = selectedIndex?.takeIf { it in history.indices }?.let { history[it] }
    val chartStateDescription = if (inspectedItem != null) {
        val mins = (inspectedItem.totalTimeMs / 60000L).toInt()
        val timeStr = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
        stringResource(
            R.string.details_trends_day_summary,
            formatDetailFullDate(parseIsoToTimestamp(inspectedItem.date)),
            inspectedItem.playCount,
            timeStr,
        )
    } else {
        stringResource(R.string.details_trends_scrub_hint)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Summary metrics (active days, daily average, peak day)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            TelemetryMiniCell(
                label = stringResource(R.string.details_trends_active_days),
                value = activeDays.toString(),
                modifier = Modifier.weight(1f),
            )

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(0.8.dp)
                    .background(GlassBorderSoft)
            )

            TelemetryMiniCell(
                label = stringResource(R.string.details_trends_daily_avg),
                value = stringResource(R.string.details_trends_per_day, avgPerActiveDay),
                modifier = Modifier.weight(1f),
            )

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(0.8.dp)
                    .background(GlassBorderSoft)
            )

            TelemetryMiniCell(
                label = stringResource(R.string.details_trends_peak_day),
                value = (peakBinge?.second ?: maxPlays).toString(),
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // History bar chart
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
                .semantics { stateDescription = chartStateDescription }
                .pointerInput(history) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            clearJob?.cancel()
                            val idx = ((offset.x / size.width) * history.size).toInt().coerceIn(0, history.size - 1)
                            if (selectedIndex != idx) {
                                selectedIndex = idx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val idx = ((change.position.x / size.width) * history.size).toInt().coerceIn(0, history.size - 1)
                            if (selectedIndex != idx) {
                                selectedIndex = idx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            clearJob = scope.launch {
                                delay(1800)
                                selectedIndex = null
                            }
                        },
                        onDragCancel = {
                            selectedIndex = null
                        }
                    )
                }
                .pointerInput(history) {
                    detectTapGestures { offset ->
                        clearJob?.cancel()
                        val idx = ((offset.x / size.width) * history.size).toInt().coerceIn(0, history.size - 1)
                        selectedIndex = idx
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        clearJob = scope.launch {
                            delay(2200)
                            selectedIndex = null
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val barCount = history.size
                val totalWidth = size.width
                val totalHeight = size.height
                val barSpacing = 2.dp.toPx()
                val availableWidth = totalWidth - (barSpacing * (barCount - 1).coerceAtLeast(0))
                val barWidth = (availableWidth / barCount.coerceAtLeast(1)).coerceIn(2.5.dp.toPx(), 14.dp.toPx())

                // Baseline
                drawLine(
                    color = GlassBorderSoft,
                    start = Offset(0f, totalHeight),
                    end = Offset(totalWidth, totalHeight),
                    strokeWidth = 1.dp.toPx(),
                )

                history.forEachIndexed { index, item ->
                    val x = index * (totalWidth / barCount.coerceAtLeast(1))
                    val isSelected = selectedIndex == index
                    val isPeak = item.playCount == maxPlays && maxPlays > 1

                    if (item.playCount == 0) {
                        // Empty-day indicator dot on baseline
                        drawCircle(
                            color = if (isSelected) TextPrimary else GlassBorderMedium,
                            radius = 1.5.dp.toPx(),
                            center = Offset(x + barWidth / 2f, totalHeight - 1.5.dp.toPx()),
                        )
                        return@forEachIndexed
                    }

                    val fraction = (item.playCount.toFloat() / maxPlays).coerceIn(0.06f, 1f)
                    val stagger = ((entrance.value * (barCount + 10)) - index).coerceIn(0f, 1f)
                    val barHeight = totalHeight * fraction * stagger
                    val barTop = totalHeight - barHeight

                    val barColor = when {
                        isSelected -> TextPrimary
                        isPeak -> tint
                        else -> tint.copy(alpha = 0.55f)
                    }

                    // Highlight halo for selected and peak bars
                    if (isSelected || isPeak) {
                        drawRoundRect(
                            color = barColor.copy(alpha = 0.20f),
                            topLeft = Offset(x - 1.5.dp.toPx(), barTop - 2.dp.toPx()),
                            size = Size(barWidth + 3.dp.toPx(), barHeight + 2.dp.toPx()),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }

                    // Bar vertical gradient fill
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                barColor,
                                barColor.copy(alpha = 0.45f),
                            ),
                            startY = barTop,
                            endY = totalHeight,
                        ),
                        topLeft = Offset(x, barTop),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                    )

                    // Cap dot indicator above selected bar
                    if (isSelected) {
                        drawCircle(
                            color = TextPrimary,
                            radius = 2.dp.toPx(),
                            center = Offset(x + barWidth / 2f, barTop - 5.dp.toPx()),
                        )
                    }
                }
            }

            // Scrubbing inspection HUD overlay
            inspectedItem?.let { item ->
                val mins = (item.totalTimeMs / 60000L).toInt()
                val timeStr = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
                val playsLabel = stringResource(
                    if (item.playCount == 1) R.string.details_trends_hud_one else R.string.details_trends_hud_many,
                    item.playCount,
                    timeStr,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(TempoDarkSurfaceElevated)
                        .border(0.8.dp, GlassBorderMedium, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = formatDetailFullDate(parseIsoToTimestamp(item.date)),
                        style = KickerSmall,
                        color = TextPrimary,
                    )
                    Text(
                        text = "·",
                        style = CaptionSmall,
                        color = TextTertiary,
                    )
                    Text(
                        text = playsLabel,
                        style = KickerSmall,
                        color = tint,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Date axis labels with optional midpoint for wide ranges
        val midIndex = history.size / 2
        val midDate = if (history.size >= 45 && midIndex in history.indices) {
            formatDetailChartDate(history[midIndex].date)
        } else {
            null
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDetailChartDate(history.first().date),
                style = CaptionSmall,
                color = TextTertiary,
            )
            if (midDate != null) {
                Text(
                    text = midDate,
                    style = CaptionSmall,
                    color = TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                text = formatDetailChartDate(history.last().date),
                style = CaptionSmall,
                color = TextTertiary,
            )
        }

        if (selectedIndex == null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.details_trends_drag_hint),
                style = CaptionSmall,
                color = TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 4. Audio Features
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AcousticDNASpecSheet(
    audioFeatures: TrackAudioFeatures?,
    moodSummary: TagBasedMoodAnalyzer.MoodSummary?,
    tint: Color = TempoPrimary,
    sectionNumber: String = "03",
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = tint,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionCatalogKicker(
                    number = sectionNumber,
                    label = stringResource(R.string.details_audio_features_title),
                )
                Text(
                    text = when {
                        audioFeatures != null -> stringResource(R.string.details_af_verified)
                        moodSummary != null -> stringResource(R.string.details_af_tag_estimate)
                        else -> stringResource(R.string.details_af_awaiting)
                    },
                    style = CaptionSmall,
                    color = TextTertiary,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (audioFeatures != null || moodSummary != null) {
                val bpm = audioFeatures?.tempo?.roundToInt()?.takeIf { it > 0 }
                val hasHarmonicKey = audioFeatures != null && audioFeatures.hasValidKey

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Tempo / BPM readout
                    if (bpm != null) {
                        val tempoDesc = when {
                            bpm > 140 -> stringResource(R.string.details_af_fast)
                            bpm > 120 -> stringResource(R.string.details_af_upbeat)
                            bpm > 95 -> stringResource(R.string.details_af_moderate)
                            else -> stringResource(R.string.details_af_laidback)
                        }
                        AcousticHeaderMetric(
                            icon = Icons.Rounded.Speed,
                            label = stringResource(R.string.details_af_tempo),
                            primaryValue = "$bpm BPM",
                            sublabel = tempoDesc,
                            tint = tint,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (bpm != null && hasHarmonicKey) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(0.8.dp)
                                .background(GlassBorderSoft)
                        )
                    }

                    // Musical key readout
                    val keyName = audioFeatures?.takeIf { it.hasValidKey }?.musicalKey
                    if (keyName != null) {
                        val keyDesc = audioFeatures?.moodDescription
                            ?: moodSummary?.energyName
                            ?: stringResource(R.string.details_af_awaiting_profile)

                        AcousticHeaderMetric(
                            icon = Icons.Rounded.GraphicEq,
                            label = stringResource(R.string.details_af_key),
                            primaryValue = keyName,
                            sublabel = keyDesc,
                            tint = tint,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (audioFeatures != null) {
                    Spacer(modifier = Modifier.height(20.dp))

                    // Spectrum Meters (Real values from audio features)
                    val energyDesc = when {
                        audioFeatures.energy >= 0.8f -> stringResource(R.string.details_energy_high)
                        audioFeatures.energy >= 0.5f -> stringResource(R.string.details_energy_mid)
                        else -> stringResource(R.string.details_energy_low)
                    }

                    val valenceDesc = when {
                        audioFeatures.valence >= 0.7f -> stringResource(R.string.details_valence_high)
                        audioFeatures.valence >= 0.45f -> stringResource(R.string.details_valence_mid)
                        else -> stringResource(R.string.details_valence_low)
                    }

                    val danceDesc = when {
                        audioFeatures.danceability >= 0.75f -> stringResource(R.string.details_dance_high)
                        audioFeatures.danceability >= 0.5f -> stringResource(R.string.details_dance_mid)
                        else -> stringResource(R.string.details_dance_low)
                    }

                    val acousticDesc = when {
                        audioFeatures.acousticness >= 0.6f -> stringResource(R.string.details_acoustic_high)
                        audioFeatures.acousticness >= 0.3f -> stringResource(R.string.details_acoustic_mid)
                        else -> stringResource(R.string.details_acoustic_low)
                    }

                    // One accent (the artwork tint), staggered reveal
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        AcousticSpecMeter(label = stringResource(R.string.details_energy_label), humanDesc = energyDesc, fraction = audioFeatures.energy, tint = tint, delayMs = 0)
                        AcousticSpecMeter(label = stringResource(R.string.details_mood_label), humanDesc = valenceDesc, fraction = audioFeatures.valence, tint = tint, delayMs = 70)
                        AcousticSpecMeter(label = stringResource(R.string.details_danceability_label), humanDesc = danceDesc, fraction = audioFeatures.danceability, tint = tint, delayMs = 140)
                        AcousticSpecMeter(label = stringResource(R.string.details_acoustic_label), humanDesc = acousticDesc, fraction = audioFeatures.acousticness, tint = tint, delayMs = 210)
                    }
                }

                // Audio feature badges
                val dynamicBadges = mutableListOf<String>()
                if (audioFeatures != null) {
                    if (audioFeatures.energy >= 0.75f) dynamicBadges.add(stringResource(R.string.details_badge_intensity))
                    if (audioFeatures.danceability >= 0.75f) dynamicBadges.add(stringResource(R.string.details_badge_club))
                    if (audioFeatures.valence <= 0.35f) dynamicBadges.add(stringResource(R.string.details_badge_nocturnal))
                    if (audioFeatures.acousticness >= 0.60f) dynamicBadges.add(stringResource(R.string.details_badge_organic))
                    if (audioFeatures.tempo >= 130) dynamicBadges.add(stringResource(R.string.details_badge_fast))
                }

                val moodTags = moodSummary?.moodTags.orEmpty()
                val combinedBadges = (dynamicBadges + moodTags).distinct().take(5)

                if (combinedBadges.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(18.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        combinedBadges.forEach { tag ->
                            MoodTagPill(tag = tag)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AcousticHeaderMetric(
    icon: ImageVector,
    label: String,
    primaryValue: String,
    sublabel: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label.uppercase(Locale.getDefault()),
                style = KickerSmall,
                color = TextTertiary,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = primaryValue,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = DisplayFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sublabel,
            style = CaptionSmall,
            color = TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AcousticSpecMeter(
    label: String,
    humanDesc: String,
    fraction: Float,
    tint: Color,
    delayMs: Int = 0,
) {
    val percent = (fraction * 100).roundToInt().coerceIn(0, 100)
    val animatedPercent by animateIntAsState(
        targetValue = percent,
        animationSpec = tween(durationMillis = 550, delayMillis = delayMs, easing = FastOutSlowInEasing),
        label = "meterPercent",
    )
    val animatedFraction = rememberAnimatedFraction(fraction, delayMs = delayMs, durationMs = 550)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    style = Kicker,
                    color = TextPrimary,
                )
                Text(
                    text = "· $humanDesc",
                    style = CaptionSmall,
                    color = TextTertiary,
                )
            }
            Text(
                text = "$animatedPercent%",
                style = Kicker,
                color = tint,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
        ) {
            // Track
            drawLine(
                color = GlassBorderSoft,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = size.height,
                cap = StrokeCap.Round,
            )
            // Filled bar
            if (animatedFraction > 0f) {
                drawLine(
                    color = tint,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width * animatedFraction.coerceIn(0f, 1f), size.height / 2f),
                    strokeWidth = size.height,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun MoodTagPill(tag: String) {
    Box(
        modifier = Modifier
            .background(GlassFrostMedium, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = tag,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// 5. Listening Standing
// ──────────────────────────────────────────────────────────────

@Composable
fun ListenerAffinitySection(
    engagement: TrackEngagement,
) {
    val score = engagement.engagementScore
    val tier = when {
        score >= 90 -> AffinityTierInfo(
            icon = Icons.Rounded.AutoAwesome,
            status = stringResource(R.string.details_tier_top_status),
            name = stringResource(R.string.details_tier_top_name),
            description = stringResource(R.string.details_tier_top_desc),
            pastelBackground = Color(0xFFFEF3C7),
            pastelBorder = Color(0xFFFDE68A),
            iconBackground = Color(0xFFFDE68A),
            iconBorder = Color(0xFFF59E0B).copy(alpha = 0.35f),
            iconTint = Color(0xFFB45309),
            titleColor = Color(0xFF92400E),
            descColor = Color(0xFF78350F).copy(alpha = 0.88f),
        )
        score >= 80 -> AffinityTierInfo(
            icon = Icons.Rounded.LocalFireDepartment,
            status = stringResource(R.string.details_tier_heavy_status),
            name = stringResource(R.string.details_tier_heavy_name),
            description = stringResource(R.string.details_tier_heavy_desc),
            pastelBackground = Color(0xFFFFEDD5),
            pastelBorder = Color(0xFFFED7AA),
            iconBackground = Color(0xFFFED7AA),
            iconBorder = Color(0xFFEA580C).copy(alpha = 0.35f),
            iconTint = Color(0xFFEA580C),
            titleColor = Color(0xFF9A3412),
            descColor = Color(0xFF7C2D12).copy(alpha = 0.88f),
        )
        score >= 70 -> AffinityTierInfo(
            icon = Icons.Rounded.Speed,
            status = stringResource(R.string.details_tier_regular_status),
            name = stringResource(R.string.details_tier_regular_name),
            description = stringResource(R.string.details_tier_regular_desc),
            pastelBackground = Color(0xFFFFE4E6),
            pastelBorder = Color(0xFFFECDD3),
            iconBackground = Color(0xFFFECDD3),
            iconBorder = Color(0xFFE11D48).copy(alpha = 0.35f),
            iconTint = Color(0xFFE11D48),
            titleColor = Color(0xFF9F1239),
            descColor = Color(0xFF881337).copy(alpha = 0.88f),
        )
        score >= 55 -> AffinityTierInfo(
            icon = Icons.Rounded.MusicNote,
            status = stringResource(R.string.details_tier_moderate_status),
            name = stringResource(R.string.details_tier_moderate_name),
            description = stringResource(R.string.details_tier_moderate_desc),
            pastelBackground = Color(0xFFE0F2FE),
            pastelBorder = Color(0xFFBAE6FD),
            iconBackground = Color(0xFFBAE6FD),
            iconBorder = Color(0xFF0284C7).copy(alpha = 0.35f),
            iconTint = Color(0xFF0284C7),
            titleColor = Color(0xFF075985),
            descColor = Color(0xFF0C4A6E).copy(alpha = 0.88f),
        )
        score >= 40 -> AffinityTierInfo(
            icon = Icons.Rounded.Headphones,
            status = stringResource(R.string.details_tier_occasional_status),
            name = stringResource(R.string.details_tier_occasional_name),
            description = stringResource(R.string.details_tier_occasional_desc),
            pastelBackground = Color(0xFFCCFBF1),
            pastelBorder = Color(0xFF99F6E4),
            iconBackground = Color(0xFF99F6E4),
            iconBorder = Color(0xFF0D9488).copy(alpha = 0.35f),
            iconTint = Color(0xFF0D9488),
            titleColor = Color(0xFF115E59),
            descColor = Color(0xFF134E4A).copy(alpha = 0.88f),
        )
        score >= 25 -> AffinityTierInfo(
            icon = Icons.Rounded.GraphicEq,
            status = stringResource(R.string.details_tier_background_status),
            name = stringResource(R.string.details_tier_background_name),
            description = stringResource(R.string.details_tier_background_desc),
            pastelBackground = Color(0xFFF1F5F9),
            pastelBorder = Color(0xFFE2E8F0),
            iconBackground = Color(0xFFE2E8F0),
            iconBorder = Color(0xFF94A3B8).copy(alpha = 0.35f),
            iconTint = Color(0xFF475569),
            titleColor = Color(0xFF334155),
            descColor = Color(0xFF475569).copy(alpha = 0.88f),
        )
        else -> AffinityTierInfo(
            icon = Icons.Rounded.Timeline,
            status = stringResource(R.string.details_tier_rare_status),
            name = stringResource(R.string.details_tier_rare_name),
            description = stringResource(R.string.details_tier_rare_desc),
            pastelBackground = Color(0xFFF1F5F9),
            pastelBorder = Color(0xFFE2E8F0),
            iconBackground = Color(0xFFE2E8F0),
            iconBorder = Color(0xFF94A3B8).copy(alpha = 0.35f),
            iconTint = Color(0xFF475569),
            titleColor = Color(0xFF334155),
            descColor = Color(0xFF475569).copy(alpha = 0.88f),
        )
    }

    // Intentional pastel contrast card paired with Artist's FanStandingCard
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = tier.pastelBackground,
        border = BorderStroke(1.dp, tier.pastelBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tier.iconBackground)
                    .border(0.8.dp, tier.iconBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = tier.icon,
                    contentDescription = null,
                    tint = tier.iconTint,
                    modifier = Modifier.size(16.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tier.name,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = DisplayFontFamily,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = tier.titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tier.status.uppercase(Locale.getDefault()),
                    style = KickerSmall,
                    color = tier.descColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "$score / 100",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = DisplayFontFamily,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = tier.titleColor,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(R.string.details_engagement_score).uppercase(Locale.getDefault()),
                    style = KickerSmall,
                    color = tier.descColor,
                    maxLines = 1,
                )
            }
        }
    }
}

private data class AffinityTierInfo(
    val icon: ImageVector,
    val status: String,
    val name: String,
    val description: String,
    val pastelBackground: Color,
    val pastelBorder: Color,
    val iconBackground: Color,
    val iconBorder: Color,
    val iconTint: Color,
    val titleColor: Color,
    val descColor: Color,
)

// ──────────────────────────────────────────────────────────────
// 6. Listening Timeline & Milestones
// ──────────────────────────────────────────────────────────────

@Composable
fun ListeningOdysseySection(
    trackDetails: TrackDetails,
    engagement: TrackEngagement?,
    habitualHour: String?,
    habitualHourOfDay: Int? = null,
    sectionNumber: String = "01",
) {
    val firstListen = trackDetails.firstPlayed ?: engagement?.firstPlayedTimestamp
    val lastListen = trackDetails.lastPlayed ?: engagement?.lastPlayedTimestamp

    // Construct milestones for first played, peak listening hour, and latest played
    val milestones = listOfNotNull(
        firstListen?.let {
            OdysseyMilestone(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.details_stat_first_played),
                value = formatDetailMediumDate(it),
            )
        },
        habitualHour?.let {
            OdysseyMilestone(
                icon = habitualHourIcon(habitualHourOfDay),
                title = stringResource(R.string.details_most_active),
                value = it,
            )
        },
        lastListen?.let {
            OdysseyMilestone(
                icon = Icons.Rounded.Headphones,
                title = stringResource(R.string.details_timeline_latest),
                value = formatDetailMediumDate(it),
            )
        },
    )
    if (milestones.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionCatalogKicker(
            number = sectionNumber,
            label = stringResource(R.string.details_timeline_title),
        )

        Spacer(modifier = Modifier.height(18.dp))

        DetailMilestoneGrid(milestones = milestones)
    }
}

/**
 * Returns an icon representing the time of day for the given hour (0..23).
 */
private fun habitualHourIcon(hourOfDay: Int?): ImageVector = when (hourOfDay) {
    in 5..7 -> Icons.Rounded.WbTwilight       // Dawn (5-7 AM)
    in 8..11 -> Icons.Rounded.LightMode       // Morning (8-11 AM)
    in 12..16 -> Icons.Rounded.WbSunny        // Afternoon (12-4 PM)
    in 17..21 -> Icons.Rounded.WbTwilight     // Evening (5-9 PM)
    in 22..23, in 0..4 -> Icons.Rounded.DarkMode // Night (10 PM - 4 AM)
    else -> Icons.Rounded.DarkMode
}

// ──────────────────────────────────────────────────────────────
// 7. Playback Breakdown
// ──────────────────────────────────────────────────────────────

@Composable
fun PlaybackFidelitySection(
    engagement: TrackEngagement,
    tint: Color = TempoPrimary,
    sectionNumber: String = "04",
) {
    val total = engagement.playCount.coerceAtLeast(1)
    val fullPlaysRatio = (engagement.fullPlaysCount.toFloat() / total).coerceIn(0f, 1f)
    val partialPlaysRatio = (engagement.partialPlaysCount.toFloat() / total).coerceIn(0f, 1f)
    val skipsRatio = (engagement.skipsCount.toFloat() / total).coerceIn(0f, 1f)
    val playbackSummary = stringResource(
        R.string.details_playback_a11y_summary,
        engagement.fullPlaysCount,
        engagement.partialPlaysCount,
        engagement.skipsCount,
    )

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = tint,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SectionCatalogKicker(
                number = sectionNumber,
                label = stringResource(R.string.details_playback_title),
            )

            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        contentDescription = playbackSummary
                    }
            ) {
                // Segmented bar: one clipped rounded track with plain segment
                // rects inside — no per-segment corner seams between neighbors.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(GlassBorderSoft)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        if (fullPlaysRatio > 0f) {
                            drawRect(
                                color = TempoSuccess,
                                topLeft = Offset(0f, 0f),
                                size = Size(w * fullPlaysRatio, size.height),
                            )
                        }
                        if (partialPlaysRatio > 0f) {
                            drawRect(
                                color = TempoWarning,
                                topLeft = Offset(w * fullPlaysRatio, 0f),
                                size = Size(w * partialPlaysRatio, size.height),
                            )
                        }
                        if (skipsRatio > 0f) {
                            drawRect(
                                color = TempoError,
                                topLeft = Offset(w * (fullPlaysRatio + partialPlaysRatio), 0f),
                                size = Size(w * skipsRatio, size.height),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Legend with concrete counts
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    FidelityLegendItem(
                        color = TempoSuccess,
                        label = stringResource(
                            R.string.details_playback_legend_fmt,
                            stringResource(R.string.details_playback_full_label),
                            engagement.fullPlaysCount,
                        ),
                    )
                    FidelityLegendItem(
                        color = TempoWarning,
                        label = stringResource(
                            R.string.details_playback_legend_fmt,
                            stringResource(R.string.details_playback_partial_label),
                            engagement.partialPlaysCount,
                        ),
                    )
                    FidelityLegendItem(
                        color = TempoError,
                        label = stringResource(
                            R.string.details_playback_legend_fmt,
                            stringResource(R.string.details_playback_skipped_label),
                            engagement.skipsCount,
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Telemetry Data Points
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                TelemetryMiniCell(
                    label = stringResource(R.string.details_stat_replays),
                    value = "${engagement.replayCount}",
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(0.8.dp)
                        .background(GlassBorderSoft)
                )

                TelemetryMiniCell(
                    label = stringResource(R.string.details_telemetry_pauses),
                    value = String.format(Locale.getDefault(), "%.1f", engagement.averagePauseCount),
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(0.8.dp)
                        .background(GlassBorderSoft)
                )

                TelemetryMiniCell(
                    label = stringResource(R.string.details_telemetry_sessions),
                    value = "${engagement.uniqueSessionsCount}",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FidelityLegendItem(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = CaptionSmall,
            color = TextTertiary,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// 8. Streaming & Actions
// ──────────────────────────────────────────────────────────────

@Composable
fun StreamingHubSection(
    spotifyUrl: String?,
    appleMusicUrl: String?,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val spotifyMissingMsg = stringResource(R.string.details_spotify_not_found)
    val appleMissingMsg = stringResource(R.string.details_apple_not_found)
    val hasSpotify = !spotifyUrl.isNullOrBlank()
    val hasApple = !appleMusicUrl.isNullOrBlank()
    val bothPresent = hasSpotify && hasApple

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (hasSpotify) {
            val openSpotifyCd = stringResource(R.string.details_open_spotify)
            ExternalStreamActionCard(
                label = stringResource(
                    if (bothPresent) R.string.details_label_spotify else R.string.details_open_spotify
                ),
                contentDescription = openSpotifyCd,
                accent = SpotifyGreen,
                modifier = Modifier.weight(1f),
                onClick = {
                    val opened = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spotifyUrl)))
                        true
                    }.getOrDefault(false)
                    if (!opened) onError(spotifyMissingMsg)
                },
            )
        }
        if (hasApple) {
            val openAppleCd = stringResource(R.string.details_open_apple_music)
            ExternalStreamActionCard(
                label = stringResource(
                    if (bothPresent) R.string.details_label_apple_music else R.string.details_open_apple_music
                ),
                contentDescription = openAppleCd,
                accent = TempoPop,
                modifier = Modifier.weight(1f),
                onClick = {
                    val opened = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(appleMusicUrl)))
                        true
                    }.getOrDefault(false)
                    if (!opened) onError(appleMissingMsg)
                },
            )
        }
    }
}

@Composable
private fun ExternalStreamActionCard(
    label: String,
    contentDescription: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cardShape = RoundedCornerShape(16.dp)
    GlassCard(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(cardShape)
            .semantics { this.contentDescription = contentDescription }
            .premiumClickable(role = Role.Button, onClick = onClick),
        shape = cardShape,
        variant = GlassCardVariant.QuietGlass,
        accentColor = accent,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Dialogs: Edit Title & Delete Song
// ──────────────────────────────────────────────────────────────

@Composable
private fun EditTitleDialog(
    currentTitle: String,
    isSaving: Boolean,
    error: String?,
    onClearWarnings: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var titleText by remember { mutableStateOf(currentTitle) }
    val trimmed = titleText.trim()
    val isUnchanged = trimmed == currentTitle
    val canSave = trimmed.isNotEmpty() && !isUnchanged && !isSaving

    Dialog(onDismissRequest = { if (!isSaving) onDismiss() }) {
        TempoDialogSurface {
            TempoDialogIcon(
                icon = TempoIcons.Edit,
                tint = TempoPrimary,
                size = 48
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.details_edit_title_dialog_title))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = stringResource(R.string.details_edit_title_body))
            Spacer(modifier = Modifier.height(20.dp))

            TempoDialogTextField(
                value = titleText,
                onValueChange = {
                    if (it.length <= 200) {
                        titleText = it
                        if (error != null) onClearWarnings()
                    }
                },
                label = stringResource(R.string.details_edit_title_label),
                isError = error != null || trimmed.isEmpty(),
                supportingText = when {
                    error != null -> error
                    trimmed.isEmpty() -> stringResource(R.string.details_edit_title_empty)
                    isUnchanged -> stringResource(R.string.details_edit_title_unchanged)
                    else -> "${titleText.length} / 200"
                }
            )

            Spacer(modifier = Modifier.height(24.dp))

            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = TempoPrimary)
                }
            } else {
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.common_save),
                    onPrimary = { onSave(trimmed) },
                    secondaryText = stringResource(R.string.common_cancel),
                    onSecondary = onDismiss,
                    primaryEnabled = canSave
                )
            }
        }
    }
}

@Composable
private fun MergeConfirmDialog(
    target: me.avinas.tempo.data.local.entities.Track,
    isMerging: Boolean,
    error: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!isMerging) onDismiss() }) {
        TempoDialogSurface {
            TempoDialogIcon(
                icon = TempoIcons.MergeStreams,
                tint = TempoPrimary,
                size = 48
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.details_edit_title_merge_title))
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogBody(
                text = stringResource(
                    R.string.details_edit_title_merge_message,
                    target.title,
                    target.artist
                )
            )

            // Failure feedback lives in the dialog that triggered it: dismissing the
            // dialog was previously the only outcome of a merge that did not happen.
            if (error != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = TempoError,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (isMerging) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = TempoPrimary)
                }
            } else {
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.details_edit_title_merge_button),
                    onPrimary = onConfirm,
                    secondaryText = stringResource(R.string.common_cancel),
                    onSecondary = onDismiss
                )
            }
        }
    }
}

@Composable
private fun DeleteSongConfirmDialog(
    trackDetails: TrackDetails,
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!isDeleting) onDismiss() }) {
        TempoDialogSurface {
            TempoDialogIcon(
                icon = TempoIcons.Trash,
                tint = TempoError,
                size = 48
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.details_delete_song_title))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = "“${trackDetails.track.title}” by ${trackDetails.track.artist}")
            Spacer(modifier = Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TempoError.copy(alpha = 0.08f))
                    .border(0.5.dp, TempoError.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.details_delete_song_warning),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TempoError
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "• ${stringResource(R.string.details_delete_song_bullet_history, trackDetails.lifetimePlayCount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "• ${stringResource(R.string.details_delete_song_undone)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (isDeleting) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = TempoError)
                }
            } else {
                TempoDialogDangerButton(
                    text = stringResource(R.string.history_delete_button),
                    onClick = onConfirm,
                    icon = TempoIcons.Trash
                )
                Spacer(modifier = Modifier.height(6.dp))
                TempoDialogSecondaryButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = onDismiss
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Helpers & Motion Primitives
// ──────────────────────────────────────────────────────────────

private fun parseIsoToTimestamp(isoDate: String): Long {
    return try {
        val localDate = java.time.LocalDate.parse(isoDate.take(10))
        localDate.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (_: Exception) {
        System.currentTimeMillis()
    }
}

fun formatReleaseDate(dateString: String?): String? {
    if (dateString.isNullOrBlank()) return null
    return try {
        val date = java.time.LocalDate.parse(dateString.take(10))
        java.time.format.DateTimeFormatter
            .ofPattern("MMMM d, yyyy")
            .format(date)
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun rememberAnimatedFraction(
    target: Float,
    delayMs: Int = 0,
    durationMs: Int = 600,
): Float {
    if (rememberReducedMotion()) return target
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(target) { started = true }
    val fraction by animateFloatAsState(
        targetValue = if (started) target else 0f,
        animationSpec = tween(durationMillis = durationMs, delayMillis = delayMs, easing = FastOutSlowInEasing),
        label = "fraction",
    )
    return fraction
}

/**
 * Keeps artwork-derived accents usable on dark glass: tames neon saturation
 * and lifts near-black swatches into a readable accent band. Grays keep their
 * hue (coercing saturation on a gray would fabricate a red tint).
 */
internal fun conditionedAccent(color: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    if (hsv[1] < 0.12f) {
        hsv[2] = hsv[2].coerceIn(0.55f, 0.80f)
    } else {
        hsv[1] = hsv[1].coerceIn(0.30f, 0.72f)
        hsv[2] = hsv[2].coerceIn(0.52f, 0.82f)
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
private fun rememberDominantColor(trackDetails: TrackDetails): Color {
    val context = LocalContext.current
    var dominantColor by remember { mutableStateOf(TempoPrimary) }

    LaunchedEffect(trackDetails.track.albumArtUrl, trackDetails.localBackupArtUrl) {
        val url = if (!trackDetails.track.albumArtUrl.isNullOrBlank()) {
            MusicBrainzEnrichmentService.fixHttpUrl(trackDetails.track.albumArtUrl)
        } else {
            trackDetails.localBackupArtUrl
        }
        if (url.isNullOrBlank()) return@LaunchedEffect
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(url)
                .size(64, 64)
                .build(),
        )
        var bitmap = (result.image as? BitmapImage)?.bitmap ?: return@LaunchedEffect
        if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
            bitmap = bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        }
        val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
        val color = palette.dominantSwatch?.rgb?.let { conditionedAccent(Color(it)) } ?: TempoPrimary
        dominantColor = color
    }
    return dominantColor
}

// ──────────────────────────────────────────────────────────────
// Share Sheet
// ──────────────────────────────────────────────────────────────

@Composable
private fun SongShareSheet(
    trackDetails: TrackDetails,
    uiState: SongDetailsUiState,
    onDismiss: () -> Unit,
) {
    SingleCardShareSheet(
        artworkUrl = trackDetails.track.albumArtUrl,
        onDismiss = onDismiss,
    ) { page, showSummary ->
        val engagement = uiState.engagement
        val completionFraction = engagement?.let { it.averageCompletionPercent / 100f }
        val skipFraction = engagement?.let {
            if (it.playCount > 0) it.skipsCount.toFloat() / it.playCount else null
        }
        SongShareCard(
            trackDetails = trackDetails,
            card = page.card,
            modifier = Modifier.fillMaxSize(),
            genre = uiState.genre,
            mood = uiState.moodSummary?.moodName,
            habitualHour = uiState.habitualHour,
            peakBingeDay = uiState.peakBingeDay,
            completionRate = completionFraction,
            skipRate = skipFraction,
            releaseYear = uiState.releaseYear,
            showSummary = showSummary,
        )
    }
}
