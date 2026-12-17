package me.avinas.tempo.ui.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.components.TempoIcons
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.PillBarAction
import me.avinas.tempo.ui.design.PillBarTitle
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.SelectionTick
import me.avinas.tempo.ui.design.StickyPillBar
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.currentLocale
import me.avinas.tempo.ui.design.formatDuration
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.premiumClickable
import java.util.Locale

@Composable
fun ArtistAllSongsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToSong: (Long) -> Unit,
    onArtistDeleted: () -> Unit,
    onLibraryEdited: () -> Unit = {},
    viewModel: ArtistAllSongsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val resources = LocalContext.current.resources
    val snackbarHostState = remember { SnackbarHostState() }
    var songEdit by remember { mutableStateOf<Pair<SongEditAction, List<TopTrack>>?>(null) }
    var selectionResetKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val normalizedImageUrl = remember(uiState.artist?.imageUrl) {
        uiState.artist?.imageUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
    }
    val accent = rememberArtistAccentColor(normalizedImageUrl)
    val artist = uiState.artist

    DeepOceanBackground {
        ArtistAllSongsContent(
            artistName = uiState.artistName,
            songs = uiState.songs,
            isLoading = uiState.isLoading,
            error = uiState.error,
            searchQuery = uiState.searchQuery,
            sort = uiState.sort,
            accent = accent,
            artistImageUrl = normalizedImageUrl,
            onSearchQueryChange = viewModel::onSearchQueryChange,
            onSortSelected = viewModel::onSortSelected,
            onRetry = viewModel::retry,
            onSelectSong = onNavigateToSong,
            onNavigateBack = onNavigateBack,
            onEditSelection = if (artist != null && artist.id > 0L) {
                { action, songs -> songEdit = action to songs }
            } else {
                null
            },
            selectionResetKey = selectionResetKey,
            snackbarHostState = snackbarHostState,
        )

        songEdit?.let { (action, songs) ->
            SongEditSheet(
                action = action,
                songs = songs,
                artist = artist,
                onDismiss = { songEdit = null },
                onFinished = { outcome ->
                    songEdit = null
                    selectionResetKey++
                    if ((outcome as? LibraryEditOutcome.Moved)?.sourceArtistDeleted == true) {
                        onArtistDeleted()
                    } else {
                        viewModel.showLibraryEditMessage(describeLibraryEdit(resources, outcome))
                        viewModel.reloadAfterLibraryEdit()
                        onLibraryEdited()
                    }
                },
            )
        }
    }
}

@Composable
internal fun ArtistAllSongsContent(
    artistName: String,
    songs: List<TopTrack>,
    isLoading: Boolean,
    error: String?,
    searchQuery: String,
    sort: ArtistSongsSort,
    accent: Color,
    artistImageUrl: String? = null,
    onSearchQueryChange: (String) -> Unit,
    onSortSelected: (ArtistSongsSort) -> Unit,
    onRetry: () -> Unit,
    onSelectSong: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    onEditSelection: ((SongEditAction, List<TopTrack>) -> Unit)? = null,
    selectionResetKey: Int = 0,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val c = Tempo.colors
    // Multi-select: long-press a song (or tap Select) and act on many songs at once.
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    BackHandler(enabled = selecting) {
        selecting = false
        selectedIds = emptySet()
    }
    LaunchedEffect(selectionResetKey) {
        selecting = false
        selectedIds = emptySet()
    }
    LaunchedEffect(songs) {
        val live = songs.mapTo(HashSet()) { it.trackId }
        selectedIds = selectedIds.filterTo(HashSet()) { it in live }
    }
    fun toggle(id: Long) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    val filteredSongs = remember(songs, searchQuery, sort) {
        val trimmed = searchQuery.trim()
        val matching = if (trimmed.isEmpty()) {
            songs
        } else {
            songs.filter { track ->
                track.title.contains(trimmed, ignoreCase = true) ||
                    (track.album?.contains(trimmed, ignoreCase = true) == true)
            }
        }
        when (sort) {
            ArtistSongsSort.PLAYS ->
                matching.sortedWith(
                    compareByDescending<TopTrack> { it.playCount }
                        .thenByDescending { it.totalTimeMs }
                        .thenBy { it.title.lowercase(Locale.getDefault()) },
                )
            ArtistSongsSort.TIME ->
                matching.sortedWith(
                    compareByDescending<TopTrack> { it.totalTimeMs }
                        .thenByDescending { it.playCount }
                        .thenBy { it.title.lowercase(Locale.getDefault()) },
                )
            ArtistSongsSort.TITLE ->
                matching.sortedWith(
                    compareBy<TopTrack> { it.title.lowercase(Locale.getDefault()) }
                        .thenByDescending { it.playCount },
                )
        }
    }

    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBottomPx = with(density) { (statusTop + 56.dp).toPx() }
    val transitionPx = with(density) { 48.dp.toPx() }
    var rawCollapseProgress by remember { mutableFloatStateOf(0f) }
    val collapseProgress: () -> Float = {
        if (listState.firstVisibleItemIndex > 0) 1f else rawCollapseProgress
    }

    val bgBackdropState = rememberFrostedBackdropState(isPreBlurred = true)
    val topBarBackdropState = rememberFrostedBackdropState()

    Box(modifier = Modifier.fillMaxSize()) {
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
                ArtAtmosphereLayer(
                    artUrl = artistImageUrl,
                    tint = accent,
                )
            }

            CompositionLocalProvider(LocalFrostedBackdrop provides bgBackdropState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = statusTop + if (selecting) 84.dp else 64.dp,
                        bottom = navBottom + if (selecting && onEditSelection != null) 96.dp else 24.dp,
                        start = 20.dp,
                        end = 20.dp,
                    ),
                ) {
                    if (!selecting) {
                        item(key = "header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .onGloballyPositioned { coordinates ->
                                            rawCollapseProgress =
                                                ((headerBottomPx + transitionPx - coordinates.boundsInWindow().top) / transitionPx)
                                                    .coerceIn(0f, 1f)
                                        },
                                ) {
                                    if (artistName.isNotBlank()) {
                                        Text(
                                            text = artistName,
                                            style = TempoType.caption,
                                            color = c.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                    }
                                    Text(
                                        text = stringResource(R.string.ln_artist_all_songs_title),
                                        style = TempoType.title,
                                        color = c.textPrimary,
                                    )
                                }
                                if (songs.isNotEmpty()) {
                                    Pill(
                                        text = pluralStringResource(
                                            R.plurals.ln_artist_song_count,
                                            songs.size,
                                            songs.size,
                                        ),
                                        color = c.textSecondary,
                                        background = c.surface2,
                                    )
                                }
                                if (onEditSelection != null && songs.isNotEmpty()) {
                                    GhostButton(stringResource(R.string.le_select), onClick = { selecting = true })
                                }
                            }
                        }
                    }

                    if (songs.size > 8) {
                        item(key = "search") {
                            Spacer(Modifier.height(14.dp))
                            NeoSearchBar(
                                query = searchQuery,
                                onQueryChange = onSearchQueryChange,
                                placeholder = stringResource(R.string.ln_artist_songs_search_hint),
                            )
                        }
                    }

                    if (songs.size > 1) {
                        item(key = "sort") {
                            Spacer(Modifier.height(12.dp))
                            SegmentedToggle(
                                options = ArtistSongsSort.entries,
                                selected = sort,
                                label = { option ->
                                    when (option) {
                                        ArtistSongsSort.PLAYS -> stringResource(R.string.ln_artist_sort_plays)
                                        ArtistSongsSort.TIME -> stringResource(R.string.ln_artist_sort_time)
                                        ArtistSongsSort.TITLE -> stringResource(R.string.ln_artist_sort_title)
                                    }
                                },
                                onSelect = onSortSelected,
                            )
                        }
                    }

                    item(key = "list_spacer") {
                        Spacer(Modifier.height(12.dp))
                    }

                    when {
                        isLoading && songs.isEmpty() -> {
                            item(key = "loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillParentMaxHeight(0.6f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp)
                                }
                            }
                        }
                        error != null && songs.isEmpty() -> {
                            item(key = "error") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                ) {
                                    Notice(
                                        text = error,
                                        icon = Icons.Rounded.ErrorOutline,
                                        tone = NoticeTone.Negative,
                                        actionLabel = stringResource(R.string.common_retry),
                                        onAction = onRetry,
                                    )
                                }
                            }
                        }
                        filteredSongs.isEmpty() -> {
                            item(key = "empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = c.textTertiary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = if (searchQuery.isNotBlank()) {
                                                stringResource(R.string.ln_artist_songs_empty_search)
                                            } else {
                                                stringResource(R.string.ln_artist_songs_empty)
                                            },
                                            style = TempoType.body,
                                            color = c.textSecondary,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            itemsIndexed(
                                items = filteredSongs,
                                key = { _, song -> song.trackId },
                            ) { index, song ->
                                AllArtistSongRow(
                                    rank = index + 1,
                                    song = song,
                                    sort = sort,
                                    accent = accent,
                                    selected = if (selecting) song.trackId in selectedIds else null,
                                    onClick = {
                                        if (selecting) {
                                            toggle(song.trackId)
                                        } else {
                                            onSelectSong(song.trackId)
                                        }
                                    },
                                    onLongClick = if (onEditSelection != null) {
                                        {
                                            selecting = true
                                            toggle(song.trackId)
                                        }
                                    } else {
                                        null
                                    },
                                )
                                if (index < filteredSongs.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 34.dp)
                                            .fillMaxWidth()
                                            .height(0.6.dp)
                                            .background(c.hairline),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selecting) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(c.surface1.copy(alpha = 0.94f))
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                SelectionHeader(
                    count = selectedIds.size,
                    allSelected = filteredSongs.isNotEmpty() && filteredSongs.all { it.trackId in selectedIds },
                    onSelectAll = { selectedIds = selectedIds + filteredSongs.map { it.trackId } },
                    onClearAll = { selectedIds = selectedIds - filteredSongs.map { it.trackId }.toSet() },
                    onDone = {
                        selecting = false
                        selectedIds = emptySet()
                    },
                )
            }
        } else {
            CompositionLocalProvider(LocalFrostedBackdrop provides topBarBackdropState) {
                StickyPillBar(
                    collapseProgressProvider = collapseProgress,
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    PillBarAction(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.details_action_back),
                        collapseProgressProvider = collapseProgress,
                        onClick = onNavigateBack,
                    )
                    PillBarTitle(
                        title = stringResource(R.string.ln_artist_all_songs_title),
                        collapseProgressProvider = collapseProgress,
                        subtitle = artistName.takeIf { it.isNotBlank() },
                        leading = artistImageUrl?.let { imageUrl ->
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
                    )
                    Spacer(Modifier.size(48.dp))
                }
            }
        }

        if (selecting && onEditSelection != null) {
            val picked = songs.filter { it.trackId in selectedIds }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(c.surface1.copy(alpha = 0.96f))
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                SelectionActionBar(
                    count = picked.size,
                    onAction = { action -> onEditSelection(action, picked) },
                )
            }
        }

        DetailSnackbarHost(hostState = snackbarHostState)
    }
}

@Composable
private fun SelectionHeader(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onDone: () -> Unit,
) {
    val c = Tempo.colors
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.le_select_hint),
                style = TempoType.caption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = pluralStringResource(R.plurals.le_n_selected, count, count),
                style = TempoType.title,
                color = c.textPrimary,
            )
        }
        GhostButton(
            text = stringResource(if (allSelected) R.string.le_clear_all else R.string.le_select_all),
            onClick = if (allSelected) onClearAll else onSelectAll,
            color = c.textSecondary,
        )
        GhostButton(stringResource(R.string.le_done), onClick = onDone)
    }
}

/** The three bulk actions. Merge needs at least two songs. */
@Composable
private fun SelectionActionBar(count: Int, onAction: (SongEditAction) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)) {
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(Tempo.colors.hairline))
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RowButton(
                text = stringResource(R.string.le_action_move),
                icon = Icons.Rounded.Person,
                onClick = { onAction(SongEditAction.MOVE_TO_ARTIST) },
                enabled = count > 0,
                modifier = Modifier.weight(1f),
            )
            RowButton(
                text = stringResource(R.string.le_action_album),
                icon = Icons.Rounded.Album,
                onClick = { onAction(SongEditAction.ADD_TO_ALBUM) },
                enabled = count > 0,
                modifier = Modifier.weight(1f),
            )
            RowButton(
                text = stringResource(R.string.le_action_merge),
                icon = TempoIcons.MergeStreams,
                onClick = { onAction(SongEditAction.MERGE) },
                enabled = count > 1,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AllArtistSongRow(
    rank: Int,
    song: TopTrack,
    sort: ArtistSongsSort,
    accent: Color,
    onClick: () -> Unit,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    val base = Modifier.fillMaxWidth().clip(TempoShapes.sm)
    val interaction = when {
        selected != null -> base.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
        onLongClick != null -> base.combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
        else -> base.premiumClickable(role = Role.Button, onClick = onClick)
    }
    Row(
        modifier = interaction.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) {
            SelectionTick(selected, Modifier.padding(end = 6.dp))
        } else {
            Text(
                text = "$rank",
                style = TempoType.bodyStrongNum,
                color = if (rank <= 5) accent else c.textTertiary,
                modifier = Modifier.width(30.dp),
                textAlign = TextAlign.Start,
            )
        }

        CachedAsyncImage(
            imageUrl = song.albumArtUrl?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp)),
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = TempoType.bodyStrong,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = song.album?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.details_unknown_album),
                style = TempoType.caption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(horizontalAlignment = Alignment.End) {
            if (sort == ArtistSongsSort.TIME) {
                Text(
                    text = formatDuration(song.totalTimeMs),
                    style = TempoType.bodyStrongNum,
                    color = c.textPrimary,
                )
                Text(
                    text = "${song.playCount} ${stringResource(R.string.details_plays).lowercase(currentLocale())}",
                    style = TempoType.captionNum,
                    color = c.textTertiary,
                )
            } else {
                Text(
                    text = "${song.playCount}",
                    style = TempoType.bodyStrongNum,
                    color = c.textPrimary,
                )
                Text(
                    text = stringResource(R.string.details_plays).uppercase(currentLocale()),
                    style = TempoType.caption,
                    color = c.textTertiary,
                )
            }
        }

        if (selected == null) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .size(11.dp),
            )
        }
    }
}
