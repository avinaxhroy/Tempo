package me.avinas.tempo.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.ProgressRing
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.design.CardHeading
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.StatTile
import me.avinas.tempo.ui.design.TempoCard
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.LevelAvatar
import me.avinas.tempo.ui.design.Masthead
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.PillBarAction
import me.avinas.tempo.ui.design.PillBarTitle
import me.avinas.tempo.ui.design.StickyPillBar
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.ProgressLine
import me.avinas.tempo.ui.design.SkeletonBox
import me.avinas.tempo.ui.design.SkeletonLine
import me.avinas.tempo.ui.design.StreakCalendar
import me.avinas.tempo.ui.design.TempoChip
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.TextTabs
import me.avinas.tempo.ui.design.formatCount
import me.avinas.tempo.ui.design.formatHours
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.theme.Tempo
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class YouTab { Quests, Trophies }

/**
 * You (DESIGN.md §7.3): the user's photo as atmosphere behind a centred identity, a level card,
 * one summary card (streaks, badges, listening, and the month's streak calendar), then a
 * Quests | Trophies toggle.
 */
@Composable
fun YouContent(
    state: ProfileUiState,
    hideStreaks: Boolean,
    contentBottomPadding: Dp,
    onBack: (() -> Unit)?,
    onShare: () -> Unit,
    onSettings: () -> Unit,
    onEditProfile: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onCategorySelected: (String?) -> Unit,
    onStatusSelected: (BadgeStatusFilter) -> Unit,
    onBadgeClick: (Badge) -> Unit,
    onChallengeClick: (DailyChallenge) -> Unit = {},
    modifier: Modifier = Modifier,
    initialTab: YouTab = YouTab.Quests,
    listState: LazyListState = rememberLazyListState(),
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    val gamified = state.gamificationEnabled
    val showStreaks = gamified && !hideStreaks
    val level = state.userLevel
    val locale = me.avinas.tempo.ui.design.currentLocale()
    var tab by androidx.compose.runtime.saveable.rememberSaveable(initialTab) { androidx.compose.runtime.mutableStateOf(initialTab) }
    val backdropState = rememberFrostedBackdropState()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().frostedBackdropSource(backdropState)) {
            me.avinas.tempo.ui.design.ProfileAtmosphere(state.profileImagePath)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(bottom = contentBottomPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "identity") {
                    val since = state.listeningSince?.let { formatMonthYear(it, locale) }
                    Column(Modifier.readingColumn(margin), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).offset(x = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (onBack != null) PillBarAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), { 0f }, onBack, Modifier.offset(x = (-24).dp))
                            Spacer(Modifier.weight(1f))
                            if (gamified) PillBarAction(Icons.Rounded.Share, stringResource(R.string.ln_you_share), { 0f }, onShare)
                            PillBarAction(Icons.Rounded.Settings, stringResource(R.string.ln_you_settings), { 0f }, onSettings)
                        }
                        LevelAvatar(
                            imagePath = state.profileImagePath,
                            name = state.userName,
                            size = 104.dp,
                            progress = if (gamified) level.levelProgress else null,
                            onClick = onEditProfile,
                            onClickLabel = stringResource(R.string.ln_you_edit),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(state.userName, style = TempoType.headline, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                        val phrase = if (gamified) state.userTitle.lowercase(locale) else since?.let { stringResource(R.string.ln_you_since, it) }
                        if (phrase != null) Text(phrase, style = TempoType.phrase, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (!state.error.isNullOrBlank()) {
                    item(key = "error") {
                        Notice(
                            text = state.error,
                            icon = Icons.Rounded.ErrorOutline,
                            tone = NoticeTone.Negative,
                            actionLabel = stringResource(R.string.home_retry),
                            onAction = onRetry,
                            onDismiss = onDismissError,
                            modifier = Modifier.readingColumn(margin).padding(top = 16.dp),
                        )
                    }
                }

                if (state.isLoading) {
                    item(key = "skeleton") { YouSkeleton(Modifier.readingColumn(margin).padding(top = 24.dp)) }
                    return@LazyColumn
                }

                if (gamified) {
                    item(key = "level") {
                        val toNext = (level.xpForNextLevel - level.totalXp).coerceAtLeast(0)
                        HeroCard(Modifier.readingColumn(margin).padding(top = 24.dp), contentPadding = PaddingValues(18.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(stringResource(R.string.ln_you_level, level.currentLevel), style = TempoType.ledgerValue, color = c.textPrimary, modifier = Modifier.weight(1f))
                                Text("${(level.levelProgress * 100).toInt()}%", style = TempoType.bodyStrongNum, color = c.textSecondary)
                            }
                            Spacer(Modifier.height(10.dp))
                            ProgressLine(level.levelProgress, thickness = 8.dp)
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.ln_you_xp_total, formatCount(level.totalXp)), style = TempoType.captionNum, color = c.textTertiary, modifier = Modifier.weight(1f))
                                Text(stringResource(R.string.ln_you_xp_to_next, formatCount(toNext), level.currentLevel + 1), style = TempoType.captionNum, color = c.textTertiary)
                            }
                        }
                    }
                }

                item(key = "summary") {
                    val allTime = state.allTimeListeningMs?.let(::formatHours) ?: "—"
                    val cells = buildList {
                        if (showStreaks) {
                            add(Triple(pluralStringResource(R.plurals.ln_days, level.currentStreak, level.currentStreak), stringResource(R.string.ln_you_current_streak), Icons.Rounded.Whatshot))
                            add(Triple(pluralStringResource(R.plurals.ln_days, level.longestStreak, level.longestStreak), stringResource(R.string.ln_you_best_streak), Icons.Rounded.EmojiEvents))
                        }
                        if (gamified) add(Triple("${state.earnedCount} / ${state.totalCount}", stringResource(R.string.ln_you_badges), Icons.Rounded.MilitaryTech))
                        add(Triple(allTime, stringResource(R.string.ln_you_all_time), Icons.Rounded.Headphones))
                        if (!gamified) {
                            state.allTimeArtists?.let { add(Triple(formatCount(it), stringResource(R.string.ln_you_artists), Icons.Rounded.Person)) }
                            state.allTimeTracks?.let { add(Triple(formatCount(it), stringResource(R.string.ln_you_tracks), Icons.Rounded.MusicNote)) }
                        }
                    }
                    TempoCard(Modifier.readingColumn(margin).padding(top = 12.dp), contentPadding = PaddingValues(0.dp)) {
                        cells.chunked(2).forEachIndexed { r, row ->
                            if (r > 0) me.avinas.tempo.ui.design.HairlineDivider(Modifier.padding(horizontal = 18.dp))
                            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                                row.forEachIndexed { i, (v, l, icon) ->
                                    if (i > 0) Box(Modifier.padding(vertical = 14.dp).width(1.dp).fillMaxHeight().background(c.hairline))
                                    Row(Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 16.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                                        me.avinas.tempo.ui.design.IconChip(icon)
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(v, style = TempoType.bodyStrongNum.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = c.textPrimary, maxLines = 1)
                                            Text(l, style = TempoType.caption, color = c.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        if (showStreaks) {
                            val today = LocalDate.now()
                            val month = YearMonth.from(today)
                            val weekdays = remember(locale) { java.time.DayOfWeek.entries.map { it.getDisplayName(TextStyle.NARROW, locale) } }
                            Column(Modifier.fillMaxWidth().background(c.surface2.copy(alpha = 0.5f)).padding(horizontal = 18.dp, vertical = 16.dp)) {
                                CardHeading(
                                    stringResource(R.string.ln_section_streak),
                                    trailing = month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) },
                                )
                                StreakCalendar(month = month, activeDays = state.monthActiveDays, today = today, weekdayLabels = weekdays)
                                if (state.streakAtRisk && state.streakTimeRemaining.isNotBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.warning.copy(alpha = 0.12f)).padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.Whatshot, null, tint = c.warning, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(stringResource(R.string.ln_you_streak_risk, state.streakTimeRemaining), style = TempoType.body, color = c.textPrimary)
                                    }
                                }
                            }
                        }
                    }
                }

                if (!gamified) return@LazyColumn

                item(key = "toggle") {
                    SegmentedToggle(
                        options = YouTab.entries,
                        selected = tab,
                        label = { stringResource(if (it == YouTab.Quests) R.string.ln_tab_quests else R.string.ln_tab_trophies) },
                        onSelect = { tab = it },
                        modifier = Modifier.readingColumn(margin).padding(top = 24.dp),
                    )
                }

                if (tab == YouTab.Quests) {
                    item(key = "quests") {
                        QuestsCard(
                            state = state,
                            onChallengeClick = onChallengeClick,
                            modifier = Modifier.readingColumn(margin).padding(top = 16.dp),
                        )
                    }
                } else {
                    trophies(state, margin, onCategorySelected, onStatusSelected, onBadgeClick)
                }

                state.listeningSince?.let { since ->
                    item(key = "footer") {
                        Text(
                            stringResource(R.string.ln_you_since, formatMonthYear(since, locale)),
                            style = TempoType.phrase.copy(fontSize = 20.sp),
                            color = c.textTertiary,
                            modifier = Modifier.readingColumn(margin).padding(top = 28.dp),
                        )
                    }
                }
            }
        }

        val collapseStartPx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
        val collapseRangePx = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
        val collapseState = remember(listState, collapseStartPx, collapseRangePx) {
            androidx.compose.runtime.derivedStateOf {
                if (listState.firstVisibleItemIndex > 0) 1f
                else ((listState.firstVisibleItemScrollOffset - collapseStartPx) / collapseRangePx).coerceIn(0f, 1f)
            }
        }
        val collapseProgress: () -> Float = { collapseState.value }
        val showPill by remember(collapseState) { androidx.compose.runtime.derivedStateOf { collapseState.value > 0f } }
        if (showPill) {
            androidx.compose.runtime.CompositionLocalProvider(LocalFrostedBackdrop provides backdropState) {
            StickyPillBar(
                collapseProgressProvider = collapseProgress,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = TempoSpace.contentMaxWidth + 16.dp),
            ) {
                if (onBack != null) PillBarAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), collapseProgress, onBack)
                PillBarTitle(
                    title = state.userName,
                    collapseProgressProvider = collapseProgress,
                    leading = { me.avinas.tempo.ui.design.Artwork(state.profileImagePath, 28.dp, circle = true, fallbackText = state.userName) },
                    centered = onBack == null,
                )
                if (gamified) PillBarAction(Icons.Rounded.Share, stringResource(R.string.ln_you_share), collapseProgress, onShare)
                PillBarAction(Icons.Rounded.Settings, stringResource(R.string.ln_you_settings), collapseProgress, onSettings)
            }
            }
        }
    }
}

/** Today's quests: a header with total XP progress, then one row per quest with a ring and an XP pill. */
@Composable
private fun QuestsCard(
    state: ProfileUiState,
    onChallengeClick: (DailyChallenge) -> Unit,
    modifier: Modifier,
) {
    val c = Tempo.colors
    val done = state.challenges.filter { it.isCompleted }.sumOf { it.xpReward }
    val total = state.challengeXpTotal.coerceAtLeast(1)
    TempoCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ln_section_quests).uppercase(), style = TempoType.section, color = c.textTertiary)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$done", style = TempoType.ledgerValue, color = c.textPrimary)
                    Text(" / ${state.challengeXpTotal} XP", style = TempoType.captionNum, color = c.textTertiary, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            if (state.challenges.isNotEmpty()) Pill(stringResource(R.string.ln_you_quests_resets, resetIn(state.streakZoneId)))
        }
        if (state.challenges.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            InlineMessage(icon = Icons.Rounded.CheckCircle, text = stringResource(R.string.ln_you_no_quests))
            return@TempoCard
        }
        Spacer(Modifier.height(12.dp))
        ProgressLine(done.toFloat() / total, thickness = 6.dp)
        Spacer(Modifier.height(8.dp))
        state.challenges.forEach { QuestRow(it, onClick = { onChallengeClick(it) }) }
    }
}

/** One quest: progress ring around its icon, title, difficulty and count, XP pill. */
@Composable
private fun QuestRow(
    challenge: DailyChallenge,
    onClick: () -> Unit,
) {
    val c = Tempo.colors
    val done = challenge.isCompleted
    val difficulty = when (challenge.difficulty) {
        "EASY" -> stringResource(R.string.ln_difficulty_easy)
        "MEDIUM" -> stringResource(R.string.ln_difficulty_medium)
        "HARD" -> stringResource(R.string.ln_difficulty_hard)
        else -> challenge.difficulty.lowercase().replaceFirstChar { it.titlecase() }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(TempoShapes.sm)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProgressRing(if (done) 1f else challenge.progressFraction, color = if (done) c.positive else c.accent) {
            if (done) {
                Icon(Icons.Rounded.Check, null, tint = c.positive, modifier = Modifier.size(20.dp))
            } else {
                Icon(painterResource(getChallengeIcon(challenge)), null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(challenge.title.withoutLeadingEmoji(), style = TempoType.bodyStrong, color = if (done) c.textSecondary else c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (done) stringResource(R.string.profile_quest_completed) else stringResource(R.string.ln_you_quest_progress, difficulty, challenge.currentProgress, challenge.targetValue),
                style = TempoType.caption,
                color = c.textTertiary,
            )
        }
        Spacer(Modifier.width(10.dp))
        Pill(
            "+${challenge.xpReward} XP",
            color = if (done) c.positive else c.accent,
            background = if (done) c.positive.copy(alpha = 0.12f) else c.accentContainer,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = c.textTertiary,
            modifier = Modifier.size(16.dp),
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.trophies(
    state: ProfileUiState,
    margin: Dp,
    onCategorySelected: (String?) -> Unit,
    onStatusSelected: (BadgeStatusFilter) -> Unit,
    onBadgeClick: (Badge) -> Unit,
) {
    val next = state.almostUnlockedBadges.firstOrNull { !it.isMaxed && it.progressFraction < 1f && !it.isEarned }
        ?: state.almostUnlockedBadges.firstOrNull { !it.isMaxed && it.progressFraction < 1f }
    if (next != null) {
        item(key = "next") {
            val c = Tempo.colors
            HeroCard(Modifier.readingColumn(margin).padding(top = 16.dp), glow = getUniqueBadgeColor(next.badgeId), contentPadding = PaddingValues(18.dp)) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onBadgeClick(next) }, verticalAlignment = Alignment.CenterVertically) {
                    BadgeEmblem(next, getUniqueBadgeColor(next.badgeId), Modifier.size(64.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ln_you_next_badge).uppercase(), style = TempoType.section, color = c.textTertiary)
                        Spacer(Modifier.height(4.dp))
                        Text(next.name, style = TempoType.title, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(next.description, style = TempoType.caption, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProgressLine(next.progressFraction, Modifier.weight(1f), thickness = 6.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("${next.progress} / ${next.maxProgress}", style = TempoType.captionNum, color = c.textSecondary)
                        }
                    }
                }
            }
        }
    }
    item(key = "filters") {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val earned = state.allBadges.count { it.isEarned }
            val inProgress = state.allBadges.count { !it.isEarned && it.progress > 0 }
            me.avinas.tempo.ui.design.TextTabs(
                options = BadgeStatusFilter.entries,
                selected = state.badgeStatusFilter,
                label = {
                    when (it) {
                        BadgeStatusFilter.ALL -> "${stringResource(R.string.ln_filter_all)} ${state.allBadges.size}"
                        BadgeStatusFilter.EARNED -> "${stringResource(R.string.ln_filter_earned)} $earned"
                        BadgeStatusFilter.IN_PROGRESS -> "${stringResource(R.string.ln_filter_in_progress)} $inProgress"
                    }
                },
                onSelect = onStatusSelected,
                modifier = Modifier.readingColumn(margin),
            )
            Spacer(Modifier.height(12.dp))
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { TempoChip(stringResource(R.string.ln_filter_all), state.selectedCategory == null, { onCategorySelected(null) }) }
                items(state.categories) { cat -> TempoChip(localizedCategoryLabel(cat), state.selectedCategory == cat, { onCategorySelected(cat) }) }
            }
        }
    }
    val groups = state.filteredBadges.groupBy { it.category }
    val ordered = ProfileUiState.sortCategories(groups.keys.toList())
    ordered.forEach { cat ->
        val badges = groups[cat].orEmpty()
        item(key = "cat_$cat") {
            Column(Modifier.readingColumn(margin).padding(top = 20.dp)) {
                CardHeading(localizedCategoryLabel(cat), trailing = "${badges.count { it.isEarned }} / ${badges.size}", modifier = Modifier.padding(horizontal = 2.dp))
                BadgeGrid(badges, 3, onBadgeClick)
            }
        }
    }
    if (ordered.isEmpty()) {
        item(key = "empty") {
            Text(stringResource(R.string.ln_you_no_trophies), style = TempoType.body, color = Tempo.colors.textSecondary, modifier = Modifier.readingColumn(margin).padding(top = 16.dp))
        }
    }
}

/** Badge tiles: emblem, name, and stars when earned or a progress bar when not. */
@Composable
fun BadgeGrid(badges: List<Badge>, columns: Int, onBadgeClick: (Badge) -> Unit, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        badges.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { badge ->
                    val locked = !badge.isEarned
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(me.avinas.tempo.ui.design.CardShapes.tile)
                            .background(if (locked) c.surface1.copy(alpha = 0.6f) else c.surface1)
                            .border(1.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = if (locked) 0.03f else 0.08f), androidx.compose.ui.graphics.Color.Transparent)), me.avinas.tempo.ui.design.CardShapes.tile)
                            .clickable(role = Role.Button) { onBadgeClick(badge) }
                            .padding(horizontal = 8.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BadgeEmblem(badge, getUniqueBadgeColor(badge.badgeId), Modifier.size(56.dp).then(if (locked) Modifier.graphicsLayer { alpha = 0.35f } else Modifier))
                        Spacer(Modifier.height(10.dp))
                        Text(badge.name, style = TempoType.caption.copy(fontWeight = FontWeight.SemiBold), color = if (locked) c.textTertiary else c.textPrimary, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f).heightIn(min = 8.dp))
                        if (locked) {
                            ProgressLine(badge.progressFraction, Modifier.padding(horizontal = 10.dp), thickness = 4.dp)
                        } else {
                            Text(
                                "★".repeat(badge.stars.coerceIn(0, 5)) + "☆".repeat((5 - badge.stars).coerceIn(0, 5)),
                                style = TempoType.caption.copy(letterSpacing = 1.sp),
                                color = c.accent,
                                maxLines = 1,
                            )
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun YouSkeleton(modifier: Modifier) {
    Column(modifier) {
        SkeletonLine(0.3f, 24.dp)
        Spacer(Modifier.height(12.dp))
        SkeletonLine(1f, 4.dp)
        Spacer(Modifier.height(28.dp))
        repeat(2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SkeletonBox(Modifier.weight(1f).height(44.dp))
                SkeletonBox(Modifier.weight(1f).height(44.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
        Spacer(Modifier.height(24.dp))
        SkeletonBox(Modifier.fillMaxWidth().height(220.dp), TempoShapes.md)
    }
}

private fun formatMonthYear(epochMs: Long, locale: Locale): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))

/** "12h 15m" until local midnight in the streak's zone. */
private fun resetIn(zoneId: String): String {
    val zone = runCatching { ZoneId.of(zoneId) }.getOrDefault(ZoneId.systemDefault())
    val now = ZonedDateTime.now(zone)
    val minutes = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(zone)).toMinutes().coerceAtLeast(1)
    return me.avinas.tempo.ui.design.formatDuration(minutes * 60_000)
}
