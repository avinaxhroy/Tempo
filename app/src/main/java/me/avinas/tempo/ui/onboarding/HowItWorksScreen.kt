package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.ui.clay.ClayTokens
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.HomeSuccessMuted
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory
import me.avinas.tempo.ui.utils.rememberClampedHeightPercentage
import me.avinas.tempo.ui.utils.rememberScreenHeightPercentage
import kotlin.math.PI
import kotlin.math.sin

/**
 * Educational screen explaining how Tempo's notification-based tracking works.
 * Shows a visual flow: Music App -> Notification -> Tempo -> Local Stats.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HowItWorksScreen(
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val flowState: State<Float> =
        if (reducedMotion) {
            remember { mutableFloatStateOf(0.5f) }
        } else {
            rememberInfiniteTransition(label = "flow").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(2000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                label = "arrowProgress",
            )
        }

    val step1 = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val step2 = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val step3 = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            step1.snapTo(1f)
            step2.snapTo(1f)
            step3.snapTo(1f)
        } else {
            launch { step1.animateTo(1f, tween(380, delayMillis = 60, easing = FastOutSlowInEasing)) }
            launch { step2.animateTo(1f, tween(380, delayMillis = 150, easing = FastOutSlowInEasing)) }
            launch { step3.animateTo(1f, tween(380, delayMillis = 240, easing = FastOutSlowInEasing)) }
        }
    }
    val step1Alpha = step1.value
    val step2Alpha = step2.value
    val step3Alpha = step3.value

    DeepOceanBackground(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            OnboardingTopBar(
                stepIndex = 2,
                totalSteps = 6,
                onBack = onBack,
                skipLabel = stringResource(R.string.welcome_skip),
                onSkip = onSkip,
            )

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = adaptiveSizeByCategory(24.dp, 20.dp, 16.dp))
                        .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val topSpacing =
                    adaptiveSizeByCategory(
                        expanded = rememberScreenHeightPercentage(0.03f),
                        medium = 18.dp,
                        compact = 10.dp,
                    )
                Spacer(modifier = Modifier.height(topSpacing))

                Text(
                    text = stringResource(R.string.how_it_works_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = TextPrimary,
                    fontSize = adaptiveTextUnitByCategory(28.sp, 25.sp, 22.sp),
                    modifier = Modifier.semantics { heading() },
                )

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.01f)))

                Text(
                    text = stringResource(R.string.how_it_works_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = TextSecondary,
                    fontSize = adaptiveTextUnitByCategory(16.sp, 15.sp, 14.sp),
                )

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.028f)))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(rememberScreenHeightPercentage(0.016f)),
                ) {
                    FlowStep(
                        modifier =
                            Modifier.graphicsLayer {
                                alpha = step1Alpha
                                translationY = (1f - step1Alpha) * 20f
                            },
                        kind = StudioIconKind.VinylMusic,
                        accent = HomeAccentMuted,
                        title = stringResource(R.string.how_it_works_step1_title),
                        subtitle = stringResource(R.string.how_it_works_step1_subtitle),
                    )

                    FlowConnector(progress = flowState, alpha = step1Alpha, reducedMotion = reducedMotion)

                    FlowStep(
                        modifier =
                            Modifier.graphicsLayer {
                                alpha = step2Alpha
                                translationY = (1f - step2Alpha) * 20f
                            },
                        kind = StudioIconKind.MediaNotif,
                        accent = HomeAccentMuted,
                        title = stringResource(R.string.how_it_works_step2_title),
                        subtitle = stringResource(R.string.how_it_works_step2_subtitle),
                    )

                    FlowConnector(progress = flowState, alpha = step2Alpha, reducedMotion = reducedMotion)

                    FlowStep(
                        modifier =
                            Modifier.graphicsLayer {
                                alpha = step3Alpha
                                translationY = (1f - step3Alpha) * 20f
                            },
                        kind = StudioIconKind.LocalPulse,
                        accent = HomeAccentMuted,
                        title = stringResource(R.string.how_it_works_step3_title),
                        subtitle = stringResource(R.string.how_it_works_step3_subtitle),
                    )
                }

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.03f)))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InfoPill(
                        kind = StudioIconKind.AppsGrid,
                        accent = HomeAccentMuted,
                        text = stringResource(R.string.how_it_works_badge_apps),
                    )
                    InfoPill(
                        kind = StudioIconKind.Padlock,
                        accent = HomeSuccessMuted,
                        text = stringResource(R.string.how_it_works_badge_local),
                    )
                    InfoPill(
                        kind = StudioIconKind.PulseBolt,
                        accent = HomeAccentMuted,
                        text = stringResource(R.string.how_it_works_badge_auto),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            OnboardingFooter(
                text = stringResource(R.string.how_it_works_next),
                onClick = onNext,
            )
        }
    }
}

@Composable
private fun FlowStep(
    modifier: Modifier = Modifier,
    kind: StudioIconKind,
    accent: Color,
    title: String,
    subtitle: String,
) {
    GlassCard(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp),
        variant = GlassCardVariant.QuietGlass,
        shape = RoundedCornerShape(20.dp),
        contentPadding =
            PaddingValues(
                horizontal = adaptiveSizeByCategory(18.dp, 16.dp, 14.dp),
                vertical = adaptiveSizeByCategory(14.dp, 12.dp, 12.dp),
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            StudioOnboardingIcon(
                kind = kind,
                accent = accent,
                size = 46.dp,
            )

            Spacer(modifier = Modifier.width(adaptiveSizeByCategory(16.dp, 14.dp, 12.dp)))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    fontSize = adaptiveTextUnitByCategory(18.sp, 17.sp, 16.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    fontSize = adaptiveTextUnitByCategory(14.sp, 13.5.sp, 13.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FlowConnector(
    progress: State<Float>,
    alpha: Float,
    reducedMotion: Boolean,
) {
    val connectorHeight = rememberClampedHeightPercentage(0.024f, 16.dp, 24.dp)
    val p = progress.value
    Box(
        modifier =
            Modifier
                .height(connectorHeight)
                .alpha(alpha * 0.75f),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val dashWidth = 4.dp.toPx()
            val gapWidth = 4.dp.toPx()
            drawLine(
                color = TextTertiary.copy(alpha = 0.55f),
                start = Offset(size.width / 2, 0f),
                end = Offset(size.width / 2, size.height),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect =
                    PathEffect.dashPathEffect(
                        intervals = floatArrayOf(dashWidth, gapWidth),
                        phase = if (reducedMotion) 0f else p * (dashWidth + gapWidth) * 2,
                    ),
            )
        }

        val arrowScale =
            if (reducedMotion) {
                1f
            } else {
                1f + 0.06f * sin(p * 2f * PI).toFloat()
            }
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = TextSecondary,
            modifier =
                Modifier
                    .size(18.dp)
                    .scale(arrowScale),
        )
    }
}

@Composable
private fun InfoPill(
    kind: StudioIconKind,
    accent: Color,
    text: String,
) {
    Surface(
        shape = CircleShape,
        color = GlassFrostSoft,
        border = BorderStroke(1.dp, GlassBorderSoft),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            StudioOnboardingIcon(
                kind = kind,
                accent = accent,
                size = 20.dp,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
