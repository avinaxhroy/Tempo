package me.avinas.tempo.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.ArtTile
import me.avinas.tempo.ui.design.TempoSpace

/** Top artist and the most-played track as two artwork tiles. */
@Composable
fun QuickStatsRow(
    topArtistName: String?,
    topArtistImage: String?,
    topTrackName: String?,
    topTrackImage: String?,
    topArtistPlayCount: Int? = null,
    topTrackArtist: String? = null,
    topTrackPlayCount: Int? = null,
    onArtistClick: (() -> Unit)? = null,
    onTrackClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TempoSpace.sm),
    ) {
        val artistLabel = stringResource(R.string.home_top_artist)
        val repeatLabel = stringResource(R.string.home_on_repeat)
        if (topArtistName != null) {
            val plays = topArtistPlayCount?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.redesign_plays, it, it) }
            ArtTile(
                imageUrl = topArtistImage,
                overline = artistLabel,
                title = topArtistName,
                caption = plays ?: stringResource(R.string.details_rank_most_played),
                onClick = onArtistClick,
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .semantics(mergeDescendants = true) { contentDescription = "$artistLabel: $topArtistName" },
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (topTrackName != null) {
            val plays = topTrackPlayCount?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.redesign_plays, it, it) }
            val caption = listOfNotNull(topTrackArtist?.takeIf { it.isNotBlank() }, plays).joinToString(" · ").ifBlank { null }
            ArtTile(
                imageUrl = topTrackImage,
                overline = repeatLabel,
                title = topTrackName,
                caption = caption,
                onClick = onTrackClick,
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .semantics(mergeDescendants = true) { contentDescription = "$repeatLabel: $topTrackName" },
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
    }
}
