package me.avinas.tempo.ui.onboarding

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory
import me.avinas.tempo.ui.utils.rememberScreenHeightPercentage
import me.avinas.tempo.utils.OemBackgroundHelper

@Composable
fun BatteryOptimizationScreen(
    onOptimize: () -> Unit,
    onSkip: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    var isOptimized by remember { mutableStateOf(false) }
    var hasLaunchedSettings by rememberSaveable { mutableStateOf(false) }
    var returnedWithoutExemption by rememberSaveable { mutableStateOf(false) }
    var launchFailed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isOptimized = isBatteryOptimizationDisabled(context)
        if (isOptimized) {
            onOptimize()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (isBatteryOptimizationDisabled(context)) {
                        isOptimized = true
                        returnedWithoutExemption = false
                        launchFailed = false
                        onOptimize()
                    } else if (hasLaunchedSettings) {
                        returnedWithoutExemption = true
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val reducedMotion = rememberReducedMotion()
    val entered = remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { entered.value = true }

    DeepOceanBackground(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            OnboardingTopBar(
                stepIndex = 5,
                totalSteps = 6,
                onBack = onBack,
                skipLabel = stringResource(R.string.battery_skip),
                onSkip = onSkip,
            )

            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = adaptiveSizeByCategory(24.dp, 20.dp, 16.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(6.dp))

                AnimatedOpacity(delay = 80, visible = entered.value) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.battery_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = TextPrimary,
                            fontSize = adaptiveTextUnitByCategory(26.sp, 24.sp, 22.sp),
                            lineHeight = adaptiveTextUnitByCategory(32.sp, 30.sp, 28.sp),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .semantics { heading() },
                        )

                        Spacer(modifier = Modifier.height(rememberScreenHeightPercentage(0.018f)))

                        Text(
                            text = stringResource(R.string.battery_description),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            color = TextSecondary,
                            lineHeight = adaptiveTextUnitByCategory(23.sp, 21.sp, 20.sp),
                            fontSize = adaptiveTextUnitByCategory(16.sp, 15.sp, 14.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (returnedWithoutExemption || launchFailed) {
                    Spacer(modifier = Modifier.height(14.dp))
                    BatteryRecoveryBanner(
                        launchFailed = launchFailed,
                        onOpenSettings = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            hasLaunchedSettings = true
                            val opened =
                                OemBackgroundHelper.openOemBatterySettings(context) ||
                                    OemBackgroundHelper.openAppBatterySettings(context)
                            if (!opened) {
                                launchFailed = true
                            }
                        },
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                AnimatedOpacity(delay = 180, visible = entered.value) {
                    MockupStage(onClick = null) {
                        BatteryUsageMockup()
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            OnboardingFooter(
                text = stringResource(R.string.battery_optimize),
                onClick = {
                    hasLaunchedSettings = true
                    val opened = requestBatteryOptimizationExemption(context)
                    launchFailed = !opened
                },
            )
        }
    }
}

@Composable
private fun BatteryRecoveryBanner(
    launchFailed: Boolean,
    onOpenSettings: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.TintedSolid,
        accentColor = TempoWarning,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.battery_not_granted_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    if (launchFailed) {
                        stringResource(R.string.battery_open_settings_failed)
                    } else {
                        stringResource(R.string.battery_not_granted_body)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                lineHeight = 18.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.battery_open_settings),
                    style = MaterialTheme.typography.labelLarge,
                    color = TempoPrimary,
                )
            }
        }
    }
}

internal fun isBatteryOptimizationDisabled(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}

internal fun requestBatteryOptimizationExemption(context: Context): Boolean {
    val direct =
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            intent.data = Uri.parse("package:${context.packageName}")
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
        }.isSuccess
    if (direct) return true

    val batteryList =
        runCatching {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
        }.isSuccess
    if (batteryList) return true

    return runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = Uri.parse("package:${context.packageName}")
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        context.startActivity(intent)
    }.isSuccess
}
