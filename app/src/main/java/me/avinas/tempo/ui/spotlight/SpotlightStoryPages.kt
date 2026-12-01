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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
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
import androidx.compose.ui.graphics.lerp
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
import me.avinas.tempo.ui.theme.StorySerifFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val context = LocalContext.current
        val titleText = remember(page.timeRange, page.year) {
            SpotlightPeriodFormatter.storyTitle(context = context, timeRange = page.timeRange, year = page.year)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = dimens.horizontalPadding,
                    end = dimens.horizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = titleText,
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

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
                        finalMinutesText.length >= 8 -> dimens.textDisplay * 0.56f
                        finalMinutesText.length >= 7 -> dimens.textDisplay * 0.66f
                        finalMinutesText.length >= 6 -> dimens.textDisplay * 0.78f
                        else -> dimens.textDisplay
                    }
                    Text(
                        text = formatStoryInteger(animatedMinutes.value.toInt()),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = numberFontSize,
                            fontWeight = FontWeight.Black,
                            shadow = storyAdaptiveShadow(),
                        ),
                        color = storyInk(),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        lineHeight = (numberFontSize.value * 1.08f).sp,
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

            Spacer(modifier = Modifier.weight(1f))

            val daysInt = page.totalMinutes / (24 * 60)
            val totalHours = page.totalMinutes / 60

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.spacerSmall),
            ) {
                if (daysInt > 0) {
                    EnterAnimation(delay = 360) {
                        StorySurfaceCard(
                            modifier = Modifier.wrapContentSize(),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 20.dp * dimens.scale, vertical = 9.dp * dimens.scale),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = pluralStringResource(R.plurals.story_days_nonstop, daysInt, daysInt),
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                                    fontWeight = FontWeight.SemiBold,
                                    color = storyInk(),
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = stringResource(R.string.story_approx_hours, formatStoryInteger(totalHours)),
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.68f),
                                )
                            }
                        }
                    }
                } else if (totalHours > 0) {
                    EnterAnimation(delay = 360) {
                        StorySurfaceCard(
                            modifier = Modifier.wrapContentSize(),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 20.dp * dimens.scale, vertical = 9.dp * dimens.scale),
                        ) {
                            Text(
                                text = pluralStringResource(R.plurals.story_hours_of_music, totalHours, totalHours),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                                fontWeight = FontWeight.SemiBold,
                                color = storyInk(),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (page.comparativeText != null) {
                    EnterAnimation(delay = 500) {
                        StoryAccentPill(darkAccent = Color(0xFFFBBF24)) { fg ->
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

    val flameScale = if (skipMotion) {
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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = dimens.horizontalPadding,
                    end = dimens.horizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_listening_streak_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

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
                            .size(116.dp * dimens.scale)
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(emberAccent.copy(alpha = if (isStoryDark()) 0.35f else 0.16f), Color.Transparent),
                                ),
                                shape = CircleShape,
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .size(86.dp * dimens.scale)
                            .background(emberAccent, CircleShape)
                            .border(2.dp * dimens.scale, storyInk(0.25f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalFireDepartment,
                            contentDescription = null,
                            tint = Color(0xFF1F0C04),
                            modifier = Modifier.size(46.dp * dimens.scale),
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
                        StoryAccentPill(darkAccent = emberAccent) { fg ->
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

            Spacer(modifier = Modifier.weight(1f))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.spacerSmall),
            ) {
                EnterAnimation(delay = 420) {
                    val (bestBg, bestBorder) = storyTintedCardColors(emberAccent)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp * dimens.scale),
                    ) {
                        StorySurfaceCard(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(dimens.cardCornerRadius),
                            backgroundColor = bestBg,
                            borderColor = bestBorder,
                            contentPadding = PaddingValues(12.dp * dimens.scale),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = formatStoryInteger(page.longestStreakDays),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = dimens.textTitle),
                                    fontWeight = FontWeight.Bold,
                                    color = adaptedEmber,
                                    maxLines = 1,
                                )
                                Text(
                                    text = stringResource(R.string.spotlight_best_streak),
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.74f),
                                    maxLines = 1,
                                )
                            }
                        }
                        StorySurfaceCard(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(dimens.cardCornerRadius),
                            contentPadding = PaddingValues(12.dp * dimens.scale),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = formatStoryInteger(page.totalActiveDays),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = dimens.textTitle),
                                    fontWeight = FontWeight.Bold,
                                    color = storyInk(),
                                    maxLines = 1,
                                )
                                Text(
                                    text = stringResource(R.string.spotlight_active_days),
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                    color = storyInk(0.74f),
                                    maxLines = 1,
                                )
                            }
                        }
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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = dimens.horizontalPadding,
                    end = dimens.horizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_listening_clock_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Dial + integrated cardinal hour markers (12AM top, 6AM right, 12PM bottom, 6PM left)
            EnterAnimation(delay = 160) {
                val dialDiameter = (224.dp * dimens.scale).coerceIn(176.dp, 266.dp)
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
                            val animLevel = level * animatedProgress.value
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

                    // Cardinal markers directly on the dial perimeter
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

                    // Center peak readout
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = listenerIcon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(24.dp * dimens.scale),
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

            EnterAnimation(delay = 360) {
                StoryAccentPill(darkAccent = rawAccent) { fg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = listenerIcon,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(16.dp * dimens.scale),
                        )
                        Spacer(modifier = Modifier.width(6.dp * dimens.scale))
                        Text(
                            text = page.listenerType,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = dimens.textBody),
                            fontWeight = FontWeight.Bold,
                            color = fg,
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

            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun TopArtistPage(page: SpotlightStoryPage.TopArtist) {
    val slideAccent = LocalStorySlideColors.current?.secondary ?: Color(0xFFF472B6)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val hasGrid = page.topArtists.size > 1
        val hasRank10 = page.topArtists.size >= 10
        val heroImageScale = if (page.topArtists.size > 5) 0.62f else 1.0f
        val listHorizontalPadding = if (hasGrid) 16.dp else dimens.horizontalPadding

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = listHorizontalPadding,
                    end = listHorizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_artist_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                val heroWeight = when {
                    !hasGrid -> 1f
                    hasRank10 -> 0.43f
                    else -> 0.48f
                }

                Column(
                    modifier = Modifier.weight(heroWeight).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    EnterAnimation(delay = 140) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val imageSize = (dimens.imageMain * heroImageScale).coerceAtLeast(92.dp)
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size(imageSize + 36.dp * dimens.scale * heroImageScale)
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
                                    borderWidth = 3.dp * dimens.scale * heroImageScale,
                                    borderColor = storyInk(0.24f),
                                    placeholderModifier = Modifier.testTag("story_top_artist_hero_placeholder"),
                                )
                            }

                            Spacer(modifier = Modifier.height(dimens.spacerSmall))

                            AutoFitStoryText(
                                text = page.topArtistName,
                                maxFontSize = (dimens.textHeadline.value * (if (hasGrid) 0.9f else 1f)).sp,
                                minFontSize = 20.sp,
                                maxLines = 2,
                                baseStyle = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (page.topArtistPercentage > 0) {
                                Spacer(modifier = Modifier.height(4.dp * dimens.scale))
                                StoryAccentPill(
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

                if (hasGrid) {
                    val gridItems = page.topArtists.drop(1).take(8)
                    val gridWeight = if (hasRank10) 0.43f else 0.52f
                    Column(
                        modifier = Modifier.weight(gridWeight).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp * dimens.scale),
                    ) {
                        gridItems.chunked(2).forEachIndexed { rowIndex, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp * dimens.scale),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                rowItems.forEachIndexed { colIndex, artist ->
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        EnterAnimation(delay = 260 + (rowIndex * 60) + (colIndex * 35)) {
                                            StorySurfaceCard(
                                                modifier = Modifier.fillMaxSize(),
                                                shape = RoundedCornerShape(dimens.cardCornerRadius * 0.62f),
                                                contentPadding = PaddingValues(horizontal = 8.dp * dimens.scale, vertical = 4.dp * dimens.scale),
                                                contentAlignment = Alignment.CenterStart,
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(
                                                        text = "#${artist.rank}",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                                        fontWeight = FontWeight.Bold,
                                                        color = storyInk(0.6f),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.widthIn(min = 20.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    ListCover(
                                                        imageUrl = artist.imageUrl,
                                                        size = 26.dp * dimens.scale,
                                                        shape = CircleShape,
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp * dimens.scale))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = artist.name,
                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                fontSize = 12.sp,
                                                                lineHeight = 14.sp,
                                                            ),
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = storyInk(),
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
                }

                if (hasRank10) {
                    val lastArtist = page.topArtists.drop(1).drop(8).firstOrNull()
                    if (lastArtist != null) {
                        Box(
                            modifier = Modifier.weight(0.14f).fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            EnterAnimation(delay = 520) {
                                StorySurfaceCard(
                                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.84f),
                                    shape = RoundedCornerShape(dimens.cardCornerRadius * 0.62f),
                                    backgroundColor = storyInk(0.12f),
                                    borderColor = Color.Transparent,
                                    contentPadding = PaddingValues(horizontal = 12.dp * dimens.scale, vertical = 6.dp * dimens.scale),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "#${lastArtist.rank}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                            fontWeight = FontWeight.Bold,
                                            color = storyInk(0.65f),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.widthIn(min = 28.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        ListCover(
                                            imageUrl = lastArtist.imageUrl,
                                            size = 34.dp * dimens.scale,
                                            shape = CircleShape,
                                        )
                                        Spacer(modifier = Modifier.width(10.dp * dimens.scale))
                                        Text(
                                            text = lastArtist.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 13.sp,
                                                lineHeight = 16.sp,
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
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                                color = storyInk(0.62f),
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
    }
}

@Composable
fun TopTrackSetupPage(page: SpotlightStoryPage.TopTrackSetup) {
    val slideAccent = LocalStorySlideColors.current?.secondary ?: Color(0xFFF97316)
    val skipMotion = shouldSkipStoryMotion()
    val pulse = if (skipMotion) {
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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = dimens.horizontalPadding,
                    end = dimens.horizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_track_setup_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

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

            // Mystery blurred sleeve framed inside concentric pulsing halo rings;
            // blurRadius goes through Coil's software transformation so share capture keeps the blur.
            EnterAnimation(delay = 320) {
                val sleeveSize = dimens.imageMain * 0.84f
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(sleeveSize + 44.dp * dimens.scale),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = pulse
                                scaleY = pulse
                            }
                            .border(1.dp, slideAccent.copy(alpha = 0.25f), RoundedCornerShape(26.dp * dimens.scale))
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(slideAccent.copy(alpha = if (isStoryDark()) 0.28f else 0.12f), Color.Transparent),
                                ),
                                shape = CircleShape,
                            ),
                    )
                    HeroCoverWithFallback(
                        imageUrl = page.topSongImageUrl,
                        size = sleeveSize,
                        shape = RoundedCornerShape(18.dp * dimens.scale),
                        borderWidth = 1.5.dp * dimens.scale,
                        borderColor = storyInk(0.24f),
                        blurRadius = 18.dp,
                    )
                    Box(
                        modifier = Modifier
                            .size(44.dp * dimens.scale)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp * dimens.scale),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun TopAlbumPage(page: SpotlightStoryPage.TopAlbum) {
    val context = LocalContext.current
    val darkBackdrop = isStoryDark()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        // Only draw full-bleed blurred album backdrop on dark playback / Story share choice,
        // never overriding light ShareCard themes (Daylight, Minimum, Dither) or motion shaders.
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
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = dimens.horizontalPadding,
                    end = dimens.horizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_album_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            EnterAnimation(delay = 180) {
                val artSize = dimens.imageMain * 1.04f
                Box(contentAlignment = Alignment.Center) {
                    if (darkBackdrop) {
                        Box(
                            modifier = Modifier
                                .size(artSize + 44.dp * dimens.scale)
                                .background(
                                    brush = Brush.radialGradient(
                                        colors = listOf(Color(0xFFF59E0B).copy(alpha = 0.22f), Color.Transparent),
                                    ),
                                    shape = RoundedCornerShape(28.dp * dimens.scale),
                                ),
                        )
                    }
                    HeroCoverWithFallback(
                        imageUrl = page.albumArtUrl,
                        size = artSize,
                        shape = RoundedCornerShape(20.dp * dimens.scale),
                        borderWidth = 1.5.dp * dimens.scale,
                        borderColor = storyInk(0.22f),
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
                        color = storyInk(0.74f),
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

            Spacer(modifier = Modifier.weight(1f))

            EnterAnimation(delay = 460) {
                val timeText = formatStoryDuration(context, page.totalTimeMs)
                val values = listOf(
                    formatStoryInteger(page.playCount),
                    timeText,
                    formatStoryInteger(page.uniqueTracksPlayed),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp * dimens.scale),
                ) {
                    listOf(
                        values[0] to stringResource(R.string.spotlight_plays),
                        values[1] to stringResource(R.string.spotlight_time_spent),
                        values[2] to stringResource(R.string.spotlight_tracks),
                    ).forEach { (value, label) ->
                        StorySurfaceCard(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(dimens.cardCornerRadius),
                            contentPadding = PaddingValues(vertical = 10.dp * dimens.scale, horizontal = 6.dp * dimens.scale),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AutoFitStoryText(
                                    text = value,
                                    maxFontSize = (dimens.textTitle.value * 0.95f).sp,
                                    minFontSize = 14.sp,
                                    maxLines = 1,
                                    baseStyle = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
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
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TopSongsPage(page: SpotlightStoryPage.TopSongs) {
    val amberAccent = Color(0xFFFBBF24)
    val context = LocalContext.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)
        val hasGrid = page.topSongs.size > 1
        val hasRank10 = page.topSongs.size >= 10
        val heroImageScale = if (page.topSongs.size > 5) 0.62f else 1.0f
        val listHorizontalPadding = if (hasGrid) 16.dp else dimens.horizontalPadding

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = listHorizontalPadding,
                    end = listHorizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_song_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                val heroWeight = when {
                    !hasGrid -> 1f
                    hasRank10 -> 0.43f
                    else -> 0.48f
                }

                Column(
                    modifier = Modifier.weight(heroWeight).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    EnterAnimation(delay = 140) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HeroCoverWithFallback(
                                imageUrl = page.topSongImageUrl,
                                size = (dimens.imageMain * heroImageScale).coerceAtLeast(88.dp),
                                shape = RoundedCornerShape(20.dp * dimens.scale),
                                borderWidth = 1.5.dp * dimens.scale,
                                borderColor = storyInk(0.22f),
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
                                        StoryAccentPill(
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
                                        StorySurfaceCard(
                                            modifier = Modifier.wrapContentSize(),
                                            shape = RoundedCornerShape(50),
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

                if (hasGrid) {
                    val gridItems = page.topSongs.drop(1).take(8)
                    val gridWeight = if (hasRank10) 0.43f else 0.52f
                    Column(
                        modifier = Modifier.weight(gridWeight).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp * dimens.scale),
                    ) {
                        gridItems.chunked(2).forEachIndexed { rowIndex, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp * dimens.scale),
                            ) {
                                rowItems.forEachIndexed { colIndex, item ->
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        EnterAnimation(delay = 260 + (rowIndex * 2 + colIndex) * 35) {
                                            StorySurfaceCard(
                                                modifier = Modifier.fillMaxSize(),
                                                shape = RoundedCornerShape(dimens.cardCornerRadius * 0.62f),
                                                contentPadding = PaddingValues(horizontal = 6.dp * dimens.scale, vertical = 4.dp * dimens.scale),
                                                contentAlignment = Alignment.CenterStart,
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxSize(),
                                                ) {
                                                    Text(
                                                        text = "#${item.rank}",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                                        fontWeight = FontWeight.Bold,
                                                        color = storyInk(0.62f),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.widthIn(min = 20.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    ListCover(
                                                        imageUrl = item.imageUrl,
                                                        size = 26.dp * dimens.scale,
                                                        shape = RoundedCornerShape(6.dp * dimens.scale),
                                                    )
                                                    Spacer(modifier = Modifier.width(5.dp * dimens.scale))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = item.title,
                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                fontSize = 11.5.sp,
                                                                lineHeight = 13.5.sp,
                                                            ),
                                                            fontWeight = FontWeight.Bold,
                                                            color = storyInk(),
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        Text(
                                                            text = item.artist,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                            color = storyInk(0.72f),
                                                            maxLines = 1,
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
                }

                if (hasRank10) {
                    val lastItem = page.topSongs.drop(1).drop(8).firstOrNull()
                    if (lastItem != null) {
                        Box(
                            modifier = Modifier.weight(0.14f).fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            EnterAnimation(delay = 520) {
                                StorySurfaceCard(
                                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.84f),
                                    shape = RoundedCornerShape(dimens.cardCornerRadius * 0.62f),
                                    backgroundColor = storyInk(0.12f),
                                    borderColor = Color.Transparent,
                                    contentPadding = PaddingValues(horizontal = 12.dp * dimens.scale, vertical = 6.dp * dimens.scale),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "#${lastItem.rank}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                            fontWeight = FontWeight.Bold,
                                            color = storyInk(0.65f),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.widthIn(min = 28.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        ListCover(
                                            imageUrl = lastItem.imageUrl,
                                            size = 34.dp * dimens.scale,
                                            shape = RoundedCornerShape(8.dp * dimens.scale),
                                        )
                                        Spacer(modifier = Modifier.width(10.dp * dimens.scale))
                                        Column(modifier = Modifier.weight(1f)) {
                                            AutoFitStoryText(
                                                text = lastItem.title,
                                                maxFontSize = 13.sp,
                                                minFontSize = 11.sp,
                                                maxLines = 1,
                                                lineHeightFactor = 1.15f,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Start,
                                                baseStyle = MaterialTheme.typography.bodyMedium,
                                                color = storyInk(),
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
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = dimens.textLabel),
                                                color = storyInk(0.65f),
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
    }
}

@Composable
fun TopGenresPage(page: SpotlightStoryPage.TopGenres) {
    val skipMotion = shouldSkipStoryMotion()
    val emeraldDark = Color(0xFF047857)
    val emeraldAccent = Color(0xFF34D399)
    val darkTheme = isStoryDark()

    val density = LocalDensity.current
    val floatRangePx = with(density) { 6.dp.toPx() }
    val floatY = if (skipMotion) {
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
    val maxOtherPct = (otherGenres.maxOfOrNull { it.percentage } ?: 1).coerceAtLeast(1)
    val barAnims = remember(page.genres) {
        otherGenres.map { Animatable(if (skipMotion) (it.percentage / maxOtherPct.toFloat()).coerceIn(0.08f, 1f) else 0f) }
    }
    LaunchedEffect(otherGenres, skipMotion) {
        if (skipMotion) {
            barAnims.forEachIndexed { i, anim ->
                val pct = otherGenres.getOrNull(i)?.percentage ?: 0
                anim.snapTo((pct / maxOtherPct.toFloat()).coerceIn(0.08f, 1f))
            }
        } else {
            barAnims.forEachIndexed { i, anim ->
                val pct = otherGenres.getOrNull(i)?.percentage ?: 0
                val target = (pct / maxOtherPct.toFloat()).coerceIn(0.08f, 1f)
                launch {
                    delay(260L + i * 70L)
                    anim.animateTo(target, tween(700, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val dimens = rememberSpotlightDimens(maxHeight, maxWidth)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = dimens.screenTopPadding,
                    start = dimens.horizontalPadding,
                    end = dimens.horizontalPadding,
                    bottom = dimens.screenBottomPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EnterAnimation(delay = 0) {
                StorySectionHeader(
                    text = stringResource(R.string.spotlight_top_genres_label),
                    dimens = dimens,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Hero #1 Genre Orb (non-overlapping, WCAG AA contrast in both dark and light modes)
            EnterAnimation(delay = 140) {
                val heroBg = if (darkTheme) {
                    Brush.linearGradient(listOf(Color(0xFF059669), emeraldDark))
                } else {
                    Brush.linearGradient(listOf(Color(0xFFECFDF5), Color(0xFFD1FAE5)))
                }
                val heroInk = if (darkTheme) Color.White else Color(0xFF064E3B)
                val heroBorder = if (darkTheme) Color.White.copy(alpha = 0.28f) else Color(0xFF059669).copy(alpha = 0.35f)
                val orbSize = dimens.bubbleMain.coerceIn(156.dp, 212.dp)

                Box(
                    modifier = Modifier
                        .testTag("story_genre_hero")
                        .graphicsLayer { translationY = floatY }
                        .size(orbSize)
                        .clip(CircleShape)
                        .background(heroBg)
                        .border(1.5.dp, heroBorder, CircleShape)
                        .padding(20.dp * dimens.scale),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "#1",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                            fontWeight = FontWeight.Bold,
                            color = heroInk.copy(alpha = 0.78f),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        AutoFitStoryText(
                            text = page.topGenre,
                            maxFontSize = dimens.textHeadline,
                            minFontSize = 18.sp,
                            maxLines = 2,
                            color = heroInk,
                            baseStyle = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${page.topGenrePercentage}%",
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = dimens.textTitle),
                            fontWeight = FontWeight.Bold,
                            color = heroInk.copy(alpha = 0.92f),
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

            Spacer(modifier = Modifier.weight(1f))

            if (otherGenres.isNotEmpty()) {
                val barAccent = storyAdaptiveAccent(emeraldAccent)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp * dimens.scale),
                ) {
                    otherGenres.forEachIndexed { index, genre ->
                        EnterAnimation(delay = 280 + index * 60) {
                            StorySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("story_genre_item_${genre.rank}"),
                                shape = RoundedCornerShape(14.dp * dimens.scale),
                                contentPadding = PaddingValues(horizontal = 14.dp * dimens.scale, vertical = 10.dp * dimens.scale),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "#${genre.rank}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = dimens.textLabel),
                                        fontWeight = FontWeight.Bold,
                                        color = storyInk(0.6f),
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.widthIn(min = 24.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = genre.name,
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontSize = (dimens.textBody.value * 0.92f).coerceAtLeast(13f).sp,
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
                                        val fillTrack = storyInk(0.08f)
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
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
