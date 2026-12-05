package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import me.avinas.tempo.ui.theme.rememberReducedMotion

@Composable
fun AnimatedOpacity(
    delay: Int,
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    if (rememberReducedMotion()) {
        Box {
            content()
        }
        return
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 360, delayMillis = delay, easing = FastOutSlowInEasing),
        label = "alpha",
    )

    Box(
        modifier =
            Modifier.graphicsLayer {
                this.alpha = alpha
                translationY = (1f - alpha) * 20f
            },
    ) {
        content()
    }
}
