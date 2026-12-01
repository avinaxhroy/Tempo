package me.avinas.tempo.ui.spotlight

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.stats.GamificationEngine
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.FitToHeight
import me.avinas.tempo.ui.profile.BadgeEmblem
import me.avinas.tempo.ui.profile.getUniqueBadgeColor
import me.avinas.tempo.ui.theme.LevelTier
import me.avinas.tempo.ui.theme.StorySerifFamily
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ─────────────────────────────────────────────
// ACT 2 (CONT.): DISCOVERY, HABITS, BINGE & TIME
// ─────────────────────────────────────────────

@Composable
fun DiscoveryCountPage(page: SpotlightStoryPage.DiscoveryCount) {
    val cyanAccent = Color(0xFF22D3EE)
    val skipMotion = shouldSkipStoryMotion()

    val artistsAnim = remember(page.uniqueArtists, skipMotion) {
        Animatable(if (skipMotion) page.uniqueArtists.toFloat() else 0f)
    }
    val tracksAnim = remember(page.uniqueTracks, skipMotion) {
        Animatable(if (skipMotion) page.uniqueTracks.toFloat() else 0f)
    }
    LaunchedEffect(page.uniqueArtists, page.uniqueTracks, skipMotion) {
        if (skipMotion) {
            artistsAnim.snapTo(page.uniqueArtists.toFloat())
            tracksAnim.snapTo(page.uniqueTracks.toFloat())
        } else {
            launch { artistsAnim.animateTo(page.uniqueArtists.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
            launch { tracksAnim.animateTo(page.uniqueTracks.toFloat(), tween(1050, easing = FastOutSlowInEasing)) }
        }
    }

    val ringPulse = if (skipMotion || shouldPauseStoryLoop()) {
        1f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "orbit")
        infiniteTransition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse",
        ).value
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val ringInk = storyAdaptiveAccent(cyanAccent)
        val ringOpacityScale = if (isStoryDark()) 1f else 1.75f

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.44f)
            val baseR = minOf(size.width, size.height) * 0.28f * ringPulse
            listOf(1f to 0.08f, 1.38f to 0.055f, 1.76f to 0.035f).forEach { (mult, alpha) ->
                drawCircle(
                    color = ringInk.copy(alpha = (alpha * ringOpacityScale).coerceAtMost(0.22f)),
                    radius = baseR * mult,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 410.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_music_universe),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Crisp opaque matte editorial cards (prevents background orbit rings bleeding behind figures)
            EnterAnimation(delay = 140) {
                val plaqueTint = storyAdaptiveAccent(cyanAccent)
                val (leftFill, leftBorder) = storyTintedCardColors(cyanAccent)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp * dimens.scale),
                ) {
                    StoryMatteCard(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(dimens.cardCornerRadius),
                        backgroundColor = if (isStoryDark()) Color(0xFF131926) else leftFill,
                        borderColor = leftBorder,
                        borderWidth = 1.5.dp,
                        contentPadding = PaddingValues(vertical = 22.dp * dimens.scale, horizontal = 10.dp * dimens.scale),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AutoFitStoryText(
                                text = formatStoryInteger(artistsAnim.value.roundToInt()),
                                maxFontSize = (42f * dimens.scale).sp,
                                minFontSize = 22.sp,
                                maxLines = 1,
                                baseStyle = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                                color = storyInk(),
                            )
                            Spacer(modifier = Modifier.height(6.dp * dimens.scale))
                            Text(
                                text = stringResource(R.string.spotlight_artists),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = (14f * dimens.scale).coerceAtLeast(12f).sp,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = plaqueTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    StoryMatteCard(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(dimens.cardCornerRadius),
                        borderWidth = 1.4.dp,
                        contentPadding = PaddingValues(vertical = 22.dp * dimens.scale, horizontal = 10.dp * dimens.scale),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AutoFitStoryText(
                                text = formatStoryInteger(tracksAnim.value.roundToInt()),
                                maxFontSize = (42f * dimens.scale).sp,
                                minFontSize = 22.sp,
                                maxLines = 1,
                                baseStyle = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                                color = storyInk(),
                            )
                            Spacer(modifier = Modifier.height(6.dp * dimens.scale))
                            Text(
                                text = stringResource(R.string.spotlight_unique_songs),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = (14f * dimens.scale).coerceAtLeast(12f).sp,
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = storyInk(0.84f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (page.newArtistsThisPeriod > 0) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
                EnterAnimation(delay = 340) {
                    StorySolidPill(darkAccent = cyanAccent) { fg ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Explore,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(16.dp * dimens.scale),
                            )
                            Spacer(modifier = Modifier.width(6.dp * dimens.scale))
                            Text(
                                text = pluralStringResource(
                                    R.plurals.story_new_artists_chip,
                                    page.newArtistsThisPeriod,
                                    page.newArtistsThisPeriod,
                                    page.timeRangeLabel,
                                ),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textBody),
                                fontWeight = FontWeight.Bold,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 460) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.9f),
                )
            }

            if (page.comparativeText != null) {
                Spacer(modifier = Modifier.height(dimens.spacerSmall))
                EnterAnimation(delay = 520) {
                    StoryOutlinedFrame(
                        shape = RoundedCornerShape(50),
                        borderColor = storyInk(0.20f),
                        backgroundColor = LocalStoryInk.current.matteSurface,
                        borderWidth = 1.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp * dimens.scale, vertical = 5.dp),
                    ) {
                        Text(
                            text = page.comparativeText,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textLabel),
                            fontWeight = FontWeight.Medium,
                            color = storyInk(0.78f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun WeekdayVsWeekendPage(page: SpotlightStoryPage.WeekdayVsWeekend) {
    val isBalanced = page.dominantSide == "balanced"
    val isWeekend = page.dominantSide == "weekend"
    val weekdayAccent = Color(0xFF38BDF8)
    val weekendAccent = Color(0xFFF59E0B)
    val balancedAccent = Color(0xFF34D399)
    val adaptedWeekday = storyAdaptiveAccent(weekdayAccent)
    val adaptedWeekend = storyAdaptiveAccent(weekendAccent)
    val skipMotion = shouldSkipStoryMotion()

    val daysData = remember(page.dailyIntensity) {
        (0..6).map { idx -> (page.dailyIntensity.getOrNull(idx) ?: 0).coerceIn(0, 100) / 100f }
    }
    val barAnims = remember(page.dailyIntensity, skipMotion) {
        daysData.map { target -> Animatable(if (skipMotion) target.coerceAtLeast(0.08f) else 0f) }
    }
    LaunchedEffect(daysData, skipMotion) {
        if (skipMotion) {
            daysData.forEachIndexed { idx, target ->
                barAnims[idx].snapTo(target.coerceAtLeast(0.08f))
            }
        } else {
            daysData.forEachIndexed { idx, target ->
                launch {
                    delay(260L + idx * 55L)
                    barAnims[idx].animateTo(target.coerceAtLeast(0.08f), tween(620, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 445.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StorySectionHeader(
                        text = stringResource(R.string.spotlight_week_vs_weekend),
                        dimens = dimens,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isBalanced) {
                        Spacer(modifier = Modifier.height(8.dp * dimens.scale))
                        StorySolidPill(
                            darkAccent = balancedAccent,
                            horizontalPadding = 12.dp * dimens.scale,
                            verticalPadding = 5.dp * dimens.scale,
                        ) { fg ->
                            Text(
                                text = stringResource(R.string.story_balanced_schedule),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textLabel),
                                fontWeight = FontWeight.Bold,
                                color = fg,
                            )
                        }
                    }
                }
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Tinted matte comparison blocks preserve categorical color link (amber weekends, sky-blue weekdays)
            EnterAnimation(delay = 140) {
                val corner = RoundedCornerShape(dimens.cardCornerRadius)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp * dimens.scale),
                ) {
                    @Composable
                    fun DayBlock(
                        modifier: Modifier,
                        isDominant: Boolean,
                        icon: ImageVector,
                        title: String,
                        minutes: Int,
                        subtitle: String,
                        rawAccent: Color,
                        adaptedTint: Color,
                    ) {
                        val (tintedBg, tintedBorder) = storyTintedCardColors(rawAccent)
                        val cardFill = when {
                            isDominant && isStoryDark() -> lerp(Color(0xFF141720), adaptedTint, 0.16f)
                            isDominant -> tintedBg
                            else -> LocalStoryInk.current.matteSurface
                        }
                        val cardBorder = if (isDominant) adaptedTint.copy(alpha = 0.72f) else LocalStoryInk.current.matteBorder

                        StoryMatteCard(
                            modifier = modifier,
                            shape = corner,
                            backgroundColor = cardFill,
                            borderColor = cardBorder,
                            borderWidth = if (isDominant) 1.6.dp else 1.dp,
                            contentPadding = PaddingValues(14.dp * dimens.scale),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = adaptedTint,
                                    modifier = Modifier.size(20.dp * dimens.scale),
                                )
                                Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                    fontWeight = FontWeight.Bold,
                                    color = adaptedTint,
                                    maxLines = 1,
                                )
                                Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                                AutoFitStoryText(
                                    text = formatStoryInteger(minutes),
                                    maxFontSize = (36f * dimens.scale).sp,
                                    minFontSize = 20.sp,
                                    maxLines = 1,
                                    baseStyle = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                                    color = storyInk(),
                                )
                                Text(
                                    text = stringResource(R.string.spotlight_min_per_day),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.70f),
                                    maxLines = 1,
                                )
                                Spacer(modifier = Modifier.height(6.dp * dimens.scale))
                                AutoFitStoryText(
                                    text = subtitle,
                                    maxFontSize = dimens.textLabel,
                                    minFontSize = 11.sp,
                                    maxLines = 1,
                                    baseStyle = MaterialTheme.typography.labelMedium,
                                    color = if (isDominant) adaptedTint else storyInk(0.80f),
                                    fontWeight = if (isDominant) FontWeight.Bold else FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    DayBlock(
                        modifier = Modifier.weight(1f),
                        isDominant = !isWeekend && !isBalanced,
                        icon = Icons.Default.WorkOutline,
                        title = stringResource(R.string.spotlight_weekdays),
                        minutes = page.weekdayAvgMinutes,
                        subtitle = page.weekdayLabel,
                        rawAccent = weekdayAccent,
                        adaptedTint = adaptedWeekday,
                    )
                    DayBlock(
                        modifier = Modifier.weight(1f),
                        isDominant = isWeekend && !isBalanced,
                        icon = Icons.Default.Weekend,
                        title = stringResource(R.string.spotlight_weekends),
                        minutes = page.weekendAvgMinutes,
                        subtitle = page.weekendLabel,
                        rawAccent = weekendAccent,
                        adaptedTint = adaptedWeekend,
                    )
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            // Open unboxed 7-day bar equalizer seated directly on a baseline hairline rule
            EnterAnimation(delay = 280) {
                val dayLabels = listOf(
                    stringResource(R.string.spotlight_day_mon),
                    stringResource(R.string.spotlight_day_tue),
                    stringResource(R.string.spotlight_day_wed),
                    stringResource(R.string.spotlight_day_thu),
                    stringResource(R.string.spotlight_day_fri),
                    stringResource(R.string.spotlight_day_sat),
                    stringResource(R.string.spotlight_day_sun),
                )
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((84.dp * dimens.scale).coerceIn(58.dp, 102.dp)),
                        horizontalArrangement = Arrangement.spacedBy(10.dp * dimens.scale),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        barAnims.forEachIndexed { index, anim ->
                            val isWknd = index >= 5
                            val barColor = if (isWknd) adaptedWeekend else adaptedWeekday
                            val trackColor = storyInk(0.08f)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .drawBehind {
                                        val frac = anim.value.coerceIn(0.08f, 1f)
                                        val radius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                                        drawRoundRect(
                                            color = trackColor,
                                            cornerRadius = radius,
                                        )
                                        val barH = size.height * frac
                                        drawRoundRect(
                                            color = barColor,
                                            topLeft = Offset(0f, size.height - barH),
                                            size = Size(size.width, barH),
                                            cornerRadius = radius,
                                        )
                                    },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    StoryHairlineRule()
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp * dimens.scale),
                    ) {
                        dayLabels.forEachIndexed { index, label ->
                            val isWknd = index >= 5
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                fontWeight = if (isWknd) FontWeight.Bold else FontWeight.Medium,
                                color = if (isWknd) adaptedWeekend else storyInk(0.68f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 440) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun BingeSessionPage(page: SpotlightStoryPage.BingeSession) {
    val context = LocalContext.current
    val crimsonAccent = Color(0xFFFB7185)
    val adaptedCrimson = storyAdaptiveAccent(crimsonAccent)
    val skipMotion = shouldSkipStoryMotion()

    val countAnim = remember(page.bingeCount, skipMotion) {
        Animatable(if (skipMotion) page.bingeCount.toFloat() else 0f)
    }
    LaunchedEffect(page.bingeCount, skipMotion) {
        if (skipMotion) {
            countAnim.snapTo(page.bingeCount.toFloat())
        } else {
            delay(200)
            countAnim.animateTo(page.bingeCount.toFloat(), tween(900, easing = FastOutSlowInEasing))
        }
    }

    val rippleScale = if (skipMotion || shouldPauseStoryLoop()) {
        1f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "binge")
        infiniteTransition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "ripple",
        ).value
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.43f)
            val baseR = minOf(size.width, size.height) * 0.25f * rippleScale
            listOf(1f to 0.09f, 1.38f to 0.06f, 1.75f to 0.03f).forEach { (mult, alpha) ->
                drawCircle(
                    color = adaptedCrimson.copy(alpha = alpha),
                    radius = baseR * mult,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 415.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_longest_binge),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Classic Solid Ticket / Stamp Hero Plaque
            EnterAnimation(delay = 140) {
                StorySolidPlaque(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(dimens.cardCornerRadius),
                    contentPadding = PaddingValues(horizontal = 20.dp * dimens.scale, vertical = 22.dp * dimens.scale),
                ) { plaqueInk ->
                    val ticketAccent = if (isStoryDark()) Color(0xFFBE123C) else Color(0xFFFB7185)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (!page.artistImageUrl.isNullOrBlank()) {
                            HeroCoverWithFallback(
                                imageUrl = page.artistImageUrl,
                                size = (74.dp * dimens.scale).coerceIn(58.dp, 88.dp),
                                shape = CircleShape,
                                borderWidth = 2.dp,
                                borderColor = ticketAccent.copy(alpha = 0.65f),
                            )
                            Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                        } else {
                            Box(
                                modifier = Modifier
                                    .size((46.dp * dimens.scale).coerceIn(38.dp, 54.dp))
                                    .clip(CircleShape)
                                    .background(ticketAccent.copy(alpha = 0.14f))
                                    .border(1.2.dp, ticketAccent.copy(alpha = 0.45f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = null,
                                    tint = ticketAccent,
                                    modifier = Modifier.size(22.dp * dimens.scale),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp * dimens.scale))
                        }

                        AutoFitStoryText(
                            text = page.artistName,
                            maxFontSize = (32f * dimens.scale).sp,
                            minFontSize = 18.sp,
                            maxLines = 2,
                            baseStyle = MaterialTheme.typography.headlineLarge,
                            color = plaqueInk,
                        )
                        Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                        Text(
                            text = stringResource(R.string.spotlight_marathon_session),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Bold,
                            color = ticketAccent,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            // Open dual hairline-split marathon readout (no twin glass boxes)
            EnterAnimation(delay = 280) {
                val formattedDuration = remember(page.totalBingeMinutes, context) {
                    formatStoryMinutes(context, page.totalBingeMinutes)
                }
                val hairline = LocalStoryInk.current.hairline
                Column(modifier = Modifier.fillMaxWidth()) {
                    StoryHairlineRule(color = hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 14.dp * dimens.scale),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        ) {
                            AutoFitStoryText(
                                text = formatStoryInteger(countAnim.value.roundToInt()),
                                maxFontSize = (38f * dimens.scale).sp,
                                minFontSize = 20.sp,
                                maxLines = 1,
                                baseStyle = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                                color = adaptedCrimson,
                            )
                            Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                            Text(
                                text = stringResource(R.string.spotlight_tracks_in_a_row),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                color = storyInk(0.72f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(hairline),
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        ) {
                            AutoFitStoryText(
                                text = formattedDuration,
                                maxFontSize = (36f * dimens.scale).sp,
                                minFontSize = 18.sp,
                                maxLines = 1,
                                baseStyle = MaterialTheme.typography.displayMedium,
                                color = storyInk(),
                            )
                            Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                            Text(
                                text = stringResource(R.string.spotlight_straight),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                color = storyInk(0.72f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    StoryHairlineRule(color = hairline)
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 420) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun TimeOfDayVibesPage(page: SpotlightStoryPage.TimeOfDayVibes) {
    val morningLabel = stringResource(R.string.spotlight_period_morning)
    val afternoonLabel = stringResource(R.string.spotlight_period_afternoon)
    val eveningLabel = stringResource(R.string.spotlight_period_evening)
    val nightLabel = stringResource(R.string.spotlight_period_night)

    val morningColor = storyAdaptiveAccent(Color(0xFFFBBF24))
    val afternoonColor = storyAdaptiveAccent(Color(0xFF38BDF8))
    val eveningColor = storyAdaptiveAccent(Color(0xFFA78BFA))
    val nightColor = storyAdaptiveAccent(Color(0xFF818CF8))

    data class PeriodBar(
        val key: String,
        val label: String,
        val percent: Int,
        val icon: ImageVector,
        val rawColor: Color,
        val adaptedColor: Color,
    )

    val bars = remember(
        page.morningPercent,
        page.afternoonPercent,
        page.eveningPercent,
        page.nightPercent,
        morningLabel,
        afternoonLabel,
        eveningLabel,
        nightLabel,
        morningColor,
        afternoonColor,
        eveningColor,
        nightColor,
    ) {
        listOf(
            PeriodBar("morning", morningLabel, page.morningPercent, Icons.Default.WbSunny, Color(0xFFFBBF24), morningColor),
            PeriodBar("afternoon", afternoonLabel, page.afternoonPercent, Icons.Default.Headphones, Color(0xFF38BDF8), afternoonColor),
            PeriodBar("evening", eveningLabel, page.eveningPercent, Icons.Default.WbTwilight, Color(0xFFA78BFA), eveningColor),
            PeriodBar("night", nightLabel, page.nightPercent, Icons.Default.Bedtime, Color(0xFF818CF8), nightColor),
        )
    }
    val dominantBar = bars.find { it.key == page.dominantPeriod } ?: bars.maxByOrNull { it.percent } ?: bars.first()
    val skipMotion = shouldSkipStoryMotion()

    val barAnims = remember(bars, skipMotion) {
        bars.map { Animatable(if (skipMotion) (it.percent / 100f).coerceIn(0.06f, 1f) else 0f) }
    }
    LaunchedEffect(bars, skipMotion) {
        if (skipMotion) {
            bars.forEachIndexed { idx, bar ->
                barAnims[idx].snapTo((bar.percent / 100f).coerceIn(0.06f, 1f))
            }
        } else {
            bars.forEachIndexed { idx, bar ->
                val target = (bar.percent / 100f).coerceIn(0.06f, 1f)
                launch {
                    delay(200L + idx * 70L)
                    barAnims[idx].animateTo(target, tween(700, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val hairline = LocalStoryInk.current.hairline

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 435.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_when_you_listen),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(dimens.spacerSmall))

            EnterAnimation(delay = 100) {
                StorySolidPill(darkAccent = dominantBar.rawColor) { fg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = dominantBar.icon,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(16.dp * dimens.scale),
                        )
                        Spacer(modifier = Modifier.width(6.dp * dimens.scale))
                        Text(
                            text = stringResource(R.string.story_period_listener_format, dominantBar.label),
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Bold,
                            color = fg,
                        )
                    }
                }
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Open hairline-ruled timeline ledger (replaces 4 stacked glass cards)
            Column(modifier = Modifier.fillMaxWidth()) {
                StoryHairlineRule(color = hairline)
                bars.forEachIndexed { index, item ->
                    val isDominant = item.key == dominantBar.key
                    EnterAnimation(delay = 180 + index * 70) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isDominant) {
                                        Modifier.background(item.adaptedColor.copy(alpha = if (isStoryDark()) 0.12f else 0.08f))
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 12.dp * dimens.scale, vertical = 12.dp * dimens.scale),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = null,
                                        tint = item.adaptedColor,
                                        modifier = Modifier.size(18.dp * dimens.scale),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp * dimens.scale))
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = dimens.textBody),
                                        fontWeight = if (isDominant) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = storyInk(),
                                    )
                                }
                                Text(
                                    text = formatStoryPercent(item.percent),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = dimens.textBody,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.Black,
                                    color = item.adaptedColor,
                                )
                            }
                            Spacer(modifier = Modifier.height(7.dp * dimens.scale))
                            val track = storyInk(0.09f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp * dimens.scale)
                                    .clip(RoundedCornerShape(50))
                                    .background(track)
                                    .drawBehind {
                                        val frac = barAnims[index].value.coerceIn(0f, 1f)
                                        if (frac > 0f) {
                                            drawRoundRect(
                                                color = item.adaptedColor,
                                                size = Size(size.width * frac, size.height),
                                                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                                            )
                                        }
                                    },
                            )
                        }
                        StoryHairlineRule(color = hairline)
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 500) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

// ─────────────────────────────────────────────
// ACT 3: CLIMAX (MOOD & PERSONALITY)
// ─────────────────────────────────────────────

@Composable
fun AudioMoodPage(page: SpotlightStoryPage.AudioMood) {
    val moodKey = page.moodKey.ifBlank { page.dominantMood }
    val rawMoodColor = remember(moodKey) {
        when (moodKey) {
            "Euphoric" -> Color(0xFFFBBF24)
            "Joyful" -> Color(0xFF34D399)
            "Intense" -> Color(0xFFEF4444)
            "Melancholic" -> Color(0xFF60A5FA)
            "Acoustic Soul" -> Color(0xFFF59E0B)
            "Rhythm-Driven" -> Color(0xFFF472B6)
            "High Energy" -> Color(0xFFF97316)
            "Positive Vibes" -> Color(0xFF22D3EE)
            else -> Color(0xFFA78BFA)
        }
    }
    val adaptedMood = storyAdaptiveAccent(rawMoodColor)
    val skipMotion = shouldSkipStoryMotion()

    val axes = remember(
        page.energyPercent,
        page.valencePercent,
        page.danceabilityPercent,
        page.acousticnessPercent,
    ) {
        listOf(
            page.energyPercent.coerceIn(0, 100) / 100f,
            page.valencePercent.coerceIn(0, 100) / 100f,
            page.danceabilityPercent.coerceIn(0, 100) / 100f,
            page.acousticnessPercent.coerceIn(0, 100) / 100f,
        )
    }
    val radarAnim = remember(axes, skipMotion) { Animatable(if (skipMotion) 1f else 0f) }
    LaunchedEffect(axes, skipMotion) {
        if (skipMotion) {
            radarAnim.snapTo(1f)
        } else {
            delay(200)
            radarAnim.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val radarSize = minOf(dimens.usableHeight * 0.30f, dimens.usableWidth * 0.48f, 168.dp).coerceIn(112.dp, 168.dp)
        val hairline = LocalStoryInk.current.hairline

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 445.dp) { isCompactFallback ->
            // Anchored header with testTag to assert zero vertical jump during entrance
            Box(modifier = Modifier.testTag("story_mood_header")) {
                EnterAnimation(delay = 0) {
                    StorySectionHeader(
                        text = stringResource(R.string.spotlight_sound_profile),
                        dimens = dimens,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp * dimens.scale))

            EnterAnimation(delay = 100) {
                StorySolidPill(
                    darkAccent = rawMoodColor,
                    horizontalPadding = 18.dp * dimens.scale,
                    verticalPadding = 7.dp * dimens.scale,
                ) { fg ->
                    Text(
                        text = page.dominantMood,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textTitle),
                        fontWeight = FontWeight.ExtraBold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerSmall))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // 4-axis diamond radar visualization with vertex labels (Top=Energy, Right=Positivity, Bottom=Danceability, Left=Acoustic)
            EnterAnimation(delay = 180) {
                val gridLine = storyInk(0.16f)
                val axisAngles = remember { listOf(-90f, 0f, 90f, 180f) }
                val axisColors = listOf(
                    storyAdaptiveAccent(Color(0xFFF97316)),
                    storyAdaptiveAccent(Color(0xFFFBBF24)),
                    storyAdaptiveAccent(Color(0xFFEC4899)),
                    storyAdaptiveAccent(Color(0xFF38BDF8)),
                )
                val axisLabelSize = (10.5f * dimens.scale).coerceIn(10f, 12.5f).sp
                val labeledBoxW = (radarSize + 132.dp).coerceAtMost(dimens.usableWidth)
                val labeledBoxH = radarSize + 52.dp * dimens.scale

                Box(
                    modifier = Modifier.width(labeledBoxW).height(labeledBoxH),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(radarSize)) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxRadius = size.minDimension * 0.44f

                        listOf(0.35f, 0.68f, 1f).forEach { ring ->
                            val ringPath = Path()
                            axisAngles.forEachIndexed { idx, deg ->
                                val rad = Math.toRadians(deg.toDouble())
                                val pt = Offset(
                                    center.x + cos(rad).toFloat() * maxRadius * ring,
                                    center.y + sin(rad).toFloat() * maxRadius * ring,
                                )
                                if (idx == 0) ringPath.moveTo(pt.x, pt.y) else ringPath.lineTo(pt.x, pt.y)
                            }
                            ringPath.close()
                            drawPath(ringPath, color = gridLine, style = Stroke(width = 1.dp.toPx()))
                        }

                        axisAngles.forEach { deg ->
                            val rad = Math.toRadians(deg.toDouble())
                            val end = Offset(
                                center.x + cos(rad).toFloat() * maxRadius,
                                center.y + sin(rad).toFloat() * maxRadius,
                            )
                            drawLine(color = gridLine, start = center, end = end, strokeWidth = 1.dp.toPx())
                        }

                        val t = radarAnim.value
                        val valuePath = Path()
                        val vertices = axisAngles.mapIndexed { idx, deg ->
                            val v = (axes[idx] * t).coerceAtLeast(0.12f)
                            val rad = Math.toRadians(deg.toDouble())
                            Offset(
                                center.x + cos(rad).toFloat() * maxRadius * v,
                                center.y + sin(rad).toFloat() * maxRadius * v,
                            )
                        }
                        vertices.forEachIndexed { idx, pt ->
                            if (idx == 0) valuePath.moveTo(pt.x, pt.y) else valuePath.lineTo(pt.x, pt.y)
                        }
                        valuePath.close()
                        drawPath(valuePath, color = adaptedMood.copy(alpha = 0.24f))
                        drawPath(valuePath, color = adaptedMood, style = Stroke(width = 2.2.dp.toPx()))

                        vertices.forEachIndexed { idx, pt ->
                            drawCircle(color = axisColors[idx], radius = 4.5.dp.toPx(), center = pt)
                        }
                    }

                    Text(
                        text = stringResource(R.string.spotlight_mood_energy),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = axisLabelSize),
                        fontWeight = FontWeight.Bold,
                        color = axisColors[0],
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    Text(
                        text = stringResource(R.string.spotlight_mood_positivity),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = axisLabelSize),
                        fontWeight = FontWeight.Bold,
                        color = axisColors[1],
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                    Text(
                        text = stringResource(R.string.spotlight_mood_danceability),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = axisLabelSize),
                        fontWeight = FontWeight.Bold,
                        color = axisColors[2],
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    Text(
                        text = stringResource(R.string.spotlight_mood_acoustic),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = axisLabelSize),
                        fontWeight = FontWeight.Bold,
                        color = axisColors[3],
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            // Open hairline spec sheet 2x2 table with swatch dots linking vertices to numbers
            val metricItems = listOf(
                Triple(stringResource(R.string.spotlight_mood_energy), page.energyPercent, Color(0xFFF97316)),
                Triple(stringResource(R.string.spotlight_mood_positivity), page.valencePercent, Color(0xFFFBBF24)),
                Triple(stringResource(R.string.spotlight_mood_danceability), page.danceabilityPercent, Color(0xFFEC4899)),
                Triple(stringResource(R.string.spotlight_mood_acoustic), page.acousticnessPercent, Color(0xFF38BDF8)),
            )
            EnterAnimation(delay = 280) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StoryHairlineRule(color = hairline)
                    metricItems.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            pair.forEachIndexed { idx, (label, pct, rawTint) ->
                                val adapted = storyAdaptiveAccent(rawTint)
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp * dimens.scale, vertical = 10.dp * dimens.scale),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp * dimens.scale)
                                                .clip(CircleShape)
                                                .background(adapted),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textLabel),
                                            fontWeight = FontWeight.SemiBold,
                                            color = storyInk(0.86f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = formatStoryPercent(pct),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = dimens.textBody,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        fontWeight = FontWeight.Black,
                                        color = adapted,
                                        maxLines = 1,
                                    )
                                }
                                if (idx == 0) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .fillMaxHeight()
                                            .background(hairline),
                                    )
                                }
                            }
                        }
                        StoryHairlineRule(color = hairline)
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 440) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun PersonalityPage(page: SpotlightStoryPage.Personality) {
    val (personalityIcon, rawColor) = remember(page.personalityKey) {
        getPersonalityAssets(page.personalityKey)
    }
    val adaptedColor = storyAdaptiveAccent(rawColor)
    val skipMotion = shouldSkipStoryMotion()

    val rotation = if (skipMotion || shouldPauseStoryLoop()) {
        36f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "personalityHalo")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(22000, easing = LinearEasing)),
            label = "rotation",
        ).value
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.38f)
            val radius = minOf(size.width, size.height) * 0.52f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        adaptedColor.copy(alpha = 0.22f),
                        adaptedColor.copy(alpha = 0.06f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 425.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_listening_personality),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Dual seamless orbiting halo + crisp solid medallion center
            EnterAnimation(delay = 140) {
                val badgeOuterSize = minOf(132.dp * dimens.scale, dimens.usableHeight * 0.28f).coerceIn(92.dp, 150.dp)
                val badgeInnerSize = badgeOuterSize * 0.74f

                Box(
                    modifier = Modifier.size(badgeOuterSize),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = rotation },
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.22f to adaptedColor.copy(alpha = 0.72f),
                                0.50f to Color.Transparent,
                                0.75f to adaptedColor.copy(alpha = 0.42f),
                                1.0f to Color.Transparent,
                                center = center,
                            ),
                            radius = size.minDimension / 2f - 2.dp.toPx(),
                            center = center,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .size(badgeOuterSize * 0.86f)
                            .graphicsLayer { rotationZ = -rotation * 0.6f },
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val r = size.minDimension / 2f - 2.dp.toPx()
                        drawCircle(
                            color = adaptedColor.copy(alpha = 0.30f),
                            radius = r,
                            center = center,
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 12f), 0f),
                            ),
                        )
                    }

                    StorySolidPlaque(
                        modifier = Modifier.size(badgeInnerSize),
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                    ) { plaqueInk ->
                        Icon(
                            imageVector = personalityIcon,
                            contentDescription = null,
                            tint = plaqueInk,
                            modifier = Modifier.size(badgeInnerSize * 0.48f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 280) {
                AutoFitStoryText(
                    text = page.personalityType,
                    maxFontSize = (36f * dimens.scale).sp,
                    minFontSize = 22.sp,
                    maxLines = 2,
                    baseStyle = MaterialTheme.typography.headlineLarge,
                    color = adaptedColor,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            // Classic magazine left-rule manifesto block (instead of boxed glass card)
            EnterAnimation(delay = 400) {
                StoryPullQuoteBlock(
                    accentColor = rawColor,
                    modifier = Modifier.fillMaxWidth(0.92f),
                ) {
                    Text(
                        text = page.description,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = dimens.textBody,
                            lineHeight = (dimens.textBody.value * 1.42f).sp,
                        ),
                        color = storyInk(0.88f),
                        textAlign = TextAlign.Start,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 520) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

private fun getPersonalityAssets(key: String): Pair<ImageVector, Color> =
    when (key) {
        "Hip Hop Head" -> Icons.Default.Mic to Color(0xFFF472B6)
        "Pop Icon" -> Icons.Default.Star to Color(0xFFFBBF24)
        "Rock Star" -> Icons.Default.Album to Color(0xFFEF4444)
        "Metalhead" -> Icons.Default.FlashOn to Color(0xFFDC2626)
        "R&B Soul" -> Icons.Default.Favorite to Color(0xFFEC4899)
        "Electronic Voyager" -> Icons.Default.GraphicEq to Color(0xFF22D3EE)
        "Jazz Cat" -> Icons.AutoMirrored.Filled.QueueMusic to Color(0xFFF59E0B)
        "Maestro" -> Icons.Default.Piano to Color(0xFFA78BFA)
        "Indie Spirit" -> Icons.Default.Explore to Color(0xFF34D399)
        "Party Starter" -> Icons.Default.Celebration to Color(0xFFF472B6)
        "Intense Soul" -> Icons.Default.Bolt to Color(0xFFEF4444)
        "Peaceful Optimist" -> Icons.Default.Spa to Color(0xFF34D399)
        "Deep Thinker" -> Icons.Default.SelfImprovement to Color(0xFF60A5FA)
        "Dance Floor Regular" -> Icons.Default.MusicNote to Color(0xFFF59E0B)
        "Balanced Enthusiast" -> Icons.Default.Balance to Color(0xFFA78BFA)
        "The Explorer" -> Icons.Default.Explore to Color(0xFF22D3EE)
        "The Melophile" -> Icons.Default.Psychology to Color(0xFFC4B5FD)
        else -> Icons.Default.Psychology to Color(0xFFC4B5FD)
    }

// ─────────────────────────────────────────────
// ACT 4: RESOLUTION (BADGES, LEVEL, TITLE, CONCLUSION)
// ─────────────────────────────────────────────

@Composable
fun BadgesEarnedPage(page: SpotlightStoryPage.BadgesEarned) {
    fun categoryColor(cat: String): Color = when (cat) {
        "MILESTONE" -> Color(0xFFF59E0B)
        "TIME" -> Color(0xFF34D399)
        "STREAK" -> Color(0xFFEF4444)
        "DISCOVERY" -> Color(0xFF60A5FA)
        "ENGAGEMENT" -> Color(0xFFA78BFA)
        "LEVEL" -> Color(0xFFFBBF24)
        else -> Color(0xFF818CF8)
    }

    val trophyAccent = Color(0xFFFBBF24)
    val adaptedTrophy = storyAdaptiveAccent(trophyAccent)
    val skipMotion = shouldSkipStoryMotion()
    val shimmer = if (skipMotion || shouldPauseStoryLoop()) {
        0.9f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "trophy")
        infiniteTransition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "shimmer",
        ).value
    }

    val visibleBadges = remember(page.badges) { page.badges.take(6) }
    var selectedBadgeIndex by remember(page.badges) { mutableStateOf<Int?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.22f)
            val r = minOf(size.width, size.height) * 0.42f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(adaptedTrophy.copy(alpha = 0.22f * shimmer), Color.Transparent),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 450.dp) { isCompactFallback ->
            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(0.45f))
            }

            EnterAnimation(delay = 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = adaptedTrophy,
                        modifier = Modifier.size(26.dp * dimens.scale),
                    )
                    Spacer(modifier = Modifier.width(8.dp * dimens.scale))
                    StorySectionHeader(
                        text = stringResource(R.string.spotlight_badges_earned),
                        dimens = dimens,
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (isCompactFallback) dimens.spacerSmall else dimens.spacerMedium * 1.1f))

            // Crisp opaque matte trophy plaques with clear headroom for NEW pill on compact widths
            EnterAnimation(delay = 140) {
                val cardMinHeight = if (visibleBadges.size > 4) {
                    (101.dp * dimens.scale).coerceIn(90.dp, 118.dp)
                } else {
                    (120.dp * dimens.scale).coerceIn(98.dp, 136.dp)
                }
                val indexedBadges = visibleBadges.mapIndexed { idx, entry -> idx to entry }

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp * dimens.scale),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    indexedBadges.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp * dimens.scale),
                        ) {
                            row.forEach { (globalIndex, entry) ->
                                val rawAccent = categoryColor(entry.category)
                                val adaptedCat = storyAdaptiveAccent(rawAccent)
                                val resolvedId = remember(entry) { resolveStoryBadgeId(entry) }
                                val modelBadge = remember(entry, resolvedId) {
                                    Badge(
                                        badgeId = resolvedId,
                                        name = entry.name,
                                        description = entry.description,
                                        iconName = entry.iconName,
                                        category = entry.category,
                                        isEarned = true,
                                        stars = entry.stars.coerceIn(1, 5),
                                    )
                                }
                                val isSelected = selectedBadgeIndex == globalIndex

                                StoryMatteCard(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(cardMinHeight),
                                    shape = RoundedCornerShape(16.dp * dimens.scale),
                                    borderColor = if (isSelected) adaptedCat.copy(alpha = 0.72f) else Color.Transparent,
                                    borderWidth = if (isSelected) 1.4.dp else 0.dp,
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .clickable(role = Role.Button) {
                                                    selectedBadgeIndex = if (isSelected) null else globalIndex
                                                }
                                                .semantics {
                                                    contentDescription = "${entry.name}. ${entry.description}"
                                                },
                                        )

                                        if (entry.isNewThisPeriod) {
                                            StorySolidPill(
                                                darkAccent = Color(0xFF10B981),
                                                horizontalPadding = 5.dp,
                                                verticalPadding = 1.5.dp,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 6.dp, end = 6.dp),
                                            ) { newFg ->
                                                Text(
                                                    text = stringResource(R.string.story_new_badge),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                    ),
                                                    color = newFg,
                                                )
                                            }
                                        }

                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(top = 14.dp, bottom = 8.dp, start = 8.dp, end = 8.dp),
                                        ) {
                                            val medallionSize = if (dimens.isCompactWidth) {
                                                35.dp
                                            } else {
                                                (44.dp * dimens.scale).coerceIn(36.dp, 54.dp)
                                            }
                                            val emblemSize = if (dimens.isCompactWidth) {
                                                23.dp
                                            } else {
                                                (30.dp * dimens.scale).coerceIn(24.dp, 38.dp)
                                            }
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(medallionSize)
                                                    .clip(CircleShape)
                                                    .background(
                                                        rawAccent.copy(alpha = if (isStoryDark()) 0.12f else 0.09f)
                                                    ),
                                            ) {
                                                BadgeEmblem(
                                                    badge = modelBadge,
                                                    intrinsicColor = getUniqueBadgeColor(resolvedId),
                                                    modifier = Modifier
                                                        .size(emblemSize)
                                                        .testTag("story_badge_emblem_$globalIndex"),
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(5.dp * dimens.scale))
                                            Text(
                                                text = entry.name,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontSize = (12f * dimens.scale).coerceIn(11f, 14f).sp,
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = storyInk(),
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(modifier = Modifier.height(3.dp * dimens.scale))
                                            Row(
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                repeat(entry.stars.coerceIn(1, 5)) {
                                                    Icon(
                                                        imageVector = Icons.Default.Star,
                                                        contentDescription = null,
                                                        tint = adaptedTrophy,
                                                        modifier = Modifier.size(11.dp * dimens.scale),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (row.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isCompactFallback) dimens.spacerSmall else dimens.spacerMedium * 1.15f))

            val selectedBadge = selectedBadgeIndex?.let { visibleBadges.getOrNull(it) }
            if (selectedBadge != null) {
                val rarityLabel = GamificationEngine.getRarity(resolveStoryBadgeId(selectedBadge)).label
                StoryOutlinedFrame(
                    shape = RoundedCornerShape(dimens.cardCornerRadius * 0.7f),
                    borderColor = adaptedTrophy.copy(alpha = 0.45f),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${selectedBadge.name} · ${stringResource(R.string.story_badge_rarity_stars, rarityLabel, selectedBadge.stars)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = adaptedTrophy,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = selectedBadge.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = storyInk(0.86f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                EnterAnimation(delay = 320) {
                    StorySolidPill(darkAccent = trophyAccent) { fg ->
                        Text(
                            text = stringResource(R.string.spotlight_badges_count, page.totalEarned, page.totalPossible),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Bold,
                            color = fg,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (isCompactFallback) dimens.spacerSmall else dimens.spacerMedium * 0.9f))

                EnterAnimation(delay = 420) {
                    StoryNarrativeQuote(
                        text = page.conversationalText,
                        dimens = dimens,
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(0.92f),
                    )
                }
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(0.55f))
            }
        }
    }
}

private fun resolveStoryBadgeId(entry: SpotlightStoryPage.BadgesEarned.BadgeEntry): String {
    if (entry.badgeId.isNotBlank()) return entry.badgeId
    return when {
        entry.category == "TIME" -> "hours_100"
        entry.category == "STREAK" -> "streak_30"
        entry.category == "DISCOVERY" -> "artists_100"
        entry.category == "ENGAGEMENT" -> "night_owl"
        entry.category == "LEVEL" -> "level_25"
        entry.iconName == "star" -> "plays_1000"
        else -> "plays_100"
    }
}

@Composable
fun LevelUpPage(page: SpotlightStoryPage.LevelUp) {
    val tier = remember(page.currentLevel) { LevelTier.of(page.currentLevel) }
    val rawAccent = tier.accent
    val adaptedAccent = storyAdaptiveAccent(rawAccent)
    val skipMotion = shouldSkipStoryMotion()

    val levelAnim = remember(page.currentLevel, skipMotion) {
        Animatable(if (skipMotion) page.currentLevel.toFloat() else 0f)
    }
    val progressAnim = remember(page.levelProgress, skipMotion) {
        Animatable(if (skipMotion) page.levelProgress.coerceIn(0f, 1f) else 0f)
    }

    LaunchedEffect(page.currentLevel, page.levelProgress, skipMotion) {
        if (skipMotion) {
            levelAnim.snapTo(page.currentLevel.toFloat())
            progressAnim.snapTo(page.levelProgress.coerceIn(0f, 1f))
        } else {
            launch { levelAnim.animateTo(page.currentLevel.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
            launch {
                delay(280)
                progressAnim.animateTo(page.levelProgress.coerceIn(0f, 1f), tween(850, easing = FastOutSlowInEasing))
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.42f)
            val r = minOf(size.width, size.height) * 0.48f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(adaptedAccent.copy(alpha = 0.22f), Color.Transparent),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 420.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_level_up),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Open monumental level figure + Solid tier badge
            EnterAnimation(delay = 140) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.spotlight_level_label),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = dimens.textLabel,
                            letterSpacing = 3.sp,
                        ),
                        fontWeight = FontWeight.Bold,
                        color = adaptedAccent,
                    )
                    AutoFitStoryText(
                        text = formatStoryInteger(levelAnim.value.roundToInt()),
                        maxFontSize = (dimens.textDisplay.value * 1.05f).sp,
                        minFontSize = 44.sp,
                        maxLines = 1,
                        baseStyle = MaterialTheme.typography.displayLarge,
                        color = storyInk(),
                    )
                    Spacer(modifier = Modifier.height(6.dp * dimens.scale))
                    StorySolidPill(
                        darkAccent = rawAccent,
                        horizontalPadding = 16.dp * dimens.scale,
                        verticalPadding = 7.dp * dimens.scale,
                    ) { fg ->
                        Text(
                            text = page.currentTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Bold,
                            color = fg,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerLarge))

            // Outlined architectural XP ruler plaque with clean level-window math and boosted dark ink
            EnterAnimation(delay = 280) {
                val xpSubInk = if (isStoryDark()) lerp(adaptedAccent, Color.White, 0.35f) else adaptedAccent
                val xpRemaining = (page.xpForNextLevel - page.totalXp).coerceAtLeast(0L)
                StoryOutlinedFrame(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(dimens.cardCornerRadius),
                    borderColor = storyInk(0.28f),
                    borderWidth = 1.4.dp,
                    contentPadding = PaddingValues(horizontal = 18.dp * dimens.scale, vertical = 16.dp * dimens.scale),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.spotlight_total_xp_format,
                                    formatStoryLong(page.totalXp),
                                ),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = dimens.textBody,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.Bold,
                                color = storyInk(),
                            )
                            Text(
                                text = formatStoryPercent((page.levelProgress.coerceIn(0f, 1f) * 100).roundToInt()),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = dimens.textBody,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.Black,
                                color = xpSubInk,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                        val track = storyInk(0.12f)
                        val tickColor = storyInk(0.22f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp * dimens.scale)
                                .clip(RoundedCornerShape(50))
                                .background(track)
                                .drawBehind {
                                    val frac = progressAnim.value.coerceIn(0f, 1f)
                                    val fillX = size.width * frac
                                    if (frac > 0f) {
                                        drawRoundRect(
                                            color = adaptedAccent,
                                            size = Size(fillX, size.height),
                                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                                        )
                                    }
                                },
                        )
                        // Subtle external quarter ruler pips directly below bar so all 3 quarters read cleanly without cutting the fill
                        Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
                            listOf(0.25f, 0.50f, 0.75f).forEach { stop ->
                                val x = size.width * stop
                                drawLine(
                                    color = tickColor,
                                    start = Offset(x, 2.dp.toPx()),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1.2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (xpRemaining > 0L) {
                                val nextLevel = page.currentLevel + 1
                                val remText = if (xpRemaining >= 1000L) {
                                    stringResource(R.string.spotlight_xp_remaining_k, xpRemaining / 1000.0, nextLevel)
                                } else {
                                    stringResource(R.string.spotlight_xp_remaining, xpRemaining.toInt(), nextLevel)
                                }
                                Text(
                                    text = remText,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = dimens.textLabel,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = storyInk(0.76f),
                                )
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }
                            if (page.xpEarnedThisPeriod > 0) {
                                val xpGainText = if (page.xpEarnedThisPeriod >= 1000) {
                                    stringResource(R.string.spotlight_xp_format_k, page.xpEarnedThisPeriod / 1000.0)
                                } else {
                                    stringResource(R.string.spotlight_xp_format, page.xpEarnedThisPeriod)
                                }
                                Text(
                                    text = xpGainText,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = dimens.textLabel,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = xpSubInk,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 420) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun TitleEarnedPage(page: SpotlightStoryPage.TitleEarned) {
    val titleKey = page.titleKey.ifBlank { page.newTitle }
    val rawColor = remember(titleKey) {
        when (titleKey) {
            "Sound God" -> Color(0xFFFBBF24)
            "Audiophile" -> Color(0xFFEC4899)
            "Music Legend" -> Color(0xFFF43F5E)
            "Music Connoisseur" -> Color(0xFFA855F7)
            "Dedicated Listener" -> Color(0xFF818CF8)
            "Music Enthusiast" -> Color(0xFF38BDF8)
            "Music Fan" -> Color(0xFF22D3EE)
            "Casual Listener" -> Color(0xFF34D399)
            else -> Color(0xFF94A3B8)
        }
    }
    val adaptedColor = storyAdaptiveAccent(rawColor)
    val skipMotion = shouldSkipStoryMotion()
    val density = LocalDensity.current
    val initialShiftPx = with(density) { 20.dp.toPx() }

    val newTitleAlpha = remember(skipMotion) { Animatable(if (skipMotion) 1f else 0f) }
    val newTitleOffset = remember(skipMotion, initialShiftPx) {
        Animatable(if (skipMotion) 0f else initialShiftPx)
    }

    LaunchedEffect(skipMotion) {
        if (skipMotion) {
            newTitleAlpha.snapTo(1f)
            newTitleOffset.snapTo(0f)
        } else {
            delay(260)
            launch { newTitleAlpha.animateTo(1f, tween(580, easing = FastOutSlowInEasing)) }
            launch { newTitleOffset.animateTo(0f, tween(580, easing = FastOutSlowInEasing)) }
        }
    }

    val haloPulse = if (skipMotion || shouldPauseStoryLoop()) {
        1f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "titleHalo")
        infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "halo",
        ).value
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val hairline = LocalStoryInk.current.hairline

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 435.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_new_title),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            if (page.previousTitle != page.newTitle) {
                EnterAnimation(delay = 100) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StoryOutlinedFrame(
                            shape = RoundedCornerShape(50),
                            borderColor = storyInk(0.24f),
                            borderWidth = 1.dp,
                            contentPadding = PaddingValues(horizontal = 16.dp * dimens.scale, vertical = 6.dp * dimens.scale),
                        ) {
                            Text(
                                text = page.previousTitle,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = dimens.textBody,
                                    textDecoration = TextDecoration.LineThrough,
                                ),
                                color = storyInk(0.58f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp * dimens.scale))
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = null,
                            tint = adaptedColor.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp * dimens.scale),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(dimens.spacerSmall))
            }

            // Ceremonial Solid Invert Banner Plaque with matched rounded-rect perimeter aura & hairline halo
            val revealHeight = (148.dp * dimens.scale).coerceIn(114.dp, 174.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(revealHeight),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth(0.95f)
                        .height(revealHeight * 0.88f)
                        .testTag("story_title_halo")
                        .graphicsLayer {
                            scaleX = haloPulse
                            scaleY = haloPulse
                        },
                ) {
                    val cornerPx = (dimens.cardCornerRadius + 6.dp).toPx()
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                adaptedColor.copy(alpha = 0.24f),
                                adaptedColor.copy(alpha = 0.08f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = maxOf(size.width, size.height) * 0.58f,
                        ),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                    )
                    drawRoundRect(
                        color = adaptedColor.copy(alpha = 0.36f),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                }

                StorySolidPlaque(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .graphicsLayer {
                            alpha = newTitleAlpha.value
                            translationY = newTitleOffset.value
                        },
                    shape = RoundedCornerShape(dimens.cardCornerRadius),
                    borderColor = adaptedColor.copy(alpha = 0.50f),
                    contentPadding = PaddingValues(horizontal = 20.dp * dimens.scale, vertical = 20.dp * dimens.scale),
                ) { plaqueInk ->
                    AutoFitStoryText(
                        text = page.newTitle,
                        maxFontSize = (34f * dimens.scale).sp,
                        minFontSize = 20.sp,
                        maxLines = 2,
                        baseStyle = MaterialTheme.typography.headlineLarge,
                        color = plaqueInk,
                    )
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            // Open hairline-split milestone strip (drops Lv/Level redundancy)
            EnterAnimation(delay = 320) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StoryHairlineRule(color = hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 12.dp * dimens.scale),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = stringResource(R.string.spotlight_lv_format, page.currentLevel),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = dimens.textTitle,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.Black,
                                color = adaptedColor,
                                maxLines = 1,
                            )
                            Text(
                                text = stringResource(R.string.spotlight_milestone_tier),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                color = storyInk(0.68f),
                                maxLines = 1,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(hairline),
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            AutoFitStoryText(
                                text = formatStoryInteger(page.uniqueArtists),
                                maxFontSize = dimens.textTitle,
                                minFontSize = 16.sp,
                                maxLines = 1,
                                baseStyle = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Black,
                                color = storyInk(),
                            )
                            Text(
                                text = stringResource(R.string.spotlight_artists_discovered),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                color = storyInk(0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    StoryHairlineRule(color = hairline)
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 460) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (!isCompactFallback) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConclusionPage(
    page: SpotlightStoryPage.Conclusion,
    itemCount: Int = 5,
) {
    val context = LocalContext.current
    val ink = LocalStoryInk.current
    val (personalityIcon, rawPersonalityColor) = remember(page.personalityKey) {
        getPersonalityAssets(page.personalityKey)
    }
    val adaptedPersonality = storyAdaptiveAccent(rawPersonalityColor)
    val artists = page.topArtists.take(itemCount)
    val songs = page.topSongs.take(itemCount)
    val genres = page.topGenres.take(3)
    val headingText = remember(page.timeRange, context) {
        SpotlightPoetry.getHeading(context, page.timeRange)
    }
    val closingResId = remember(page.timeRange) {
        when (page.timeRange) {
            TimeRange.THIS_WEEK -> R.string.spotlight_conclusion_closing_week
            TimeRange.THIS_MONTH -> R.string.spotlight_conclusion_closing_month
            TimeRange.ALL_TIME -> R.string.spotlight_conclusion_closing_all_time
            else -> R.string.spotlight_conclusion_closing
        }
    }
    val isDenseList = itemCount > 5
    val emerald = storyAdaptiveAccent(Color(0xFF34D399))
    val gold = storyAdaptiveAccent(Color(0xFFFBBF24))

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        ResponsiveStoryStage(
            dimens = dimens,
            minNaturalHeight = if (isDenseList) 495.dp else 430.dp,
        ) { isCompactFallback ->
            Column(
                modifier = if (isCompactFallback) {
                    Modifier.fillMaxWidth()
                } else {
                    Modifier.fillMaxSize()
                },
                horizontalAlignment = Alignment.Start,
            ) {
                if (!isCompactFallback) {
                    Spacer(modifier = Modifier.weight(0.36f))
                }

                // Editorial Masthead: Archetype + Headline left, High-Contrast Time Seal right
                EnterAnimation(delay = 0) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp * dimens.scale),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = personalityIcon,
                                        contentDescription = null,
                                        tint = adaptedPersonality,
                                        modifier = Modifier.size((13.5f * dimens.scale).coerceAtLeast(12f).dp),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = page.personalityType,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontSize = (12f * dimens.scale).coerceAtLeast(10.5f).sp,
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = adaptedPersonality,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp * dimens.scale))
                                val mastheadSize = (22f * dimens.scale).coerceIn(18.5f, 28f).sp
                                Text(
                                    text = headingText,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = mastheadSize,
                                        lineHeight = (mastheadSize.value * 1.12f).sp,
                                    ),
                                    fontWeight = ink.headlineWeight ?: FontWeight.Bold,
                                    color = storyInk(),
                                    textAlign = TextAlign.Start,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            StorySolidPlaque(
                                backgroundColor = if (ink.isDark) Color(0xFFF1ECE2) else ink.plaqueBackground,
                                shape = RoundedCornerShape((13f * ink.cornerRadiusScale * dimens.scale).dp),
                                contentPadding = PaddingValues(
                                    horizontal = 12.dp * dimens.scale,
                                    vertical = 7.dp * dimens.scale,
                                ),
                            ) { plaqueInk ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    AutoFitStoryText(
                                        text = formatStoryInteger(page.totalMinutes),
                                        maxFontSize = (20.5f * dimens.scale).coerceIn(17f, 27f).sp,
                                        minFontSize = 14.sp,
                                        maxLines = 1,
                                        baseStyle = MaterialTheme.typography.titleLarge.copy(
                                            fontFeatureSettings = "tnum",
                                        ),
                                        fontWeight = FontWeight.Black,
                                        color = plaqueInk,
                                    )
                                    Text(
                                        text = stringResource(R.string.spotlight_listened_minutes),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = (9.8f * dimens.scale).coerceAtLeast(9f).sp,
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = plaqueInk.copy(alpha = 0.72f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        if (genres.isNotEmpty()) {
                            Spacer(modifier = Modifier.height((if (isDenseList) 7.dp else 10.dp) * dimens.scale))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp * dimens.scale, Alignment.Start),
                                verticalArrangement = Arrangement.spacedBy(4.dp * dimens.scale),
                            ) {
                                genres.forEachIndexed { idx, genre ->
                                    if (idx > 0) {
                                        Text(
                                            text = "\u2022",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontSize = (11.5f * dimens.scale).coerceAtLeast(10.5f).sp,
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = adaptedPersonality.copy(alpha = 0.88f),
                                        )
                                    }
                                    Text(
                                        text = genre,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = (11.5f * dimens.scale).coerceAtLeast(10f).sp,
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = storyInk(if (ink.isDark) 0.78f else 0.84f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(
                    modifier = Modifier.height(
                        ((if (isDenseList) 12.dp else 20.dp) * dimens.scale).coerceIn(10.dp, 26.dp),
                    ),
                )

                // Visual Centerpiece + Clean Index Charts
                if (artists.isNotEmpty() || songs.isNotEmpty()) {
                    EnterAnimation(delay = 140) {
                        val hasBoth = artists.isNotEmpty() && songs.isNotEmpty()
                        val columnGap = (if (isDenseList) 12.dp else 16.dp) * dimens.scale
                        val artistEntries = remember(artists) { artists.map { it.name to it.imageUrl } }
                        val songEntries = remember(songs) { songs.map { it.title to it.imageUrl } }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(columnGap),
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (artistEntries.isNotEmpty()) {
                                ConclusionChartColumn(
                                    heading = stringResource(R.string.spotlight_conclusion_top_artists),
                                    entries = artistEntries,
                                    accentColor = emerald,
                                    isCircularArt = true,
                                    isWideSingleColumn = !hasBoth,
                                    itemCount = itemCount,
                                    dimens = dimens,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (songEntries.isNotEmpty()) {
                                ConclusionChartColumn(
                                    heading = stringResource(R.string.spotlight_conclusion_top_songs),
                                    entries = songEntries,
                                    accentColor = gold,
                                    isCircularArt = false,
                                    isWideSingleColumn = !hasBoth,
                                    itemCount = itemCount,
                                    dimens = dimens,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                Spacer(
                    modifier = Modifier.height(
                        ((if (isDenseList) 12.dp else 18.dp) * dimens.scale).coerceIn(10.dp, 24.dp),
                    ),
                )

                EnterAnimation(delay = 280) {
                    Text(
                        text = stringResource(closingResId),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = StorySerifFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = (dimens.textBody.value * 1.05f).sp,
                        ),
                        color = storyInk(0.84f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (!isCompactFallback) {
                    Spacer(modifier = Modifier.weight(0.64f))
                }
            }
        }
    }
}

@Composable
private fun ConclusionChartColumn(
    heading: String,
    entries: List<Pair<String, String?>>,
    accentColor: Color,
    isCircularArt: Boolean,
    isWideSingleColumn: Boolean,
    itemCount: Int,
    dimens: SpotlightDimens,
    modifier: Modifier = Modifier,
) {
    val ink = LocalStoryInk.current
    val isDenseList = itemCount > 5
    val hero = entries.first()
    val rest = entries.drop(1)

    val heroCoverSize = when {
        isWideSingleColumn -> 54.dp * dimens.scale
        itemCount <= 3 -> 52.dp * dimens.scale
        isDenseList -> 32.dp * dimens.scale
        else -> 44.dp * dimens.scale
    }
    val rowCoverSize = when {
        itemCount <= 3 -> 25.dp * dimens.scale
        isDenseList -> 16.5.dp * dimens.scale
        else -> 21.dp * dimens.scale
    }
    val rowSpacing = when {
        itemCount <= 3 -> 10.dp * dimens.scale
        isDenseList -> 4.dp * dimens.scale
        else -> 7.dp * dimens.scale
    }
    val heroCorner = (14f * ink.cornerRadiusScale * dimens.scale).dp
    val heroArtShape = if (isCircularArt) {
        CircleShape
    } else {
        RoundedCornerShape((8f * ink.cornerRadiusScale * dimens.scale).dp)
    }
    val rowArtShape = if (isCircularArt) {
        CircleShape
    } else {
        RoundedCornerShape((4.5f * ink.cornerRadiusScale).dp)
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = heading,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = (if (isDenseList) 11f else 12f * dimens.scale).coerceAtLeast(10.5f).sp,
            ),
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
        )

        Spacer(modifier = Modifier.height((if (isDenseList) 5.dp else 7.dp) * dimens.scale))

        // Featured #1 Headliner Card — tonal matte surface with subtle accent rim
        StoryMatteCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(heroCorner),
            backgroundColor = if (ink.isDark) Color(0xFF1A202D) else ink.matteSurface,
            borderColor = if (ink.isDark) accentColor.copy(alpha = 0.24f) else ink.ink.copy(alpha = 0.08f),
            borderWidth = 0.8.dp,
            contentPadding = PaddingValues(
                horizontal = (if (isDenseList) 9.dp else 11.dp) * dimens.scale,
                vertical = (if (isDenseList) 8.dp else 10.dp) * dimens.scale,
            ),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (isWideSingleColumn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ListCover(
                        imageUrl = hero.second,
                        size = heroCoverSize,
                        shape = heroArtShape,
                    )
                    Spacer(modifier = Modifier.width(12.dp * dimens.scale))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatStoryRank(1),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = (13f * dimens.scale).coerceAtLeast(11f).sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.Black,
                            color = accentColor,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        AutoFitStoryText(
                            text = hero.first,
                            maxFontSize = (17f * dimens.scale).coerceAtLeast(13f).sp,
                            minFontSize = 12.sp,
                            maxLines = 1,
                            baseStyle = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = storyInk(),
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        ListCover(
                            imageUrl = hero.second,
                            size = heroCoverSize,
                            shape = heroArtShape,
                        )
                        Text(
                            text = formatStoryRank(1),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = ((if (isDenseList) 12.5f else 14.5f) * dimens.scale).coerceAtLeast(11f).sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.Black,
                            color = accentColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(modifier = Modifier.height((if (isDenseList) 5.dp else 8.dp) * dimens.scale))
                    AutoFitStoryText(
                        text = hero.first,
                        maxFontSize = ((if (isDenseList) 13f else 15f) * dimens.scale).coerceAtLeast(11.5f).sp,
                        minFontSize = 10.5.sp,
                        maxLines = 1,
                        baseStyle = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = storyInk(),
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (rest.isNotEmpty()) {
            Spacer(modifier = Modifier.height((if (isDenseList) 6.dp else 9.dp) * dimens.scale))

            val rankSlotWidth = if (isDenseList) 15.dp else 11.dp
            val rowTextSize = ((if (isDenseList) 10.6f else 12.0f) * dimens.scale).coerceAtLeast(10.2f).sp
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(rowSpacing),
            ) {
                rest.forEachIndexed { idx, entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${idx + 2}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = (if (isDenseList) 9.5f else 10.5f).sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = storyInk(if (ink.isDark) 0.60f else 0.68f),
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.width(rankSlotWidth),
                        )
                        Spacer(modifier = Modifier.width(if (isDenseList) 5.dp else 6.dp))
                        ListCover(
                            imageUrl = entry.second,
                            size = rowCoverSize,
                            shape = rowArtShape,
                        )
                        Spacer(modifier = Modifier.width(if (isDenseList) 6.dp else 7.dp * dimens.scale))
                        Text(
                            text = entry.first,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = rowTextSize),
                            fontWeight = FontWeight.Medium,
                            color = storyInk(0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
