package me.avinas.tempo.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.components.TempoIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.SelectionTick
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.formatDuration
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.premiumClickable
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AllArtistSongsSheet(
    artistName: String,
    songs: List<TopTrack>,
    isLoading: Boolean,
    error: String?,
    searchQuery: String,
    sort: ArtistSongsSort,
    accent: Color,
    onSearchQueryChange: (String) -> Unit,
    onSortSelected: (ArtistSongsSort) -> Unit,
    onRetry: () -> Unit,
    onSelectSong: (Long) -> Unit,
    onDismiss: () -> Unit,
    onEditSelection: ((SongEditAction, List<TopTrack>) -> Unit)? = null,
    selectionResetKey: Int = 0,
) {
    val c = Tempo.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Multi-select: long-press a song (or tap Select) and act on many songs at once.
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.surface1,
        contentColor = c.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(min = 320.dp, max = 640.dp)
                .padding(horizontal = 20.dp),
        ) {
            if (selecting) {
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
            } else Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = artistName,
                        style = TempoType.caption,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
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

            if (songs.size > 8) {
                Spacer(Modifier.height(14.dp))
                NeoSearchBar(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = stringResource(R.string.ln_artist_songs_search_hint),
                )
            }

            if (songs.size > 1) {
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

            Spacer(Modifier.height(12.dp))

            when {
                isLoading && songs.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = accent, strokeWidth = 2.dp)
                    }
                }
                error != null && songs.isEmpty() -> {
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
                filteredSongs.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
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
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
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
                                        onDismiss()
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

            if (selecting && onEditSelection != null) {
                val picked = songs.filter { it.trackId in selectedIds }
                SelectionActionBar(
                    count = picked.size,
                    onAction = { action -> onEditSelection(action, picked) },
                )
            }
        }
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
                    text = "${song.playCount} ${stringResource(R.string.details_plays).lowercase(me.avinas.tempo.ui.design.currentLocale())}",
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
                    text = stringResource(R.string.details_plays).uppercase(me.avinas.tempo.ui.design.currentLocale()),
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
