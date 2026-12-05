package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory

/**
 * Welcome onboarding screen:
 *   back · revolving notes + welcome_hero artwork,
 *   scrim · deep studio-dark gradient for clean text legibility,
 *   top  · Tempo wordmark, step indicator, Skip, headline, description, and pinned CTA.
 */
@Composable
fun WelcomeScreen(
    onGetStarted: () -> Unit,
    onSkip: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()

    val figureEntry = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val headlineEntry = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val ctaEntry = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            figureEntry.snapTo(1f)
            headlineEntry.snapTo(1f)
            ctaEntry.snapTo(1f)
        } else {
            launch { figureEntry.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) }
            launch {
                delay(120)
                headlineEntry.animateTo(
                    1f,
                    spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                )
            }
            launch {
                delay(200)
                ctaEntry.animateTo(
                    1f,
                    spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                )
            }
        }
    }

    DeepOceanBackground(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Art + subtle orbiting notes
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = figureEntry.value },
        ) {
            WelcomeBackdrop(modifier = Modifier.fillMaxSize())
        }

        // Top + bottom studio scrims so both top chrome and bottom copy clear 4.5:1 over bright art
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        brush =
                            Brush.verticalGradient(
                                0f to TempoDarkBackground.copy(alpha = 0.56f),
                                0.18f to Color.Transparent,
                                0.42f to Color.Transparent,
                                0.66f to TempoDarkBackground.copy(alpha = 0.84f),
                                0.85f to TempoDarkBackground.copy(alpha = 0.96f),
                                1f to TempoDarkBackground,
                            ),
                    ),
        )

        // Shared top chrome: Tempo mark + wordmark left, step pill center, Skip right
        OnboardingTopBar(
            stepIndex = 1,
            totalSteps = 6,
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier =
                            Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().scale(1.5f),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.onboarding_brand_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                }
            },
            skipLabel = stringResource(R.string.welcome_skip),
            onSkip = onSkip,
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding(),
        )

        // Bottom copy + pinned CTA
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val headlineSize = adaptiveTextUnitByCategory(34.sp, 30.sp, 27.sp)
            val headlineLineHeight = adaptiveTextUnitByCategory(40.sp, 36.sp, 32.sp)
            val headlineStyle =
                MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = headlineSize,
                    lineHeight = headlineLineHeight,
                )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = adaptiveSizeByCategory(28.dp, 24.dp, 20.dp))
                        .graphicsLayer {
                            alpha = headlineEntry.value
                            translationY = (1f - headlineEntry.value) * 20f
                        },
            ) {
                Text(
                    text = stringResource(R.string.welcome_headline_1),
                    style = headlineStyle,
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.welcome_headline_2),
                    style = headlineStyle,
                    color = TempoPrimary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.welcome_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = ctaEntry.value
                            translationY = (1f - ctaEntry.value) * 20f
                        },
            ) {
                OnboardingFooter(
                    text = stringResource(R.string.welcome_get_started),
                    onClick = onGetStarted,
                )
            }
        }
    }
}
