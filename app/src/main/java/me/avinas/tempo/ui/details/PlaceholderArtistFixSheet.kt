package me.avinas.tempo.ui.details

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.SelectionTick
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.youtube.YouTubeCreditParser
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.TempoIconButton
import me.avinas.tempo.ui.design.TempoProgressBar
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/**
 * Review sheet for "Find real artists": look every song up on YouTube, show who each one is by,
 * and move all ticked songs in one tap. Nothing is sent until the user starts the lookup.
 */
@Composable
internal fun PlaceholderArtistFixSheet(
    artist: Artist,
    onDismiss: () -> Unit,
    onFinished: (LibraryEditOutcome.Moved) -> Unit,
    viewModel: PlaceholderArtistFixViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val c = Tempo.colors
    LaunchedEffect(artist.id) { viewModel.load(artist.id) }
    LaunchedEffect(state.outcome) {
        state.outcome?.let {
            viewModel.consumeOutcome()
            onFinished(it)
        }
    }

    LibraryEditSheet(
        caption = artist.name,
        title = stringResource(R.string.le_fix_title),
        onDismiss = { if (!state.isApplying) onDismiss() },
        footer = footer@{
            if (state.isLoading || state.lookupTotal == 0) return@footer
            FailureNotice(state.failed)
            if (!state.hasStarted) {
                PrimaryButton(
                    text = pluralStringResource(R.plurals.le_fix_lookup_n, state.lookupTotal, state.lookupTotal),
                    onClick = viewModel::startLookup,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                PrimaryButton(
                    text = pluralStringResource(R.plurals.le_fix_apply_n, state.checkedCount, state.checkedCount),
                    onClick = viewModel::apply,
                    enabled = state.checkedCount > 0,
                    loading = state.isApplying,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.le_fix_apply_note), style = TempoType.caption, color = c.textTertiary)
            }
        },
    ) {
        if (state.isLoading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { TempoSpinner() }
            return@LibraryEditSheet
        }
        if (state.lookupTotal == 0) {
            InlineMessage(
                icon = Icons.Rounded.MusicNote,
                text = stringResource(R.string.le_fix_no_videos, artist.name),
                modifier = Modifier.padding(vertical = 12.dp),
            )
            return@LibraryEditSheet
        }
        if (!state.hasStarted) {
            Text(
                pluralStringResource(R.plurals.le_fix_intro, state.songs.size, state.songs.size, artist.name),
                style = TempoType.body,
                color = c.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.le_fix_privacy), style = TempoType.caption, color = c.textTertiary)
        } else {
            val progress = if (state.lookupTotal == 0) 1f else state.lookedUp.toFloat() / state.lookupTotal
            Text(
                stringResource(R.string.le_fix_progress, state.lookedUp, state.lookupTotal),
                style = TempoType.caption,
                color = c.textTertiary,
            )
            Spacer(Modifier.height(6.dp))
            TempoProgressBar(progress)
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
            items(state.songs, key = { it.trackId }) { song ->
                PlaceholderSongRow(song, onToggle = { viewModel.toggle(song.trackId) })
            }
        }
    }
}

@Composable
private fun PlaceholderSongRow(song: PlaceholderSongUi, onToggle: () -> Unit) {
    val c = Tempo.colors
    val context = LocalContext.current
    val suggestion = song.suggestion
    val rowModifier = Modifier.fillMaxWidth().clip(TempoShapes.sm).let {
        if (suggestion != null) it.toggleable(value = song.checked, role = Role.Checkbox, onValueChange = { onToggle() }) else it
    }
    Row(rowModifier.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CachedAsyncImage(
            imageUrl = song.artUrl?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(TempoShapes.sm),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = TempoType.bodyStrong, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (line, ink) = when (val lookup = song.lookup) {
                is LookupState.Found -> stringResource(
                    R.string.le_fix_suggestion,
                    lookup.suggestion.artist,
                    stringResource(
                        when (lookup.suggestion.confidence) {
                            YouTubeCreditParser.Confidence.HIGH -> R.string.le_fix_source_channel
                            YouTubeCreditParser.Confidence.MEDIUM -> R.string.le_fix_source_title
                            YouTubeCreditParser.Confidence.LOW -> R.string.le_fix_source_uploader
                        }
                    ),
                ) to (if (song.checked) c.accent else c.textSecondary)
                LookupState.Looking -> stringResource(R.string.le_fix_looking) to c.textTertiary
                LookupState.Waiting -> (song.album ?: "") to c.textTertiary
                LookupState.NotFound -> stringResource(R.string.le_fix_not_found) to c.textTertiary
                LookupState.NoVideo -> stringResource(R.string.le_fix_no_video) to c.textTertiary
            }
            if (line.isNotEmpty()) {
                Text(line, style = TempoType.caption, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TempoIconButton(
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = stringResource(R.string.le_open_youtube_music),
            tint = c.textTertiary,
            onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, song.listenUrl.toUri())) }
            },
        )
        if (suggestion != null) SelectionTick(song.checked) else Spacer(Modifier.width(24.dp))
    }
}
