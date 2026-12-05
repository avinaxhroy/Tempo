package me.avinas.tempo.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.theme.DisplayFontFamily
import me.avinas.tempo.ui.theme.GoldPrimary
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.random.Random

/**
 * Full-screen overlay shown when the user levels up.
 * Displays confetti-style particles and a scale-in animation.
 */
@Composable
fun LevelUpOverlay(
    newLevel: Int,
    title: String,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = true) { onDismiss() }

    val reducedMotion = rememberReducedMotion()
    val scale = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0.9f) }
    val textAlpha = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            scale.snapTo(1f)
            textAlpha.snapTo(1f)
        } else {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f)
            )
            textAlpha.animateTo(1f, animationSpec = tween(320))
        }
    }

    val particles = remember {
        (0..24).map {
            ConfettiParticle(
                x = Random.nextFloat(),
                startY = -Random.nextFloat() * 0.3f,
                speed = 0.3f + Random.nextFloat() * 0.6f,
                size = 3f + Random.nextFloat() * 5f,
                color = listOf(
                    TempoPrimary,
                    TempoAccentBright,
                    GoldPrimary,
                ).random(),
                rotation = Random.nextFloat() * 360f
            )
        }
    }

    val cardShape = RoundedCornerShape(26.dp)
    val rimBrush = Brush.verticalGradient(
        0f to TempoPrimary.copy(alpha = 0.35f),
        0.5f to Color.White.copy(alpha = 0.08f),
        1f to TempoPrimary.copy(alpha = 0.20f)
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        if (!reducedMotion) {
            val infiniteTransition = rememberInfiniteTransition(label = "confetti")
            val confettiProgress by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(3400, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "confettiProgress"
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                particles.forEach { p ->
                    val y = (p.startY + confettiProgress * p.speed * 2f) % 1.2f
                    drawCircle(
                        color = p.color.copy(alpha = if (y > 0.9f) 1f - (y - 0.9f) / 0.3f else 0.7f),
                        radius = p.size,
                        center = Offset(p.x * size.width, y * size.height)
                    )
                }
            }
        }

        // Level Up Card — matches Tempo's dark obsidian & teal editorial aesthetic
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .scale(scale.value)
                .clip(cardShape)
                .background(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color(0xFF0E2E29),
                            Color(0xFF06120F)
                        )
                    )
                )
                .border(1.dp, rimBrush, cardShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* consume taps inside card */ }
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = null,
                tint = GoldPrimary,
                modifier = Modifier.size(56.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.level_up_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = GoldPrimary,
                letterSpacing = 3.sp,
                modifier = Modifier.alpha(textAlpha.value)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(R.string.level_up_new_level, newLevel),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = TextPrimary,
                modifier = Modifier.alpha(textAlpha.value)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(textAlpha.value)
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .alpha(textAlpha.value),
                shape = RoundedCornerShape(25.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TempoPrimary,
                    contentColor = TextOnAccent
                ),
                elevation = null
            ) {
                Text(
                    text = stringResource(R.string.level_up_awesome),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private data class ConfettiParticle(
    val x: Float,
    val startY: Float,
    val speed: Float,
    val size: Float,
    val color: Color,
    val rotation: Float
)
