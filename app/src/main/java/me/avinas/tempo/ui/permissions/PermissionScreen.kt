package me.avinas.tempo.ui.permissions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.avinas.tempo.R
import me.avinas.tempo.service.MusicTrackingService
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.onboarding.AnimatedOpacity
import me.avinas.tempo.ui.onboarding.MockupStage
import me.avinas.tempo.ui.onboarding.NotificationAccessMockup
import me.avinas.tempo.ui.onboarding.OnboardingFooter
import me.avinas.tempo.ui.onboarding.OnboardingTopBar
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.HomeSuccessMuted
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoPrimaryMuted
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory

/**
 * Permission setup screen that guides users through granting Notification Listener access.
 */
@Composable
fun PermissionScreen(
    onPermissionGranted: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    var notificationListenerGranted by remember { mutableStateOf(false) }
    var hasLaunchedSettings by rememberSaveable { mutableStateOf(false) }
    var returnedWithoutGrant by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        notificationListenerGranted = isNotificationListenerEnabled(context)
        if (notificationListenerGranted) {
            onPermissionGranted()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (isNotificationListenerEnabled(context)) {
                        notificationListenerGranted = true
                        returnedWithoutGrant = false
                        onPermissionGranted()
                    } else if (hasLaunchedSettings) {
                        returnedWithoutGrant = true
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
                stepIndex = 4,
                totalSteps = 6,
                onBack = onBack,
                skipLabel = stringResource(R.string.perm_do_later),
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
                Spacer(modifier = Modifier.height(10.dp))

                AnimatedOpacity(delay = 80, visible = entered.value) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.perm_one_needed),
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

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.perm_how_tempo_sees),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            color = TextSecondary,
                            lineHeight = adaptiveTextUnitByCategory(23.sp, 21.sp, 20.sp),
                            fontSize = adaptiveTextUnitByCategory(16.sp, 15.sp, 14.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (returnedWithoutGrant) {
                    Spacer(modifier = Modifier.height(14.dp))
                    PermissionRecoveryBanner(
                        onOpenAppInfo = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            openAppDetailsSettings(context)
                        },
                    )
                }

                Spacer(modifier = Modifier.height(adaptiveSizeByCategory(22.dp, 18.dp, 14.dp)))

                AnimatedOpacity(delay = 160, visible = entered.value) {
                    MockupStage(onClick = null) {
                        NotificationAccessMockup()
                    }
                }

                Spacer(modifier = Modifier.height(adaptiveSizeByCategory(22.dp, 18.dp, 14.dp)))

                AnimatedOpacity(delay = 240, visible = entered.value) {
                    Column {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PermissionFactCard(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                icon = Icons.Default.Check,
                                accent = HomeSuccessMuted,
                                title = stringResource(R.string.perm_music_only),
                                body = stringResource(R.string.perm_music_apps),
                                bodyColor = TextPrimary.copy(alpha = 0.92f),
                            )
                            PermissionFactCard(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                icon = Icons.Default.Close,
                                accent = TempoPrimaryMuted,
                                title = stringResource(R.string.perm_private_data),
                                body = stringResource(R.string.perm_we_ignore),
                                bodyColor = TextSecondary,
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.perm_runs_efficient),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }

            OnboardingFooter(
                text = stringResource(R.string.perm_enable_access),
                onClick = {
                    hasLaunchedSettings = true
                    openNotificationListenerSettings(context)
                },
            )
        }
    }
}

@Composable
private fun PermissionRecoveryBanner(
    onOpenAppInfo: () -> Unit,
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
                text = stringResource(R.string.perm_not_granted_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.perm_not_granted_body),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                lineHeight = 18.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = onOpenAppInfo,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.perm_open_app_info),
                    style = MaterialTheme.typography.labelLarge,
                    color = TempoPrimary,
                )
            }
        }
    }
}

/**
 * One side of the music-vs-private comparison. Shared by both cards so
 * icon, label and body align cleanly across screen sizes and font scales.
 */
@Composable
private fun PermissionFactCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    accent: Color,
    title: String,
    body: String,
    bodyColor: Color,
) {
    GlassCard(
        modifier = modifier,
        variant = GlassCardVariant.QuietGlass,
        contentPadding = PaddingValues(adaptiveSizeByCategory(16.dp, 14.dp, 12.dp)),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier =
                    Modifier
                        .size(32.dp)
                        .background(Color(0xFF1A1F1F), CircleShape)
                        .border(1.dp, GlassBorderMedium, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                letterSpacing = 0.8.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = bodyColor,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

internal fun isNotificationListenerEnabled(context: Context): Boolean {
    val packageName = context.packageName
    val flat =
        Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        )

    if (flat.isNullOrEmpty()) return false

    val componentName = ComponentName(context, MusicTrackingService::class.java)
    return flat.contains(componentName.flattenToString()) || flat.contains(packageName)
}

internal fun openNotificationListenerSettings(context: Context) {
    val opened =
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
        }.isSuccess
    if (!opened) {
        openAppDetailsSettings(context)
    }
}

internal fun openAppDetailsSettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = Uri.parse("package:${context.packageName}")
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        context.startActivity(intent)
    }
}
