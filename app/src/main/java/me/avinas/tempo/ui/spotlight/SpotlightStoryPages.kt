package me.avinas.tempo.ui.spotlight

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.FitToHeight
import me.avinas.tempo.ui.theme.StorySerifFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ─────────────────────────────────────────────
// ACT 1: SETUP & RHYTHM
// ─────────────────────────────────────────────

@Composable
fun ListeningMinutesPage(page: SpotlightStoryPage.ListeningMinutes) {
    val skipMotion = shouldSkipStoryMotion()
    val animatedMinutes = remember(page.totalMinutes) { Animatable(if (skipMotion) page.totalMinutes.toFloat() else 0f) }
    LaunchedEffect(page.totalMinutes, skipMotion) {
        if (skipMotion) {
            animatedMinutes.snapTo(page.totalMinutes.toFloat())
        } else {
            delay(320)
            animatedMinutes.animateTo(
                targetValue = page.totalMinutes.toFloat(),
                animationSpec = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            )
        }
    }

    val goldAccent = Color(0xFFFBBF24)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val context = LocalContext.current
        val titleText = remember(page.timeRange, page.year) {
            SpotlightPeriodFormatter.storyTitle(context = context, timeRange = page.timeRange, year = page.year)
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 400.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = titleText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Pure open typographic hero (zero enclosing box)
            EnterAnimation(delay = 140) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.spotlight_listened_for),
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = (dimens.textTitle.value * 0.9f).sp),
                        fontWeight = FontWeight.Medium,
                        color = storyInk(0.76f),
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(dimens.spacerSmall))

                    val finalMinutesText = formatStoryInteger(page.totalMinutes)
                    val numberFontSize = when {
                        finalMinutesText.length >= 8 -> dimens.textDisplay * 0.54f
                        finalMinutesText.length >= 7 -> dimens.textDisplay * 0.64f
                        finalMinutesText.length >= 6 -> dimens.textDisplay * 0.76f
                        else -> dimens.textDisplay
                    }
                    AutoFitStoryText(
                        text = formatStoryInteger(animatedMinutes.value.toInt()),
                        maxFontSize = numberFontSize,
                        minFontSize = 36.sp,
                        maxLines = 1,
                        baseStyle = MaterialTheme.typography.displayLarge.copy(
                            fontWeight = FontWeight.Black,
                            fontFeatureSettings = "tnum",
                            shadow = storyAdaptiveShadow(),
                        ),
                        fontWeight = FontWeight.Black,
                        color = storyInk(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = stringResource(R.string.spotlight_listened_minutes),
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = dimens.textTitle),
                        fontWeight = FontWeight.SemiBold,
                        color = storyInk(0.88f),
                        letterSpacing = (1.5f * dimens.scale).sp,
                    )

                    Spacer(modifier = Modifier.height(dimens.spacerMedium))

                    StoryNarrativeQuote(
                        text = page.conversationalText,
                        dimens = dimens,
                        modifier = Modifier.fillMaxWidth(0.92f),
                    )
                }
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Open hairline editorial equivalence footer + solid contrast percentile tag
            val daysInt = page.totalMinutes / (24 * 60)
            val totalHours = page.totalMinutes / 60

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.spacerSmall),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (daysInt > 0) {
                    EnterAnimation(delay = 360) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            StoryHairlineRule(modifier = Modifier.fillMaxWidth(0.68f))
                            Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                            Text(
                                text = pluralStringResource(R.plurals.story_days_nonstop, daysInt, daysInt),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                                fontWeight = FontWeight.Bold,
                                color = storyInk(),
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = stringResource(R.string.story_approx_hours, formatStoryInteger(totalHours)),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                color = storyInk(0.70f),
                            )
                        }
                    }
                } else if (totalHours > 0) {
                    EnterAnimation(delay = 360) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            StoryHairlineRule(modifier = Modifier.fillMaxWidth(0.68f))
                            Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                            Text(
                                text = pluralStringResource(R.plurals.story_hours_of_music, totalHours, totalHours),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                                fontWeight = FontWeight.Bold,
                                color = storyInk(),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (page.comparativeText != null) {
                    EnterAnimation(delay = 500) {
                        StorySolidPill(
                            darkAccent = goldAccent,
                            horizontalPadding = 16.dp * dimens.scale,
                            verticalPadding = 7.dp * dimens.scale,
                        ) { fg ->
                            Text(
                                text = page.comparativeText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = (dimens.textBody.value * 0.88f).coerceAtLeast(12f).sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = fg,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ListeningStreakPage(page: SpotlightStoryPage.ListeningStreak) {
    val skipMotion = shouldSkipStoryMotion()
    val animatedStreak = remember(page.currentStreakDays) {
        Animatable(if (skipMotion) page.currentStreakDays.toFloat() else 0f)
    }
    LaunchedEffect(page.currentStreakDays, skipMotion) {
        if (skipMotion) {
            animatedStreak.snapTo(page.currentStreakDays.toFloat())
        } else {
            delay(280)
            animatedStreak.animateTo(
                targetValue = page.currentStreakDays.toFloat(),
                animationSpec = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            )
        }
    }

    val emberAccent = Color(0xFFF97316)
    val goldAccent = Color(0xFFFBBF24)
    val adaptedGold = storyAdaptiveAccent(goldAccent)
    val adaptedEmber = storyAdaptiveAccent(emberAccent)
    val isPersonalBest = page.currentStreakDays > 0 && page.currentStreakDays >= page.longestStreakDays

    val pauseLoop = shouldPauseStoryLoop()
    val flameScale = if (skipMotion || pauseLoop) {
        1f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "streakFlame")
        infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "flamePulse",
        ).value
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 430.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_listening_streak_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            EnterAnimation(delay = 140) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.graphicsLayer {
                        scaleX = flameScale
                        scaleY = flameScale
                    },
                ) {
                    Box(
                        modifier = Modifier
                            .size(110.dp * dimens.scale)
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(emberAccent.copy(alpha = if (isStoryDark()) 0.35f else 0.16f), Color.Transparent),
                                ),
                                shape = CircleShape,
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .size(82.dp * dimens.scale)
                            .background(emberAccent, CircleShape)
                            .border(2.dp * dimens.scale, storyInk(0.25f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalFireDepartment,
                            contentDescription = null,
                            tint = Color(0xFF1F0C04),
                            modifier = Modifier.size(44.dp * dimens.scale),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerSmall))

            EnterAnimation(delay = 220) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatStoryInteger(animatedStreak.value.toInt()),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = dimens.textDisplay,
                            fontWeight = FontWeight.Black,
                            shadow = storyAdaptiveShadow(),
                        ),
                        color = adaptedGold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.story_streak_days_unit,
                            page.currentStreakDays,
                        ),
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = dimens.textHeadline),
                        fontWeight = FontWeight.Bold,
                        color = storyInk(0.9f),
                    )

                    if (isPersonalBest) {
                        Spacer(modifier = Modifier.height(dimens.spacerSmall))
                        StorySolidPill(darkAccent = emberAccent) { fg ->
                            Text(
                                text = stringResource(R.string.story_streak_new_record),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                fontWeight = FontWeight.Bold,
                                color = fg,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(dimens.spacerSmall))

                    StoryNarrativeQuote(
                        text = page.conversationalText,
                        dimens = dimens,
                        modifier = Modifier.fillMaxWidth(0.92f),
                    )
                }
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Editorial open hairline split table instead of twin glass boxes
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.spacerSmall),
                modifier = Modifier.fillMaxWidth(),
            ) {
                EnterAnimation(delay = 420) {
                    val hairline = LocalStoryInk.current.hairline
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
                                    text = formatStoryInteger(page.longestStreakDays),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = dimens.textTitle),
                                    fontWeight = FontWeight.Black,
                                    color = adaptedEmber,
                                    maxLines = 1,
                                )
                                Text(
                                    text = stringResource(R.string.spotlight_best_streak),
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.72f),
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
                                Text(
                                    text = formatStoryInteger(page.totalActiveDays),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = dimens.textTitle),
                                    fontWeight = FontWeight.Black,
                                    color = storyInk(),
                                    maxLines = 1,
                                )
                                Text(
                                    text = stringResource(R.string.spotlight_active_days),
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.72f),
                                    maxLines = 1,
                                )
                            }
                        }
                        StoryHairlineRule(color = hairline)
                    }
                }

                if (page.comparativeText != null) {
                    EnterAnimation(delay = 560) {
                        StoryAccentPill(darkAccent = goldAccent) { fg ->
                            Text(
                                text = page.comparativeText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = (dimens.textBody.value * 0.88f).coerceAtLeast(12f).sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = fg,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ListeningClockPage(page: SpotlightStoryPage.ListeningClock) {
    val skipMotion = shouldSkipStoryMotion()
    val animatedProgress = remember { Animatable(if (skipMotion) 1f else 0f) }
    LaunchedEffect(skipMotion) {
        if (skipMotion) {
            animatedProgress.snapTo(1f)
        } else {
            delay(260)
            animatedProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            )
        }
    }

    val isNightOwl = page.peakHour >= 20 || page.peakHour < 6
    val rawAccent = if (isNightOwl) Color(0xFF60A5FA) else Color(0xFFFBBF24)
    val rawSecondary = if (isNightOwl) Color(0xFFA78BFA) else Color(0xFFF59E0B)
    val accentColor = storyAdaptiveAccent(rawAccent)
    val secondaryColor = storyAdaptiveAccent(rawSecondary)
    val listenerIcon = when (page.listenerKey) {
        "night_owl" -> Icons.Default.Nightlight
        "early_bird", "morning_listener" -> Icons.Default.WbSunny
        "afternoon_groover" -> Icons.Default.Headphones
        "evening_vibes" -> Icons.Default.WbTwilight
        else -> if (isNightOwl) Icons.Default.Nightlight else Icons.Default.WbSunny
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 420.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_listening_clock_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerSmall))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Responsive chronograph dial scaled safely for both 320x568 and large tablets
            EnterAnimation(delay = 160) {
                val dialDiameter = minOf(
                    dimens.usableHeight * 0.42f,
                    dimens.usableWidth - 84.dp,
                ).coerceIn(138.dp, 268.dp)
                val boxWidth = dialDiameter + 76.dp
                val boxHeight = dialDiameter + 46.dp
                Box(
                    modifier = Modifier
                        .width(boxWidth)
                        .height(boxHeight)
                        .testTag("story_clock_dial"),
                    contentAlignment = Alignment.Center,
                ) {
                    val trackInk = storyInk(0.08f)
                    val tickInk = storyInk(0.24f)
                    val barInkStrong = storyInk(0.65f)
                    val barInkSoft = storyInk(0.26f)

                    Canvas(modifier = Modifier.size(dialDiameter)) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val outerRadius = size.minDimension / 2f
                        val innerRadius = outerRadius * 0.36f
                        val barMaxHeight = outerRadius - innerRadius

                        drawCircle(
                            color = trackInk,
                            radius = innerRadius + barMaxHeight / 2f,
                            style = Stroke(width = barMaxHeight),
                        )
                        drawCircle(
                            color = tickInk,
                            radius = outerRadius,
                            style = Stroke(width = 1.dp.toPx()),
                        )

                        val numBars = 24
                        for (i in 0 until numBars) {
                            val level = (page.hourlyLevels.getOrNull(i) ?: 0) / 100f
                            // Clockwise sweep threshold around the dial before easing bar outward
                            val sweepT = ((animatedProgress.value * numBars - i * 0.75f) / 6f).coerceIn(0f, 1f)
                            val animLevel = level * sweepT
                            val angleDeg = (i.toFloat() / numBars) * 360f - 90f
                            val angleRad = (angleDeg * PI / 180f).toFloat()

                            val barHeight = barMaxHeight * animLevel.coerceAtLeast(0.06f)
                            val startR = innerRadius
                            val endR = startR + barHeight

                            val isPeak = i == page.peakHour
                            val barColor = when {
                                isPeak -> accentColor
                                level > 0.6f -> secondaryColor.copy(alpha = 0.88f)
                                level > 0.3f -> barInkStrong
                                else -> barInkSoft
                            }

                            val startX = cx + cos(angleRad) * startR
                            val startY = cy + sin(angleRad) * startR
                            val endX = cx + cos(angleRad) * endR
                            val endY = cy + sin(angleRad) * endR

                            drawLine(
                                color = barColor,
                                start = Offset(startX, startY),
                                end = Offset(endX, endY),
                                strokeWidth = if (isPeak) 3.8.dp.toPx() else 2.2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.spotlight_clock_12am),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                        fontWeight = FontWeight.SemiBold,
                        color = storyInk(0.68f),
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    Text(
                        text = stringResource(R.string.spotlight_clock_6am),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                        fontWeight = FontWeight.SemiBold,
                        color = storyInk(0.68f),
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                    Text(
                        text = stringResource(R.string.spotlight_clock_12pm),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                        fontWeight = FontWeight.SemiBold,
                        color = storyInk(0.68f),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    Text(
                        text = stringResource(R.string.spotlight_clock_6pm),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                        fontWeight = FontWeight.SemiBold,
                        color = storyInk(0.68f),
                        modifier = Modifier.align(Alignment.CenterStart),
                    )

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = listenerIcon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp * dimens.scale),
                        )
                        Text(
                            text = page.peakHourLabel,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Black,
                            color = storyInk(),
                            maxLines = 1,
                        )
                        Text(
                            text = stringResource(R.string.spotlight_peak),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                            color = storyInk(0.64f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            // High-contrast solid editorial plaque for peak listener archetype
            EnterAnimation(delay = 360) {
                StorySolidPlaque(
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(
                        horizontal = 18.dp * dimens.scale,
                        vertical = 8.dp * dimens.scale,
                    ),
                ) { plaqueInk ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = listenerIcon,
                            contentDescription = null,
                            tint = plaqueInk,
                            modifier = Modifier.size(16.dp * dimens.scale),
                        )
                        Spacer(modifier = Modifier.width(6.dp * dimens.scale))
                        Text(
                            text = page.listenerType,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Bold,
                            color = plaqueInk,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerSmall))

            EnterAnimation(delay = 480) {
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
// ACT 2: TOP MUSIC & DISCOVERIES
// ─────────────────────────────────────────────

@Composable
fun TopArtistPage(page: SpotlightStoryPage.TopArtist) {
    val slideAccent = LocalStorySlideColors.current?.secondary ?: Color(0xFFF472B6)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val hasGrid = page.topArtists.size > 1
        val hasRank10 = page.topArtists.size >= 10
        val listHorizontalPadding = if (hasGrid) dimens.horizontalPadding.coerceAtMost(16.dp) else dimens.horizontalPadding

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = listHorizontalPadding,
                    end = listHorizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (dimens.isCompactHeight) {
                FitToHeight(modifier = Modifier.widthIn(max = dimens.contentMaxWidth).fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EnterAnimation(delay = 0) {
                            StorySectionHeader(
                                text = stringResource(R.string.spotlight_top_artist_label),
                                dimens = dimens,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TopArtistHeroBlock(
                            page = page,
                            dimens = dimens,
                            slideAccent = slideAccent,
                            heroImageScale = if (page.topArtists.size > 5) 0.56f else 0.90f,
                        )
                        if (hasGrid) {
                            Spacer(modifier = Modifier.height(10.dp))
                            TopArtistGridBlock(
                                page = page,
                                dimens = dimens,
                                compactMode = true,
                                hasRank10 = hasRank10,
                            )
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.widthIn(max = dimens.contentMaxWidth).fillMaxSize()) {
                    EnterAnimation(delay = 0) {
                        StorySectionHeader(
                            text = stringResource(R.string.spotlight_top_artist_label),
                            dimens = dimens,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        if (!hasGrid) {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                TopArtistHeroBlock(
                                    page = page,
                                    dimens = dimens,
                                    slideAccent = slideAccent,
                                    heroImageScale = 1.0f,
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.height(8.dp * dimens.scale))
                            TopArtistHeroBlock(
                                page = page,
                                dimens = dimens,
                                slideAccent = slideAccent,
                                heroImageScale = if (page.topArtists.size > 5) 0.54f else 0.78f,
                            )
                            Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                TopArtistGridBlock(
                                    page = page,
                                    dimens = dimens,
                                    compactMode = false,
                                    hasRank10 = hasRank10,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopArtistHeroBlock(
    page: SpotlightStoryPage.TopArtist,
    dimens: SpotlightDimens,
    slideAccent: Color,
    heroImageScale: Float,
) {
    EnterAnimation(delay = 140) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            val imageSize = (dimens.imageMain * heroImageScale).coerceAtLeast(80.dp)
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(imageSize + 34.dp * dimens.scale * heroImageScale)
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    slideAccent.copy(alpha = if (isStoryDark()) 0.38f else 0.16f),
                                    Color.Transparent,
                                ),
                            ),
                            shape = CircleShape,
                        ),
                )
                HeroCoverWithFallback(
                    imageUrl = page.topArtistImageUrl,
                    size = imageSize,
                    shape = CircleShape,
                    borderWidth = 2.5.dp * dimens.scale * heroImageScale,
                    borderColor = storyInk(0.28f),
                    placeholderModifier = Modifier.testTag("story_top_artist_hero_placeholder"),
                )
            }

            Spacer(modifier = Modifier.height(dimens.spacerSmall))

            AutoFitStoryText(
                text = page.topArtistName,
                maxFontSize = (dimens.textHeadline.value * (if (page.topArtists.size > 1) 0.9f else 1f)).sp,
                minFontSize = 18.sp,
                maxLines = 2,
                baseStyle = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
                modifier = Modifier.fillMaxWidth(),
            )

            if (page.topArtistPercentage > 0) {
                Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                StorySolidPill(
                    darkAccent = slideAccent,
                    horizontalPadding = 12.dp,
                    verticalPadding = 4.dp,
                ) { fg ->
                    Text(
                        text = stringResource(R.string.story_top_artist_share, page.topArtistPercentage),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                        fontWeight = FontWeight.Bold,
                        color = fg,
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun TopArtistGridBlock(
    page: SpotlightStoryPage.TopArtist,
    dimens: SpotlightDimens,
    compactMode: Boolean,
    hasRank10: Boolean,
) {
    val gridItems = page.topArtists.drop(1).take(8)
    val cellFill = if (isStoryDark()) Color(0xFF11131D).copy(alpha = 0.74f) else Color.White.copy(alpha = 0.94f)
    val cellBorder = LocalStoryInk.current.matteBorder
    val rowGap = if (compactMode) 5.dp else 6.dp * dimens.scale
    val rowHeight = if (compactMode) 44.dp else (50.dp * dimens.scale).coerceIn(44.dp, 60.dp)
    val labelSize = if (dimens.isCompactWidth || dimens.scale < 0.94f) 11.sp else 11.4.sp
    val rankSlotWidth = 25.dp
    val coverSlotSize = (24.dp * dimens.scale).coerceIn(22.dp, 29.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(rowGap),
        ) {
            gridItems.chunked(2).forEachIndexed { rowIndex, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = rowHeight),
                    horizontalArrangement = Arrangement.spacedBy(rowGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowItems.forEachIndexed { colIndex, artist ->
                        Box(modifier = Modifier.weight(1f).height(rowHeight)) {
                            EnterAnimation(delay = 220 + (rowIndex * 50) + (colIndex * 30)) {
                                StoryOutlinedFrame(
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(dimens.cardCornerRadius * 0.58f),
                                    backgroundColor = cellFill,
                                    borderColor = cellBorder,
                                    borderWidth = 1.dp,
                                    contentPadding = PaddingValues(horizontal = 6.dp * dimens.scale, vertical = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = formatStoryRank(artist.rank),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = storyInk(0.62f),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.width(rankSlotWidth),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        ListCover(
                                            imageUrl = artist.imageUrl,
                                            size = coverSlotSize,
                                            shape = CircleShape,
                                        )
                                        Spacer(modifier = Modifier.width(5.dp * dimens.scale))
                                        Text(
                                            text = artist.name,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = labelSize,
                                                lineHeight = 13.sp,
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = storyInk(),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        if (hasRank10) {
            val lastArtist = page.topArtists.drop(1).drop(8).firstOrNull()
            if (lastArtist != null) {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    EnterAnimation(delay = 420) {
                        StoryMatteCard(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                            shape = RoundedCornerShape(dimens.cardCornerRadius * 0.62f),
                            contentPadding = PaddingValues(horizontal = 6.dp * dimens.scale, vertical = 7.dp * dimens.scale),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = formatStoryRank(lastArtist.rank),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = storyInk(0.66f),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.width(rankSlotWidth),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                ListCover(
                                    imageUrl = lastArtist.imageUrl,
                                    size = coverSlotSize,
                                    shape = CircleShape,
                                )
                                Spacer(modifier = Modifier.width(5.dp * dimens.scale))
                                Text(
                                    text = lastArtist.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 12.5.sp,
                                        lineHeight = 15.sp,
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = storyInk(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (lastArtist.hoursListened > 0) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.story_hours_short, lastArtist.hoursListened),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = dimens.textLabel,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = storyInk(0.66f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TopTrackSetupPage(page: SpotlightStoryPage.TopTrackSetup) {
    val slideAccent = LocalStorySlideColors.current?.secondary ?: Color(0xFFF97316)
    val skipMotion = shouldSkipStoryMotion()
    val pulse = if (skipMotion || shouldPauseStoryLoop()) {
        1f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "setupPulse")
        infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "ring",
        ).value
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 420.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_track_setup_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            EnterAnimation(delay = 160) {
                AutoFitStoryText(
                    text = page.conversationalText,
                    maxFontSize = (dimens.textHeadline.value * 1.04f).sp,
                    minFontSize = 18.sp,
                    maxLines = 3,
                    baseStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = StorySerifFamily,
                        fontStyle = FontStyle.Italic,
                    ),
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(dimens.spacerLarge))

            // Blurred vinyl sleeve framed cleanly inside matching square-radius halo (no play-button confusion)
            EnterAnimation(delay = 280) {
                val sleeveSize = minOf(dimens.usableHeight * 0.34f, dimens.usableWidth * 0.56f, 224.dp)
                val sleeveRadius = RoundedCornerShape(20.dp * dimens.scale)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(sleeveSize + 34.dp * dimens.scale),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = pulse
                                    scaleY = pulse
                                }
                                .border(1.2.dp, slideAccent.copy(alpha = 0.36f), RoundedCornerShape(26.dp * dimens.scale))
                                .padding(7.dp)
                                .border(0.8.dp, slideAccent.copy(alpha = 0.18f), RoundedCornerShape(22.dp * dimens.scale))
                                .background(
                                    brush = Brush.radialGradient(
                                        colors = listOf(slideAccent.copy(alpha = if (isStoryDark()) 0.24f else 0.12f), Color.Transparent),
                                    ),
                                    shape = RoundedCornerShape(22.dp * dimens.scale),
                                ),
                        )
                        HeroCoverWithFallback(
                            imageUrl = page.topSongImageUrl,
                            size = sleeveSize,
                            shape = sleeveRadius,
                            borderWidth = 1.5.dp * dimens.scale,
                            borderColor = storyInk(0.28f),
                            blurRadius = 18.dp,
                        )
                    }

                    Spacer(modifier = Modifier.height(dimens.spacerSmall))

                    StoryOutlinedFrame(
                        shape = RoundedCornerShape(50),
                        borderColor = slideAccent.copy(alpha = 0.42f),
                        borderWidth = 1.dp,
                        backgroundColor = if (isStoryDark()) Color(0xFF141210).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.90f),
                        contentPadding = PaddingValues(horizontal = 12.dp * dimens.scale, vertical = 5.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = storyAdaptiveAccent(slideAccent),
                                modifier = Modifier.size(15.dp * dimens.scale),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.spotlight_setup_badge),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                fontWeight = FontWeight.SemiBold,
                                color = storyInk(0.84f),
                            )
                        }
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
fun TopAlbumPage(page: SpotlightStoryPage.TopAlbum) {
    val context = LocalContext.current
    val darkBackdrop = isStoryDark()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        if (darkBackdrop && !page.albumArtUrl.isNullOrBlank()) {
            CachedAsyncImage(
                imageUrl = page.albumArtUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.25f
                        scaleY = 1.25f
                    },
                contentScale = ContentScale.Crop,
                allowHardware = false,
                blurRadius = 36.dp,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.56f),
                                Color.Black.copy(alpha = 0.78f),
                            ),
                        ),
                    ),
            )
        } else if (!darkBackdrop) {
            val paperGlow = storyAdaptiveAccent(Color(0xFFF59E0B)).copy(alpha = 0.08f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(paperGlow, Color.Transparent),
                        ),
                    ),
            )
        }

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 435.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_album_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerSmall))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Gatefold sleeve + pressed vinyl LP disc with visible concentric grooves & outer rim
            EnterAnimation(delay = 180) {
                val artSize = minOf(dimens.imageMain * 1.02f, dimens.usableHeight * 0.34f).coerceIn(112.dp, 232.dp)
                val vinylPeek = 28.dp * dimens.scale
                val vinylRimColor = if (darkBackdrop) Color.White.copy(alpha = 0.34f) else Color(0xFF1C1917).copy(alpha = 0.48f)
                val grooveColor = Color.White.copy(alpha = 0.14f)
                Box(
                    modifier = Modifier.width(artSize + vinylPeek),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = vinylPeek)
                            .size(artSize * 0.92f)
                            .clip(CircleShape)
                            .background(Color(0xFF1A1B22))
                            .border(1.2.dp, vinylRimColor, CircleShape)
                            .drawBehind {
                                val r = size.minDimension / 2f
                                listOf(0.88f, 0.76f, 0.64f, 0.52f).forEach { frac ->
                                    drawCircle(
                                        color = grooveColor,
                                        radius = r * frac,
                                        style = Stroke(width = 0.8.dp.toPx()),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(artSize * 0.34f)
                                .clip(CircleShape)
                                .background(Color(0xFFF59E0B)),
                        )
                    }

                    HeroCoverWithFallback(
                        imageUrl = page.albumArtUrl,
                        size = artSize,
                        shape = RoundedCornerShape(14.dp * dimens.scale),
                        borderWidth = 1.5.dp * dimens.scale,
                        borderColor = storyInk(0.28f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 300) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AutoFitStoryText(
                        text = page.albumName,
                        maxFontSize = dimens.textHeadline,
                        minFontSize = 18.sp,
                        maxLines = 2,
                        baseStyle = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                    Text(
                        text = page.artistName,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = (dimens.textTitle.value * 0.9f).sp),
                        color = storyInk(0.76f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(dimens.spacerSmall))
                    StoryNarrativeQuote(
                        text = page.conversationalText,
                        dimens = dimens,
                        maxLines = 2,
                    )
                }
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Open hairline-divided 3-column liner-note metadata strip (replaces 3 glass boxes)
            EnterAnimation(delay = 460) {
                val timeText = formatStoryDuration(context, page.totalTimeMs)
                val items = listOf(
                    formatStoryInteger(page.playCount) to stringResource(R.string.spotlight_plays),
                    timeText to stringResource(R.string.spotlight_time_spent),
                    formatStoryInteger(page.uniqueTracksPlayed) to stringResource(R.string.spotlight_tracks),
                )
                val hairline = LocalStoryInk.current.hairline
                Column(modifier = Modifier.fillMaxWidth()) {
                    StoryHairlineRule(color = hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 10.dp * dimens.scale),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items.forEachIndexed { idx, (value, label) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                            ) {
                                AutoFitStoryText(
                                    text = value,
                                    maxFontSize = (dimens.textTitle.value * 0.95f).sp,
                                    minFontSize = 14.sp,
                                    maxLines = 1,
                                    baseStyle = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.68f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (idx < items.lastIndex) {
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
    }
}

@Composable
fun TopSongsPage(page: SpotlightStoryPage.TopSongs) {
    val amberAccent = Color(0xFFFBBF24)
    val context = LocalContext.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val hasGrid = page.topSongs.size > 1
        val hasRank10 = page.topSongs.size >= 10
        val listHorizontalPadding = if (hasGrid) dimens.horizontalPadding.coerceAtMost(16.dp) else dimens.horizontalPadding

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = listHorizontalPadding,
                    end = listHorizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (dimens.isCompactHeight) {
                FitToHeight(modifier = Modifier.widthIn(max = dimens.contentMaxWidth).fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EnterAnimation(delay = 0) {
                            StorySectionHeader(
                                text = stringResource(R.string.spotlight_top_song_label),
                                dimens = dimens,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TopSongHeroBlock(
                            page = page,
                            dimens = dimens,
                            amberAccent = amberAccent,
                            context = context,
                            heroImageScale = if (page.topSongs.size > 5) 0.56f else 0.90f,
                        )
                        if (hasGrid) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TopSongsGridBlock(
                                page = page,
                                dimens = dimens,
                                compactMode = true,
                                hasRank10 = hasRank10,
                            )
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.widthIn(max = dimens.contentMaxWidth).fillMaxSize()) {
                    EnterAnimation(delay = 0) {
                        StorySectionHeader(
                            text = stringResource(R.string.spotlight_top_song_label),
                            dimens = dimens,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        if (!hasGrid) {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                TopSongHeroBlock(
                                    page = page,
                                    dimens = dimens,
                                    amberAccent = amberAccent,
                                    context = context,
                                    heroImageScale = 1.0f,
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                TopSongHeroBlock(
                                    page = page,
                                    dimens = dimens,
                                    amberAccent = amberAccent,
                                    context = context,
                                    heroImageScale = if (page.topSongs.size > 5) 0.52f else 0.78f,
                                )
                                Spacer(modifier = Modifier.height(10.dp * dimens.scale))
                                TopSongsGridBlock(
                                    page = page,
                                    dimens = dimens,
                                    compactMode = false,
                                    hasRank10 = hasRank10,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopSongHeroBlock(
    page: SpotlightStoryPage.TopSongs,
    dimens: SpotlightDimens,
    amberAccent: Color,
    context: android.content.Context,
    heroImageScale: Float,
) {
    EnterAnimation(delay = 140) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            HeroCoverWithFallback(
                imageUrl = page.topSongImageUrl,
                size = (dimens.imageMain * heroImageScale).coerceAtLeast(78.dp),
                shape = RoundedCornerShape(18.dp * dimens.scale),
                borderWidth = 1.5.dp * dimens.scale,
                borderColor = storyInk(0.26f),
                placeholderModifier = Modifier.testTag("story_top_song_hero_placeholder"),
            )

            Spacer(modifier = Modifier.height(dimens.spacerSmall))

            AutoFitStoryText(
                text = page.topSongTitle,
                maxFontSize = (dimens.textHeadline.value * 0.9f).sp,
                minFontSize = 18.sp,
                maxLines = 1,
                baseStyle = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = page.topSongArtist,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = (dimens.textTitle.value * 0.78f).sp),
                color = storyInk(0.76f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (page.playCount > 0 || page.totalTimeMs > 0L) {
                Spacer(modifier = Modifier.height(6.dp * dimens.scale))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (page.playCount > 0) {
                        // Solid contrast pill paired with outlined playtime pill
                        StorySolidPill(
                            darkAccent = amberAccent,
                            horizontalPadding = 12.dp,
                            verticalPadding = 4.dp,
                        ) { fg ->
                            Text(
                                text = pluralStringResource(
                                    R.plurals.story_plays_count,
                                    page.playCount,
                                    page.playCount,
                                ),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                fontWeight = FontWeight.Bold,
                                color = fg,
                            )
                        }
                    }
                    if (page.totalTimeMs > 0L) {
                        val totalMinutes = (page.totalTimeMs / 60_000L).toInt()
                        val hours = totalMinutes / 60
                        val mins = totalMinutes % 60
                        val playtimeText = if (hours > 0) {
                            stringResource(R.string.spotlight_playtime_hours, hours, mins)
                        } else if (mins > 0) {
                            stringResource(R.string.spotlight_playtime_minutes, mins)
                        } else {
                            formatStoryDuration(context, page.totalTimeMs)
                        }
                        StoryOutlinedFrame(
                            shape = RoundedCornerShape(50),
                            borderColor = LocalStoryInk.current.hairline,
                            borderWidth = 1.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = playtimeText,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                fontWeight = FontWeight.SemiBold,
                                color = storyInk(0.88f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopSongsGridBlock(
    page: SpotlightStoryPage.TopSongs,
    dimens: SpotlightDimens,
    compactMode: Boolean,
    hasRank10: Boolean,
) {
    val gridItems = page.topSongs.drop(1).take(8)
    val cellFill = if (isStoryDark()) Color(0xFF12141E).copy(alpha = 0.76f) else Color.White.copy(alpha = 0.94f)
    val cellBorder = LocalStoryInk.current.matteBorder
    val rowGap = if (compactMode) 5.dp else 6.dp * dimens.scale
    val rowHeight = if (compactMode) 52.dp else (56.dp * dimens.scale).coerceIn(52.dp, 66.dp)
    val titleSize = if (dimens.isCompactWidth) 10.6.sp else 11.4.sp
    val artistSize = if (dimens.isCompactWidth) 9.2.sp else 9.7.sp
    val rankSlotWidth = 25.dp
    val coverSlotSize = (22.dp * dimens.scale).coerceIn(20.dp, 28.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(rowGap),
        ) {
            gridItems.chunked(2).forEachIndexed { rowIndex, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = rowHeight),
                    horizontalArrangement = Arrangement.spacedBy(rowGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowItems.forEachIndexed { colIndex, item ->
                        Box(modifier = Modifier.weight(1f).height(rowHeight)) {
                            EnterAnimation(delay = 220 + (rowIndex * 2 + colIndex) * 30) {
                                StoryMatteCard(
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(dimens.cardCornerRadius * 0.58f),
                                    backgroundColor = cellFill,
                                    borderColor = cellBorder,
                                    contentPadding = PaddingValues(horizontal = 5.dp * dimens.scale, vertical = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        Text(
                                            text = formatStoryRank(item.rank),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = storyInk(0.62f),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.width(rankSlotWidth),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        ListCover(
                                            imageUrl = item.imageUrl,
                                            size = coverSlotSize,
                                            shape = RoundedCornerShape(6.dp * dimens.scale),
                                        )
                                        Spacer(modifier = Modifier.width(5.dp * dimens.scale))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontSize = titleSize,
                                                    lineHeight = 12.sp,
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = storyInk(),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = item.artist,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = artistSize,
                                                    lineHeight = 10.5.sp,
                                                ),
                                                color = storyInk(0.72f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        if (hasRank10) {
            val lastItem = page.topSongs.drop(1).drop(8).firstOrNull()
            if (lastItem != null) {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    EnterAnimation(delay = 420) {
                        // Consistent matte family + identical rank/cover column alignment with #2-#9
                        StoryMatteCard(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(dimens.cardCornerRadius * 0.62f),
                            backgroundColor = cellFill,
                            borderColor = cellBorder,
                            contentPadding = PaddingValues(horizontal = 5.dp * dimens.scale, vertical = 7.dp * dimens.scale),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = formatStoryRank(lastItem.rank),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = storyInk(0.66f),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.width(rankSlotWidth),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                ListCover(
                                    imageUrl = lastItem.imageUrl,
                                    size = coverSlotSize,
                                    shape = RoundedCornerShape(6.dp * dimens.scale),
                                )
                                Spacer(modifier = Modifier.width(5.dp * dimens.scale))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lastItem.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 12.5.sp,
                                            lineHeight = 14.sp,
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = storyInk(),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = lastItem.artist,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = storyInk(0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (lastItem.playCount > 0) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.story_plays_count,
                                            lastItem.playCount,
                                            lastItem.playCount,
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = dimens.textLabel,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = storyInk(0.72f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TopGenresPage(page: SpotlightStoryPage.TopGenres) {
    val emeraldAccent = Color(0xFF34D399)
    val darkTheme = isStoryDark()
    val skipMotion = shouldSkipStoryMotion()
    val density = LocalDensity.current
    val floatRangePx = with(density) { 5.dp.toPx() }
    val floatY = if (skipMotion || shouldPauseStoryLoop()) {
        0f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "genreFloat")
        infiniteTransition.animateFloat(
            initialValue = -floatRangePx,
            targetValue = floatRangePx,
            animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "floatY",
        ).value
    }

    val otherGenres = page.genres.drop(1).take(4)
    val scaleBasisPct = page.topGenrePercentage
        .coerceAtLeast(otherGenres.maxOfOrNull { it.percentage } ?: 1)
        .coerceAtLeast(1)
    val barAnims = remember(page.genres) {
        otherGenres.map { Animatable(if (skipMotion) (it.percentage / scaleBasisPct.toFloat()).coerceIn(0.08f, 1f) else 0f) }
    }
    LaunchedEffect(otherGenres, skipMotion) {
        if (skipMotion) {
            barAnims.forEachIndexed { i, anim ->
                val pct = otherGenres.getOrNull(i)?.percentage ?: 0
                anim.snapTo((pct / scaleBasisPct.toFloat()).coerceIn(0.08f, 1f))
            }
        } else {
            barAnims.forEachIndexed { i, anim ->
                val pct = otherGenres.getOrNull(i)?.percentage ?: 0
                val target = (pct / scaleBasisPct.toFloat()).coerceIn(0.08f, 1f)
                launch {
                    delay(240L + i * 65L)
                    anim.animateTo(target, tween(700, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        ResponsiveStoryStage(dimens = dimens, minNaturalHeight = 445.dp) { isCompactFallback ->
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_genres_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Solid high-contrast #1 Genre Disc (warm ivory on dark emerald, deep forest ink on light paper)
            EnterAnimation(delay = 140) {
                val heroBg = if (darkTheme) Color(0xFFF3FBF7) else Color(0xFF064E3B)
                val heroInk = if (darkTheme) Color(0xFF064E3B) else Color(0xFFECFDF5)
                val orbSize = minOf(dimens.bubbleMain, dimens.usableHeight * 0.34f).coerceIn(124.dp, 204.dp)

                Box(
                    modifier = Modifier
                        .testTag("story_genre_hero")
                        .graphicsLayer { translationY = floatY }
                        .size(orbSize)
                        .clip(CircleShape)
                        .background(heroBg)
                        .border(1.5.dp, emeraldAccent.copy(alpha = 0.45f), CircleShape)
                        .padding(7.dp)
                        .border(0.8.dp, heroInk.copy(alpha = 0.20f), CircleShape)
                        .padding(11.dp * dimens.scale),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatStoryRank(1),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = dimens.textLabel,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.Bold,
                            color = heroInk.copy(alpha = 0.72f),
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        AutoFitStoryText(
                            text = page.topGenre,
                            maxFontSize = dimens.textHeadline,
                            minFontSize = 16.sp,
                            maxLines = 2,
                            color = heroInk,
                            baseStyle = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formatStoryPercent(page.topGenrePercentage),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = dimens.textTitle,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.Bold,
                            color = heroInk.copy(alpha = 0.90f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(dimens.spacerMedium))

            EnterAnimation(delay = 220) {
                StoryNarrativeQuote(
                    text = page.conversationalText,
                    dimens = dimens,
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )
            }

            if (isCompactFallback) {
                Spacer(modifier = Modifier.height(dimens.spacerMedium))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Open hairline-ruled equalizer list (no boxed glass per genre item)
            if (otherGenres.isNotEmpty()) {
                val barAccent = storyAdaptiveAccent(emeraldAccent)
                val hairline = LocalStoryInk.current.hairline
                Column(modifier = Modifier.fillMaxWidth()) {
                    otherGenres.forEachIndexed { index, genre ->
                        EnterAnimation(delay = 280 + index * 60) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("story_genre_item_${genre.rank}")
                                    .padding(vertical = 8.dp * dimens.scale),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "#${genre.rank}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                        fontWeight = FontWeight.Bold,
                                        color = storyInk(0.62f),
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.widthIn(min = 24.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = genre.name,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = (dimens.textBody.value * 0.94f).coerceAtLeast(13f).sp,
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = storyInk(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${genre.percentage}%",
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = dimens.textLabel),
                                        fontWeight = FontWeight.Bold,
                                        color = barAccent,
                                    )
                                }
                                Spacer(modifier = Modifier.height(5.dp * dimens.scale))
                                val fillTrack = storyInk(0.10f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp * dimens.scale)
                                        .clip(RoundedCornerShape(50))
                                        .background(fillTrack)
                                        .drawBehind {
                                            val fraction = barAnims[index].value.coerceIn(0f, 1f)
                                            if (fraction > 0f) {
                                                drawRoundRect(
                                                    color = barAccent,
                                                    size = Size(size.width * fraction, size.height),
                                                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                                                )
                                            }
                                        },
                                )
                            }
                            if (index < otherGenres.lastIndex) {
                                StoryHairlineRule(color = hairline)
                            }
                        }
                    }
                }
            }
        }
    }
}
