package me.avinas.tempo.ui.details

/* Tempo · ArtistDetails · Listening Profile.
 * Mirrors the SongDetails editorial system:
 * - Frosted header with collapsed title on scroll + gradient scrim
 * - Dominant-color accent extracted from the artist image
 * - ArtAtmosphere room layer, skeleton loading, hairline stat masthead
 * - Design tokens (TextPrimary/Secondary/Tertiary, KickerSmall, DisplayFontFamily)
 * - Zero emojis, 100% vector icons
 */

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.stats.ArtistDetails
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopAlbum
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.components.ArtistShareCard
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.DetailTimeFilterBar
import me.avinas.tempo.ui.components.DetailTimeFilterContentPadding
import me.avinas.tempo.ui.components.FrostedCompactIconButton
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.LocalHideStreaks
import me.avinas.tempo.ui.components.SectionCatalogKicker
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.frostedSemanticInk
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoIcons
import me.avinas.tempo.ui.components.share.SingleCardShareSheet
import me.avinas.tempo.ui.theme.*
import java.util.Locale

@Composable
fun ArtistDetailsScreen(
    artistId: Long? = null,
    artistName: String? = null,
    onNavigateBack: () -> Unit,
    onNavigateToSong: (Long) -> Unit,
    onNavigateToAlbum: (String, String) -> Unit = { _, _ -> },
    viewModel: ArtistDetailsViewModel = hiltViewModel()
) {
    // Load artist by ID or name
    LaunchedEffect(artistId, artistName) {
        if (artistId != null && artistId > 0) {
            viewModel.loadArtistById(artistId)
        } else if (artistName != null) {
            viewModel.loadArtistByName(artistName)
        }
    }

    val uiState by viewModel.uiState.collectAsState()
    val artistDetails = uiState.artistDetails
    var songEdit by remember { mutableStateOf<Pair<SongEditAction, List<TopTrack>>?>(null) }
    var selectionResetKey by remember { mutableIntStateOf(0) }
    val resources = LocalContext.current.resources

    DeepOceanBackground {
        if (uiState.isLoading) {
            ArtistDetailsLoadingSkeleton()
        } else if (artistDetails != null) {
            ArtistDetailsContent(
                artistDetails = artistDetails,
                uiState = uiState,
                onNavigateBack = onNavigateBack,
                onNavigateToSong = onNavigateToSong,
                onNavigateToAlbum = onNavigateToAlbum,
                onRefreshImage = { viewModel.refreshArtistImage() },
                onShowRenameDialog = { viewModel.showRenameDialog() },
                onShowSplitDialog = { viewModel.showSplitDialog() },
                onEditCover = { viewModel.showCoverPicker() },
                onTimeRangeSelected = viewModel::onTimeRangeSelected,
                onClearSnackbar = viewModel::clearSnackbar,
                onSeeAllSongs = viewModel::openAllSongsSheet,
                onLibraryEdited = viewModel::reloadAfterLibraryEdit,
                onLibraryEditMessage = viewModel::showLibraryEditMessage,
                allSongsSheet = {
                    if (uiState.showAllSongsSheet) {
                        AllArtistSongsSheet(
                            artistName = artistDetails.artist.name,
                            songs = uiState.allSongs,
                            isLoading = uiState.isLoadingAllSongs,
                            error = uiState.allSongsError,
                            searchQuery = uiState.allSongsSearchQuery,
                            sort = uiState.allSongsSort,
                            accent = rememberArtistAccentColor(
                                artistDetails.artist.imageUrl
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) },
                            ),
                            onSearchQueryChange = viewModel::onAllSongsSearchQueryChange,
                            onSortSelected = viewModel::onAllSongsSortSelected,
                            onRetry = viewModel::retryAllSongs,
                            onSelectSong = onNavigateToSong,
                            onDismiss = viewModel::dismissAllSongsSheet,
                            onEditSelection = if (artistDetails.artist.id > 0) {
                                { action, songs -> songEdit = action to songs }
                            } else {
                                null
                            },
                            selectionResetKey = selectionResetKey,
                        )
                    }
                    songEdit?.let { (action, songs) ->
                        SongEditSheet(
                            action = action,
                            songs = songs,
                            artist = artistDetails.artist,
                            onDismiss = { songEdit = null },
                            onFinished = { outcome ->
                                songEdit = null
                                selectionResetKey++
                                viewModel.showLibraryEditMessage(describeLibraryEdit(resources, outcome))
                                if ((outcome as? LibraryEditOutcome.Moved)?.sourceArtistDeleted == true) {
                                    onNavigateBack()
                                } else {
                                    viewModel.reloadAfterLibraryEdit(artistDetails.artist.id)
                                }
                            },
                        )
                    }
                },
                coverPickerSheet = {
                    if (uiState.showCoverPicker) {
                        CoverArtPickerSheet(
                            state = uiState.coverPickerState,
                            providers = me.avinas.tempo.data.enrichment.CoverArtPickerService.ARTIST_PROVIDERS,
                            title = stringResource(R.string.details_change_artist_photo_title),
                            body = stringResource(R.string.details_change_artist_photo_body),
                            onSelect = viewModel::selectCover,
                            onSelectProvider = viewModel::setSelectedCoverProvider,
                            onGallerySelected = viewModel::selectCoverFromGallery,
                            onResetAutomatic = viewModel::resetCoverToAutomatic,
                            onRetry = { viewModel.retryCoverCandidates() },
                            onRetryProvider = viewModel::retryCoverCandidates,
                            onDismiss = viewModel::dismissCoverPicker,
                        )
                    }
                },
            )
        } else {
            DetailErrorState(
                icon = Icons.Rounded.MusicNote,
                message = uiState.error ?: stringResource(R.string.details_artist_not_found),
                onNavigateBack = onNavigateBack,
                onRetry = { viewModel.retry() },
            )
        }
    }

    // Rename dialog lives outside the loading/error branches
    val details = artistDetails
    if (details != null && uiState.showRenameDialog) {
        ArtistRenameDialog(
            currentName = details.artist.name,
            artistId = details.artist.id,
            splitArtists = uiState.detectedSplitArtists,
            isDetecting = uiState.isDetectingSplits,
            isRenaming = uiState.isRenaming,
            renameSuccess = uiState.renameSuccess,
            onDetectSplits = { newName -> viewModel.detectSplitsAndRename(newName) },
            onConfirmRenameAndMerge = { newName, mergeIds ->
                viewModel.confirmRenameAndMerge(newName, mergeIds)
            },
            onConfirmRenameOnly = { newName -> viewModel.confirmRenameOnly(newName) },
            onDismiss = { viewModel.dismissRenameDialog() }
        )
    }

    // Split-artist dialog (manual escape hatch for wrongly merged/collapsed artists)
    if (details != null && uiState.showSplitDialog) {
        val splitSourceId = details.artist.id
        ArtistSplitDialog(
            sourceArtistId = splitSourceId,
            sourceArtistName = details.artist.name,
            onDismiss = { viewModel.dismissSplitDialog() },
            onSplitComplete = { sourceDeleted ->
                viewModel.dismissSplitDialog()
                if (sourceDeleted) {
                    // The artist no longer exists — leave the details screen
                    onNavigateBack()
                } else {
                    // Reload to reflect the tracks that were moved out
                    viewModel.loadArtistById(splitSourceId)
                }
            }
        )
    }
}

@Composable
private fun ArtistDetailsLoadingSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SkeletonBlock(modifier = Modifier.size(232.dp), cornerRadius = 116.dp)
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

@Composable
fun ArtistDetailsContent(
    artistDetails: ArtistDetails,
    uiState: ArtistDetailsUiState,
    onNavigateBack: () -> Unit,
    onNavigateToSong: (Long) -> Unit,
    onNavigateToAlbum: (String, String) -> Unit = { _, _ -> },
    onRefreshImage: () -> Unit,
    onShowRenameDialog: () -> Unit = {},
    onShowSplitDialog: () -> Unit = {},
    onEditCover: () -> Unit = {},
    onTimeRangeSelected: (TimeRange) -> Unit = {},
    onClearSnackbar: () -> Unit = {},
    onSeeAllSongs: () -> Unit = {},
    onLibraryEdited: (artistId: Long) -> Unit = {},
    onLibraryEditMessage: (String) -> Unit = {},
    allSongsSheet: @Composable () -> Unit = {},
    coverPickerSheet: @Composable () -> Unit = {},
) {
    var showMenu by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var showFixSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearSnackbar()
        }
    }

    val normalizedImageUrl = remember(artistDetails.artist.imageUrl) {
        artistDetails.artist.imageUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
    }
    val accent = rememberArtistAccentColor(normalizedImageUrl)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val hideStreaks = LocalHideStreaks.current

    val hasJourney = artistDetails.firstListenedDate != null ||
        artistDetails.firstDiscovery?.firstListenTimestamp != null ||
        artistDetails.lastListenedDate != null ||
        artistDetails.peakListeningHour != null ||
        (artistDetails.listeningStreakDays > 1 && !hideStreaks)
    val hasTopSongs = artistDetails.topSongs.isNotEmpty()
    val hasTopAlbums = artistDetails.topAlbums.isNotEmpty()
    val sectionNumbers = remember(hasJourney, hasTopSongs, hasTopAlbums) {
        var next = 0
        mapOf(
            "journey" to hasJourney,
            "top_songs" to hasTopSongs,
            "top_albums" to hasTopAlbums,
        ).mapNotNull { (id, visible) ->
            if (visible) id to "%02d".format(++next) else null
        }.toMap()
    }

    // Collapsed header title appears when the hero name scrolls under the
    // top bar — anchored to its live position, not a scroll-pixel guess.
    val density = LocalDensity.current
    val headerBottomPx = with(density) {
        (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp).toPx()
    }
    val transitionPx = with(density) { 64.dp.toPx() }
    var rawCollapseProgress by remember { mutableFloatStateOf(0f) }
    val collapseProgress: () -> Float = {
        if (listState.firstVisibleItemIndex > 0) 1f else rawCollapseProgress
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val bgBackdropState = rememberFrostedBackdropState(isPreBlurred = true)
        val topBarBackdropState = rememberFrostedBackdropState()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .frostedBackdropSource(topBarBackdropState),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .frostedBackdropSource(bgBackdropState),
            ) {
                // The room recolors per artist: blurred image wash behind all content.
                ArtAtmosphereLayer(
                    artUrl = normalizedImageUrl,
                    tint = accent,
                )
            }

            val contentAlpha by animateFloatAsState(
                targetValue = if (uiState.isRangeLoading) 0.5f else 1f,
                animationSpec = tween(180),
                label = "rangeContentAlpha",
            )

            androidx.compose.runtime.CompositionLocalProvider(
                LocalFrostedBackdrop provides bgBackdropState,
            ) {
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
            // 1. Hero Stage
            item(key = "hero_section") {
                ArtistHeroSection(
                    artistDetails = artistDetails,
                    accent = accent,
                    onRefreshImage = onRefreshImage,
                    isRefreshingImage = uiState.isRefreshingImage,
                    onShowRenameDialog = onShowRenameDialog,
                    onEditCover = onEditCover,
                    isManualCover = uiState.isManualCover,
                    onNamePositioned = { top ->
                        rawCollapseProgress =
                            ((headerBottomPx + transitionPx - top) / transitionPx).coerceIn(0f, 1f)
                    },
                )
            }

            if (artistDetails.artist.id > 0 && isPlaceholderArtist(artistDetails.artist.name)) {
                item(key = "placeholder_fix") {
                    Notice(
                        title = stringResource(R.string.le_fix_notice_title),
                        text = stringResource(R.string.le_fix_notice_body, artistDetails.artist.name),
                        icon = Icons.Rounded.AutoFixHigh,
                        tone = NoticeTone.Warning,
                        actionLabel = stringResource(R.string.le_fix_notice_action),
                        onAction = { showFixSheet = true },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            item(key = "edit_actions") {
                HeroEditActions(
                    listOf(
                        HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Edit, stringResource(R.string.details_rename_artist), onShowRenameDialog),
                        HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Image, stringResource(R.string.details_change_artist_photo), onEditCover),
                        HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Refresh, stringResource(R.string.details_refresh_artist_image), onRefreshImage, busy = uiState.isRefreshingImage),
                    ),
                    Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
            }

            // You and this artist: plays, time, first listen, standing (DESIGN.md §7.6)
            item(key = "relationship") {
                val time = me.avinas.tempo.ui.design.formatDuration(artistDetails.personalTotalTimeMs)
                val first = artistDetails.firstListenedDate
                val tier = fanTier(artistDetails.personalPlayCount, uiState.artistPercentile)
                val locale = me.avinas.tempo.ui.design.currentLocale()
                val standing = buildList {
                    add(StandingFact(tier.icon, tier.status))
                    if (artistDetails.uniqueTracksPlayed > 0) add(StandingFact(androidx.compose.material.icons.Icons.Rounded.MusicNote, "${formatCount(artistDetails.uniqueTracksPlayed.toLong())} " + stringResource(R.string.details_unique_tracks).lowercase(locale)))
                    if (artistDetails.uniqueAlbumsPlayed > 0) add(StandingFact(androidx.compose.material.icons.Icons.Rounded.Album, "${formatCount(artistDetails.uniqueAlbumsPlayed.toLong())} " + stringResource(R.string.details_unique_albums).lowercase(locale)))
                    if (artistDetails.listeningStreakDays > 1) add(StandingFact(androidx.compose.material.icons.Icons.Rounded.Whatshot, stringResource(R.string.ln_detail_streak, artistDetails.listeningStreakDays)))
                    artistDetails.peakListeningHour?.let { h ->
                        val label = java.time.LocalTime.of(h, 0).format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT).withLocale(locale))
                        add(StandingFact(androidx.compose.material.icons.Icons.Rounded.Schedule, stringResource(R.string.ln_detail_usually, label)))
                    }
                }
                RelationshipCard(
                    heading = stringResource(R.string.ln_detail_you_artist),
                    plays = artistDetails.personalPlayCount,
                    phrase = if (first != null) stringResource(R.string.ln_detail_time_since, time, formatDetailMediumDate(first)) else time,
                    glow = accent,
                    standing = standing,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            if (uiState.selectedTimeRange != TimeRange.ALL_TIME && artistDetails.personalPlayCount == 0) {
                item(key = "empty_range_banner") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                        DetailEmptyRangeBanner(
                            accent = accent,
                            onResetToAllTime = { onTimeRangeSelected(TimeRange.ALL_TIME) },
                        )
                    }
                }
            }

            // 5. Top Songs
            if (hasTopSongs) {
                item(key = "top_songs_section") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                        TopSongsPanel(
                            songs = artistDetails.topSongs.take(5),
                            onNavigateToSong = onNavigateToSong,
                            accent = accent,
                            sectionNumber = sectionNumbers["top_songs"] ?: "02",
                            totalSongCount = maxOf(artistDetails.uniqueTracksPlayed, artistDetails.topSongs.size),
                            onSeeAllSongs = onSeeAllSongs,
                        )
                    }
                }
            }

            // 6. Top Albums
            if (hasTopAlbums) {
                item(key = "top_albums_header") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 14.dp)
                    ) {
                        SectionCatalogKicker(
                            number = sectionNumbers["top_albums"] ?: "03",
                            label = stringResource(R.string.details_top_albums),
                        )
                    }
                }

                item(key = "top_albums_row") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp)
                    ) {
                        // Stable identity key: the old index-baked key renamed every
                        // row on insert/reorder, reusing slots mid-scroll ->
                        // subcompose IllegalArgumentException. Album+artist is the
                        // identity (matches TopAlbum keying in stats).
                        itemsIndexed(
                            items = artistDetails.topAlbums,
                            key = { _, album -> "album_${album.album}_${album.artist}" },
                            contentType = { _, _ -> "album" }
                        ) { _, album ->
                            TopAlbumCard(
                                album = album,
                                accent = accent,
                                onClick = { onNavigateToAlbum(album.album, album.artist) },
                            )
                        }
                    }
                }
            }

            // 7. Footer
            item(key = "footer") {
                Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 32.dp)) {
                    DetailFooter()
                }
            }
        }
            }
        }

        androidx.compose.runtime.CompositionLocalProvider(
            LocalFrostedBackdrop provides topBarBackdropState,
        ) {
            DetailTimeFilterBar(
                selectedRange = uiState.selectedTimeRange,
                onRangeSelected = onTimeRangeSelected,
            )
        }

        DetailSnackbarHost(hostState = snackbarHostState)


        androidx.compose.runtime.CompositionLocalProvider(
            LocalFrostedBackdrop provides topBarBackdropState,
        ) {
            DetailTopBar(
                title = artistDetails.artist.name,
                subtitle = artistDetails.topGenres.firstOrNull()
                    ?: artistDetails.artist.genres.firstOrNull(),
                leadingThumbnail = normalizedImageUrl?.let { imageUrl ->
                    {
                        CachedAsyncImage(
                            imageUrl = imageUrl,
                            contentDescription = null,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    }
                },
                shareContentDescription = stringResource(R.string.share_content_description),
                menuContentDescription = stringResource(R.string.details_action_artist_options),
                onNavigateBack = onNavigateBack,
                onShare = { showShareDialog = true },
                onMenuClick = { showMenu = true },
                collapseProgressProvider = collapseProgress,
            )
        }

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
                    title = stringResource(R.string.details_merge_with),
                    leadingIcon = TempoIcons.MergeStreams,
                    onClick = {
                        showMenu = false
                        showMergeDialog = true
                    }
                )
                TempoDropdownMenuItem(
                    title = stringResource(R.string.details_rename_artist),
                    leadingIcon = TempoIcons.Edit,
                    onClick = {
                        showMenu = false
                        onShowRenameDialog()
                    }
                )
                TempoDropdownMenuItem(
                    title = stringResource(R.string.details_split_artist),
                    leadingIcon = TempoIcons.SplitStreams,
                    onClick = {
                        showMenu = false
                        onShowSplitDialog()
                    }
                )
            }
        }

        if (showShareDialog) {
            ArtistShareSheet(
                artistDetails = artistDetails,
                percentile = uiState.artistPercentile,
                onDismiss = { showShareDialog = false },
            )
        }

        // Artwork picker — the same sheet the song screen uses.
        coverPickerSheet()

        // Full song catalogue sheet for this artist.
        allSongsSheet()

        if (showFixSheet) {
            PlaceholderArtistFixSheet(
                artist = artistDetails.artist,
                onDismiss = { showFixSheet = false },
                onFinished = { outcome ->
                    showFixSheet = false
                    onLibraryEditMessage(describeLibraryEdit(resources, outcome))
                    if (outcome.sourceArtistDeleted) onNavigateBack() else onLibraryEdited(artistDetails.artist.id)
                },
            )
        }

        // Artist Merge Dialog
        if (showMergeDialog) {
            ArtistMergeSearchDialog(
                source = artistDetails.artist,
                onDismiss = { showMergeDialog = false },
                onMergeComplete = { keptId, _ -> onLibraryEdited(keptId) }
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 1. Hero Stage
// ──────────────────────────────────────────────────────────────

/**
 * Round control that floats over the portrait.
 *
 * Uses a 48dp outer touch wrapper around a 36dp frosted visual badge so touch
 * targets meet Android accessibility guidelines without bloating the chrome.
 */
@Composable
private fun HeroOverlayButton(
    icon: ImageVector,
    contentDescription: String,
    accent: Color,
    onClick: () -> Unit,
    isLoading: Boolean = false,
) {
    if (isLoading) {
        val palette = LocalFrostedGlassPalette.current
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics {
                    role = Role.Button
                    this.contentDescription = contentDescription
                }
                .premiumClickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .shadow(
                        elevation = 3.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.16f),
                        spotColor = Color.Black.copy(alpha = 0.24f),
                    )
                    .clip(CircleShape)
                    .background(palette.fallbackDiscTop)
                    .border(0.85.dp, palette.topRimColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = frostedSemanticInk(accent, palette),
                    strokeWidth = 2.dp,
                )
            }
        }
    } else {
        FrostedCompactIconButton(
            icon = icon,
            contentDescription = contentDescription,
            buttonSize = 36.dp,
            touchTargetSize = 48.dp,
            iconSize = 16.dp,
            onClick = onClick,
        )
    }
}

@Composable
fun ArtistHeroSection(
    artistDetails: ArtistDetails,
    accent: Color = TempoPrimary,
    onRefreshImage: () -> Unit,
    isRefreshingImage: Boolean = false,
    onShowRenameDialog: () -> Unit = {},
    onEditCover: () -> Unit = {},
    isManualCover: Boolean = false,
    onNamePositioned: (Float) -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Soft accent halo — ties the extracted tint to the hero and gives
        // the portrait depth beyond its border.
        val glowBrush = remember(accent) {
            Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.20f),
                    accent.copy(alpha = 0.0f),
                )
            )
        }

        Box(
            modifier = Modifier.size(248.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(brush = glowBrush, shape = CircleShape)
            )

            Box(
                modifier = Modifier.size(232.dp),
                contentAlignment = Alignment.Center,
            ) {
                val imageUrl = artistDetails.artist.imageUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(
                            elevation = 22.dp,
                            shape = CircleShape,
                            ambientColor = GlassShadowTeal,
                            spotColor = accent.copy(alpha = 0.22f),
                        )
                        .clip(CircleShape)
                        .background(TempoDarkSurfaceSunken)
                        .border(1.dp, GlassBorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (imageUrl.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(accent.copy(alpha = 0.45f), accent.copy(alpha = 0.20f))
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = artistDetails.artist.name.firstOrNull()?.uppercase() ?: "?",
                                style = MaterialTheme.typography.displayMedium.copy(
                                    fontFamily = AppFontFamily,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                        }
                    } else {
                        CachedAsyncImage(
                            imageUrl = imageUrl,
                            contentDescription = artistDetails.artist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            targetSizeDp = 232,
                        )
                    }
                }

                // Artwork controls on the bottom edge of the portrait:
                // refresh an automatic photo, or pick one by hand.
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isManualCover) {
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Name and Rename
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .onGloballyPositioned { coordinates ->
                    onNamePositioned(coordinates.boundsInWindow().top)
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = artistDetails.artist.name,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = AppFontFamily,
                    letterSpacing = (-0.5).sp,
                ),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )

            Spacer(modifier = Modifier.width(4.dp))
        }

        // Release-style metadata: hairline divider over a kicker meta line.
        val country = artistDetails.country
        val genresList = artistDetails.topGenres.ifEmpty { artistDetails.artist.genres }
        val metaParts = listOfNotNull(
            country?.takeIf { it.isNotBlank() },
            genresList.take(2)
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } },
        )
        if (metaParts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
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
                    modifier = Modifier.padding(horizontal = 24.dp),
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

// ──────────────────────────────────────────────────────────────
// 2. Master Stats Masthead
// ──────────────────────────────────────────────────────────────

@Composable
fun ArtistStatMasthead(artistDetails: ArtistDetails, accent: Color = TempoPrimary) {
    me.avinas.tempo.ui.design.HeroCard(glow = accent) {
        me.avinas.tempo.ui.design.Numeral(
            value = String.format(me.avinas.tempo.ui.design.currentLocale(), "%,d", artistDetails.personalPlayCount),
            phrase = stringResource(R.string.details_total_plays).lowercase(me.avinas.tempo.ui.design.currentLocale()) + " · " +
                stringResource(R.string.details_together_suffix, formatListeningTime(artistDetails.personalTotalTimeMs.toLong())),
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            me.avinas.tempo.ui.design.StatColumn(formatCount(artistDetails.uniqueTracksPlayed.toLong()), stringResource(R.string.details_unique_tracks), Modifier.weight(1f), caption = stringResource(R.string.artist_explored_sub))
            me.avinas.tempo.ui.design.StatColumn(formatCount(artistDetails.uniqueAlbumsPlayed.toLong()), stringResource(R.string.details_unique_albums), Modifier.weight(1f), caption = stringResource(R.string.artist_explored_sub))
        }
    }
}


// ──────────────────────────────────────────────────────────────
// 3. Fan Standing
// ──────────────────────────────────────────────────────────────

@Composable
fun FanStandingCard(
    playCount: Int,
    percentile: Double? = null,
    accent: Color = TempoPrimary,
) {
    val tier = fanTier(playCount, percentile)
    val c = me.avinas.tempo.ui.theme.Tempo.colors
    me.avinas.tempo.ui.design.TempoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            me.avinas.tempo.ui.design.IconChip(tier.icon, tint = c.accent)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tier.status, style = me.avinas.tempo.ui.design.TempoType.title, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tier.description, style = me.avinas.tempo.ui.design.TempoType.caption, color = c.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal data class FanStandingTierStyle(
    val status: String,
    val description: String,
    val icon: ImageVector,
    val pastelBackground: Color,
    val pastelBorder: Color,
    val iconBackground: Color,
    val iconBorder: Color,
    val iconTint: Color,
    val titleColor: Color,
    val descColor: Color,
)

// ──────────────────────────────────────────────────────────────
// 4. Listening Journey & Milestones
// ──────────────────────────────────────────────────────────────

@Composable
fun ListeningJourneySection(
    artistDetails: ArtistDetails,
    sectionNumber: String = "01",
) {
    val firstListen = artistDetails.firstListenedDate ?: artistDetails.firstDiscovery?.firstListenTimestamp
    val lastListen = artistDetails.lastListenedDate
    // "N days in a row with this artist" is still a streak, so it goes with the rest of them.
    val hideStreaks = LocalHideStreaks.current

    val milestones = listOfNotNull(
        firstListen?.let {
            OdysseyMilestone(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.details_first_listen),
                value = formatDetailMediumDate(firstListen),
            )
        },
        artistDetails.listeningStreakDays.takeIf { it > 1 && !hideStreaks }?.let {
            OdysseyMilestone(
                icon = Icons.Rounded.LocalFireDepartment,
                title = stringResource(R.string.artist_streak_short),
                value = stringResource(R.string.details_trends_days, artistDetails.listeningStreakDays),
            )
        },
        artistDetails.peakListeningHour?.let {
            val isDay = artistDetails.peakListeningHour in 6..17
            OdysseyMilestone(
                icon = if (isDay) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay,
                title = stringResource(R.string.details_peak_hour),
                value = artistDetails.peakHourFormatted,
            )
        },
        lastListen?.let {
            OdysseyMilestone(
                icon = Icons.Rounded.Headphones,
                title = stringResource(R.string.details_last_listen),
                value = formatDetailMediumDate(lastListen),
            )
        },
    )
    if (milestones.isEmpty()) return

    me.avinas.tempo.ui.design.TempoCard {
        SectionCatalogKicker(
            number = sectionNumber,
            label = stringResource(R.string.details_timeline_title),
        )

        Spacer(modifier = Modifier.height(18.dp))

        DetailMilestoneGrid(milestones = milestones)
    }
}

// ──────────────────────────────────────────────────────────────
// 5. Top Songs
// ──────────────────────────────────────────────────────────────

@Composable
fun TopSongsPanel(
    songs: List<TopTrack>,
    onNavigateToSong: (Long) -> Unit,
    accent: Color = TempoPrimary,
    sectionNumber: String = "02",
    totalSongCount: Int = songs.size,
    onSeeAllSongs: (() -> Unit)? = null,
) {
    if (songs.isEmpty()) return
    val showSeeAll = totalSongCount > 5 && onSeeAllSongs != null

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SectionCatalogKicker(
                number = sectionNumber,
                label = stringResource(R.string.details_top_songs),
            )
            if (showSeeAll) {
                me.avinas.tempo.ui.design.TextLink(
                    text = stringResource(R.string.ln_artist_see_all_short, totalSongCount),
                    onClick = onSeeAllSongs!!,
                    color = accent,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            variant = GlassCardVariant.QuietGlass,
            accentColor = accent,
            contentPadding = PaddingValues(0.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                songs.forEachIndexed { index, song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .premiumClickable(
                                role = Role.Button,
                                onClick = { onNavigateToSong(song.trackId) },
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = AppFontFamily,
                            ),
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.width(30.dp),
                            textAlign = TextAlign.Start
                        )

                        CachedAsyncImage(
                            imageUrl = song.albumArtUrl?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = song.album ?: stringResource(R.string.details_unknown_album),
                                style = CaptionSmall,
                                color = TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${song.playCount}",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = AppFontFamily,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.details_plays).uppercase(Locale.getDefault()),
                                style = CaptionSmall,
                                color = TextTertiary,
                            )
                        }

                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = null,
                            tint = TextTertiary,
                            modifier = Modifier
                                .padding(start = 10.dp)
                                .size(11.dp)
                        )
                    }

                    if (index < songs.lastIndex || showSeeAll) {
                        Box(
                            modifier = Modifier
                                .padding(start = 16.dp)
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(GlassBorderSoft)
                        )
                    }
                }

                if (showSeeAll) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .premiumClickable(
                                role = Role.Button,
                                onClick = onSeeAllSongs!!,
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.ln_artist_see_all_songs, totalSongCount),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 6. Top Albums
// ──────────────────────────────────────────────────────────────

@Composable
fun TopAlbumCard(
    album: TopAlbum,
    accent: Color = TempoPrimary,
    onClick: () -> Unit = {},
) {
    val normalizedArtUrl = remember(album.albumArtUrl) {
        album.albumArtUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
    }

    Column(
        modifier = Modifier
            .width(140.dp)
            .clip(RoundedCornerShape(14.dp))
            .premiumClickable(role = Role.Button, onClick = onClick)
            .padding(bottom = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(
                    elevation = 10.dp,
                    shape = RoundedCornerShape(14.dp),
                    ambientColor = GlassShadowTeal,
                    spotColor = accent.copy(alpha = 0.18f),
                )
                .clip(RoundedCornerShape(14.dp))
                .background(TempoDarkSurfaceSunken)
                .border(0.8.dp, GlassBorderSoft, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (normalizedArtUrl == null) {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = TextTertiary
                )
            } else {
                CachedAsyncImage(
                    imageUrl = normalizedArtUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = album.album,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.details_plays_count, album.playCount),
            style = CaptionSmall,
            color = TextTertiary,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Accent color extraction
// ──────────────────────────────────────────────────────────────

@Composable
private fun rememberArtistAccentColor(imageUrl: String?): Color {
    var accent by remember { mutableStateOf(TempoPrimary) }
    val context = LocalContext.current

    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) return@LaunchedEffect
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(imageUrl)
                .size(64, 64)
                .build(),
        )
        var bitmap = (result.image as? BitmapImage)?.bitmap ?: return@LaunchedEffect
        if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
            bitmap = bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        }
        val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
        val color = palette.vibrantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
        accent = color?.let { conditionedAccent(Color(it)) } ?: TempoPrimary
    }
    return accent
}

// ──────────────────────────────────────────────────────────────
// Formatting helpers (formatListeningTime is used by other screens)
// ──────────────────────────────────────────────────────────────

fun formatCount(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", count / 1_000.0)
        else -> count.toString()
    }
}

fun formatListeningTime(millis: Long): String {
    val totalMinutes = millis / 1000 / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60

    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m"
        else -> "<1m"
    }
}

// ──────────────────────────────────────────────────────────────
// Share Sheet
// ──────────────────────────────────────────────────────────────

@Composable
private fun ArtistShareSheet(
    artistDetails: ArtistDetails,
    percentile: Double?,
    onDismiss: () -> Unit,
) {
    // The summary flag and its deck live in the shared single-card sheet: "does
    // this card print its totals" is a property of the card being shown, not of
    // the sheet showing it, and every single-subject screen asks it the same way.
    SingleCardShareSheet(
        artworkUrl = artistDetails.artist.imageUrl,
        onDismiss = onDismiss,
    ) { page, showSummary ->
        ArtistShareCard(
            artistDetails = artistDetails,
            percentile = percentile,
            card = page.card,
            modifier = Modifier.fillMaxSize(),
            showSummary = showSummary,
        )
    }
}


/** The fan-standing tier from play count and (when known) listener percentile. */
@Composable
internal fun fanTier(playCount: Int, percentile: Double?): FanStandingTierStyle =
    if (percentile != null) {
        when {
            percentile <= 1.0 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_top_1),
                description = stringResource(R.string.fan_status_top_1_desc),
                icon = Icons.Rounded.AutoAwesome,
                pastelBackground = Color(0xFFFEF3C7),
                pastelBorder = Color(0xFFFDE68A),
                iconBackground = Color(0xFFFDE68A),
                iconBorder = Color(0xFFF59E0B).copy(alpha = 0.35f),
                iconTint = Color(0xFFB45309),
                titleColor = Color(0xFF92400E),
                descColor = Color(0xFF78350F).copy(alpha = 0.88f),
            )
            percentile <= 5.0 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_top_5),
                description = stringResource(R.string.fan_status_top_5_desc),
                icon = Icons.Rounded.AutoAwesome,
                pastelBackground = Color(0xFFFFEDD5),
                pastelBorder = Color(0xFFFED7AA),
                iconBackground = Color(0xFFFED7AA),
                iconBorder = Color(0xFFEA580C).copy(alpha = 0.35f),
                iconTint = Color(0xFFEA580C),
                titleColor = Color(0xFF9A3412),
                descColor = Color(0xFF7C2D12).copy(alpha = 0.88f),
            )
            percentile <= 10.0 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_top_10),
                description = stringResource(R.string.fan_status_top_10_desc),
                icon = Icons.Rounded.LocalFireDepartment,
                pastelBackground = Color(0xFFFFE4E6),
                pastelBorder = Color(0xFFFECDD3),
                iconBackground = Color(0xFFFECDD3),
                iconBorder = Color(0xFFE11D48).copy(alpha = 0.35f),
                iconTint = Color(0xFFE11D48),
                titleColor = Color(0xFF9F1239),
                descColor = Color(0xFF881337).copy(alpha = 0.88f),
            )
            percentile <= 25.0 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_top_25),
                description = stringResource(R.string.fan_status_top_25_desc),
                icon = Icons.Rounded.Headphones,
                pastelBackground = Color(0xFFE0F2FE),
                pastelBorder = Color(0xFFBAE6FD),
                iconBackground = Color(0xFFBAE6FD),
                iconBorder = Color(0xFF0284C7).copy(alpha = 0.35f),
                iconTint = Color(0xFF0284C7),
                titleColor = Color(0xFF075985),
                descColor = Color(0xFF0C4A6E).copy(alpha = 0.88f),
            )
            percentile <= 50.0 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_top_50),
                description = stringResource(R.string.fan_status_top_50_desc),
                icon = Icons.Rounded.MusicNote,
                pastelBackground = Color(0xFFCCFBF1),
                pastelBorder = Color(0xFF99F6E4),
                iconBackground = Color(0xFF99F6E4),
                iconBorder = Color(0xFF0D9488).copy(alpha = 0.35f),
                iconTint = Color(0xFF0D9488),
                titleColor = Color(0xFF115E59),
                descColor = Color(0xFF134E4A).copy(alpha = 0.88f),
            )
            else -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_listener),
                description = stringResource(R.string.fan_status_listener_desc),
                icon = Icons.Rounded.MusicNote,
                pastelBackground = Color(0xFFF1F5F9),
                pastelBorder = Color(0xFFE2E8F0),
                iconBackground = Color(0xFFE2E8F0),
                iconBorder = Color(0xFF94A3B8).copy(alpha = 0.35f),
                iconTint = Color(0xFF475569),
                titleColor = Color(0xFF334155),
                descColor = Color(0xFF475569).copy(alpha = 0.88f),
            )
        }
    } else {
        when {
            playCount > 1000 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_ultimate),
                description = stringResource(R.string.fan_status_ultimate_desc),
                icon = Icons.Rounded.AutoAwesome,
                pastelBackground = Color(0xFFFEF3C7),
                pastelBorder = Color(0xFFFDE68A),
                iconBackground = Color(0xFFFDE68A),
                iconBorder = Color(0xFFF59E0B).copy(alpha = 0.35f),
                iconTint = Color(0xFFB45309),
                titleColor = Color(0xFF92400E),
                descColor = Color(0xFF78350F).copy(alpha = 0.88f),
            )
            playCount > 500 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_super),
                description = stringResource(R.string.fan_status_super_desc),
                icon = Icons.Rounded.AutoAwesome,
                pastelBackground = Color(0xFFFFEDD5),
                pastelBorder = Color(0xFFFED7AA),
                iconBackground = Color(0xFFFED7AA),
                iconBorder = Color(0xFFEA580C).copy(alpha = 0.35f),
                iconTint = Color(0xFFEA580C),
                titleColor = Color(0xFF9A3412),
                descColor = Color(0xFF7C2D12).copy(alpha = 0.88f),
            )
            playCount > 200 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_big),
                description = stringResource(R.string.fan_status_big_desc),
                icon = Icons.Rounded.LocalFireDepartment,
                pastelBackground = Color(0xFFFFE4E6),
                pastelBorder = Color(0xFFFECDD3),
                iconBackground = Color(0xFFFECDD3),
                iconBorder = Color(0xFFE11D48).copy(alpha = 0.35f),
                iconTint = Color(0xFFE11D48),
                titleColor = Color(0xFF9F1239),
                descColor = Color(0xFF881337).copy(alpha = 0.88f),
            )
            playCount > 50 -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_regular),
                description = stringResource(R.string.fan_status_regular_desc),
                icon = Icons.Rounded.Headphones,
                pastelBackground = Color(0xFFE0F2FE),
                pastelBorder = Color(0xFFBAE6FD),
                iconBackground = Color(0xFFBAE6FD),
                iconBorder = Color(0xFF0284C7).copy(alpha = 0.35f),
                iconTint = Color(0xFF0284C7),
                titleColor = Color(0xFF075985),
                descColor = Color(0xFF0C4A6E).copy(alpha = 0.88f),
            )
            else -> FanStandingTierStyle(
                status = stringResource(R.string.fan_status_listener),
                description = stringResource(R.string.fan_status_listener_desc),
                icon = Icons.Rounded.MusicNote,
                pastelBackground = Color(0xFFF1F5F9),
                pastelBorder = Color(0xFFE2E8F0),
                iconBackground = Color(0xFFE2E8F0),
                iconBorder = Color(0xFF94A3B8).copy(alpha = 0.35f),
                iconTint = Color(0xFF475569),
                titleColor = Color(0xFF334155),
                descColor = Color(0xFF475569).copy(alpha = 0.88f),
            )
        }
    }

/** "Release", "Video", "Unknown"...: a label that ended up stored as an artist. */
private fun isPlaceholderArtist(name: String): Boolean =
    me.avinas.tempo.utils.ArtistParser.isPlaceholderArtistName(name) ||
        me.avinas.tempo.utils.ArtistParser.isUnknownArtist(name)
