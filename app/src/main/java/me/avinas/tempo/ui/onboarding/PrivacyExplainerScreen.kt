package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.DisplayFontFamily
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.HomeSuccessMuted
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory
import me.avinas.tempo.ui.utils.rememberScreenHeightPercentage
import kotlin.math.PI
import kotlin.math.sin

/**
 * Privacy-focused onboarding screen that reassures users about data safety.
 * Explains: local-only storage, no accounts, music-only notification reading, open source.
 */
@Composable
fun PrivacyExplainerScreen(
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val shieldEntry = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val breathState: State<Float> =
        if (reducedMotion) {
            remember { mutableFloatStateOf(0f) }
        } else {
            rememberInfiniteTransition(label = "shield_breath").animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(3200, easing = LinearEasing)),
                label = "breath",
            )
        }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            shieldEntry.snapTo(1f)
        } else {
            shieldEntry.animateTo(
                1f,
                spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
            )
        }
    }

    DeepOceanBackground(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            OnboardingTopBar(
                stepIndex = 3,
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
                        expanded = rememberScreenHeightPercentage(0.025f),
                        medium = 14.dp,
                        compact = 8.dp,
                    )
                Spacer(modifier = Modifier.height(topSpacing))

                ShieldMedallion(
                    size = 84.dp,
                    entry = shieldEntry.value,
                    breath = breathState,
                    reducedMotion = reducedMotion,
                )

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.02f)))

                Text(
                    text = stringResource(R.string.privacy_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = TextPrimary,
                    fontSize = adaptiveTextUnitByCategory(28.sp, 25.sp, 22.sp),
                    modifier = Modifier.semantics { heading() },
                )

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.01f)))

                Text(
                    text = stringResource(R.string.privacy_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = TextSecondary,
                    fontSize = adaptiveTextUnitByCategory(16.sp, 15.sp, 14.sp),
                )

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.026f)))

                val listVisible = remember { mutableStateOf(reducedMotion) }
                LaunchedEffect(Unit) { listVisible.value = true }

                Column(
                    verticalArrangement = Arrangement.spacedBy(rememberScreenHeightPercentage(0.014f)),
                ) {
                    AnimatedOpacity(delay = 60, visible = listVisible.value) {
                        PrivacyPoint(
                            kind = StudioIconKind.DeviceVault,
                            accent = HomeSuccessMuted,
                            title = stringResource(R.string.privacy_local_title),
                            description = stringResource(R.string.privacy_local_desc),
                        )
                    }

                    AnimatedOpacity(delay = 120, visible = listVisible.value) {
                        PrivacyPoint(
                            kind = StudioIconKind.NoCloud,
                            accent = HomeAccentMuted,
                            title = stringResource(R.string.privacy_no_cloud_title),
                            description = stringResource(R.string.privacy_no_cloud_desc),
                        )
                    }

                    AnimatedOpacity(delay = 180, visible = listVisible.value) {
                        PrivacyPoint(
                            kind = StudioIconKind.MusicFilter,
                            accent = HomeAccentMuted,
                            title = stringResource(R.string.privacy_notif_title),
                            description = stringResource(R.string.privacy_notif_desc),
                        )
                    }

                    AnimatedOpacity(delay = 240, visible = listVisible.value) {
                        PrivacyPoint(
                            kind = StudioIconKind.OpenCode,
                            accent = HomeAccentMuted,
                            title = stringResource(R.string.privacy_open_source_title),
                            description = stringResource(R.string.privacy_open_source_desc),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.024f)))

                AnimatedOpacity(delay = 300, visible = listVisible.value) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        variant = GlassCardVariant.Obsidian,
                        shape = RoundedCornerShape(20.dp),
                        contentPadding =
                            PaddingValues(
                                horizontal = adaptiveSizeByCategory(18.dp, 16.dp, 14.dp),
                                vertical = adaptiveSizeByCategory(14.dp, 12.dp, 12.dp),
                            ),
                    ) {
                        Text(
                            text = stringResource(R.string.privacy_quote),
                            style =
                                MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = DisplayFontFamily,
                                    fontStyle = FontStyle.Italic,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            textAlign = TextAlign.Center,
                            color = TextPrimary,
                            modifier = Modifier.fillMaxWidth(),
                            fontSize = adaptiveTextUnitByCategory(17.sp, 15.5.sp, 14.5.sp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            OnboardingFooter(
                text = stringResource(R.string.privacy_got_it),
                onClick = onNext,
            )
        }
    }
}

@Composable
private fun ShieldMedallion(
    size: Dp,
    entry: Float,
    breath: State<Float>,
    reducedMotion: Boolean,
) {
    val breathScale =
        if (reducedMotion) {
            1f
        } else {
            1f + 0.03f * sin(breath.value * 2f * PI).toFloat()
        }
    Box(
        modifier =
            Modifier
                .size(size)
                .graphicsLayer {
                    alpha = entry
                    val s = (0.85f + 0.15f * entry) * breathScale
                    scaleX = s
                    scaleY = s
                },
        contentAlignment = Alignment.Center,
    ) {
        StudioOnboardingIcon(
            kind = StudioIconKind.ShieldVault,
            accent = HomeSuccessMuted,
            size = size,
        )
    }
}

@Composable
private fun PrivacyPoint(
    kind: StudioIconKind,
    accent: Color,
    title: String,
    description: String,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = RoundedCornerShape(20.dp),
        contentPadding =
            PaddingValues(
                horizontal = adaptiveSizeByCategory(16.dp, 14.dp, 12.dp),
                vertical = adaptiveSizeByCategory(14.dp, 12.dp, 10.dp),
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioOnboardingIcon(
                kind = kind,
                accent = accent,
                size = 40.dp,
            )

            Spacer(modifier = Modifier.width(adaptiveSizeByCategory(14.dp, 12.dp, 10.dp)))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    fontSize = adaptiveTextUnitByCategory(16.sp, 15.sp, 14.sp),
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    fontSize = adaptiveTextUnitByCategory(13.5.sp, 12.5.sp, 12.sp),
                    lineHeight = adaptiveTextUnitByCategory(19.sp, 17.sp, 16.sp),
                )
            }
        }
    }
}
