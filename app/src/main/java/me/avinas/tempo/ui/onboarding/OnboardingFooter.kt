package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory
import me.avinas.tempo.ui.utils.rememberScreenHeightPercentage

/**
 * The one onboarding CTA spec — pinned bottom block.
 * Nav-bar padding comes from the screen's outer container so the button rect is
 * identical on every step and always clears system navigation.
 */
@Composable
fun OnboardingFooter(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = adaptiveSizeByCategory(24.dp, 22.dp, 20.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val reducedMotion = rememberReducedMotion()
        val haptic = LocalHapticFeedback.current
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val pressScale by animateFloatAsState(
            targetValue = if (pressed && !reducedMotion) 0.97f else 1f,
            animationSpec = tween(if (reducedMotion) 0 else 120, easing = FastOutSlowInEasing),
            label = "footer_press",
        )
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            enabled = enabled,
            interactionSource = interaction,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .heightIn(min = 52.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = TempoPrimary,
                    contentColor = TextOnAccent,
                    disabledContainerColor = TempoPrimary.copy(alpha = 0.35f),
                    disabledContentColor = TextOnAccent.copy(alpha = 0.55f),
                ),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            shape = RoundedCornerShape(18.dp),
            elevation =
                ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                ),
        ) {
            Text(
                text = text,
                fontSize = adaptiveTextUnitByCategory(18.sp, 17.sp, 16.sp),
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.03f)))
    }
}
