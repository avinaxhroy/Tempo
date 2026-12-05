package me.avinas.tempo.ui.details

/* Tempo · AlbumDetails · Editorial album listening profile.
 * Shares the SongDetails design language: art-as-atmosphere background,
 * collapsing header title, frosted top-bar actions, a conditioned
 * dominant-color accent and the Obsidian stat masthead — extended with
 * the album's track sheet and inline edit mode.
 */

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.local.entities.Album
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.stats.AlbumDetails
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TrackWithStats
import me.avinas.tempo.ui.components.AlbumArtImage
import me.avinas.tempo.ui.components.AlbumShareCard
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.DetailTimeFilterBar
import me.avinas.tempo.ui.components.DetailTimeFilterContentPadding
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.SectionCatalogKicker
import me.avinas.tempo.ui.components.TempoDialogButtonRow
import me.avinas.tempo.ui.components.TempoDialogShape
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogDangerButton
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogTextField
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoIcons
import me.avinas.tempo.ui.components.share.SingleCardShareSheet
import me.avinas.tempo.ui.theme.*
import java.util.Locale

@Composable
fun AlbumDetailsScreen(
    albumId: Long,
    onNavigateBack: () -> Unit,
    onNavigateToSong: (Long) -> Unit,
    onNavigateToArtist: (Long) -> Unit = {},
    onNavigateToAlbum: (Long) -> Unit = {},
    viewModel: AlbumDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val albumDetails = uiState.albumDetails

    when {
        uiState.isLoading -> AlbumDetailsLoadingSkeleton()

        albumDetails != null -> AlbumDetailsContent(
            albumDetails = albumDetails,
            isEditMode = uiState.isEditMode,
            selectedTimeRange = uiState.selectedTimeRange,
            isRangeLoading = uiState.isRangeLoading,
            snackbarMessage = uiState.snackbarMessage,
            onClearSnackbar = viewModel::clearSnackbar,
            onTimeRangeSelected = viewModel::onTimeRangeSelected,
            onNavigateBack = onNavigateBack,
            onNavigateToSong = onNavigateToSong,
            onNavigateToArtist = onNavigateToArtist,
            onNavigateToAlbum = onNavigateToAlbum,
            onEditTitle = viewModel::showEditTitleDialog,
            onToggleEdit = viewModel::toggleEditMode,
            onAddClick = viewModel::openAddDialog,
            onRemoveTrack = viewModel::requestRemove,
        )

        else -> DetailErrorState(
            icon = Icons.Rounded.Album,
            message = uiState.error ?: stringResource(R.string.album_not_found),
            onNavigateBack = onNavigateBack,
            onRetry = viewModel::refresh,
        )
    }

    LaunchedEffect(uiState.mergedNavigateToAlbumId) {
        val targetId = uiState.mergedNavigateToAlbumId
        if (targetId != null) {
            viewModel.consumeMergedNavigation()
            onNavigateToAlbum(targetId)
        }
    }

    if (uiState.addDialogVisible) {
        AddTrackToAlbumDialog(
            query = uiState.addQuery,
            results = uiState.addResults,
            isSearching = uiState.isSearching,
            artistName = albumDetails?.artistName.orEmpty(),
            onQueryChange = viewModel::onAddQueryChange,
            onTrackSelected = viewModel::addTrackToAlbum,
            onDismiss = viewModel::closeAddDialog,
        )
    }

    uiState.pendingRemove?.let { track ->
        RemoveFromAlbumDialog(
            trackTitle = track.track.title,
            onConfirm = viewModel::confirmRemove,
            onDismiss = viewModel::cancelRemove,
        )
    }

    val mergeTarget = uiState.mergeTargetAlbum
    if (albumDetails != null && uiState.showEditTitleDialog && mergeTarget == null) {
        EditAlbumTitleDialog(
            currentTitle = albumDetails.album.title,
            isSaving = uiState.isSavingTitle,
            error = uiState.editTitleError,
            onClearWarnings = viewModel::clearEditTitleWarnings,
            onSave = viewModel::updateAlbumTitle,
            onDismiss = viewModel::dismissEditTitleDialog,
        )
    }

    if (albumDetails != null && mergeTarget != null) {
        MergeAlbumDuplicateConfirmDialog(
            target = mergeTarget,
            artistName = albumDetails.artistName,
            isMerging = uiState.isSavingTitle,
            error = uiState.editTitleError,
            onConfirm = viewModel::confirmEditTitleMerge,
            onDismiss = viewModel::cancelEditTitleMerge,
        )
    }
}

@Composable
private fun AlbumDetailsLoadingSkeleton() {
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
            SkeletonBlock(modifier = Modifier.size(180.dp, 22.dp), cornerRadius = 8.dp)
            Spacer(modifier = Modifier.height(12.dp))
            SkeletonBlock(modifier = Modifier.size(110.dp, 14.dp), cornerRadius = 7.dp)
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

@Composable
private fun AlbumDetailsContent(
    albumDetails: AlbumDetails,
    isEditMode: Boolean,
    selectedTimeRange: TimeRange,
    isRangeLoading: Boolean,
    snackbarMessage: String?,
    onClearSnackbar: () -> Unit,
    onTimeRangeSelected: (TimeRange) -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToSong: (Long) -> Unit,
    onNavigateToArtist: (Long) -> Unit,
    onNavigateToAlbum: (Long) -> Unit,
    onEditTitle: () -> Unit,
    onToggleEdit: () -> Unit,
    onAddClick: () -> Unit,
    onRemoveTrack: (TrackWithStats) -> Unit,
) {
    var dominantColor by remember { mutableStateOf<Color>(TempoPrimary) }
    var showMenu by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        if (!snackbarMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(snackbarMessage)
            onClearSnackbar()
        }
    }

    val topTrack = remember(albumDetails.tracks) {
        albumDetails.tracks.maxByOrNull { it.playCount }?.takeIf { it.playCount > 0 }
    }
    val showMostPlayed = albumDetails.tracks.size > 1 && topTrack != null

    // Collapsed header title appears when the hero title itself scrolls under
    // the top bar — anchored to its live position, not a scroll-pixel guess.
    val density = LocalDensity.current
    val headerBottomPx = with(density) {
        (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp).toPx()
    }
    var showCollapsedTitle by remember { mutableStateOf(false) }
    val headerScrimAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (showCollapsedTitle) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(220),
        label = "albumHeaderScrim",
    )

    // The room recolors per album: blurred cover-art wash behind all content.
    // Falls through to the plain DeepOcean base when no art exists.
    val atmosphereArtUrl = albumDetails.album.artworkUrl
        ?.takeIf { it.isNotBlank() }
        ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }

    DeepOceanBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            ArtAtmosphereLayer(
                artUrl = atmosphereArtUrl,
                tint = dominantColor,
            )

            val contentAlpha by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (isRangeLoading) 0.5f else 1f,
                animationSpec = androidx.compose.animation.core.tween(180),
                label = "rangeContentAlpha",
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = contentAlpha },
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 60.dp,
                    bottom = DetailTimeFilterContentPadding,
                ),
            ) {
                // 1. Hero Stage
                item(key = "hero_section") {
                    AlbumHeroEditorialStage(
                        albumDetails = albumDetails,
                        dominantColor = dominantColor,
                        onPaletteExtracted = { color -> dominantColor = conditionedAccent(color) },
                        onNavigateToArtist = onNavigateToArtist,
                        onEditTitle = onEditTitle,
                        onTitlePositioned = { top ->
                            val collapsed = top <= headerBottomPx
                            if (collapsed != showCollapsedTitle) {
                                showCollapsedTitle = collapsed
                            }
                        },
                    )
                }

                // 2. High-Contrast Master Stats
                item(key = "master_stats_masthead") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                        AlbumStatMasthead(
                            albumDetails = albumDetails,
                            dominantColor = dominantColor,
                        )
                    }
                }

                if (selectedTimeRange != TimeRange.ALL_TIME && albumDetails.totalPlayCount == 0) {
                    item(key = "empty_range_banner") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                            DetailEmptyRangeBanner(
                                accent = dominantColor,
                                onResetToAllTime = { onTimeRangeSelected(TimeRange.ALL_TIME) },
                            )
                        }
                    }
                }

                if (topTrack != null && albumDetails.tracks.size > 1) {
                    item(key = "most_played_track") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
                            AlbumMostPlayedCard(
                                track = topTrack,
                                totalAlbumPlays = albumDetails.totalPlayCount,
                                sectionNumber = "01",
                                accent = dominantColor,
                                onClick = { onNavigateToSong(topTrack.track.id) },
                            )
                        }
                    }
                }

                // 3. Track Sheet — header, then one lazy item PER track row.
                item(key = "track_sheet_header") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
                        AlbumTrackSheetHeader(
                            sectionNumber = if (showMostPlayed) "02" else "01",
                            trackCount = albumDetails.tracks.size,
                            isEditMode = isEditMode,
                            onToggleEdit = onToggleEdit,
                            onAddClick = onAddClick,
                        )
                    }
                }

                if (albumDetails.tracks.isEmpty()) {
                    item(key = "track_sheet_empty") {
                        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                            AlbumEmptyTracksCard(tint = dominantColor)
                        }
                    }
                } else {
                    itemsIndexed(
                        items = albumDetails.tracks,
                        key = { _, item -> "track_${item.track.id}" },
                        contentType = { _, _ -> "album_track_row" },
                    ) { index, track ->
                        AlbumTrackRow(
                            index = index,
                            totalCount = albumDetails.tracks.size,
                            track = track,
                            tint = dominantColor,
                            isEditMode = isEditMode,
                            onNavigateToSong = onNavigateToSong,
                            onRemoveTrack = onRemoveTrack,
                        )
                    }
                }

                // 4. Footer
                item(key = "footer") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 32.dp)) {
                        DetailFooter()
                    }
                }
            }

            DetailTimeFilterBar(
                selectedRange = selectedTimeRange,
                onRangeSelected = onTimeRangeSelected,
            )

            DetailSnackbarHost(hostState = snackbarHostState)

            DetailHeaderScrim(headerScrimAlpha = headerScrimAlpha)

            DetailTopBar(
                showCollapsedTitle = showCollapsedTitle,
                title = albumDetails.album.title,
                subtitle = albumDetails.artistName,
                shareContentDescription = stringResource(R.string.details_action_share_album_card),
                menuContentDescription = stringResource(R.string.details_action_album_options),
                onNavigateBack = onNavigateBack,
                onShare = { showShareDialog = true },
                onMenuClick = { showMenu = true },
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 16.dp, top = 52.dp)
            ) {
                TempoDropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.details_edit_album_title),
                        leadingIcon = TempoIcons.Edit,
                        onClick = {
                            showMenu = false
                            onEditTitle()
                        }
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.details_merge_album),
                        leadingIcon = TempoIcons.MergeStreams,
                        onClick = {
                            showMenu = false
                            showMergeDialog = true
                        }
                    )
                }
            }

            if (showShareDialog) {
                AlbumShareSheet(
                    albumDetails = albumDetails,
                    onDismiss = { showShareDialog = false },
                )
            }

            if (showMergeDialog) {
                AlbumMergeSearchDialog(
                    sourceAlbumId = albumDetails.album.id,
                    sourceAlbumTitle = albumDetails.album.title,
                    sourceArtistId = albumDetails.album.artistId,
                    sourceArtistName = albumDetails.artistName,
                    onDismiss = { showMergeDialog = false },
                    onMergeComplete = { targetAlbumId ->
                        showMergeDialog = false
                        onNavigateToAlbum(targetAlbumId)
                    }
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 1. Hero Stage
// ──────────────────────────────────────────────────────────────

@Composable
private fun AlbumHeroEditorialStage(
    albumDetails: AlbumDetails,
    dominantColor: Color,
    onPaletteExtracted: (Color) -> Unit,
    onNavigateToArtist: (Long) -> Unit,
    onEditTitle: () -> Unit,
    onTitlePositioned: (Float) -> Unit,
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
                    albumArtUrl = albumDetails.album.artworkUrl,
                    contentDescription = stringResource(
                        R.string.details_cover_artwork_cd, albumDetails.album.title
                    ),
                    onPaletteExtracted = onPaletteExtracted,
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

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
                text = albumDetails.album.title,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = DisplayFontFamily,
                    letterSpacing = (-0.5).sp,
                ),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .premiumClickable(onClick = onEditTitle),
            )

            Spacer(modifier = Modifier.width(4.dp))
            val editAlbumCd = stringResource(R.string.details_edit_album_title)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = editAlbumCd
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


        Spacer(modifier = Modifier.height(6.dp))

        ClickableEntityRow(
            text = albumDetails.artistName,
            style = MaterialTheme.typography.titleMedium,
            tint = TextSecondary,
            onClick = {
                if (albumDetails.album.artistId > 0) {
                    onNavigateToArtist(albumDetails.album.artistId)
                }
            },
        )

        // Release-style metadata: hairline divider over a kicker meta line,
        // matching the artist hero treatment.
        val metaParts = listOfNotNull(
            albumDetails.album.releaseYear?.toString(),
            albumDetails.album.releaseType
                ?.takeIf { it.isNotBlank() }
                ?.replaceFirstChar { it.uppercase(Locale.getDefault()) },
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
private fun AlbumStatMasthead(
    albumDetails: AlbumDetails,
    dominantColor: Color,
) {
    val hasPlays = albumDetails.totalPlayCount > 0
    val playedTrackCount = remember(albumDetails.tracks) {
        albumDetails.tracks.count { it.playCount > 0 }
    }
    val completion = albumDetails.completionRate
    val completionText = if (hasPlays && albumDetails.tracks.isNotEmpty()) {
        String.format(Locale.getDefault(), "%.0f%%", completion)
    } else {
        "—"
    }
    val completionSubtext = if (albumDetails.tracks.isNotEmpty()) {
        stringResource(
            R.string.details_album_coverage_sub,
            playedTrackCount,
            albumDetails.tracks.size,
        )
    } else {
        stringResource(R.string.details_awaiting_playback)
    }
    val runtimeMs = remember(albumDetails) {
        albumDetails.tracks.sumOf { it.track.duration ?: 0L }
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.Obsidian,
        borderColor = GlassBorderSoft,
        borderWidth = 0.8.dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp)) {
            MastheadHeroMetric(
                label = stringResource(R.string.details_total_plays),
                value = String.format(Locale.getDefault(), "%,d", albumDetails.totalPlayCount),
                suffix = stringResource(
                    R.string.details_together_suffix,
                    formatListeningTime(albumDetails.totalTimeMs),
                ),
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MastheadSecondaryStat(
                    label = stringResource(R.string.details_tracks),
                    value = "${albumDetails.tracks.size}",
                    subtext = if (runtimeMs > 0) {
                        formatListeningTime(runtimeMs)
                    } else {
                        stringResource(R.string.details_stat_recorded_library)
                    },
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(0.8.dp)
                        .background(GlassBorderSoft),
                )

                MastheadSecondaryStat(
                    label = stringResource(R.string.details_album_coverage),
                    value = completionText,
                    subtext = completionSubtext,
                    valueColor = if (!hasPlays) TextPrimary else dominantColor,
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                )
            }

            if (albumDetails.tracks.isNotEmpty()) {
                val fraction = (completion.toFloat() / 100f).coerceIn(0f, 1f)
                Spacer(modifier = Modifier.height(14.dp))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                ) {
                    drawLine(
                        color = GlassBorderSoft,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = size.height,
                        cap = StrokeCap.Round,
                    )
                    if (fraction > 0f) {
                        drawLine(
                            color = dominantColor,
                            start = Offset(0f, size.height / 2f),
                            end = Offset(size.width * fraction, size.height / 2f),
                            strokeWidth = size.height,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumMostPlayedCard(
    track: TrackWithStats,
    totalAlbumPlays: Int,
    sectionNumber: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionCatalogKicker(
            number = sectionNumber,
            label = stringResource(R.string.details_album_most_played),
        )
        Spacer(modifier = Modifier.height(10.dp))
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .premiumClickable(role = Role.Button, onClick = onClick),
            shape = RoundedCornerShape(18.dp),
            variant = GlassCardVariant.QuietGlass,
            accentColor = accent,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val sharePct = if (totalAlbumPlays > 0) {
                        ((track.playCount.toFloat() / totalAlbumPlays) * 100f).toInt()
                    } else 0
                    val timeStr = formatListeningTime(track.totalTimeMs)
                    Text(
                        text = if (sharePct > 0) {
                            "${stringResource(R.string.details_plays_count, track.playCount)} · $timeStr · $sharePct%"
                        } else {
                            "${stringResource(R.string.details_plays_count, track.playCount)} · $timeStr"
                        },
                        style = CaptionSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = null,
                    tint = TextTertiary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 3. Track Sheet
// ──────────────────────────────────────────────────────────────

/**
 * Kicker + track count + track-sheet edit & add affordances.
 *
 * Its own LazyColumn item directly above the track rows (see [AlbumTrackRow]),
 * so the header never forces those rows to compose.
 */
@Composable
private fun AlbumTrackSheetHeader(
    sectionNumber: String,
    trackCount: Int,
    isEditMode: Boolean,
    onToggleEdit: () -> Unit,
    onAddClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SectionCatalogKicker(
                number = sectionNumber,
                label = stringResource(R.string.details_tracks),
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(
                    if (trackCount == 1) R.string.album_one_song else R.string.album_songs_count,
                    trackCount,
                ),
                style = CaptionSmall,
                color = TextTertiary,
                fontWeight = FontWeight.Medium,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrackHeaderActionPill(
                icon = Icons.Rounded.Add,
                label = stringResource(R.string.album_add_song),
                isActive = false,
                onClick = onAddClick,
            )
            TrackHeaderActionPill(
                icon = if (isEditMode) Icons.Rounded.Check else Icons.Rounded.Edit,
                label = stringResource(
                    if (isEditMode) R.string.details_album_done_editing else R.string.details_album_edit_tracks
                ),
                isActive = isEditMode,
                onClick = onToggleEdit,
            )
        }
    }
}

@Composable
private fun TrackHeaderActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(pillShape)
            .premiumClickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(if (isActive) TempoPrimary.copy(alpha = 0.16f) else GlassFrostMedium)
                .border(
                    0.8.dp,
                    if (isActive) TempoPrimary.copy(alpha = 0.45f) else GlassBorderSoft,
                    pillShape,
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isActive) TempoPrimary else TextPrimary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) TempoPrimary else TextPrimary,
            )
        }
    }
}

@Composable
private fun AlbumEmptyTracksCard(tint: Color) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = tint,
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = TextTertiary,
                modifier = Modifier.size(30.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.album_no_tracks),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.album_no_tracks_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * One lazily-composed track row of the track sheet.
 *
 * Interpolates the [GlassCardVariant.QuietGlass] background and outer-only
 * border across the full track list so consecutive lazy items tile into one
 * seamless sheet without per-row gradient resets or interior horizontal borders.
 */
@Composable
private fun AlbumTrackRow(
    index: Int,
    totalCount: Int,
    track: TrackWithStats,
    tint: Color,
    isEditMode: Boolean,
    onNavigateToSong: (Long) -> Unit,
    onRemoveTrack: (TrackWithStats) -> Unit,
) {
    val count = totalCount.coerceAtLeast(1)
    val isFirst = index == 0
    val isLast = index == count - 1
    val rowShape = RoundedCornerShape(
        topStart = if (isFirst) 20.dp else 0.dp,
        topEnd = if (isFirst) 20.dp else 0.dp,
        bottomEnd = if (isLast) 20.dp else 0.dp,
        bottomStart = if (isLast) 20.dp else 0.dp,
    )

    val rowBgBrush = remember(tint, index, count) {
        val topSurface = lerp(TempoDarkSurfaceElevated, tint, 0.05f).copy(alpha = 0.88f)
        val bottomSurface = TempoDarkSurfaceSunken.copy(alpha = 0.92f)
        val topFrac = index.toFloat() / count
        val bottomFrac = (index + 1).toFloat() / count
        Brush.verticalGradient(
            colors = listOf(
                lerp(topSurface, bottomSurface, topFrac),
                lerp(topSurface, bottomSurface, bottomFrac),
            )
        )
    }

    val rowBorderBrush = remember(tint, index, count) {
        val topBorder = tint.copy(alpha = 0.14f)
        val bottomBorder = tint.copy(alpha = 0.04f)
        val topFrac = index.toFloat() / count
        val bottomFrac = (index + 1).toFloat() / count
        Brush.verticalGradient(
            colors = listOf(
                lerp(topBorder, bottomBorder, topFrac),
                lerp(topBorder, bottomBorder, bottomFrac),
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(rowShape)
            .background(rowBgBrush, rowShape)
            .drawWithContent {
                drawContent()
                val strokePx = 0.5.dp.toPx()
                val half = strokePx / 2f
                val radius = (20.dp.toPx() - half).coerceAtLeast(0f)
                val w = size.width
                val h = size.height
                when {
                    isFirst && isLast -> {
                        drawRoundRect(
                            brush = rowBorderBrush,
                            topLeft = Offset(half, half),
                            size = Size(w - strokePx, h - strokePx),
                            cornerRadius = CornerRadius(radius, radius),
                            style = Stroke(width = strokePx),
                        )
                    }
                    isFirst -> {
                        val path = Path().apply {
                            moveTo(half, h)
                            lineTo(half, half + radius)
                            arcTo(
                                rect = Rect(half, half, half + 2 * radius, half + 2 * radius),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false,
                            )
                            lineTo(w - half - radius, half)
                            arcTo(
                                rect = Rect(w - half - 2 * radius, half, w - half, half + 2 * radius),
                                startAngleDegrees = 270f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false,
                            )
                            lineTo(w - half, h)
                        }
                        drawPath(path = path, brush = rowBorderBrush, style = Stroke(width = strokePx))
                    }
                    isLast -> {
                        val path = Path().apply {
                            moveTo(half, 0f)
                            lineTo(half, h - half - radius)
                            arcTo(
                                rect = Rect(half, h - half - 2 * radius, half + 2 * radius, h - half),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = -90f,
                                forceMoveTo = false,
                            )
                            lineTo(w - half - radius, h - half)
                            arcTo(
                                rect = Rect(w - half - 2 * radius, h - half - 2 * radius, w - half, h - half),
                                startAngleDegrees = 90f,
                                sweepAngleDegrees = -90f,
                                forceMoveTo = false,
                            )
                            lineTo(w - half, 0f)
                        }
                        drawPath(path = path, brush = rowBorderBrush, style = Stroke(width = strokePx))
                    }
                    else -> {
                        drawLine(
                            brush = rowBorderBrush,
                            start = Offset(half, 0f),
                            end = Offset(half, h),
                            strokeWidth = strokePx,
                        )
                        drawLine(
                            brush = rowBorderBrush,
                            start = Offset(w - half, 0f),
                            end = Offset(w - half, h),
                            strokeWidth = strokePx,
                        )
                    }
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isEditMode) Modifier
                    else Modifier.premiumClickable(
                        role = Role.Button,
                        onClick = { onNavigateToSong(track.track.id) },
                    )
                )
                .padding(
                    start = 16.dp,
                    end = if (isEditMode) 4.dp else 16.dp,
                    top = if (isEditMode) 4.dp else 12.dp,
                    bottom = if (isEditMode) 4.dp else 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = DisplayFontFamily,
                ),
                fontWeight = FontWeight.Bold,
                color = if (track.playCount > 0) tint else TextTertiary,
                textAlign = TextAlign.End,
                modifier = Modifier.width(28.dp),
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val duration = track.track.duration
                val durationLabel = if (duration != null && duration > 0) {
                    formatDuration(duration)
                } else {
                    null
                }
                if (durationLabel != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = durationLabel,
                        style = CaptionSmall,
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${track.playCount}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = DisplayFontFamily,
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

            if (isEditMode) {
                val removeCd = stringResource(R.string.album_remove_track_cd)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = removeCd
                        }
                        .premiumClickable(onClick = { onRemoveTrack(track) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(TempoError.copy(alpha = 0.14f))
                            .border(0.6.dp, TempoError.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = TempoIcons.Trash,
                            contentDescription = null,
                            tint = TempoError,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = null,
                    tint = TextTertiary,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .size(11.dp)
                )
            }
        }

        if (!isLast) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.8.dp)
                    .background(GlassBorderSoft)
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Dialogs
// ──────────────────────────────────────────────────────────────

@Composable
private fun AddTrackToAlbumDialog(
    query: String,
    results: List<Track>,
    isSearching: Boolean,
    artistName: String,
    onQueryChange: (String) -> Unit,
    onTrackSelected: (Track) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .clip(TempoDialogShape.shape)
                .background(TempoSurfaceDialog)
                .border(1.dp, GlassBorderSoft, TempoDialogShape.shape)
                .padding(20.dp)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.album_add_song_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(GlassFrostSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.album_close_cd),
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (artistName.isNotEmpty()) {
                        stringResource(R.string.album_add_song_desc, artistName)
                    } else {
                        stringResource(R.string.album_add_song_search)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(16.dp))
                NeoSearchBar(
                    query = query,
                    onQueryChange = onQueryChange,
                    placeholder = stringResource(R.string.album_add_song_search),
                )
                Spacer(modifier = Modifier.height(16.dp))
                when {
                    isSearching -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = TempoPrimary)
                        }
                    }

                    results.isEmpty() -> {
                        NeoSearchEmptyState(
                            title = stringResource(R.string.album_no_candidates),
                            compact = true,
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(items = results, key = { it.id }) { track ->
                                TrackSearchItem(track = track) { onTrackSelected(track) }
                            }
                        }
                    }
                }
            }
    }
}

@Composable
private fun RemoveFromAlbumDialog(
    trackTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            TempoDialogIcon(
                icon = TempoIcons.Trash,
                tint = TempoError,
                size = 48
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.album_remove_title))
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogBody(text = stringResource(R.string.album_remove_msg, trackTitle))
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.album_remove_note),
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            TempoDialogDangerButton(
                text = stringResource(R.string.common_remove),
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

@Composable
private fun EditAlbumTitleDialog(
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
                size = 48,
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.details_edit_album_dialog_title))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = stringResource(R.string.details_edit_album_body))
            Spacer(modifier = Modifier.height(20.dp))

            TempoDialogTextField(
                value = titleText,
                onValueChange = {
                    if (it.length <= 200) {
                        titleText = it
                        if (error != null) onClearWarnings()
                    }
                },
                label = stringResource(R.string.details_edit_album_label),
                isError = error != null || trimmed.isEmpty(),
                supportingText = when {
                    error != null -> error
                    trimmed.isEmpty() -> stringResource(R.string.details_edit_album_empty)
                    isUnchanged -> stringResource(R.string.details_edit_album_unchanged)
                    else -> "${titleText.length} / 200"
                },
            )

            Spacer(modifier = Modifier.height(24.dp))

            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = TempoPrimary)
                }
            } else {
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.common_save),
                    onPrimary = { onSave(trimmed) },
                    secondaryText = stringResource(R.string.common_cancel),
                    onSecondary = onDismiss,
                    primaryEnabled = canSave,
                )
            }
        }
    }
}

@Composable
private fun MergeAlbumDuplicateConfirmDialog(
    target: Album,
    artistName: String,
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
                size = 48,
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.details_edit_album_merge_title))
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogBody(
                text = stringResource(
                    R.string.details_edit_album_merge_message,
                    target.title,
                    artistName,
                )
            )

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
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = TempoPrimary)
                }
            } else {
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.details_edit_title_merge_button),
                    onPrimary = onConfirm,
                    secondaryText = stringResource(R.string.common_cancel),
                    onSecondary = onDismiss,
                )
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

/**
 * The album's share sheet.
 *
 * Same sheet as the song, artist and badge cards — carousel, themes, motion,
 * save and share — so an album card cannot drift into looking like a different
 * feature. The summary switch comes from [SingleCardShareSheet], like every
 * other single-subject card.
 */
@Composable
private fun AlbumShareSheet(
    albumDetails: AlbumDetails,
    onDismiss: () -> Unit,
) {
    SingleCardShareSheet(
        artworkUrl = albumDetails.album.artworkUrl,
        onDismiss = onDismiss,
    ) { page, showSummary ->
        AlbumShareCard(
            albumDetails = albumDetails,
            card = page.card,
            modifier = Modifier.fillMaxSize(),
            showSummary = showSummary,
        )
    }
}
