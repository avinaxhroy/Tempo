package me.avinas.tempo.ui.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.OptionRow
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.TempoChip
import me.avinas.tempo.ui.design.TempoIndeterminateBar
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/**
 * Merge any number of duplicate artists in one go.
 *
 * Step 1: search and tick every artist that is the same as [source] (results are ranked and
 * show play counts, so the real one is easy to spot). Step 2: pick which name to keep, defaulting
 * to the most played. One confirm merges them all.
 */
@Composable
fun ArtistMergeSearchDialog(
    source: Artist,
    onDismiss: () -> Unit,
    onMergeComplete: (keptArtistId: Long, sourceKept: Boolean) -> Unit,
    /** Artists already picked together (Stats); [source] must be the first of them. */
    preselected: List<Artist> = emptyList(),
    viewModel: MergeArtistViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val c = Tempo.colors

    LaunchedEffect(source.id) {
        if (preselected.size > 1) viewModel.setGroup(preselected) else viewModel.setSource(source)
    }
    LaunchedEffect(state.mergeStatus) {
        val status = state.mergeStatus
        if (status is ArtistMergeStatus.Success) {
            onMergeComplete(status.keptArtistId, status.sourceKept)
            onDismiss()
        }
    }

    val processing = state.mergeStatus is ArtistMergeStatus.Processing
    val groupSize = state.mergeGroup.size

    LibraryEditSheet(
        caption = source.name,
        title = stringResource(if (state.isConfirming) R.string.le_merge_keep_title else R.string.le_merge_artists_title),
        onDismiss = { if (!processing) onDismiss() },
        footer = {
            MergeStatusLine(state.mergeStatus)
            when {
                processing -> {
                    TempoIndeterminateBar()
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.le_merging_artists), style = TempoType.caption, color = c.textTertiary)
                }
                state.isConfirming -> Row(verticalAlignment = Alignment.CenterVertically) {
                    GhostButton(stringResource(R.string.le_back), viewModel::cancelConfirm, color = c.textSecondary)
                    Spacer(Modifier.weight(1f))
                    PrimaryButton(
                        text = pluralStringResource(R.plurals.le_merge_n_artists, groupSize, groupSize),
                        onClick = viewModel::confirmMerge,
                    )
                }
                else -> PrimaryButton(
                    text = if (state.selected.isEmpty()) {
                        stringResource(R.string.le_merge_pick_hint)
                    } else {
                        pluralStringResource(R.plurals.le_merge_n_artists, groupSize, groupSize)
                    },
                    onClick = viewModel::openConfirm,
                    enabled = state.selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) {
        if (state.isConfirming) {
            Text(stringResource(R.string.le_merge_keep_body), style = TempoType.body, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            LazyColumn {
                items(state.mergeGroup, key = { it.id }) { artist ->
                    val plays = state.playCounts[artist.id] ?: 0
                    OptionRow(
                        title = artist.name,
                        subtitle = pluralStringResource(R.plurals.le_play_count, plays, plays),
                        selected = artist.id == state.keepArtistId,
                        onClick = { viewModel.chooseKeep(artist.id) },
                        leading = { ArtistAvatar(artist.imageUrl, 40.dp) },
                    )
                }
            }
            return@LibraryEditSheet
        }

        Text(stringResource(R.string.le_merge_artists_body, source.name), style = TempoType.body, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))
        SearchField(
            query = state.query,
            onQueryChange = viewModel::onQueryChange,
            placeholder = stringResource(R.string.le_search_artists_hint),
            clearDescription = stringResource(R.string.le_clear_search),
        )
        if (state.selected.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.selected, key = { it.id }) { artist ->
                    TempoChip(
                        text = artist.name,
                        selected = true,
                        onClick = { viewModel.toggleSelection(artist) },
                        trailingIcon = Icons.Rounded.Close,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            state.isSearching && state.searchResults.isEmpty() ->
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { TempoSpinner() }
            state.query.isBlank() ->
                InlineMessage(
                    icon = Icons.Rounded.Search,
                    text = stringResource(R.string.le_merge_search_empty),
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            state.searchResults.isEmpty() ->
                InlineMessage(
                    icon = Icons.Rounded.Search,
                    text = stringResource(R.string.le_no_artists_found, state.query.trim()),
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
                items(state.searchResults, key = { it.id }) { artist ->
                    PickerArtistRow(
                        artist = artist,
                        plays = state.playCounts[artist.id],
                        selected = artist.id in state.selectedIds,
                        onClick = { viewModel.toggleSelection(artist) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MergeStatusLine(status: ArtistMergeStatus) {
    val text = when (status) {
        is ArtistMergeStatus.Error -> stringResource(R.string.le_merge_failed)
        ArtistMergeStatus.NotSaved -> stringResource(R.string.le_artist_not_saved)
        else -> return
    }
    Notice(text = text, icon = Icons.Rounded.ErrorOutline, tone = NoticeTone.Negative)
    Spacer(Modifier.height(10.dp))
}
