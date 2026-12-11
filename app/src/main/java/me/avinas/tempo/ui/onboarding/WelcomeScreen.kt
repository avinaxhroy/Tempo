package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion

/**
 * The cover of the flow: the illustration fills the top of the screen and fades into the page,
 * the wordmark sits top left, and the headline, one sentence and the start button sit at the
 * bottom, left-aligned like the first page of a sleeve. "Skip intro" goes straight to setup;
 * tracking itself can't be skipped from here.
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun WelcomeScreen(
    onGetStarted: () -> Unit,
    onSkip: () -> Unit,
) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    val art = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) art.snapTo(1f) else art.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
    }

    val breath = if (reducedMotion) {
        0f
    } else {
        rememberInfiniteTransition(label = "welcomeBreath").animateFloat(
            0f,
            1f,
            infiniteRepeatable(tween(6000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "welcomeBreathValue",
        ).value
    }
    val scope = LocalOnboardingScope.current
    val artMotion = if (scope != null && !reducedMotion) {
        with(scope) {
            Modifier.animateEnterExit(
                enter = fadeIn(tween(420)) + scaleIn(tween(520, easing = EmphasizedDecelerate), initialScale = 1.05f),
                exit = fadeOut(tween(280, easing = EmphasizedAccelerate)) + scaleOut(tween(320, easing = EmphasizedAccelerate), targetScale = 1.08f),
            )
        }
    } else {
        Modifier
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Box(
            Modifier
                .fillMaxSize()
                .then(artMotion)
                .graphicsLayer {
                    alpha = art.value
                    val s = 1.04f - 0.04f * art.value + 0.015f * breath
                    scaleX = s
                    scaleY = s
                },
        ) {
            WelcomeBackdrop(Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to c.bg.copy(alpha = 0.55f),
                        0.16f to Color.Transparent,
                        0.40f to Color.Transparent,
                        0.62f to c.bg.copy(alpha = 0.86f),
                        0.78f to c.bg,
                    ),
                ),
        )

        Row(
            Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(horizontal = TempoSpace.screenMargin(), vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(28.dp).clip(TempoShapes.sm), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().scale(1.5f),
                    contentScale = ContentScale.Fit,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.onboarding_brand_name), style = TempoType.title, color = c.textPrimary)
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.readingColumn(TempoSpace.screenMargin())) {
                Reveal(0) {
                    MaskedRise(delayMillis = 260) {
                        Text(
                            serifHeadline(stringResource(R.string.onb_cover_headline), stringResource(R.string.onb_cover_serif), TempoType.coverSerif),
                            style = TempoType.cover,
                            color = c.textPrimary,
                            modifier = Modifier.padding(end = 24.dp).semantics { heading() },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Reveal(1) {
                    Text(
                        stringResource(R.string.onb_cover_body),
                        style = TempoType.body.copy(fontSize = 16.sp, lineHeight = 23.sp),
                        color = c.textSecondary,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
                Spacer(Modifier.height(28.dp))
                Reveal(2) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        PrimaryButton(stringResource(R.string.onb_get_started), onGetStarted, Modifier.fillMaxWidth().height(52.dp))
                        Spacer(Modifier.height(4.dp))
                        GhostButton(stringResource(R.string.onb_skip_intro), onSkip, Modifier.height(48.dp), color = c.textSecondary)
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

/**
 * The cover line rises into place from behind its own baseline, like type sliding up out of a
 * slot: clipped to its box, 640ms emphasized decelerate. Only on the first frame of the app.
 */
@Composable
private fun MaskedRise(delayMillis: Int, content: @Composable () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    val rise = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reducedMotion) rise.animateTo(1f, tween(640, delayMillis = delayMillis, easing = EmphasizedDecelerate)) }
    Box(Modifier.clipToBounds()) {
        Box(Modifier.graphicsLayer { translationY = (1f - rise.value) * size.height }) { content() }
    }
}
