package me.avinas.tempo.ui.profile

/**
 * Profile screen displaying listener identity, level progress, listening rhythm,
 * daily quests, and earned trophy badges.
 */

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.local.entities.UserLevel
import me.avinas.tempo.data.stats.GamificationEngine
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.components.BadgeShareCard
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.CelebrationParticlesCanvas
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.LocalHideStreaks
import me.avinas.tempo.ui.components.MilestoneShareCard
import me.avinas.tempo.ui.components.share.ShareCardSheet
import me.avinas.tempo.ui.settings.ProfileEditDialog
import me.avinas.tempo.ui.theme.CaptionSmall
import me.avinas.tempo.ui.theme.DisplayFontFamily
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.HomeSuccessMuted
import me.avinas.tempo.ui.theme.HomeWarningMuted
import me.avinas.tempo.ui.theme.InsightBinge
import me.avinas.tempo.ui.theme.InsightDanceability
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoDarkSurface
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoInfo
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoPrimaryDim
import me.avinas.tempo.ui.theme.TempoSuccessDeep
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.getLevelTierAccent
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Widest the scrolling content ever gets — expanded widths (tablets, landscape,
// foldables) keep a readable measure instead of stretching cards edge to edge.
private val ProfileMaxContentWidth = 660.dp

// Calm solid studio-editorial surface & semantic palette (no glass, no neon)
private val StudioAccent = HomeAccentMuted
private val StudioSuccess = HomeSuccessMuted
private val StudioGold = HomeWarningMuted
private val StudioAlert = Color(0xFFD48A94)
private val NeutralPillSurface = Color(0xFF232929)
private val SolidCardSurface = TempoDarkSurfaceElevated
private val SolidCardBorder = Color(0xFF1F2525)
private val SolidInnerSurface = TempoDarkSurface
private val SolidTrackColor = Color(0xFF232929)
private val SolidIconBg = Color(0xFF1B2121)
private val SolidAlertSurface = Color(0xFF24191B)
private val SolidAlertBorder = Color(0xFF472C30)

@Composable
private fun SolidCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    backgroundColor: Color = SolidCardSurface,
    borderColor: Color? = SolidCardBorder,
    borderWidth: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(backgroundColor, shape)
                .then(
                    if (borderColor != null) {
                        Modifier.border(borderWidth, borderColor, shape)
                    } else {
                        Modifier
                    },
                ).padding(contentPadding),
    ) {
        content()
    }
}

@Composable
private fun SolidIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics {
                    role = Role.Button
                    if (contentDescription != null) {
                        this.contentDescription = contentDescription
                    }
                }.premiumClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SolidIconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

// ── Category & difficulty identity — data colormaps, not chrome tokens ──
internal fun getCategoryColor(category: String): Color =
    when (category) {
        "MILESTONE" -> TempoWarning
        "TIME" -> TempoInfo
        "STREAK" -> TempoError
        "DISCOVERY" -> TempoSuccessDeep
        "ENGAGEMENT" -> InsightDanceability
        "LEVEL" -> InsightBinge
        else -> Color.Gray
    }

internal fun getCategoryLabel(category: String): String =
    when (category) {
        "MILESTONE" -> "Milestones"
        "TIME" -> "Time"
        "STREAK" -> "Streaks"
        "DISCOVERY" -> "Discovery"
        "ENGAGEMENT" -> "Engagement"
        "LEVEL" -> "Levels"
        else -> category
    }

/**
 * Desaturate saturated badge hues toward warm studio neutral and lift dark shades so
 * foreground labels maintain >=4.5:1 contrast on Obsidian surfaces without neon glow.
 */
internal fun legibleBadgeAccent(color: Color): Color {
    val desaturated = lerp(color, Color(0xFFC8CECE), 0.42f)
    val lum = desaturated.luminance()
    if (lum >= 0.28f) return desaturated
    val factor = (((0.29f - lum) / 0.29f) * 0.55f + 0.24f).coerceIn(0.24f, 0.75f)
    return lerp(desaturated, Color(0xFFE0E5E5), factor)
}

private fun studioTierAccent(level: Int): Color =
    lerp(legibleBadgeAccent(getLevelTierAccent(level)), StudioAccent, 0.70f)

// Challenge titles generated before the custom icon set landed carry a leading emoji.
// Persisted rows survive until the next daily refresh, so drop it at render time rather
// than showing the emoji next to its replacement icon for the rest of the day.
private val LeadingEmoji = Regex("^[^\\p{L}\\p{N}]+")

private fun String.withoutLeadingEmoji(): String = replace(LeadingEmoji, "")

/**
 * Custom icon for a challenge, keyed on [DailyChallenge.challengeId] rather than category.
 */
private fun getChallengeIcon(challenge: DailyChallenge): Int {
    val id = challenge.challengeId
    return when {
        id.startsWith("volume_unique_tracks") -> R.drawable.ic_challenge_tracks
        id.startsWith("volume_songs") -> R.drawable.ic_challenge_songs
        id.startsWith("volume_mins") -> R.drawable.ic_challenge_minutes
        id.startsWith("focus_") -> R.drawable.ic_challenge_focus
        id.startsWith("variety_artists") -> R.drawable.ic_challenge_variety
        id.startsWith("variety_genres") -> R.drawable.ic_challenge_discovery_genres
        id.startsWith("variety_albums") || id.startsWith("explore_album") -> R.drawable.ic_challenge_album
        id.startsWith("variety_decades") || id.startsWith("discovery_vault") || id.startsWith("explore_throwback") -> R.drawable.ic_challenge_vault
        id.startsWith("discovery_tracks") -> R.drawable.ic_challenge_tracks
        id.startsWith("discovery_artists") -> R.drawable.ic_challenge_discovery_artists
        id.startsWith("discovery_genres") -> R.drawable.ic_challenge_discovery_genres
        id.startsWith("explore_artist") -> R.drawable.ic_challenge_explore_artist
        id.startsWith("explore_genre") -> R.drawable.ic_challenge_explore_genre
        id.startsWith("time_dayparts") || id.startsWith("time_night_owl") || id.startsWith("time_prime_time") -> R.drawable.ic_challenge_dayparts
        id.startsWith("time_early_bird") -> R.drawable.ic_challenge_early_bird
        else -> {
            when (challenge.category) {
                "TIME" -> R.drawable.ic_challenge_early_bird
                "FOCUS" -> R.drawable.ic_challenge_focus
                "VARIETY" -> R.drawable.ic_challenge_variety
                "DISCOVERY" -> R.drawable.ic_challenge_discovery_genres
                "EXPLORATION" -> R.drawable.ic_challenge_explore_artist
                else -> R.drawable.ic_challenge_songs
            }
        }
    }
}

private fun getDifficultyColor(difficulty: String): Color =
    when (difficulty) {
        "EASY" -> StudioSuccess
        "MEDIUM" -> StudioGold
        "HARD" -> StudioAlert
        else -> TextSecondary
    }

// ──────────────────────────────────────────────────────────────
// Section Header & Shared Metric Blocks
// ──────────────────────────────────────────────────────────────

@Composable
private fun ProfileSectionHeader(
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style =
                    MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFontFamily,
                        letterSpacing = (-0.3).sp,
                    ),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailing()
            }
        }
        Text(
            text = subtitle,
            style = CaptionSmall,
            color = TextSecondary,
        )
    }
}

@Composable
internal fun MastheadHeroMetric(
    label: String,
    value: String,
    suffix: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label.uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextTertiary,
            letterSpacing = 1.2.sp,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = value,
                style =
                    MaterialTheme.typography.displaySmall.copy(
                        fontFamily = DisplayFontFamily,
                        letterSpacing = (-1.2).sp,
                        fontFeatureSettings = "tnum",
                    ),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                lineHeight = 38.sp,
            )
            if (suffix.isNotBlank()) {
                Text(
                    text = suffix,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 5.dp),
                )
            }
        }
    }
}

@Composable
internal fun MastheadSecondaryStat(
    label: String,
    value: String,
    subtext: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
    subtextColor: Color = TextSecondary,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label.uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextTertiary,
            letterSpacing = 1.sp,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtext.isNotBlank()) {
            Text(
                text = subtext,
                style = CaptionSmall,
                color = subtextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Hairline Progress Track & Chips
// ──────────────────────────────────────────────────────────────

@Composable
private fun ProgressTrack(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = TempoPrimary,
    brush: Brush? = null,
    trackColor: Color = SolidTrackColor,
    height: Dp = 6.dp,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier =
            modifier
                .height(height)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f)
                }.clip(CircleShape)
                .background(trackColor)
                .drawBehind {
                    if (clamped > 0f) {
                        val fillWidth = size.width * clamped
                        val corner = CornerRadius(size.height / 2f, size.height / 2f)
                        if (brush != null) {
                            drawRoundRect(
                                brush = brush,
                                size = Size(fillWidth, size.height),
                                cornerRadius = corner,
                            )
                        } else {
                            drawRoundRect(
                                color = color,
                                size = Size(fillWidth, size.height),
                                cornerRadius = corner,
                            )
                        }
                    }
                },
    )
}

@Composable
private fun XpChip(
    earnedXp: Int,
    totalXp: Int,
) {
    val allDone = totalXp > 0 && earnedXp >= totalXp
    val label =
        when {
            allDone -> "All +$totalXp XP"
            earnedXp > 0 -> "$earnedXp / $totalXp XP"
            else -> "+$totalXp XP"
        }
    val pillColor = if (allDone) StudioSuccess else StudioGold
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(pillColor)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = if (allDone) Icons.Rounded.CheckCircle else Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = TextOnAccent,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = TextOnAccent,
            letterSpacing = 0.4.sp,
        )
    }
}

@Composable
private fun StarsChip(
    total: Int,
    max: Int,
) {
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(StudioGold)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = TextOnAccent,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = "$total / $max",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = TextOnAccent,
            letterSpacing = 0.4.sp,
        )
    }
}

/** Compact identity shown in the top bar once the hero identity scrolls out of view. */
@Composable
private fun CollapsingProfileTitle(
    visible: Boolean,
    userName: String,
    level: Int,
    title: String,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -10 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -10 },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = userName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Level $level · $title",
                style = MaterialTheme.typography.labelSmall,
                color = StudioAccent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Loading Skeleton State
// ──────────────────────────────────────────────────────────────

@Composable
internal fun SkeletonBlock(
    modifier: Modifier,
    cornerRadius: Dp,
    alpha: Float = 0.65f,
) {
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(cornerRadius))
            .background(SolidCardSurface)
            .border(1.dp, SolidCardBorder, RoundedCornerShape(cornerRadius)),
    )
}

@Composable
private fun ProfileLoadingSkeleton(
    compact: Boolean,
    hideStreaks: Boolean,
    contentModifier: Modifier,
    heroTopClearance: Dp,
) {
    val reducedMotion = rememberReducedMotion()
    val currentAlpha =
        if (reducedMotion) {
            0.65f
        } else {
            val pulse =
                rememberInfiniteTransition(label = "profileSkeleton").animateFloat(
                    initialValue = 0.40f,
                    targetValue = 0.85f,
                    animationSpec =
                        infiniteRepeatable(
                            tween(900, easing = FastOutSlowInEasing),
                            RepeatMode.Reverse,
                        ),
                    label = "profileSkeletonAlpha",
                )
            pulse.value
        }

    Column(
        modifier = contentModifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(modifier = Modifier.height(heroTopClearance))
        val avatarSize = if (compact) 84.dp else 94.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 16.dp),
        ) {
            SkeletonBlock(modifier = Modifier.size(avatarSize), cornerRadius = avatarSize / 2, alpha = currentAlpha)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SkeletonBlock(modifier = Modifier.fillMaxWidth(0.55f).height(22.dp), cornerRadius = 8.dp, alpha = currentAlpha)
                SkeletonBlock(modifier = Modifier.fillMaxWidth(0.45f).height(14.dp), cornerRadius = 7.dp, alpha = currentAlpha)
                SkeletonBlock(modifier = Modifier.fillMaxWidth().height(6.dp), cornerRadius = 3.dp, alpha = currentAlpha)
            }
        }
        SkeletonBlock(
            modifier = Modifier.fillMaxWidth().height(if (hideStreaks) 84.dp else 148.dp),
            cornerRadius = 22.dp,
            alpha = currentAlpha,
        )
        SkeletonBlock(modifier = Modifier.fillMaxWidth().height(48.dp), cornerRadius = 18.dp, alpha = currentAlpha)
        SkeletonBlock(modifier = Modifier.fillMaxWidth().height(120.dp), cornerRadius = 20.dp, alpha = currentAlpha)
        SkeletonBlock(modifier = Modifier.fillMaxWidth().height(120.dp), cornerRadius = 20.dp, alpha = currentAlpha)
    }
}

// ──────────────────────────────────────────────────────────────
// Main Profile Screen
// ──────────────────────────────────────────────────────────────

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val profileImageLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                viewModel.updateProfileImage(uri)
            }
        }

    ProfileScreenContent(
        uiState = uiState,
        onBack = onBack,
        onNavigateToSettings = onNavigateToSettings,
        onRefresh = { scope.launch { viewModel.refresh() } },
        onRetry = viewModel::retry,
        onDismissError = viewModel::clearError,
        onCategorySelected = viewModel::onCategorySelected,
        onBadgeStatusFilterSelected = viewModel::onBadgeStatusFilterSelected,
        onUpdateUserName = viewModel::updateUserName,
        onChangePhoto = { profileImageLauncher.launch("image/*") },
        onRemovePhoto = viewModel::removeProfileImage,
        onDismissLevelUp = viewModel::dismissLevelUpCelebration,
        onAcknowledgeBadges = viewModel::acknowledgeBadges,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileScreenContent(
    uiState: ProfileUiState,
    onBack: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onCategorySelected: (String?) -> Unit,
    onBadgeStatusFilterSelected: (BadgeStatusFilter) -> Unit,
    onUpdateUserName: (String) -> Unit,
    onChangePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onDismissLevelUp: () -> Unit,
    onAcknowledgeBadges: (List<String>) -> Unit,
    initialTab: Int = 0,
    initialSelectedBadge: Badge? = null,
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var selectedBadge by remember(initialSelectedBadge) { mutableStateOf(initialSelectedBadge) }
    var showBadgeDetails by remember(initialSelectedBadge) { mutableStateOf(initialSelectedBadge != null) }
    var shareBadgeTarget by remember { mutableStateOf<Badge?>(null) }
    var showMilestoneShare by remember { mutableStateOf(false) }
    var showProfileEditDialog by remember { mutableStateOf(false) }
    val listState =
        rememberLazyListState(
            initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
            initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        )
    val heroScrolledPast by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 72 }
    }
    val hideStreaks = LocalHideStreaks.current
    val reducedMotion = rememberReducedMotion()

    val tierAccent =
        remember(uiState.userLevel.currentLevel) {
            studioTierAccent(uiState.userLevel.currentLevel)
        }
    val topBarScrimAlpha by animateFloatAsState(
        targetValue = if (heroScrolledPast) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(180, easing = FastOutSlowInEasing),
        label = "profileTopBarScrim",
    )

    DeepOceanBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val compact = maxWidth < 380.dp
            val expanded = maxWidth >= 600.dp
            val sidePadding =
                when {
                    compact -> 16.dp
                    expanded -> 24.dp
                    else -> 20.dp
                }
            val contentModifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (expanded) Modifier.widthIn(max = ProfileMaxContentWidth) else Modifier)
                    .padding(horizontal = sidePadding)
            val badgeColumns =
                when {
                    maxWidth >= 840.dp -> 4
                    expanded -> 3
                    else -> 2
                }
            val tabs = listOf("Quests", "Badges")
            val heroTopClearance = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 58.dp

            Box(modifier = Modifier.fillMaxSize()) {
                // Ambient atmosphere layer linked to avatar/cover image if present
                if (!uiState.profileImagePath.isNullOrBlank()) {
                    ArtAtmosphereLayer(
                        artUrl = uiState.profileImagePath,
                        tint = StudioAccent,
                    )
                }

                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (uiState.isLoading) {
                        ProfileLoadingSkeleton(
                            compact = compact,
                            hideStreaks = hideStreaks,
                            contentModifier = contentModifier,
                            heroTopClearance = heroTopClearance,
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 132.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            item(key = "hero") {
                                Column(
                                    modifier = contentModifier,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Spacer(modifier = Modifier.height(heroTopClearance))
                                    HeroProfileSection(
                                        userLevel = uiState.userLevel,
                                        userTitle = uiState.userTitle,
                                        userName = uiState.userName,
                                        profileImagePath = uiState.profileImagePath,
                                        tierAccent = tierAccent,
                                        compact = compact,
                                        onEditProfile = { showProfileEditDialog = true },
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                }
                            }

                            item(key = "stats_tabs") {
                                Column(
                                    modifier = contentModifier,
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    if (!uiState.error.isNullOrBlank()) {
                                        ProfileErrorBanner(
                                            message = uiState.error,
                                            onRetry = onRetry,
                                            onDismiss = onDismissError,
                                        )
                                    }

                                    MasterStatMasthead(
                                        userLevel = uiState.userLevel,
                                        earnedCount = uiState.earnedCount,
                                        totalCount = uiState.totalCount,
                                        totalStars = uiState.totalStars,
                                        streakAtRisk = uiState.streakAtRisk && !hideStreaks,
                                        streakDurationMinutes = uiState.streakDurationMinutes,
                                        timeRemaining = uiState.streakTimeRemaining,
                                        tierAccent = tierAccent,
                                        compact = compact,
                                        hideStreaks = hideStreaks,
                                    )

                                    TabSwitcher(
                                        tabs = tabs,
                                        selectedTab = selectedTab,
                                        onTabSelected = { selectedTab = it },
                                    )
                                }
                            }

                            if (selectedTab == 0) {
                                if (uiState.challenges.isNotEmpty()) {
                                    challengesSection(
                                        challenges = uiState.challenges,
                                        totalXpAvailable = uiState.challengeXpTotal,
                                        streakZoneId = uiState.streakZoneId,
                                        contentModifier = contentModifier,
                                    )
                                } else {
                                    item(key = "empty_challenges") {
                                        Column(modifier = contentModifier) {
                                            Spacer(modifier = Modifier.height(18.dp))
                                            EmptyChallengesState(onRefresh = onRetry)
                                        }
                                    }
                                }
                            } else {
                                badgeSection(
                                    allBadges = uiState.allBadges,
                                    filteredBadges = uiState.filteredBadges,
                                    earnedCount = uiState.earnedCount,
                                    totalCount = uiState.totalCount,
                                    totalStars = uiState.totalStars,
                                    maxPossibleStars = uiState.maxPossibleStars,
                                    categories = uiState.categories,
                                    selectedCategory = uiState.selectedCategory,
                                    badgeStatusFilter = uiState.badgeStatusFilter,
                                    onCategorySelected = onCategorySelected,
                                    onBadgeStatusFilterSelected = onBadgeStatusFilterSelected,
                                    onBadgeClick = { badge ->
                                        selectedBadge = badge
                                        showBadgeDetails = true
                                    },
                                    contentModifier = contentModifier,
                                    badgeColumns = badgeColumns,
                                )
                            }
                        }
                    }
                }

                // Top Bar Navigation with solid backdrop on scroll so titles never collide with cards
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .drawBehind {
                                if (topBarScrimAlpha > 0f) {
                                    drawRect(TempoDarkBackground.copy(alpha = topBarScrimAlpha))
                                }
                            },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(if (expanded) Modifier.widthIn(max = ProfileMaxContentWidth) else Modifier)
                                .statusBarsPadding()
                                .padding(start = sidePadding, end = sidePadding, top = 6.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SolidIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                        )
                        Box(
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CollapsingProfileTitle(
                                visible = heroScrolledPast,
                                userName = uiState.userName,
                                level = uiState.userLevel.currentLevel,
                                title = uiState.userTitle,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SolidIconButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = "Share listener rank",
                                onClick = { showMilestoneShare = true },
                            )
                            SolidIconButton(
                                icon = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                onClick = onNavigateToSettings,
                            )
                        }
                    }
                }
            }

            if (showProfileEditDialog) {
                ProfileEditDialog(
                    initialName = uiState.userName,
                    profileImagePath = uiState.profileImagePath,
                    onDismiss = { showProfileEditDialog = false },
                    onSaveName = { newName ->
                        onUpdateUserName(newName)
                        showProfileEditDialog = false
                    },
                    onChangePhoto = onChangePhoto,
                    onRemovePhoto = onRemovePhoto,
                )
            }

            if (uiState.showLevelUpCelebration) {
                LevelUpCelebrationOverlay(
                    level = uiState.userLevel.currentLevel,
                    title = uiState.userTitle,
                    userName = uiState.userName,
                    profileImagePath = uiState.profileImagePath,
                    totalXp = uiState.userLevel.totalXp,
                    currentStreak = uiState.userLevel.currentStreak,
                    onDismiss = onDismissLevelUp,
                    onShareMilestone = { showMilestoneShare = true },
                )
            }

            if (uiState.unacknowledgedBadges.isNotEmpty() && !uiState.showLevelUpCelebration) {
                BadgeCelebrationOverlay(
                    badges = uiState.unacknowledgedBadges,
                    userName = uiState.userName,
                    profileImagePath = uiState.profileImagePath,
                    onDismiss = { onAcknowledgeBadges(uiState.unacknowledgedBadges.map { it.badgeId }) },
                    onShareBadge = { badgeToShare -> shareBadgeTarget = badgeToShare },
                )
            }

            if (showBadgeDetails && selectedBadge != null) {
                val badge = selectedBadge!!
                val liveBadge = uiState.allBadges.firstOrNull { it.badgeId == badge.badgeId } ?: badge
                BadgeDetailsOverlay(
                    badge = liveBadge,
                    onDismiss = {
                        showBadgeDetails = false
                        selectedBadge = null
                    },
                    onShareBadge = { badgeToShare -> shareBadgeTarget = badgeToShare },
                )
            }

            if (shareBadgeTarget != null) {
                BadgeShareSheet(
                    badge = shareBadgeTarget!!,
                    userName = uiState.userName,
                    profileImagePath = uiState.profileImagePath,
                    onDismiss = { shareBadgeTarget = null },
                )
            }

            if (showMilestoneShare) {
                MilestoneShareSheet(
                    level = uiState.userLevel.currentLevel,
                    title = uiState.userTitle,
                    userName = uiState.userName,
                    profileImagePath = uiState.profileImagePath,
                    totalXp = uiState.userLevel.totalXp,
                    streak = uiState.userLevel.currentStreak,
                    onDismiss = { showMilestoneShare = false },
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Inline Error Banner
// ──────────────────────────────────────────────────────────────

@Composable
private fun ProfileErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    SolidCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        backgroundColor = SolidAlertSurface,
        borderColor = SolidAlertBorder,
        borderWidth = 1.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = StudioAlert,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColors(contentColor = TempoPrimary),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss error",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Hero Profile Section (Unified Identity + Level Progress)
// ──────────────────────────────────────────────────────────────

@Composable
private fun HeroProfileSection(
    userLevel: UserLevel,
    userTitle: String,
    userName: String,
    profileImagePath: String?,
    tierAccent: Color,
    compact: Boolean = false,
    onEditProfile: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = userLevel.levelProgress,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "levelProgress",
    )
    val progressBrush =
        remember {
            Brush.horizontalGradient(
                listOf(StudioAccent, TempoPrimary),
            )
        }
    val percent = (animatedProgress * 100).roundToInt()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 16.dp),
    ) {
        HeroAvatar(
            progress = animatedProgress,
            level = userLevel.currentLevel,
            userName = userName,
            profileImagePath = profileImagePath,
            tierAccent = tierAccent,
            compact = compact,
            onClick = onEditProfile,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Tappable name + subtle edit cue
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .semantics {
                            role = Role.Button
                            onClick(label = "Edit profile") {
                                onEditProfile()
                                true
                            }
                        }.clickable(onClick = onEditProfile)
                        .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = userName,
                    style =
                        (if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall).copy(
                            fontFamily = DisplayFontFamily,
                            letterSpacing = (-0.4).sp,
                        ),
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier =
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(SolidIconBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit profile",
                        tint = TextSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            // Rank title + progress percentage
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = userTitle.uppercase(Locale.getDefault()),
                    style = KickerSmall,
                    color = StudioAccent,
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$percent%",
                    style = KickerSmall.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Unified inline level progress bar
            ProgressTrack(
                progress = animatedProgress,
                modifier = Modifier.fillMaxWidth(),
                brush = progressBrush,
                height = 5.dp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = String.format(Locale.getDefault(), "%,d XP", userLevel.totalXp),
                    style = CaptionSmall.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary,
                )
                Text(
                    text =
                        String.format(
                            Locale.getDefault(),
                            "%,d to LVL %d",
                            userLevel.xpRemaining,
                            userLevel.currentLevel + 1,
                        ),
                    style = CaptionSmall.copy(fontFeatureSettings = "tnum"),
                    color = TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun InnerAvatarCircle(
    innerSize: Dp,
    tierAccent: Color,
    userName: String,
    profileImagePath: String?,
) {
    Box(
        modifier =
            Modifier
                .size(innerSize)
                .clip(CircleShape)
                .background(SolidCardSurface)
                .border(1.dp, SolidCardBorder, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (profileImagePath.isNullOrBlank()) {
            Text(
                text = userName.firstOrNull()?.toString()?.uppercase() ?: "U",
                style =
                    MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                    ),
                color = TextPrimary,
            )
        } else {
            CachedAsyncImage(
                imageUrl = profileImagePath,
                contentDescription = "Profile photo",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun HeroAvatar(
    progress: Float,
    level: Int,
    userName: String,
    profileImagePath: String?,
    tierAccent: Color,
    compact: Boolean = false,
    onClick: () -> Unit = {},
) {
    val ringSize = if (compact) 78.dp else 88.dp
    val innerSize = if (compact) 62.dp else 70.dp
    val containerSize = ringSize + 8.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .size(containerSize)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Edit profile photo",
                    onClick = onClick,
                ),
    ) {
        // Muted studio-rose progress arc ring
        Canvas(modifier = Modifier.size(ringSize)) {
            val strokeWidth = 4.dp.toPx()
            val radius = (size.minDimension - strokeWidth) / 2
            val center = Offset(size.width / 2f, size.height / 2f)
            val topLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2, radius * 2)

            drawArc(
                color = SolidTrackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (sweep > 0.5f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(StudioAccent, TempoPrimary, StudioAccent), center),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }
        }

        InnerAvatarCircle(
            innerSize = innerSize,
            tierAccent = tierAccent,
            userName = userName,
            profileImagePath = profileImagePath,
        )

        // Anchored level pill badge (solid matte Dusty Rose, high-contrast dark ink)
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = (-1).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioAccent)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = "LVL $level",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = TextOnAccent,
                letterSpacing = 0.6.sp,
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Summary Stats Block (Integrated Streak Risk + XP Guide)
// ──────────────────────────────────────────────────────────────

@Composable
private fun MasterStatMasthead(
    userLevel: UserLevel,
    earnedCount: Int,
    totalCount: Int,
    totalStars: Int,
    streakAtRisk: Boolean,
    streakDurationMinutes: Long,
    timeRemaining: String,
    tierAccent: Color,
    compact: Boolean,
    hideStreaks: Boolean = false,
) {
    val reducedMotion = rememberReducedMotion()
    var showXpGuide by remember { mutableStateOf(false) }

    val currentStreak = userLevel.currentStreak
    val animatedStreak by animateIntAsState(
        targetValue = currentStreak,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "streakCounter",
    )
    val animatedXp by animateIntAsState(
        targetValue = userLevel.totalXp.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 950, easing = FastOutSlowInEasing),
        label = "xpCounter",
    )
    val animatedEarnedBadges by animateIntAsState(
        targetValue = earnedCount,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "badgeCounter",
    )

    val dayWord = if (currentStreak == 1) "day" else "days"
    val suffix =
        when {
            currentStreak <= 0 -> "days · play a track to start"
            streakAtRisk -> "$dayWord · at risk"
            else -> "$dayWord in motion"
        }
    val riskColor = StudioAlert

    SolidCard(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(22.dp),
        backgroundColor = SolidCardSurface,
        borderColor = if (streakAtRisk) SolidAlertBorder else SolidCardBorder,
        borderWidth = 1.dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 16.dp else 18.dp, vertical = 16.dp),
        ) {
            if (!hideStreaks) {
                MastheadHeroMetric(
                    label = "Listening rhythm",
                    value = "$animatedStreak",
                    suffix = suffix,
                )

                if (streakAtRisk && timeRemaining.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(SolidAlertSurface)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = riskColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Play a track in $timeRemaining to keep your streak alive.",
                            style = CaptionSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(SolidCardBorder),
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Secondary metrics row with vertical hairline dividers
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!hideStreaks) {
                    MastheadSecondaryStat(
                        label = "Best streak",
                        value = "${userLevel.longestStreak}d",
                        subtext = "Personal record",
                        modifier = Modifier.weight(1f),
                    )

                    Box(
                        modifier =
                            Modifier
                                .fillMaxHeight()
                                .width(1.dp)
                                .background(SolidCardBorder),
                    )
                }

                // Total XP with inline "How XP works" progressive disclosure trigger
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(start = if (hideStreaks) 0.dp else if (compact) 10.dp else 14.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Toggle XP scoring guide",
                            ) { showXpGuide = !showXpGuide },
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "TOTAL XP",
                        style = KickerSmall,
                        color = TextTertiary,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = String.format(Locale.getDefault(), "%,d", animatedXp),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (showXpGuide) "Hide XP rules" else "How XP works",
                            style = CaptionSmall,
                            color = StudioAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = StudioAccent,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .width(1.dp)
                            .background(SolidCardBorder),
                )

                MastheadSecondaryStat(
                    label = "Badges",
                    value = "$animatedEarnedBadges / $totalCount",
                    subtext = if (totalStars > 0) "$totalStars stars" else "Earned",
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(start = if (compact) 10.dp else 14.dp),
                    valueColor = TextPrimary,
                    subtextColor = if (totalStars > 0) StudioGold else TextSecondary,
                )
            }

            AnimatedVisibility(visible = showXpGuide) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SolidInnerSurface)
                            .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "HOW XP IS EARNED",
                        style = KickerSmall,
                        color = TempoPrimary,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text =
                            "${GamificationEngine.XP_FULL_PLAY} XP per full play (≥80%) · " +
                                "${GamificationEngine.XP_PARTIAL_PLAY} XP partial · " +
                                "${GamificationEngine.XP_NEW_ARTIST} XP new artist · " +
                                "up to ${GamificationEngine.MAX_XP_PLAYS_PER_TRACK_PER_DAY} plays/track/day.",
                        style = CaptionSmall,
                        color = TextSecondary,
                    )
                    Text(
                        text = "Complete all daily quests in a day for a +${GamificationEngine.DAILY_SWEEP_BONUS_XP} XP sweep bonus.",
                        style = CaptionSmall,
                        color = TextTertiary,
                    )
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Segmented tab switcher
//
// A recessed tray with one key that slides between the slots. Light comes from
// the top-left: the near wall casts onto the floor, the far wall catches bounce.
// The key gets a bright top edge, a dark bottom edge and its own shadow. The
// selected label sits on the key; the idle ones sit in the tray.
// ──────────────────────────────────────────────────────────────

/** Tray floor — neutral matte obsidian, darkest at the wall turned away from the light. */
private val TrayFloorTop = Color(0xFF070909)
private val TrayFloorMid = Color(0xFF0D1010)
private val TrayFloorBottom = TempoDarkSurfaceElevated

/** Key body — raised anodized Dusty Rose primary key lit from the top-left. */
private val ToggleKeyTop = TempoPrimary
private val ToggleKeyMid = HomeAccentMuted
private val ToggleKeyBottom = TempoPrimaryDim

/** Contact ink: the bed the key stands on, and the tray's silhouette. */
private val ToggleInk = Color(0xFF030404)

@Composable
internal fun TabSwitcher(
    tabs: List<String>,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    val keySlot by animateFloatAsState(
        targetValue = selectedTab.toFloat(),
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
        label = "tabKeySlot",
    )
    // Idle labels sit recessed into the tray floor; selected dark ink stays crisp on the primary key.
    val cutShadow =
        remember(density) {
            with(density) { Shadow(Color.White.copy(alpha = 0.06f), Offset(0f, 1.dp.toPx()), 1.dp.toPx()) }
        }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp)),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val trayRadius = 18.dp.toPx()
            val gutter = 4.dp.toPx()
            val keyRadius = 14.dp.toPx()
            val keyWidth = (size.width - gutter * 2f) / tabs.size
            val keyHeight = size.height - gutter * 2f
            val keyX = gutter + keyWidth * keySlot
            val keyY = gutter

            // Tray floor.
            drawRoundRect(
                brush =
                    Brush.verticalGradient(
                        0f to TrayFloorTop,
                        0.55f to TrayFloorMid,
                        1f to TrayFloorBottom,
                    ),
                cornerRadius = CornerRadius(trayRadius, trayRadius),
            )
            // Wall shadow on the floor and bounce on the far wall. One full-height
            // pass so corners never double up.
            drawRoundRect(
                brush =
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.62f),
                        0.30f to Color.Black.copy(alpha = 0.18f),
                        0.46f to Color.Transparent,
                        0.84f to Color.Transparent,
                        1f to Color.White.copy(alpha = 0.10f),
                    ),
                cornerRadius = CornerRadius(trayRadius, trayRadius),
            )
            // Tray rim: dark where the wall faces the light, bright at the lip.
            drawRoundRect(
                brush =
                    Brush.verticalGradient(
                        0f to ToggleInk.copy(alpha = 0.80f),
                        0.55f to ToggleInk.copy(alpha = 0.30f),
                        1f to Color.White.copy(alpha = 0.09f),
                    ),
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                cornerRadius = CornerRadius(trayRadius, trayRadius),
                style = Stroke(width = 1.dp.toPx()),
            )
            // Contact shadow: the key stands off the floor, and because the light
            // comes from the top-left the ink pools down and to the right of it.
            drawRoundRect(
                color = ToggleInk.copy(alpha = 0.45f),
                topLeft = Offset(keyX + 2.5.dp.toPx(), keyY + 3.dp.toPx()),
                size = Size(keyWidth - 1.dp.toPx(), keyHeight),
                cornerRadius = CornerRadius(keyRadius, keyRadius),
            )
            drawRoundRect(
                color = ToggleInk.copy(alpha = 0.55f),
                topLeft = Offset(keyX + 1.dp.toPx(), keyY + 1.5.dp.toPx()),
                size = Size(keyWidth - 1.dp.toPx(), keyHeight + 1.dp.toPx()),
                cornerRadius = CornerRadius(keyRadius, keyRadius),
            )
            // Key face.
            drawRoundRect(
                brush =
                    Brush.verticalGradient(
                        0f to ToggleKeyTop,
                        0.42f to ToggleKeyMid,
                        1f to ToggleKeyBottom,
                    ),
                topLeft = Offset(keyX, keyY),
                size = Size(keyWidth, keyHeight),
                cornerRadius = CornerRadius(keyRadius, keyRadius),
            )
            // Light raking across the crown from the top-left corner.
            drawRoundRect(
                brush =
                    Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        start = Offset(keyX, keyY),
                        end = Offset(keyX + keyWidth * 0.7f, keyY + keyHeight),
                    ),
                topLeft = Offset(keyX, keyY),
                size = Size(keyWidth, keyHeight),
                cornerRadius = CornerRadius(keyRadius, keyRadius),
            )
            // Moulding line: lit at the crown, inked at the lip.
            drawRoundRect(
                brush =
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.42f),
                        0.26f to Color.White.copy(alpha = 0.07f),
                        0.60f to ToggleInk.copy(alpha = 0.12f),
                        1f to ToggleInk.copy(alpha = 0.60f),
                    ),
                topLeft = Offset(keyX + 0.5.dp.toPx(), keyY + 0.5.dp.toPx()),
                size = Size(keyWidth - 1.dp.toPx(), keyHeight - 1.dp.toPx()),
                cornerRadius = CornerRadius(keyRadius, keyRadius),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
        ) {
            tabs.forEachIndexed { index, title ->
                val selected = selectedTab == index
                Text(
                    text = title,
                    style =
                        if (selected) {
                            MaterialTheme.typography.titleSmall
                        } else {
                            MaterialTheme.typography.titleSmall.copy(shadow = cutShadow)
                        },
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) TextOnAccent else TextSecondary,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .weight(1f)
                            .selectable(
                                selected = selected,
                                interactionSource = null,
                                indication = null,
                                role = Role.Tab,
                            ) {
                                if (!selected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onTabSelected(index)
                            }.padding(vertical = 12.dp, horizontal = 8.dp),
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Daily Challenges (Quests) Section
// ──────────────────────────────────────────────────────────────

private fun computeResetCountdownLabel(zoneIdString: String): String {
    val zone = runCatching { ZoneId.of(zoneIdString) }.getOrDefault(ZoneId.systemDefault())
    val now = ZonedDateTime.now(zone)
    val midnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
    val diffMinutes = Duration.between(now, midnight).toMinutes().coerceAtLeast(0L)
    val h = diffMinutes / 60L
    val m = diffMinutes % 60L
    return when {
        diffMinutes <= 0L -> "resets in < 1m"
        h > 0L -> "resets in ${h}h ${m}m"
        else -> "resets in ${m}m"
    }
}

private fun LazyListScope.challengesSection(
    challenges: List<DailyChallenge>,
    totalXpAvailable: Int,
    streakZoneId: String,
    contentModifier: Modifier,
) {
    val completedCount = challenges.count { it.isCompleted }
    val earnedXp = challenges.filter { it.isCompleted }.sumOf { it.xpReward }

    item(key = "challenges_header") {
        var resetLabel by remember(streakZoneId) { mutableStateOf(computeResetCountdownLabel(streakZoneId)) }
        LaunchedEffect(streakZoneId) {
            while (true) {
                resetLabel = computeResetCountdownLabel(streakZoneId)
                delay(60_000L)
            }
        }
        val sweepHint =
            if (challenges.size >= 4 && completedCount < challenges.size) {
                " · +${GamificationEngine.DAILY_SWEEP_BONUS_XP} XP sweep bonus"
            } else {
                ""
            }
        Column(modifier = contentModifier) {
            Spacer(modifier = Modifier.height(18.dp))
            ProfileSectionHeader(
                title = "Daily quests",
                subtitle = "$completedCount of ${challenges.size} complete · $resetLabel$sweepHint",
                trailing = { XpChip(earnedXp = earnedXp, totalXp = totalXpAvailable) },
            )
            Spacer(modifier = Modifier.height(12.dp))
            ProgressTrack(
                progress = if (challenges.isEmpty()) 0f else completedCount.toFloat() / challenges.size,
                modifier = Modifier.fillMaxWidth(),
                color = StudioAccent,
            )
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
    itemsIndexed(challenges, key = { _, c -> "challenge_${c.id}" }) { _, challenge ->
        Column(modifier = contentModifier) {
            ChallengeCard(challenge = challenge)
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun EmptyChallengesState(
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SolidCard(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(SolidInnerSurface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = "Nothing queued yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Text(
                text = "Play a track or refresh to generate today's listening quests.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(contentColor = TempoPrimary),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = "Refresh quests",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun ChallengePercentText(
    progress: Float,
    accent: Color,
) {
    Text(
        text = "${(progress * 100).toInt()}%",
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.Bold,
        color = accent,
    )
}

@Composable
private fun ChallengeCard(challenge: DailyChallenge) {
    val isCompleted = challenge.isCompleted
    val semanticColor = if (isCompleted) StudioSuccess else getDifficultyColor(challenge.difficulty)
    val trackColor = if (isCompleted) StudioSuccess else StudioAccent
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = challenge.progressFraction,
        animationSpec = if (reducedMotion) snap() else tween(800, easing = FastOutSlowInEasing),
        label = "challengeProgress",
    )

    SolidCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top metadata row: Solid semantic difficulty pill + solid neutral XP pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(semanticColor)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = challenge.difficulty.uppercase(Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextOnAccent,
                        letterSpacing = 0.7.sp,
                    )
                }

                Row(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(NeutralPillSurface)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (isCompleted) StudioSuccess else StudioGold,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "+${challenge.xpReward} XP",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        letterSpacing = 0.4.sp,
                    )
                }
            }

            // Core content row: Sunken Icon + Title & Description
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SolidInnerSurface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(getChallengeIcon(challenge)),
                        contentDescription = null,
                        tint = if (isCompleted) StudioSuccess else TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = challenge.title.withoutLeadingEmoji(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                    )
                    Text(
                        text = challenge.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        lineHeight = 18.sp,
                    )
                }
            }

            ProgressTrack(
                progress = animatedProgress,
                modifier = Modifier.fillMaxWidth(),
                color = trackColor,
                height = 5.dp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${challenge.currentProgress} / ${challenge.targetValue}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCompleted) StudioSuccess else TextSecondary,
                )

                if (isCompleted) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudioSuccess)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = TextOnAccent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "Completed",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextOnAccent,
                        )
                    }
                } else {
                    ChallengePercentText(progress = animatedProgress, accent = TextSecondary)
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Trophy Room (Badges) Section
// ──────────────────────────────────────────────────────────────

private fun LazyListScope.badgeSection(
    allBadges: List<Badge>,
    filteredBadges: List<Badge>,
    earnedCount: Int,
    totalCount: Int,
    totalStars: Int,
    maxPossibleStars: Int,
    categories: List<String>,
    selectedCategory: String?,
    badgeStatusFilter: BadgeStatusFilter,
    onCategorySelected: (String?) -> Unit,
    onBadgeStatusFilterSelected: (BadgeStatusFilter) -> Unit,
    onBadgeClick: (Badge) -> Unit,
    contentModifier: Modifier,
    badgeColumns: Int = 2,
) {
    val collectionProgress = if (totalCount == 0) 0f else earnedCount.toFloat() / totalCount
    item(key = "badges_header") {
        val beginnerIds = GamificationEngine.BEGINNER_BADGES
        // Scope spotlight to the active filtered set so filtering by a category never spotlights another category.
        val almostThereBadge =
            remember(filteredBadges) {
                filteredBadges
                    .filter { !it.isEarned && !it.isMaxed && it.badgeId !in beginnerIds && it.progressFraction >= 0.5f }
                    .maxByOrNull { it.progressFraction }
            }
        val nextStarBadge =
            remember(filteredBadges, almostThereBadge) {
                if (almostThereBadge != null) {
                    null
                } else {
                    filteredBadges
                        .filter { it.isEarned && !it.isMaxed && it.badgeId !in beginnerIds && it.progressFraction >= 0.5f }
                        .maxByOrNull { it.progressFraction }
                }
            }
        val spotlightBadge = almostThereBadge ?: nextStarBadge

        Column(modifier = contentModifier) {
            Spacer(modifier = Modifier.height(18.dp))
            ProfileSectionHeader(
                title = "Trophy room",
                subtitle = "$earnedCount of $totalCount badges earned",
                trailing = if (totalStars > 0) ({ StarsChip(total = totalStars, max = maxPossibleStars) }) else null,
            )
            Spacer(modifier = Modifier.height(12.dp))
            ProgressTrack(progress = collectionProgress, modifier = Modifier.fillMaxWidth(), color = StudioGold)
            Spacer(modifier = Modifier.height(14.dp))

            // Status filter row: All / Earned / In Progress (solid borderless pills)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BadgeStatusFilter.entries.forEach { filter ->
                    val selected = badgeStatusFilter == filter
                    Box(
                        modifier =
                            Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) TempoPrimary else NeutralPillSurface)
                                .selectable(
                                    selected = selected,
                                    role = Role.Tab,
                                ) { onBadgeStatusFilterSelected(filter) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) TextOnAccent else TextSecondary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Category Filter Chips with earned/total counts (solid borderless pills)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onCategorySelected(null) },
                    label = {
                        Text(
                            text = "All ($earnedCount/$totalCount)",
                            fontWeight = if (selectedCategory == null) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TempoPrimary,
                            containerColor = NeutralPillSurface,
                            labelColor = TextSecondary,
                            selectedLabelColor = TextOnAccent,
                        ),
                    border = null,
                )
                categories.forEach { category ->
                    val catTotal = allBadges.count { it.category == category }
                    val catEarned = allBadges.count { it.category == category && it.isEarned }
                    val isSelected = selectedCategory == category
                    FilterChip(
                        selected = isSelected,
                        onClick = { onCategorySelected(category) },
                        label = {
                            Text(
                                text = "${getCategoryLabel(category)} ($catEarned/$catTotal)",
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TempoPrimary,
                                containerColor = NeutralPillSurface,
                                labelColor = TextSecondary,
                                selectedLabelColor = TextOnAccent,
                            ),
                        border = null,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (spotlightBadge != null) {
                SpotlightBadgeCard(
                    badge = spotlightBadge,
                    isAlmostThere = almostThereBadge != null,
                    onClick = { onBadgeClick(spotlightBadge) },
                )
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }

    if (filteredBadges.isEmpty()) {
        item(key = "empty_badges") {
            Column(modifier = contentModifier) {
                EmptyBadgesState(
                    hasActiveFilters = selectedCategory != null || badgeStatusFilter != BadgeStatusFilter.ALL,
                    onClearFilters = {
                        onCategorySelected(null)
                        onBadgeStatusFilterSelected(BadgeStatusFilter.ALL)
                    },
                )
            }
        }
    } else {
        itemsIndexed(
            filteredBadges.chunked(badgeColumns),
            key = { _, rowBadges -> rowBadges.joinToString("-") { it.badgeId } },
        ) { _, rowBadges ->
            Column(modifier = contentModifier) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowBadges.forEach { badge ->
                        BadgeCard(
                            badge = badge,
                            onClick = { onBadgeClick(badge) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    repeat(badgeColumns - rowBadges.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun EmptyBadgesState(
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SolidCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(SolidInnerSurface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = if (hasActiveFilters) "No matching badges" else "No badges available yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Text(
                text =
                    if (hasActiveFilters) {
                        "Try clearing your category or status filters to view all trophies."
                    } else {
                        "Listen to tracks to unlock milestones and earn trophy stars."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (hasActiveFilters) {
                TextButton(
                    onClick = onClearFilters,
                    colors = ButtonDefaults.textButtonColors(contentColor = TempoPrimary),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Show all badges",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpotlightBadgeCard(
    badge: Badge,
    isAlmostThere: Boolean,
    onClick: () -> Unit,
) {
    val accent = StudioAccent
    val remaining = (badge.maxProgress - badge.progress).coerceAtLeast(0)
    val progressLabel = "${badge.progress} / ${badge.maxProgress}"
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = badge.progressFraction,
        animationSpec = if (reducedMotion) snap() else tween(900, easing = FastOutSlowInEasing),
        label = "spotlightProgress",
    )

    val haptic = LocalHapticFeedback.current
    SolidCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    stateDescription = if (isAlmostThere) "Almost unlocked, $progressLabel" else "Next star, $progressLabel"
                }.premiumClickable(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    pressedScale = 0.96f,
                ),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accent),
                    )
                    Text(
                        text = if (isAlmostThere) "CLOSEST TO UNLOCK" else "CLOSEST NEXT STAR",
                        style = KickerSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        letterSpacing = 1.1.sp,
                    )
                }
                Text(
                    text = progressLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgeEmblem(
                    badge = badge,
                    intrinsicColor = getUniqueBadgeColor(badge.badgeId),
                    modifier = Modifier.size(54.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = badge.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = badge.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            if (isAlmostThere) {
                                "$remaining to go — keep the rhythm going."
                            } else {
                                "Push $remaining more for ★${badge.stars + 1}."
                            },
                        style = CaptionSmall,
                        color = TextTertiary,
                    )
                }
            }

            ProgressTrack(
                progress = animatedProgress,
                modifier = Modifier.fillMaxWidth(),
                color = accent,
                height = 5.dp,
            )
        }
    }
}

@Composable
private fun BadgeCard(
    badge: Badge,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEarned = badge.isEarned
    val intrinsicColor = getUniqueBadgeColor(badge.badgeId)
    val rarity = remember(badge.badgeId) { GamificationEngine.getRarity(badge.badgeId) }
    val rarityTextColor =
        remember(isEarned, rarity) {
            when {
                !isEarned -> TextTertiary
                rarity == GamificationEngine.BadgeRarity.LEGENDARY || rarity == GamificationEngine.BadgeRarity.MYTHIC -> StudioGold
                else -> TextSecondary
            }
        }
    val isBeginner = badge.badgeId in GamificationEngine.BEGINNER_BADGES
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = badge.progressFraction,
        animationSpec = if (reducedMotion) snap() else tween(900, easing = FastOutSlowInEasing),
        label = "badgeProgress",
    )

    val accessibilityState =
        when {
            !isEarned -> "Locked, ${badge.progress} of ${badge.maxProgress}"
            isBeginner -> "Unlocked"
            badge.isMaxed -> "5 of 5 stars, maxed"
            else -> "${badge.stars} of 5 stars, ${badge.progress} of ${badge.maxProgress}"
        }

    val haptic = LocalHapticFeedback.current
    SolidCard(
        modifier =
            modifier
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    stateDescription = accessibilityState
                    onClick(label = "View badge details") {
                        onClick()
                        true
                    }
                }.premiumClickable(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    pressedScale = 0.96f,
                ),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BadgeEmblem(
                    badge = badge,
                    intrinsicColor = intrinsicColor,
                    modifier = Modifier.size(60.dp),
                )
                Text(
                    text = badge.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isEarned) TextPrimary else TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(min = 38.dp),
                )
                Text(
                    text = rarity.label.uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = rarityTextColor,
                    letterSpacing = 0.9.sp,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Footer: Star rating + compact progress (calm studio palette)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isEarned) {
                    if (isBeginner) {
                        Text(
                            text = "UNLOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = StudioSuccess,
                            letterSpacing = 0.9.sp,
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            for (i in 1..5) {
                                val starColor =
                                    if (i <= badge.stars) {
                                        StudioGold
                                    } else {
                                        Color.White.copy(alpha = 0.14f)
                                    }
                                Icon(
                                    imageVector = if (i <= badge.stars) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = null,
                                    tint = starColor,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        if (badge.isMaxed) {
                            Text(
                                text = "MAXED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = StudioGold,
                                letterSpacing = 0.9.sp,
                            )
                        } else {
                            ProgressTrack(
                                progress = animatedProgress,
                                modifier = Modifier.fillMaxWidth(),
                                color = StudioAccent,
                                height = 4.dp,
                            )
                            Text(
                                text = "${badge.progress} / ${badge.maxProgress}",
                                style = CaptionSmall.copy(fontFeatureSettings = "tnum"),
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    ProgressTrack(
                        progress = animatedProgress,
                        modifier = Modifier.fillMaxWidth(),
                        color = TextTertiary,
                        height = 4.dp,
                    )
                    Text(
                        text = "${badge.progress} / ${badge.maxProgress}",
                        style = CaptionSmall.copy(fontFeatureSettings = "tnum"),
                        color = TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

// Custom silhouette badge emblem with rarity metallic rim and enamel gradient face.
@Composable
internal fun BadgeEmblem(
    badge: Badge,
    intrinsicColor: Color,
    modifier: Modifier = Modifier,
) {
    val isEarned = badge.isEarned
    val rarity = remember(badge.badgeId) { GamificationEngine.getRarity(badge.badgeId) }
    val rarityColor = remember(rarity) { getRarityColor(rarity) }
    val metal = remember(rarity) { getRarityMetal(rarity) }
    val glowAlpha = remember(isEarned, rarity) { if (isEarned) getRarityGlowAlpha(rarity) else 0f }
    val art = remember(badge.badgeId) { BadgeArt.artFor(badge.badgeId) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f

            val outerPath = BadgeSilhouettes.getPath(badge.badgeId, size, insetScale = 0.96f)
            val facePath = BadgeSilhouettes.getPath(badge.badgeId, size, insetScale = 0.81f)
            val hairlinePath = BadgeSilhouettes.getPath(badge.badgeId, size, insetScale = 0.74f)

            if (glowAlpha > 0f) {
                drawPath(
                    path = outerPath,
                    brush =
                        Brush.radialGradient(
                            colors = listOf(rarityColor.copy(alpha = glowAlpha), Color.Transparent),
                            center = center,
                            radius = radius * 1.15f,
                        ),
                )
            }

            val rimBrush =
                if (rarity == GamificationEngine.BadgeRarity.MYTHIC && isEarned) {
                    Brush.sweepGradient(metal, center)
                } else {
                    Brush.linearGradient(
                        colors = metal,
                        start = Offset(size.width * 0.15f, 0f),
                        end = Offset(size.width * 0.85f, size.height),
                    )
                }
            drawPath(path = outerPath, brush = rimBrush)

            val faceBrush =
                if (isEarned) {
                    Brush.radialGradient(
                        colors =
                            listOf(
                                lerp(intrinsicColor, Color.White, 0.38f),
                                intrinsicColor,
                                lerp(intrinsicColor, Color.Black, 0.42f),
                            ),
                        center = Offset(center.x - radius * 0.3f, center.y - radius * 0.38f),
                        radius = radius * 1.35f,
                    )
                } else {
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF2B2B31), Color(0xFF131317)),
                        center = Offset(center.x - radius * 0.25f, center.y - radius * 0.3f),
                        radius = radius * 1.2f,
                    )
                }
            drawPath(path = facePath, brush = faceBrush)

            drawPath(
                path = hairlinePath,
                color = Color.White.copy(alpha = if (isEarned) 0.25f else 0.08f),
                style = Stroke(width = 1.dp.toPx()),
            )

            if (isEarned) {
                clipPath(facePath) {
                    rotate(degrees = -24f, pivot = center) {
                        drawRect(
                            brush =
                                Brush.horizontalGradient(
                                    colors =
                                        listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = 0.16f),
                                            Color.Transparent,
                                        ),
                                ),
                            topLeft = Offset(center.x - radius * 0.8f, center.y - radius * 1.6f),
                            size = Size(radius * 0.65f, radius * 3.2f),
                        )
                    }
                }
            }
        }

        // contentDescription = null so BadgeCard / BadgeDetailsOverlay don't double-announce the name
        Icon(
            imageVector = art,
            contentDescription = null,
            tint = if (isEarned) Color.White.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.28f),
            modifier = Modifier.fillMaxSize(0.40f),
        )
    }
}

// Maps badge IDs to their base theme colors (used for emblem enamel fill)
internal fun getUniqueBadgeColor(badgeId: String): Color =
    when (badgeId) {
        "first_play" -> Color(0xFF10B981)
        "plays_100" -> Color(0xFF3B82F6)
        "plays_500" -> Color(0xFF8B5CF6)
        "plays_1000" -> Color(0xFFEC4899)
        "plays_5000" -> Color(0xFFF43F5E)
        "plays_10000" -> Color(0xFFEAB308)
        "time_1h" -> Color(0xFF06B6D4)
        "time_24h" -> Color(0xFF0EA5E9)
        "time_100h" -> Color(0xFF6366F1)
        "time_500h" -> Color(0xFFD946EF)
        "streak_7" -> Color(0xFFF97316)
        "streak_30" -> Color(0xFFEF4444)
        "streak_100" -> Color(0xFFDC2626)
        "streak_365" -> Color(0xFF991B1B)
        "artists_10" -> Color(0xFF14B8A6)
        "artists_50" -> Color(0xFF22C55E)
        "artists_100" -> Color(0xFF84CC16)
        "genres_10" -> Color(0xFFF59E0B)
        "genres_25" -> Color(0xFFD97706)
        "night_owl" -> Color(0xFF312E81)
        "early_bird" -> Color(0xFFFBBF24)
        "marathon" -> Color(0xFF4F46E5)
        "level_5" -> Color(0xFF6EE7B7)
        "level_10" -> Color(0xFF34D399)
        "level_25" -> Color(0xFF10B981)
        "level_50" -> Color(0xFF059669)
        "level_75" -> Color(0xFF047857)
        "level_100" -> Color(0xFF064E3B)
        else -> Color(0xFFA855F7)
    }

internal fun getRarityColor(rarity: GamificationEngine.BadgeRarity): Color =
    when (rarity) {
        GamificationEngine.BadgeRarity.COMMON -> Color(0xFF9CA3AF)
        GamificationEngine.BadgeRarity.RARE -> Color(0xFF3B82F6)
        GamificationEngine.BadgeRarity.EPIC -> Color(0xFFA855F7)
        GamificationEngine.BadgeRarity.LEGENDARY -> Color(0xFFF59E0B)
        GamificationEngine.BadgeRarity.MYTHIC -> Color(0xFFEC4899)
    }

/** The metal gradient of the coin rim, light struck from the upper left. */
internal fun getRarityMetal(rarity: GamificationEngine.BadgeRarity): List<Color> =
    when (rarity) {
        GamificationEngine.BadgeRarity.COMMON -> {
            listOf(Color(0xFFDCDFE4), Color(0xFF9CA3AB), Color(0xFF5F646B), Color(0xFFB9BDC3))
        }

        GamificationEngine.BadgeRarity.RARE -> {
            listOf(Color(0xFFF4F8FF), Color(0xFFC3D5EE), Color(0xFF8199BE), Color(0xFFE1EBF8))
        }

        GamificationEngine.BadgeRarity.EPIC -> {
            listOf(Color(0xFFFFF6D9), Color(0xFFF4CF6D), Color(0xFFBA8C20), Color(0xFFF1DE9E))
        }

        GamificationEngine.BadgeRarity.LEGENDARY -> {
            listOf(Color(0xFFFFEFEE), Color(0xFFF8C3CC), Color(0xFFC57486), Color(0xFFFFDCE1))
        }

        GamificationEngine.BadgeRarity.MYTHIC -> {
            listOf(Color(0xFFE4D4FF), Color(0xFFAEE9F7), Color(0xFFFBD3E9), Color(0xFFD8F5E3), Color(0xFFFDE9C8))
        }
    }

internal fun getRarityGlowAlpha(rarity: GamificationEngine.BadgeRarity): Float =
    when (rarity) {
        GamificationEngine.BadgeRarity.COMMON -> 0f
        GamificationEngine.BadgeRarity.RARE -> 0f
        GamificationEngine.BadgeRarity.EPIC -> 0.20f
        GamificationEngine.BadgeRarity.LEGENDARY -> 0.30f
        GamificationEngine.BadgeRarity.MYTHIC -> 0.42f
    }

// Delegated celebration composables for backwards compatibility
@Composable
fun LevelUpCelebration(
    level: Int,
    onDismiss: () -> Unit,
) {
    LevelUpCelebrationOverlay(
        level = level,
        onDismiss = onDismiss,
    )
}

@Composable
fun NewBadgeCelebrationOverlay(
    badges: List<Badge>,
    onDismiss: () -> Unit,
) {
    BadgeCelebrationOverlay(
        badges = badges,
        onDismiss = onDismiss,
    )
}

@Composable
fun ConfettiEffect() {
    CelebrationParticlesCanvas()
}

// Detail overlay for a selected badge, showing star tier progress and criteria.
@Composable
fun BadgeDetailsOverlay(
    badge: Badge,
    onDismiss: () -> Unit,
    onShareBadge: ((Badge) -> Unit)? = null,
) {
    val intrinsicColor = getUniqueBadgeColor(badge.badgeId)
    val rarity = GamificationEngine.getRarity(badge.badgeId)
    val isBeginner = badge.badgeId in GamificationEngine.BEGINNER_BADGES
    val def =
        remember(badge.badgeId) {
            GamificationEngine.ALL_BADGE_DEFINITIONS.firstOrNull { it.badgeId == badge.badgeId }
        }
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = badge.progressFraction,
        animationSpec = if (reducedMotion) snap() else tween(900, easing = FastOutSlowInEasing),
        label = "badgeDetailProgress",
    )
    val earnedDate =
        remember(badge.earnedAt) {
            if (badge.isEarned && badge.earnedAt > 0L) {
                SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                    .format(Date(badge.earnedAt))
            } else {
                null
            }
        }
    val xpEarned = GamificationEngine.getBadgeXpContribution(badge.badgeId, badge.stars)

    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    var isClosing by remember { mutableStateOf(false) }

    val scrimAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val emblemScale = remember { Animatable(if (reducedMotion) 1f else 0.35f) }
    val emblemAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val contentAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val contentOffsetY = remember { Animatable(if (reducedMotion) 0f else 48f) }

    fun dismissSmoothly() {
        if (isClosing) return
        isClosing = true
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (reducedMotion) {
            onDismiss()
            return
        }
        coroutineScope.launch {
            launch {
                contentAlpha.animateTo(0f, tween(160, easing = FastOutLinearInEasing))
                contentOffsetY.animateTo(28f, tween(160, easing = FastOutLinearInEasing))
            }
            launch {
                emblemScale.animateTo(0.38f, tween(190, easing = FastOutLinearInEasing))
                emblemAlpha.animateTo(0f, tween(180, easing = FastOutLinearInEasing))
            }
            launch {
                scrimAlpha.animateTo(0f, tween(210, easing = FastOutLinearInEasing))
            }
            delay(220)
            onDismiss()
        }
    }

    BackHandler(enabled = true) { dismissSmoothly() }

    LaunchedEffect(badge.badgeId, reducedMotion) {
        if (reducedMotion) {
            scrimAlpha.snapTo(1f)
            emblemScale.snapTo(1f)
            emblemAlpha.snapTo(1f)
            contentAlpha.snapTo(1f)
            contentOffsetY.snapTo(0f)
            return@LaunchedEffect
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        launch {
            scrimAlpha.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        }
        launch {
            emblemAlpha.animateTo(1f, tween(120, easing = LinearEasing))
        }
        launch {
            emblemScale.animateTo(
                targetValue = 1f,
                animationSpec =
                    spring(
                        dampingRatio = 0.62f,
                        stiffness = 340f,
                    ),
            )
        }
        launch {
            delay(70)
            launch {
                contentAlpha.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
            }
            launch {
                contentOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                )
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(TempoDarkBackground.copy(alpha = 0.97f * scrimAlpha.value))
                }.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { dismissSmoothly() },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .widthIn(max = ProfileMaxContentWidth)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 104.dp),
        ) {
            // Badge emblem
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Box(
                    modifier =
                        Modifier.graphicsLayer {
                            scaleX = emblemScale.value
                            scaleY = emblemScale.value
                            alpha = emblemAlpha.value
                            cameraDistance = 12f * density
                        },
                ) {
                    BadgeEmblem(
                        badge = badge,
                        intrinsicColor = intrinsicColor,
                        modifier = Modifier.size(120.dp),
                    )
                }
            }

            // Badge details and criteria (consume clicks on card content so inspection doesn't dismiss)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = contentAlpha.value
                            translationY = contentOffsetY.value * density
                        },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier =
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {},
                ) {
                    Text(
                        text = badge.name,
                        style =
                            MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = DisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                            ),
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = badge.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    val rarityPillColor =
                        when (rarity) {
                            GamificationEngine.BadgeRarity.LEGENDARY,
                            GamificationEngine.BadgeRarity.MYTHIC,
                            -> StudioGold

                            GamificationEngine.BadgeRarity.RARE,
                            GamificationEngine.BadgeRarity.EPIC,
                            -> StudioAccent

                            else -> NeutralPillSurface
                        }
                    val rarityLabelColor =
                        if (rarityPillColor == NeutralPillSurface) TextPrimary else TextOnAccent
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DetailsChip(
                            text = rarity.label.uppercase(Locale.getDefault()),
                            backgroundColor = rarityPillColor,
                            contentColor = rarityLabelColor,
                        )
                        DetailsChip(
                            text = getCategoryLabel(badge.category).uppercase(Locale.getDefault()),
                            backgroundColor = NeutralPillSurface,
                            contentColor = TextPrimary,
                        )
                        if (badge.isMaxed) {
                            DetailsChip(
                                text = "MAXED",
                                backgroundColor = StudioGold,
                                contentColor = TextOnAccent,
                            )
                        }
                    }
                }

                SolidCard(
                    modifier =
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {},
                    shape = RoundedCornerShape(22.dp),
                    contentPadding = PaddingValues(20.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "STAR TIERS",
                            style = KickerSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 1.4.sp,
                        )

                        if (isBeginner) {
                            if (badge.isEarned) {
                                Text(
                                    text = "UNLOCKED",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StudioSuccess,
                                    letterSpacing = 1.sp,
                                )
                                Text(
                                    text = "A participation badge — yours from the first moment.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            } else {
                                Text(
                                    text = "${badge.progress} / ${badge.maxProgress}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                ProgressTrack(
                                    progress = animatedProgress,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = StudioAccent,
                                )
                            }
                        } else if (def != null) {
                            val unit = getBadgeUnit(badge.badgeId)
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (tier in 1..GamificationEngine.MAX_STARS) {
                                    val threshold = GamificationEngine.getStarThreshold(def, tier)
                                    val achieved = badge.stars >= tier
                                    val isNext = !achieved && badge.stars + 1 == tier
                                    val tierColor =
                                        when {
                                            achieved -> StudioGold
                                            isNext -> StudioAccent
                                            else -> Color.White.copy(alpha = 0.18f)
                                        }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = if (achieved) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                            contentDescription = null,
                                            tint = tierColor,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Star $tier",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (achieved || isNext) TextPrimary else TextSecondary,
                                            )
                                            if (isNext) {
                                                val remaining = (threshold - badge.progress).coerceAtLeast(0)
                                                Text(
                                                    text = "%,d %s to go".format(remaining, unit),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = StudioAccent,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                        Text(
                                            text = "%,d".format(threshold),
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            color = if (achieved) TextPrimary else TextSecondary,
                                        )
                                    }
                                    if (isNext && !badge.isMaxed) {
                                        ProgressTrack(
                                            progress = animatedProgress,
                                            modifier = Modifier.fillMaxWidth(),
                                            color = StudioAccent,
                                            height = 4.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (earnedDate != null || xpEarned > 0) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (earnedDate != null) {
                            DetailsChip(
                                text = "EARNED · $earnedDate",
                                backgroundColor = StudioSuccess,
                                contentColor = TextOnAccent,
                            )
                        }
                        if (xpEarned > 0) {
                            DetailsChip(
                                text = "%,d XP".format(xpEarned),
                                backgroundColor = StudioGold,
                                contentColor = TextOnAccent,
                            )
                        }
                    }
                }
            }
        }

        // Solid tactile action bar at bottom: >=48dp touch targets
        Row(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp)
                    .graphicsLayer { alpha = contentAlpha.value },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (badge.isEarned && onShareBadge != null) {
                Row(
                    modifier =
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .background(TempoPrimary)
                            .clickable(role = Role.Button) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onShareBadge(badge)
                            }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        tint = TextOnAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Share Trophy",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextOnAccent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(
                modifier =
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NeutralPillSurface)
                        .clickable(role = Role.Button) { dismissSmoothly() }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun DetailsChip(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = contentColor,
        letterSpacing = 0.8.sp,
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(backgroundColor)
                .padding(horizontal = 11.dp, vertical = 5.dp),
    )
}

// Unit for star-tier thresholds, derived from the badge id's domain prefix.
private fun getBadgeUnit(badgeId: String): String =
    when {
        badgeId.startsWith("plays_") || badgeId == "first_play" -> "plays"
        badgeId.startsWith("time_") -> "hours"
        badgeId.startsWith("streak_") -> "days"
        badgeId.startsWith("artists_") -> "artists"
        badgeId.startsWith("genres_") -> "genres"
        badgeId == "night_owl" -> "late-night plays"
        badgeId == "early_bird" -> "early plays"
        badgeId == "marathon" -> "sessions"
        badgeId.startsWith("level_") -> "level"
        else -> ""
    }

// Level ring — kept for shared compatibility
@Composable
fun CompactLevelRing(
    progress: Float,
    level: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 4.dp.toPx()
            val radius = (this.size.minDimension - strokeWidth) / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val topLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2f, radius * 2f)

            drawArc(
                color = SolidTrackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )

            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (sweep > 0.5f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(StudioAccent, TempoPrimary, StudioAccent), center),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = "$level",
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
    }
}

// ── Share sheets — badge and milestone exports ──

@Composable
private fun BadgeShareSheet(
    badge: Badge,
    userName: String,
    profileImagePath: String?,
    onDismiss: () -> Unit,
) {
    ShareCardSheet(onDismiss = onDismiss) { page ->
        BadgeShareCard(
            badge = badge,
            userName = userName,
            profileImagePath = profileImagePath,
            card = page.card,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun MilestoneShareSheet(
    level: Int,
    title: String,
    userName: String,
    profileImagePath: String?,
    totalXp: Long,
    streak: Int,
    onDismiss: () -> Unit,
) {
    ShareCardSheet(onDismiss = onDismiss) { page ->
        MilestoneShareCard(
            level = level,
            title = title,
            userName = userName,
            profileImagePath = profileImagePath,
            totalXp = totalXp,
            streak = streak,
            card = page.card,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
