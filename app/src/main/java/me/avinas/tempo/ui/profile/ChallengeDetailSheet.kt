package me.avinas.tempo.ui.profile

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.repository.ChallengeInspection
import me.avinas.tempo.data.repository.ChallengeTrackPreview
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.ProgressLine
import me.avinas.tempo.ui.design.ProgressRing
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.TextLink
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.premiumClickable

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChallengeDetailSheet(
    challenge: DailyChallenge,
    inspection: ChallengeInspection?,
    isLoading: Boolean,
    showQuickTagView: Boolean,
    quickTagQuery: String,
    quickTagSearchResults: List<ChallengeTrackPreview>,
    isSearchingQuickTag: Boolean,
    updatingTagTrackIds: Set<Long>,
    onToggleQuickTagView: (Boolean) -> Unit,
    onQuickTagQueryChange: (String) -> Unit,
    onToggleTrackGenre: (trackId: Long, genre: String, currentlyHasGenre: Boolean) -> Unit,
    onNavigateToSong: (Long) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tempo.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val done = challenge.isCompleted
    val targetGenre = inspection?.targetGenre
    val difficultyLabel = when (challenge.difficulty) {
        "EASY" -> stringResource(R.string.ln_difficulty_easy)
        "MEDIUM" -> stringResource(R.string.ln_difficulty_medium)
        "HARD" -> stringResource(R.string.ln_difficulty_hard)
        else -> challenge.difficulty.lowercase().replaceFirstChar { it.titlecase() }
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
                .heightIn(min = 320.dp, max = 660.dp)
                .padding(horizontal = 20.dp),
        ) {
            if (showQuickTagView && targetGenre != null) {
                QuickTagChallengeBody(
                    targetGenre = targetGenre,
                    query = quickTagQuery,
                    todayTracks = inspection.todayPlayedForTagging,
                    searchResults = quickTagSearchResults,
                    isSearching = isSearchingQuickTag,
                    updatingTrackIds = updatingTagTrackIds,
                    onQueryChange = onQuickTagQueryChange,
                    onToggleTrack = { track ->
                        onToggleTrackGenre(track.trackId, targetGenre, track.matchesTargetGenre)
                    },
                    onBack = { onToggleQuickTagView(false) },
                )
                return@ModalBottomSheet
            }

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgressRing(
                    progress = if (done) 1f else challenge.progressFraction,
                    color = if (done) c.positive else c.accent,
                ) {
                    if (done) {
                        Icon(Icons.Rounded.Check, null, tint = c.positive, modifier = Modifier.size(20.dp))
                    } else {
                        Icon(
                            painterResource(getChallengeIcon(challenge)),
                            null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = challenge.title.withoutLeadingEmoji(),
                        style = TempoType.title,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (done) {
                            stringResource(R.string.profile_quest_completed)
                        } else {
                            stringResource(
                                R.string.ln_you_quest_progress,
                                difficultyLabel,
                                challenge.currentProgress,
                                challenge.targetValue,
                            )
                        },
                        style = TempoType.caption,
                        color = c.textTertiary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Pill(
                    text = "+${challenge.xpReward} XP",
                    color = if (done) c.positive else c.accent,
                    background = if (done) c.positive.copy(alpha = 0.12f) else c.accentContainer,
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = challenge.description,
                style = TempoType.body,
                color = c.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            ProgressLine(
                progress = if (done) 1f else challenge.progressFraction,
                thickness = 6.dp,
                color = if (done) c.positive else c.accent,
            )
            Spacer(Modifier.height(14.dp))

            if (isLoading && inspection == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "how_it_counts") {
                        if (inspection != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(TempoShapes.md)
                                    .background(c.surface2)
                                    .padding(14.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ln_quest_how_it_counts).uppercase(),
                                    style = TempoType.section,
                                    color = c.textTertiary,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = ruleExplanation(inspection),
                                    style = TempoType.caption,
                                    color = c.textSecondary,
                                )
                            }
                        }
                    }

                    if (targetGenre != null) {
                        item(key = "quick_tag_cta") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(TempoShapes.md)
                                    .background(c.accentContainer)
                                    .border(1.dp, c.accent.copy(alpha = 0.35f), TempoShapes.md)
                                    .premiumClickable(
                                        role = Role.Button,
                                        onClick = { onToggleQuickTagView(true) },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Label,
                                    contentDescription = null,
                                    tint = c.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.ln_quest_tag_cta, targetGenre),
                                    style = TempoType.bodyStrong,
                                    color = c.accent,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    val daypartIndices = inspection?.todayDaypartIndices.orEmpty()
                    val tagChips = inspection?.todayTagChips.orEmpty()
                    if (tagChips.isNotEmpty() || daypartIndices.isNotEmpty()) {
                        item(key = "today_chips") {
                            val daypartChips = daypartIndices.map { idx ->
                                when (idx) {
                                    0 -> stringResource(R.string.ln_daypart_morning)
                                    1 -> stringResource(R.string.ln_daypart_afternoon)
                                    2 -> stringResource(R.string.ln_daypart_evening)
                                    else -> stringResource(R.string.ln_daypart_night)
                                }
                            }
                            val allChips = tagChips + daypartChips
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = stringResource(R.string.ln_quest_counted_today).uppercase(),
                                    style = TempoType.section,
                                    color = c.textTertiary,
                                )
                                Spacer(Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    allChips.take(24).forEach { chip ->
                                        Pill(
                                            text = chip,
                                            color = c.textPrimary,
                                            background = c.surface2,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val countedToday = inspection?.countedTodayTracks.orEmpty()
                    item(key = "counted_today_header") {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.ln_quest_counted_today).uppercase(),
                            style = TempoType.section,
                            color = c.textTertiary,
                        )
                    }
                    if (countedToday.isEmpty()) {
                        item(key = "counted_today_empty") {
                            Text(
                                text = stringResource(R.string.ln_quest_nothing_today),
                                style = TempoType.caption,
                                color = c.textTertiary,
                            )
                        }
                    } else {
                        items(
                            items = countedToday,
                            key = { "today_${it.trackId}" },
                        ) { track ->
                            ChallengeTrackPreviewRow(
                                track = track,
                                countText = stringResource(R.string.ln_quest_plays_today, track.playCount),
                                showTags = inspection?.supportsGenreTagging == true || inspection?.typeKey == "variety_decades",
                                onClick = {
                                    onDismiss()
                                    onNavigateToSong(track.trackId)
                                },
                            )
                        }
                    }

                    val historyExamples = inspection?.historyExampleTracks.orEmpty()
                    if (historyExamples.isNotEmpty()) {
                        item(key = "history_examples_header") {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.ln_quest_history_examples).uppercase(),
                                style = TempoType.section,
                                color = c.textTertiary,
                            )
                        }
                        items(
                            items = historyExamples,
                            key = { "hist_${it.trackId}" },
                        ) { track ->
                            ChallengeTrackPreviewRow(
                                track = track,
                                countText = stringResource(R.string.ln_quest_plays_history, track.playCount),
                                showTags = true,
                                onClick = {
                                    onDismiss()
                                    onNavigateToSong(track.trackId)
                                },
                            )
                        }
                    }

                    val targetArtist = inspection?.targetArtist
                    if (!targetArtist.isNullOrBlank()) {
                        item(key = "artist_link") {
                            TextLink(
                                text = stringResource(R.string.ln_quest_view_artist, targetArtist),
                                onClick = {
                                    onDismiss()
                                    onNavigateToArtist(targetArtist)
                                },
                                color = c.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTagChallengeBody(
    targetGenre: String,
    query: String,
    todayTracks: List<ChallengeTrackPreview>,
    searchResults: List<ChallengeTrackPreview>,
    isSearching: Boolean,
    updatingTrackIds: Set<Long>,
    onQueryChange: (String) -> Unit,
    onToggleTrack: (ChallengeTrackPreview) -> Unit,
    onBack: () -> Unit,
) {
    val c = Tempo.colors
    val showingSearch = query.trim().isNotEmpty()
    val rows = if (showingSearch) searchResults else todayTracks

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                tint = c.textPrimary,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.ln_quest_tag_title, targetGenre),
            style = TempoType.title,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = onBack) {
            Text(stringResource(R.string.ln_quest_tag_done), color = c.accent)
        }
    }

    Spacer(Modifier.height(10.dp))

    NeoSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = stringResource(R.string.ln_quest_tag_search_hint),
    )

    Spacer(Modifier.height(12.dp))

    when {
        isSearching -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp)
            }
        }
        rows.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (showingSearch) {
                        stringResource(R.string.ln_artist_songs_empty_search)
                    } else {
                        stringResource(R.string.ln_quest_nothing_today)
                    },
                    style = TempoType.body,
                    color = c.textTertiary,
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!showingSearch) {
                    item(key = "today_header") {
                        Text(
                            text = stringResource(R.string.ln_quest_tag_today_header).uppercase(),
                            style = TempoType.section,
                            color = c.textTertiary,
                        )
                    }
                }
                items(
                    items = rows,
                    key = { "tag_${it.trackId}" },
                ) { track ->
                    val isUpdating = track.trackId in updatingTrackIds
                    QuickTagTrackRow(
                        track = track,
                        targetGenre = targetGenre,
                        isUpdating = isUpdating,
                        onToggle = { onToggleTrack(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickTagTrackRow(
    track: ChallengeTrackPreview,
    targetGenre: String,
    isUpdating: Boolean,
    onToggle: () -> Unit,
) {
    val c = Tempo.colors
    val hasGenre = track.matchesTargetGenre
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TempoShapes.md)
            .background(c.surface2)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtThumb(track.albumArtUrl)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = TempoType.bodyStrong,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(track.artist)
                    if (track.tags.isNotEmpty()) {
                        append(" · ")
                        append(track.tags.take(3).joinToString(", "))
                    }
                },
                style = TempoType.caption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (hasGenre) c.positive.copy(alpha = 0.14f) else c.accentContainer)
                .border(
                    0.8.dp,
                    if (hasGenre) c.positive.copy(alpha = 0.45f) else c.accent.copy(alpha = 0.35f),
                    CircleShape,
                )
                .clickable(enabled = !isUpdating, role = Role.Button, onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isUpdating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = if (hasGenre) c.positive else c.accent,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    text = if (hasGenre) {
                        stringResource(R.string.ln_quest_tag_added, targetGenre)
                    } else {
                        stringResource(R.string.ln_quest_tag_add, targetGenre)
                    },
                    style = TempoType.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (hasGenre) c.positive else c.accent,
                )
            }
        }
    }
}

@Composable
private fun ChallengeTrackPreviewRow(
    track: ChallengeTrackPreview,
    countText: String,
    showTags: Boolean,
    onClick: () -> Unit,
) {
    val c = Tempo.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TempoShapes.md)
            .background(c.surface2.copy(alpha = 0.7f))
            .premiumClickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtThumb(track.albumArtUrl)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = TempoType.bodyStrong,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildString {
                append(track.artist)
                if (showTags) {
                    val extras = buildList {
                        track.releaseYear?.let { add(it.toString()) }
                        addAll(track.tags.take(3))
                    }
                    if (extras.isNotEmpty()) {
                        append(" · ")
                        append(extras.joinToString(", "))
                    }
                }
            }
            Text(
                text = subtitle,
                style = TempoType.caption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = countText,
            style = TempoType.captionNum,
            color = c.textSecondary,
        )
    }
}

@Composable
private fun TrackArtThumb(albumArtUrl: String?) {
    val c = Tempo.colors
    val fixed = albumArtUrl?.takeIf { it.isNotBlank() }?.let { MusicBrainzEnrichmentService.fixHttpUrl(it) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(c.surface3),
        contentAlignment = Alignment.Center,
    ) {
        if (fixed != null) {
            CachedAsyncImage(
                imageUrl = fixed,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp),
                targetSizeDp = 40,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ruleExplanation(inspection: ChallengeInspection): String =
    when (inspection.typeKey) {
        "explore_genre" ->
            stringResource(
                R.string.ln_quest_rule_explore_genre,
                inspection.targetGenre ?: "",
            )
        "variety_genres" -> stringResource(R.string.ln_quest_rule_variety_genres)
        "discovery_genres" -> stringResource(R.string.ln_quest_rule_discovery_genres)
        "explore_artist", "explore_throwback" ->
            stringResource(
                R.string.ln_quest_rule_explore_artist,
                inspection.targetArtist ?: "",
            )
        "explore_album" ->
            stringResource(
                R.string.ln_quest_rule_explore_album,
                inspection.targetAlbum ?: "",
            )
        "discovery_vault" -> stringResource(R.string.ln_quest_rule_discovery_vault)
        "variety_decades" -> stringResource(R.string.ln_quest_rule_variety_decades)
        "focus_full_plays", "focus_no_skip_streak" ->
            stringResource(R.string.ln_quest_rule_focus_full)
        "time_window" -> stringResource(R.string.ln_quest_rule_time_window)
        "time_dayparts" -> stringResource(R.string.ln_quest_rule_time_dayparts)
        else -> stringResource(R.string.ln_quest_rule_general)
    }
