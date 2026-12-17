package me.avinas.tempo.ui.settings

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.service.MusicTrackingService
import me.avinas.tempo.service.TrackingServiceHeartbeat
import me.avinas.tempo.ui.design.ButtonTone
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.SettingsPageScaffold
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.StepRow
import me.avinas.tempo.ui.design.ValueTone
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.utils.OemBackgroundHelper
import me.avinas.tempo.utils.PermissionUtils
import me.avinas.tempo.worker.ServiceHealthWorker

/**
 * Background Protection: live status of the three things that can silently stop tracking (listener,
 * battery optimisation, background restriction), then the steps for this device's manufacturer.
 */
@Composable
fun BackgroundProtectionScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val vendor = remember { OemBackgroundHelper.detectVendor() }
    val osName = remember { OemBackgroundHelper.getDeviceDisplayName() }

    var autostartState by remember { mutableStateOf(OemBackgroundHelper.getAutostartState(context)) }
    var notificationAccessGranted by remember { mutableStateOf(PermissionUtils.isNotificationListenerEnabled(context)) }
    var listenerConnected by remember {
        mutableStateOf(
            TrackingServiceHeartbeat.isListenerConnectedInProcess ||
                TrackingServiceHeartbeat.snapshot(context).listenerConnected
        )
    }
    var batteryExempt by remember { mutableStateOf(OemBackgroundHelper.isBatteryOptimizationExempt(context)) }
    var backgroundRestricted by remember { mutableStateOf(OemBackgroundHelper.isBackgroundRestricted(context)) }
    var isReconnecting by remember { mutableStateOf(false) }

    fun refreshStates() {
        autostartState = OemBackgroundHelper.getAutostartState(context)
        notificationAccessGranted = PermissionUtils.isNotificationListenerEnabled(context)
        listenerConnected = TrackingServiceHeartbeat.isListenerConnectedInProcess ||
            TrackingServiceHeartbeat.snapshot(context).listenerConnected
        batteryExempt = OemBackgroundHelper.isBatteryOptimizationExempt(context)
        backgroundRestricted = OemBackgroundHelper.isBackgroundRestricted(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackgroundProtectionContent(
        vendor = vendor,
        osName = osName,
        autostartState = autostartState,
        notificationAccessGranted = notificationAccessGranted,
        listenerConnected = listenerConnected,
        isReconnecting = isReconnecting,
        batteryExempt = batteryExempt,
        backgroundRestricted = backgroundRestricted,
        onBack = onNavigateBack,
        onListenerAction = {
            if (!notificationAccessGranted) {
                PermissionUtils.openNotificationListenerSettings(context)
            } else {
                isReconnecting = true
                runCatching {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, MusicTrackingService::class.java)
                    )
                }
                ServiceHealthWorker.enqueueCheckNow(context)
                coroutineScope.launch {
                    delay(1_500L)
                    isReconnecting = false
                    refreshStates()
                }
            }
        },
    )
}

@Composable
internal fun BackgroundProtectionContent(
    vendor: OemBackgroundHelper.OemVendor,
    osName: String,
    autostartState: OemBackgroundHelper.AutostartState,
    notificationAccessGranted: Boolean,
    listenerConnected: Boolean,
    isReconnecting: Boolean,
    batteryExempt: Boolean,
    backgroundRestricted: Boolean,
    onBack: () -> Unit,
    onListenerAction: () -> Unit,
) {
    val context = LocalContext.current
    val allGood = notificationAccessGranted && listenerConnected && batteryExempt && !backgroundRestricted &&
        autostartState != OemBackgroundHelper.AutostartState.DISABLED
    val lead = when (vendor) {
        OemBackgroundHelper.OemVendor.XIAOMI ->
            "Xiaomi devices aggressively kill background apps. Complete these steps to ensure Tempo works reliably."
        OemBackgroundHelper.OemVendor.SAMSUNG ->
            "Samsung One UI puts apps to sleep if they are not opened often. Allow unrestricted battery and exclude Tempo from sleeping apps."
        OemBackgroundHelper.OemVendor.ONEPLUS, OemBackgroundHelper.OemVendor.OPPO_REALME ->
            "OxygenOS and ColorOS restrict background listeners unless Auto-launch and Unrestricted battery usage are enabled."
        OemBackgroundHelper.OemVendor.VIVO ->
            "FuntouchOS / OriginOS stops background tracking unless Autostart and High background power usage are enabled."
        OemBackgroundHelper.OemVendor.HUAWEI_HONOR ->
            "EMUI / MagicOS kills background services unless App Launch is managed manually."
        OemBackgroundHelper.OemVendor.ASUS ->
            "ZenUI blocks background services unless enabled in Auto-start Manager."
        OemBackgroundHelper.OemVendor.TRANSSION ->
            "HiOS and XOS freeze background apps while the screen is off, so songs played on the lock screen are missed or cut short. Allow Tempo in Phone Master and turn off power saving for it."
        OemBackgroundHelper.OemVendor.OTHER ->
            "Keep battery usage unrestricted so Android never suspends Tempo while listening to music."
    }

    SettingsPageScaffold(
        title = stringResource(R.string.settings_background_protection),
        onBack = onBack,
        lead = if (allGood) stringResource(R.string.ln_bg_all_good) else lead,
    ) {
        GroupStack {
            val warning = when {
                !notificationAccessGranted ->
                    "Notification access is off, so Tempo cannot see what you are playing."
                !listenerConnected ->
                    "Tempo's listener is disconnected, so plays are not being recorded right now. Reconnect it below."
                vendor == OemBackgroundHelper.OemVendor.XIAOMI && autostartState == OemBackgroundHelper.AutostartState.DISABLED ->
                    "Autostart is disabled. Tempo may stop working in the background."
                backgroundRestricted ->
                    "Background activity is restricted for Tempo in Android settings. Allow background usage so tracking cannot be killed."
                !batteryExempt ->
                    "Battery optimization is active for Tempo. Exempt Tempo so the system does not suspend music tracking."
                else -> null
            }
            if (warning != null) {
                Notice(icon = Icons.Rounded.Warning, tone = NoticeTone.Warning, text = warning)
            }

            RowGroup(label = stringResource(R.string.settings_section_status_access)) {
                Divider()
                SettingsRow(
                    title = osName,
                    subtitle = "Detected Device",
                    icon = Icons.Rounded.PhoneAndroid,
                    value = if (vendor == OemBackgroundHelper.OemVendor.XIAOMI) {
                        when (autostartState) {
                            OemBackgroundHelper.AutostartState.ENABLED -> "Autostart ON"
                            OemBackgroundHelper.AutostartState.DISABLED -> "Autostart OFF"
                            OemBackgroundHelper.AutostartState.UNKNOWN -> "Unknown"
                        }
                    } else null,
                    valueTone = if (autostartState == OemBackgroundHelper.AutostartState.DISABLED) ValueTone.Warning else ValueTone.Neutral,
                )
                Divider()
                StatusRow(
                    label = "Tracking Listener",
                    statusText = when {
                        !notificationAccessGranted -> "Permission missing"
                        isReconnecting -> "Reconnecting..."
                        listenerConnected -> "Connected"
                        else -> "Disconnected"
                    },
                    isHealthy = notificationAccessGranted && listenerConnected,
                    actionLabel = when {
                        !notificationAccessGranted -> "Enable"
                        !listenerConnected -> "Reconnect"
                        else -> null
                    },
                    onAction = onListenerAction,
                )
                Divider()
                StatusRow(
                    label = "Battery Optimization",
                    statusText = if (batteryExempt) "Unrestricted" else "Restricted",
                    isHealthy = batteryExempt,
                    actionLabel = if (!batteryExempt) "Fix" else null,
                    onAction = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                )
                Divider()
                StatusRow(
                    label = "Background Activity",
                    statusText = if (backgroundRestricted) "Restricted by system" else "Allowed",
                    isHealthy = !backgroundRestricted,
                    actionLabel = if (backgroundRestricted) "Fix" else null,
                    onAction = { OemBackgroundHelper.openAppBatterySettings(context) }
                )
            }

            RowGroup(label = "Configure Settings") {
                when (vendor) {
                    OemBackgroundHelper.OemVendor.XIAOMI -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Enable Autostart",
                            description = "Allow Tempo to start automatically",
                            isCompleted = autostartState == OemBackgroundHelper.AutostartState.ENABLED,
                            onClick = { OemBackgroundHelper.openAutostartSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Battery Saver → No restrictions",
                            description = "Security > Battery > App Battery Saver",
                            isCompleted = batteryExempt,
                            onClick = { OemBackgroundHelper.openBatterySaverSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 3,
                            title = "Lock App in Recent Apps",
                            description = "Open recents → drag Tempo down to lock it",
                            showOpenButton = false
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 4,
                            title = "Lock in Boost Speed",
                            description = "Security > Boost speed > Lock applications",
                            onClick = { OemBackgroundHelper.openAppLockSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 5,
                            title = "Disable MIUI Optimizations",
                            description = "Developer Options (Advanced users)",
                            onClick = { OemBackgroundHelper.openDeveloperOptions(context) }
                        )
                    }

                    OemBackgroundHelper.OemVendor.SAMSUNG -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Set Battery to Unrestricted",
                            description = "App info > Battery > Unrestricted",
                            isCompleted = batteryExempt && !backgroundRestricted,
                            onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Exclude from Sleeping Apps",
                            description = "Device Care > Battery > Background usage limits > Never sleeping apps",
                            onClick = { OemBackgroundHelper.openSamsungBatterySettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 3,
                            title = "Disable Adaptive Battery (if needed)",
                            description = "Device Care > Battery > More battery settings",
                            onClick = { OemBackgroundHelper.openSamsungBatterySettings(context) }
                        )
                    }

                    OemBackgroundHelper.OemVendor.ONEPLUS, OemBackgroundHelper.OemVendor.OPPO_REALME -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Enable Auto-launch",
                            description = "Allow Tempo to stay active in the background",
                            onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Allow Background Activity",
                            description = "App info > Battery usage > Allow background activity",
                            isCompleted = batteryExempt && !backgroundRestricted,
                            onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 3,
                            title = "Lock Tempo in Recent Apps",
                            description = "Open Recents → tap the 3-dot menu on Tempo → Lock",
                            showOpenButton = false
                        )
                    }

                    OemBackgroundHelper.OemVendor.VIVO -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Enable Autostart",
                            description = "Allow Tempo to start and stay running automatically",
                            onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Allow High Background Power Usage",
                            description = "Settings > Battery > Background power consumption management",
                            isCompleted = batteryExempt,
                            onClick = { OemBackgroundHelper.openOemBatterySettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 3,
                            title = "Lock Tempo in Recent Apps",
                            description = "Open Recents → pull down or tap Lock on Tempo",
                            showOpenButton = false
                        )
                    }

                    OemBackgroundHelper.OemVendor.HUAWEI_HONOR -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "App Launch → Manage Manually",
                            description = "Enable Auto-launch, Secondary launch & Run in background",
                            onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Disable Battery Optimization",
                            description = "Set Tempo to Don't allow optimization",
                            isCompleted = batteryExempt,
                            onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                        )
                    }

                    OemBackgroundHelper.OemVendor.ASUS -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Allow in Auto-start Manager",
                            description = "Allow Tempo to run persistently in the background",
                            onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Disable Battery Optimization",
                            description = "Allow unrestricted background battery usage",
                            isCompleted = batteryExempt,
                            onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                        )
                    }

                    OemBackgroundHelper.OemVendor.TRANSSION -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Allow Auto-start",
                            description = "Phone Master > Toolbox > Auto-start management > allow Tempo to run in background",
                            onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Turn off Power Saving for Tempo",
                            description = "Settings > Battery > Power saving management for apps > Tempo off",
                            isCompleted = batteryExempt,
                            onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 3,
                            title = "Keep Tempo awake with the screen off",
                            description = "Phone Master > Power Marathon / Advanced: turn off Screen off sleep, then lock Tempo in Recent apps",
                            isCompleted = !backgroundRestricted,
                            onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                        )
                    }

                    OemBackgroundHelper.OemVendor.OTHER -> {
                        Divider()
                        SettingsStep(
                            stepNumber = 1,
                            title = "Set Battery Usage to Unrestricted",
                            description = "Allow Tempo to stay connected without draining battery",
                            isCompleted = batteryExempt,
                            onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                        )
                        Divider()
                        SettingsStep(
                            stepNumber = 2,
                            title = "Allow Background Activity",
                            description = "App info > App battery usage > Unrestricted",
                            isCompleted = !backgroundRestricted,
                            onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                        )
                    }
                }

            }

            SecondaryButton(
                text = "More help on dontkillmyapp.com",
                onClick = { OemBackgroundHelper.openDontKillMyAppForDevice(context) },
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** One thing that must be true for tracking to survive: a calm check when it is, a warning when it is not. */
@Composable
private fun StatusRow(
    label: String,
    statusText: String,
    isHealthy: Boolean,
    actionLabel: String?,
    onAction: () -> Unit
) {
    val c = Tempo.colors
    SettingsRow(
        title = label,
        subtitle = statusText,
        leading = {
            Icon(
                imageVector = if (isHealthy) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (isHealthy) c.textSecondary else c.warning,
                modifier = Modifier.size(20.dp),
            )
        },
        showChevron = false,
        trailing = if (actionLabel != null) {
            { RowButton(actionLabel, onAction, tone = ButtonTone.Primary) }
        } else null,
    )
}

/** A manual step on this device. [onClick] opens the relevant system screen; steps without one are instructions only. */
@Composable
private fun SettingsStep(
    stepNumber: Int,
    title: String,
    description: String,
    isCompleted: Boolean = false,
    showOpenButton: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    StepRow(
        number = stepNumber,
        title = title,
        description = description,
        done = isCompleted,
        actionLabel = if (showOpenButton && onClick != null) "Open" else null,
        onAction = onClick,
    )
}
