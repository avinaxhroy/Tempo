package me.avinas.tempo.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.SelectionTick
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.premiumClickable

/**
 * Shared pieces for the library editing sheets (merge artists, move songs, add to album, fix a
 * placeholder artist), so every edit looks and behaves the same: a sheet with a caption, a title,
 * a scrolling body and one footer action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryEditSheet(
    title: String,
    onDismiss: () -> Unit,
    caption: String? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface1,
        contentColor = c.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(min = 320.dp, max = 680.dp)
                .padding(horizontal = 20.dp),
        ) {
            if (caption != null) {
                Text(caption, style = TempoType.caption, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
            }
            Text(title, style = TempoType.title, color = c.textPrimary)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f, fill = false)) { content() }
            if (footer != null) {
                Spacer(Modifier.height(12.dp))
                footer()
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
internal fun ArtistAvatar(imageUrl: String?, size: Dp = 44.dp) {
    val c = Tempo.colors
    Box(Modifier.size(size).clip(CircleShape).background(c.surface2), contentAlignment = Alignment.Center) {
        val url = imageUrl?.takeIf { it.isNotBlank() }?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
        val fallback: @Composable () -> Unit = {
            Icon(Icons.Rounded.Person, null, tint = c.textTertiary, modifier = Modifier.size(size / 2))
        }
        if (url != null) {
            CachedAsyncImage(
                imageUrl = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                error = { fallback() },
            )
        } else {
            fallback()
        }
    }
}

/**
 * One artist in a picker. With [selected] non-null the row toggles (multi-select), otherwise it
 * is a plain tap target that picks the artist.
 */
@Composable
internal fun PickerArtistRow(
    artist: Artist,
    plays: Int?,
    onClick: () -> Unit,
    selected: Boolean? = null,
) {
    val c = Tempo.colors
    val base = Modifier.fillMaxWidth().clip(TempoShapes.sm)
    val interaction = if (selected != null) {
        base.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        base.premiumClickable(role = Role.Button, onClick = onClick)
    }
    Row(interaction.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ArtistAvatar(artist.imageUrl)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(artist.name, style = TempoType.bodyStrong, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = pluralStringResource(R.plurals.le_play_count, plays ?: 0, plays ?: 0),
                style = TempoType.caption,
                color = c.textTertiary,
            )
        }
        if (selected != null) {
            Spacer(Modifier.width(12.dp))
            SelectionTick(selected)
        }
    }
}

/** "Create “query”" row at the top of a picker when no result matches the typed name exactly. */
@Composable
internal fun CreateNewRow(label: String, onClick: () -> Unit) {
    val c = Tempo.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(TempoShapes.sm)
            .premiumClickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(c.accentContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, null, tint = c.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = TempoType.bodyStrong, color = c.accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
