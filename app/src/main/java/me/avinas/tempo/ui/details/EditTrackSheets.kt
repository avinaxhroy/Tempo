package me.avinas.tempo.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.repository.EditableArtistCredit
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.premiumClickable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditTrackArtistsSheet(
    trackTitle: String,
    draftArtists: List<EditableArtistCredit>,
    searchQuery: String,
    searchResults: List<Artist>,
    isSearching: Boolean,
    isSaving: Boolean,
    error: String?,
    onSearchQueryChange: (String) -> Unit,
    onAddExistingArtist: (Artist) -> Unit,
    onAddCustomArtist: (String) -> Unit,
    onRemoveArtist: (Int) -> Unit,
    onCycleArtistRole: (Int) -> Unit,
    onMoveArtistUp: (Int) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tempo.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val trimmedQuery = searchQuery.trim()
    val normalizedDraftNames = remember(draftArtists) {
        draftArtists.map { Artist.normalizeName(it.name) }.toSet()
    }
    val hasExactResultMatch = remember(trimmedQuery, searchResults, normalizedDraftNames) {
        if (trimmedQuery.length < 2) {
            true
        } else {
            val normalizedQuery = Artist.normalizeName(trimmedQuery)
            normalizedQuery in normalizedDraftNames ||
                searchResults.any { Artist.normalizeName(it.name) == normalizedQuery }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = sheetState,
        containerColor = c.surface1,
        contentColor = c.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(min = 340.dp, max = 660.dp)
                .padding(horizontal = 20.dp),
        ) {
            Text(
                text = trackTitle,
                style = TempoType.caption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.ln_edit_artists_title),
                style = TempoType.title,
                color = c.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.ln_edit_artists_subtitle),
                style = TempoType.caption,
                color = c.textSecondary,
            )

            Spacer(Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                itemsIndexed(
                    items = draftArtists,
                    key = { index, item -> "${item.artistId ?: -1L}_${item.name}_$index" },
                ) { index, credit ->
                    DraftArtistRow(
                        credit = credit,
                        canMoveUp = index > 0,
                        canRemove = draftArtists.size > 1,
                        enabled = !isSaving,
                        onCycleRole = { onCycleArtistRole(index) },
                        onMoveUp = { onMoveArtistUp(index) },
                        onRemove = { onRemoveArtist(index) },
                    )
                }

                item(key = "add_artist_header") {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ln_edit_artists_add_label),
                        style = TempoType.section,
                        color = c.textTertiary,
                    )
                    Spacer(Modifier.height(8.dp))
                    NeoSearchBar(
                        query = searchQuery,
                        onQueryChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.ln_edit_artists_search_hint),
                    )
                }

                if (isSearching) {
                    item(key = "artist_search_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = c.accent,
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                } else {
                    if (trimmedQuery.length >= 2 && !hasExactResultMatch) {
                        item(key = "add_custom_artist") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(TempoShapes.md)
                                    .background(c.accentContainer)
                                    .border(1.dp, c.accent.copy(alpha = 0.35f), TempoShapes.md)
                                    .clickable(
                                        enabled = !isSaving,
                                        role = Role.Button,
                                        onClick = { onAddCustomArtist(trimmedQuery) },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = c.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.ln_edit_artists_add_new, trimmedQuery),
                                    style = TempoType.bodyStrong,
                                    color = c.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    items(
                        items = searchResults,
                        key = { artist -> "search_${artist.id}" },
                    ) { artist ->
                        SearchArtistCandidateRow(
                            artist = artist,
                            enabled = !isSaving,
                            onClick = { onAddExistingArtist(artist) },
                        )
                    }
                }
            }

            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = error,
                    style = TempoType.caption,
                    color = c.negative,
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f),
                    shape = TempoShapes.md,
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
                Button(
                    onClick = onSave,
                    enabled = draftArtists.isNotEmpty() && !isSaving,
                    modifier = Modifier.weight(1f),
                    shape = TempoShapes.md,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.accent,
                        contentColor = c.onAccent,
                    ),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = c.onAccent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftArtistRow(
    credit: EditableArtistCredit,
    canMoveUp: Boolean,
    canRemove: Boolean,
    enabled: Boolean,
    onCycleRole: () -> Unit,
    onMoveUp: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = Tempo.colors
    val roleLabel = when (credit.role) {
        ArtistRole.FEATURED -> stringResource(R.string.ln_artist_role_featured)
        ArtistRole.REMIXER -> stringResource(R.string.ln_artist_role_remixer)
        else -> stringResource(R.string.ln_artist_role_main)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TempoShapes.md)
            .background(c.surface2)
            .border(0.8.dp, c.hairline, TempoShapes.md)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(c.surface3),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = credit.name.firstOrNull()?.uppercase() ?: "?",
                style = TempoType.bodyStrong,
                color = c.textPrimary,
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = credit.name,
                style = TempoType.bodyStrong,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onCycleRole),
            ) {
                Pill(
                    text = roleLabel,
                    color = c.accent,
                    background = c.accentContainer,
                )
            }
        }

        if (canMoveUp) {
            IconButton(
                onClick = onMoveUp,
                enabled = enabled,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = stringResource(R.string.ln_edit_artists_move_up),
                    tint = c.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        IconButton(
            onClick = onRemove,
            enabled = enabled && canRemove,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.ln_edit_artists_remove),
                tint = if (canRemove) c.textSecondary else c.textTertiary.copy(alpha = 0.35f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SearchArtistCandidateRow(
    artist: Artist,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Tempo.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TempoShapes.md)
            .background(c.surface2.copy(alpha = 0.65f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(c.surface3),
            contentAlignment = Alignment.Center,
        ) {
            val imageUrl = artist.imageUrl?.takeIf { it.isNotBlank() }
                ?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
            if (imageUrl != null) {
                CachedAsyncImage(
                    imageUrl = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(38.dp),
                    targetSizeDp = 38,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = c.textTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = TempoType.bodyStrong,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artist.genres.isNotEmpty()) {
                Text(
                    text = artist.genres.take(2).joinToString(", "),
                    style = TempoType.caption,
                    color = c.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = stringResource(R.string.ln_edit_artists_add_action),
            tint = c.accent,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EditTrackTagsSheet(
    trackTitle: String,
    currentTags: List<String>,
    suggestedTags: List<String>,
    isManualGenres: Boolean,
    isSaving: Boolean,
    error: String?,
    onSave: (List<String>) -> Unit,
    onResetToAutomatic: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tempo.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val workingTags = remember(currentTags) {
        mutableStateListOf<String>().apply { addAll(currentTags) }
    }
    var customInput by remember { mutableStateOf("") }

    fun addTag(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        if (workingTags.none { it.equals(trimmed, ignoreCase = true) }) {
            workingTags.add(trimmed)
        }
        customInput = ""
    }

    val remainingSuggestions = remember(suggestedTags, workingTags.toList()) {
        suggestedTags.filter { suggestion ->
            workingTags.none { it.equals(suggestion, ignoreCase = true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = sheetState,
        containerColor = c.surface1,
        contentColor = c.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trackTitle,
                        style = TempoType.caption,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.ln_edit_tags_title),
                        style = TempoType.title,
                        color = c.textPrimary,
                    )
                }
                if (isManualGenres) {
                    TextButton(
                        onClick = onResetToAutomatic,
                        enabled = !isSaving,
                    ) {
                        Text(
                            text = stringResource(R.string.ln_edit_tags_reset),
                            style = TempoType.caption,
                            color = c.textSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.ln_edit_tags_subtitle),
                style = TempoType.caption,
                color = c.textSecondary,
            )

            Spacer(Modifier.height(14.dp))

            if (workingTags.isEmpty()) {
                Text(
                    text = stringResource(R.string.ln_edit_tags_empty),
                    style = TempoType.caption,
                    color = c.textTertiary,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    workingTags.forEach { tag ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(c.accentContainer)
                                .border(0.8.dp, c.accent.copy(alpha = 0.35f), CircleShape)
                                .clickable(enabled = !isSaving, role = Role.Button) {
                                    workingTags.remove(tag)
                                }
                                .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tag,
                                style = TempoType.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = c.accent,
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.ln_edit_tags_remove),
                                tint = c.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = customInput,
                    onValueChange = { if (it.length <= 48) customInput = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.ln_edit_tags_input_hint),
                            style = TempoType.body,
                            color = c.textTertiary,
                        )
                    },
                    singleLine = true,
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addTag(customInput) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.hairline,
                        focusedTextColor = c.textPrimary,
                        unfocusedTextColor = c.textPrimary,
                        cursorColor = c.accent,
                    ),
                    shape = TempoShapes.md,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { addTag(customInput) },
                    enabled = customInput.trim().isNotEmpty() && !isSaving,
                    shape = TempoShapes.md,
                    modifier = Modifier.height(52.dp),
                ) {
                    Text(stringResource(R.string.ln_edit_tags_add_button))
                }
            }

            if (remainingSuggestions.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.ln_edit_tags_suggestions),
                    style = TempoType.section,
                    color = c.textTertiary,
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    remainingSuggestions.take(24).forEach { suggestion ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(c.surface2)
                                .border(0.8.dp, c.hairline, CircleShape)
                                .clickable(enabled = !isSaving, role = Role.Button) {
                                    addTag(suggestion)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = c.textSecondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = suggestion,
                                style = TempoType.caption,
                                color = c.textPrimary,
                            )
                        }
                    }
                }
            }

            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error,
                    style = TempoType.caption,
                    color = c.negative,
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f),
                    shape = TempoShapes.md,
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
                Button(
                    onClick = { onSave(workingTags.toList()) },
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f),
                    shape = TempoShapes.md,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.accent,
                        contentColor = c.onAccent,
                    ),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = c.onAccent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
}
