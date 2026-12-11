package me.avinas.tempo.ui.details

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.SelectionTick
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.design.FormField
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.OptionRow
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/**
 * The sheet for one bulk action on selected songs. [artist] is the page the songs were picked on:
 * the "from" artist for a move and the album artist for "add to album". Null when the songs come
 * from a mixed list (Stats): a move then replaces each song's main artist, and a new album goes to
 * the artist most of the songs are by.
 */
@Composable
internal fun SongEditSheet(
    action: SongEditAction,
    songs: List<TopTrack>,
    artist: Artist?,
    onDismiss: () -> Unit,
    onFinished: (LibraryEditOutcome) -> Unit,
    viewModel: LibraryEditViewModel = hiltViewModel(key = "song_edit_${action.name}_${songs.hashCode()}"),
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(state.outcome) {
        state.outcome?.let {
            viewModel.consumeOutcome()
            onFinished(it)
        }
    }
    val ids = remember(songs) { songs.map { it.trackId } }
    val dismiss = { if (!state.isWorking) onDismiss() }
    val caption = pluralStringResource(R.plurals.le_selected_songs, songs.size, songs.size)

    when (action) {
        SongEditAction.MOVE_TO_ARTIST -> {
            val fromId = artist?.id?.takeIf { it > 0 }
            LaunchedEffect(Unit) { viewModel.startMove(fromId) }
            MoveToArtistSheet(state, caption, songs.size, viewModel, dismiss) {
                viewModel.move(ids, fromId)
            }
        }
        SongEditAction.ADD_TO_ALBUM -> {
            LaunchedEffect(ids) { viewModel.prepareAlbum(ids, artist) }
            AddToAlbumSheet(state, caption, songs.size, state.albumArtist?.name.orEmpty(), viewModel, dismiss) {
                viewModel.addToAlbum(ids)
            }
        }
        SongEditAction.MERGE -> {
            val defaultKeep = remember(songs) { songs.maxByOrNull { it.playCount }?.trackId ?: ids.first() }
            MergeSongsSheet(state, caption, songs, defaultKeep, viewModel, dismiss) {
                viewModel.merge(ids, defaultKeep)
            }
        }
    }
}

@Composable
private fun MoveToArtistSheet(
    state: LibraryEditUiState,
    caption: String,
    count: Int,
    viewModel: LibraryEditViewModel,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = Tempo.colors
    val target = state.targetArtistName
    LibraryEditSheet(
        caption = caption,
        title = stringResource(R.string.le_move_to_artist_title),
        onDismiss = onDismiss,
        footer = {
            FailureNotice(state.failed)
            PrimaryButton(
                text = if (target == null) {
                    stringResource(R.string.le_move_pick_hint)
                } else {
                    pluralStringResource(R.plurals.le_move_n_songs_to, count, count, target)
                },
                onClick = onConfirm,
                enabled = target != null,
                loading = state.isWorking,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Text(stringResource(R.string.le_move_to_artist_body), style = TempoType.body, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))
        SearchField(
            query = state.query,
            onQueryChange = viewModel::onArtistQueryChange,
            placeholder = stringResource(R.string.le_search_or_new_artist_hint),
            clearDescription = stringResource(R.string.le_clear_search),
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
            if (state.canCreateArtist) {
                item(key = "create") {
                    val name = state.query.trim()
                    Box {
                        CreateNewRow(stringResource(R.string.le_create_artist, name), viewModel::pickNewArtist)
                        if (state.newArtistName == name) {
                            SelectionTick(true, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp))
                        }
                    }
                }
            }
            items(state.artistResults, key = { it.id }) { artist ->
                PickerArtistRow(
                    artist = artist,
                    plays = state.playCounts[artist.id],
                    selected = state.pickedArtist?.id == artist.id,
                    onClick = { viewModel.pickArtist(artist) },
                )
            }
            if (state.query.isBlank()) {
                item(key = "hint") {
                    InlineMessage(
                        icon = Icons.Rounded.Search,
                        text = stringResource(R.string.le_move_search_empty),
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                }
            } else if (state.isSearching && state.artistResults.isEmpty()) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) { TempoSpinner() }
                }
            }
        }
    }
}

@Composable
private fun AddToAlbumSheet(
    state: LibraryEditUiState,
    caption: String,
    count: Int,
    artistName: String,
    viewModel: LibraryEditViewModel,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = Tempo.colors
    val target = state.pickedAlbum?.title ?: state.newAlbumTitle.trim().takeIf { it.isNotEmpty() }
    LibraryEditSheet(
        caption = caption,
        title = stringResource(R.string.le_add_to_album_title),
        onDismiss = onDismiss,
        footer = {
            FailureNotice(state.failed)
            PrimaryButton(
                text = when {
                    target == null -> stringResource(R.string.le_album_pick_hint)
                    state.pickedAlbum == null -> pluralStringResource(R.plurals.le_create_album_with_n_songs, count, count, target)
                    else -> pluralStringResource(R.plurals.le_add_n_songs_to, count, count, target)
                },
                onClick = onConfirm,
                enabled = target != null && state.albumArtist != null,
                loading = state.isWorking,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        FormField(
            value = state.newAlbumTitle,
            onValueChange = viewModel::onNewAlbumTitleChange,
            label = stringResource(R.string.le_new_album_label),
            placeholder = stringResource(R.string.le_new_album_placeholder),
            supporting = stringResource(R.string.le_new_album_supporting, artistName),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        )
        if (state.albums.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.le_existing_albums, artistName), style = TempoType.caption, color = c.textTertiary)
            Spacer(Modifier.height(4.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
                items(state.albums, key = { it.id }) { album ->
                    OptionRow(
                        title = album.title,
                        subtitle = album.releaseType?.takeIf { it == me.avinas.tempo.data.local.entities.Album.RELEASE_TYPE_CUSTOM }
                            ?.let { stringResource(R.string.le_custom_album) }
                            ?: album.releaseYear?.toString(),
                        selected = state.pickedAlbum?.id == album.id,
                        onClick = { viewModel.pickAlbum(album) },
                        leading = { AlbumThumb(album.artworkUrl) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MergeSongsSheet(
    state: LibraryEditUiState,
    caption: String,
    songs: List<TopTrack>,
    defaultKeep: Long,
    viewModel: LibraryEditViewModel,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = Tempo.colors
    val keep = state.keepTrackId ?: defaultKeep
    LibraryEditSheet(
        caption = caption,
        title = stringResource(R.string.le_merge_songs_title),
        onDismiss = onDismiss,
        footer = {
            FailureNotice(state.failed)
            PrimaryButton(
                text = pluralStringResource(R.plurals.le_merge_n_songs, songs.size, songs.size),
                onClick = onConfirm,
                loading = state.isWorking,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Text(stringResource(R.string.le_merge_songs_body), style = TempoType.body, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
            items(songs, key = { it.trackId }) { song ->
                OptionRow(
                    title = song.title,
                    subtitle = listOfNotNull(
                        song.album?.takeIf { it.isNotBlank() },
                        pluralStringResource(R.plurals.le_play_count, song.playCount, song.playCount),
                    ).joinToString(" · "),
                    selected = song.trackId == keep,
                    onClick = { viewModel.chooseKeep(song.trackId) },
                    leading = { AlbumThumb(song.albumArtUrl) },
                )
            }
        }
    }
}

@Composable
private fun AlbumThumb(url: String?) {
    val c = Tempo.colors
    Box(Modifier.size(40.dp).clip(TempoShapes.sm), contentAlignment = Alignment.Center) {
        CachedAsyncImage(
            imageUrl = url?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp),
            error = { androidx.compose.material3.Icon(Icons.Rounded.Album, null, tint = c.textTertiary) },
        )
    }
}

@Composable
internal fun FailureNotice(failed: Boolean) {
    if (!failed) return
    Notice(text = stringResource(R.string.le_edit_failed), icon = Icons.Rounded.ErrorOutline, tone = NoticeTone.Negative)
    Spacer(Modifier.height(10.dp))
}

/** One sentence for the snackbar after a bulk edit. */
internal fun describeLibraryEdit(resources: android.content.res.Resources, outcome: LibraryEditOutcome): String =
    when (outcome) {
        is LibraryEditOutcome.Moved -> buildList {
            add(
                if (outcome.targetArtistCount > 1) {
                    resources.getQuantityString(R.plurals.le_moved_songs_to_artists, outcome.moved, outcome.moved, outcome.targetArtistCount)
                } else {
                    resources.getQuantityString(R.plurals.le_moved_songs, outcome.moved, outcome.moved, outcome.targetName)
                }
            )
            if (outcome.mergedDuplicates > 0) {
                add(resources.getQuantityString(R.plurals.le_merged_duplicates, outcome.mergedDuplicates, outcome.mergedDuplicates))
            }
            if (outcome.failed > 0) {
                add(resources.getQuantityString(R.plurals.le_failed_songs, outcome.failed, outcome.failed))
            }
        }.joinToString(" ")
        is LibraryEditOutcome.AddedToAlbum ->
            resources.getQuantityString(R.plurals.le_added_to_album, outcome.count, outcome.count, outcome.albumTitle)
        is LibraryEditOutcome.Merged ->
            resources.getQuantityString(R.plurals.le_merged_songs, outcome.count, outcome.count)
        is LibraryEditOutcome.MergedAlbums ->
            resources.getQuantityString(R.plurals.le_merged_albums, outcome.count, outcome.count, outcome.keptTitle)
    }

/** "Which album stays?" for albums picked together on Stats. */
@Composable
internal fun MergeAlbumsSheet(
    albums: List<me.avinas.tempo.data.stats.TopAlbum>,
    onDismiss: () -> Unit,
    onFinished: (LibraryEditOutcome) -> Unit,
    viewModel: LibraryEditViewModel = hiltViewModel(key = "merge_albums_${albums.hashCode()}"),
) {
    val state by viewModel.uiState.collectAsState()
    val c = Tempo.colors
    LaunchedEffect(state.outcome) {
        state.outcome?.let {
            viewModel.consumeOutcome()
            onFinished(it)
        }
    }
    val refs = remember(albums) { albums.map { me.avinas.tempo.data.repository.LibraryEditRepository.AlbumRef(it.album, it.artist) } }
    val defaultKeep = remember(albums) { albums.maxByOrNull { it.playCount }?.let { refs[albums.indexOf(it)] } ?: refs.first() }
    val keep = state.keepAlbum ?: defaultKeep
    LibraryEditSheet(
        caption = pluralStringResource(R.plurals.le_selected_albums, albums.size, albums.size),
        title = stringResource(R.string.le_merge_albums_title),
        onDismiss = { if (!state.isWorking) onDismiss() },
        footer = {
            FailureNotice(state.failed)
            PrimaryButton(
                text = pluralStringResource(R.plurals.le_merge_n_albums, albums.size, albums.size),
                onClick = { viewModel.mergeAlbums(refs, defaultKeep) },
                loading = state.isWorking,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Text(stringResource(R.string.le_merge_albums_body), style = TempoType.body, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
            items(albums.indices.toList(), key = { refs[it].toString() }) { index ->
                val album = albums[index]
                OptionRow(
                    title = album.album,
                    subtitle = listOf(album.artist, pluralStringResource(R.plurals.le_play_count, album.playCount, album.playCount)).joinToString(" · "),
                    selected = refs[index] == keep,
                    onClick = { viewModel.chooseKeepAlbum(refs[index]) },
                    leading = { AlbumThumb(album.albumArtUrl) },
                )
            }
        }
    }
}
