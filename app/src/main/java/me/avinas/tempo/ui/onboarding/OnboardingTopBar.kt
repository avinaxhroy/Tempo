package me.avinas.tempo.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.theme.GlassBorderStrong
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory

/**
 * Shared onboarding top bar: frosted back button on the left (48dp touch target),
 * a calm step-progress pill strip in the center, and an optional skip action on the right.
 */
@Composable
fun OnboardingTopBar(
    stepIndex: Int?,
    totalSteps: Int = 6,
    onBack: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    leadingContent: (@Composable () -> Unit)? = null,
    skipLabel: String? = null,
    onSkip: (() -> Unit)? = null,
    skipEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val palette = LocalFrostedGlassPalette.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    horizontal = adaptiveSizeByCategory(12.dp, 10.dp, 8.dp),
                    vertical = 4.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            when {
                onBack != null -> {
                    FrostedIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.onboarding_back),
                        onClick = {
                            if (backEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onBack()
                            }
                        },
                        iconTint = if (backEnabled) palette.ink else palette.ink.copy(alpha = 0.35f),
                    )
                }

                leadingContent != null -> {
                    Box(modifier = Modifier.padding(start = 8.dp)) {
                        leadingContent()
                    }
                }

                else -> Spacer(modifier = Modifier.size(48.dp))
            }
        }

        if (stepIndex != null && totalSteps > 0) {
            OnboardingStepIndicator(
                currentStep = stepIndex,
                totalSteps = totalSteps,
            )
        }

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (skipLabel != null && onSkip != null) {
                TextButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkip()
                    },
                    enabled = skipEnabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = skipLabel,
                        color = if (skipEnabled) TextSecondary else TextTertiary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(48.dp))
            }
        }
    }
}

@Composable
fun OnboardingStepIndicator(
    currentStep: Int,
    totalSteps: Int,
    modifier: Modifier = Modifier,
) {
    val clampedStep = currentStep.coerceIn(1, totalSteps)
    val description = stringResource(R.string.onboarding_step_progress, clampedStep, totalSteps)
    Row(
        modifier =
            modifier
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 1..totalSteps) {
            val isActive = index == clampedStep
            val isCompleted = index < clampedStep
            val color =
                when {
                    isActive -> TempoPrimary
                    isCompleted -> TempoPrimary.copy(alpha = 0.45f)
                    else -> GlassBorderStrong
                }
            Box(
                modifier =
                    Modifier
                        .width(if (isActive) 22.dp else 10.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(color),
            )
        }
    }
}
