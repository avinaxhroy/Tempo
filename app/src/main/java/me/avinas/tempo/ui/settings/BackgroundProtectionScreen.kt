package me.avinas.tempo.ui.settings

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.service.MusicTrackingService
import me.avinas.tempo.service.TrackingServiceHeartbeat
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.*
import me.avinas.tempo.utils.OemBackgroundHelper
import me.avinas.tempo.utils.PermissionUtils
import me.avinas.tempo.worker.ServiceHealthWorker

/**
 * Background Protection Settings Screen.
 *
 * Shows live listener/battery/background-restriction diagnostics and guides users on any device
 * (Xiaomi, Samsung, OnePlus, Oppo/Realme, Vivo, Huawei/Honor, ASUS, and stock Android) through
 * preventing the system from killing background music tracking.
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_background_protection), color = TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                )
            )
        }
    ) { padding ->
        DeepOceanBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                // Live Health & Device Status Card
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    variant = GlassCardVariant.LowProminence
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PhoneAndroid,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Detected Device",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextTertiary
                                )
                                Text(
                                    text = osName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                            }

                            if (vendor == OemBackgroundHelper.OemVendor.XIAOMI) {
                                val (statusIcon, statusColor, statusText) = when (autostartState) {
                                    OemBackgroundHelper.AutostartState.ENABLED ->
                                        Triple(Icons.Default.CheckCircle, TempoSuccess, "Autostart ON")
                                    OemBackgroundHelper.AutostartState.DISABLED ->
                                        Triple(Icons.Default.Warning, TempoError, "Autostart OFF")
                                    OemBackgroundHelper.AutostartState.UNKNOWN ->
                                        Triple(Icons.AutoMirrored.Filled.HelpOutline, TextTertiary, "Unknown")
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Icon(
                                        imageVector = statusIcon,
                                        contentDescription = null,
                                        tint = statusColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(color = GlassBorderSoft)
                        Spacer(modifier = Modifier.height(10.dp))

                        // Live Listener Status
                        StatusActionRow(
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
                            onAction = {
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
                            }
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Battery Optimization Status
                        StatusActionRow(
                            label = "Battery Optimization",
                            statusText = if (batteryExempt) "Unrestricted" else "Restricted",
                            isHealthy = batteryExempt,
                            actionLabel = if (!batteryExempt) "Fix" else null,
                            onAction = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Android Background Activity Restriction (API 28+)
                        StatusActionRow(
                            label = "Background Activity",
                            statusText = if (backgroundRestricted) "Restricted by system" else "Allowed",
                            isHealthy = !backgroundRestricted,
                            actionLabel = if (backgroundRestricted) "Fix" else null,
                            onAction = { OemBackgroundHelper.openAppBatterySettings(context) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Warning banner for critical restrictions
                if (vendor == OemBackgroundHelper.OemVendor.XIAOMI && autostartState == OemBackgroundHelper.AutostartState.DISABLED) {
                    WarningBanner("Autostart is disabled. Tempo may stop working in the background.")
                    Spacer(modifier = Modifier.height(16.dp))
                } else if (backgroundRestricted) {
                    WarningBanner("Background activity is restricted for Tempo in Android settings. Allow background usage so tracking cannot be killed.")
                    Spacer(modifier = Modifier.height(16.dp))
                } else if (!batteryExempt) {
                    WarningBanner("Battery optimization is active for Tempo. Exempt Tempo so the system does not suspend music tracking.")
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Explanation
                Text(
                    text = "Configure Settings",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when (vendor) {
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
                        OemBackgroundHelper.OemVendor.OTHER ->
                            "Keep battery usage unrestricted so Android never suspends Tempo while listening to music."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Vendor-tailored Settings Steps
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(0.dp),
                    variant = GlassCardVariant.LowProminence
                ) {
                    Column {
                        when (vendor) {
                            OemBackgroundHelper.OemVendor.XIAOMI -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "Enable Autostart",
                                    description = "Allow Tempo to start automatically",
                                    icon = Icons.Default.PlayArrow,
                                    isCompleted = autostartState == OemBackgroundHelper.AutostartState.ENABLED,
                                    onClick = { OemBackgroundHelper.openAutostartSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Battery Saver → No restrictions",
                                    description = "Security > Battery > App Battery Saver",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt,
                                    onClick = { OemBackgroundHelper.openBatterySaverSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 3,
                                    title = "Lock App in Recent Apps",
                                    description = "Open recents → drag Tempo down to lock it",
                                    icon = Icons.Default.Lock,
                                    showOpenButton = false
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 4,
                                    title = "Lock in Boost Speed",
                                    description = "Security > Boost speed > Lock applications",
                                    icon = Icons.Default.Speed,
                                    onClick = { OemBackgroundHelper.openAppLockSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 5,
                                    title = "Disable MIUI Optimizations",
                                    description = "Developer Options (Advanced users)",
                                    icon = Icons.Default.Code,
                                    onClick = { OemBackgroundHelper.openDeveloperOptions(context) }
                                )
                            }

                            OemBackgroundHelper.OemVendor.SAMSUNG -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "Set Battery to Unrestricted",
                                    description = "App info > Battery > Unrestricted",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt && !backgroundRestricted,
                                    onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Exclude from Sleeping Apps",
                                    description = "Device Care > Battery > Background usage limits > Never sleeping apps",
                                    icon = Icons.Default.BedtimeOff,
                                    onClick = { OemBackgroundHelper.openSamsungBatterySettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 3,
                                    title = "Disable Adaptive Battery (if needed)",
                                    description = "Device Care > Battery > More battery settings",
                                    icon = Icons.Default.Tune,
                                    onClick = { OemBackgroundHelper.openSamsungBatterySettings(context) }
                                )
                            }

                            OemBackgroundHelper.OemVendor.ONEPLUS, OemBackgroundHelper.OemVendor.OPPO_REALME -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "Enable Auto-launch",
                                    description = "Allow Tempo to stay active in the background",
                                    icon = Icons.Default.PlayArrow,
                                    onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Allow Background Activity",
                                    description = "App info > Battery usage > Allow background activity",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt && !backgroundRestricted,
                                    onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 3,
                                    title = "Lock Tempo in Recent Apps",
                                    description = "Open Recents → tap the 3-dot menu on Tempo → Lock",
                                    icon = Icons.Default.Lock,
                                    showOpenButton = false
                                )
                            }

                            OemBackgroundHelper.OemVendor.VIVO -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "Enable Autostart",
                                    description = "Allow Tempo to start and stay running automatically",
                                    icon = Icons.Default.PlayArrow,
                                    onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Allow High Background Power Usage",
                                    description = "Settings > Battery > Background power consumption management",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt,
                                    onClick = { OemBackgroundHelper.openOemBatterySettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 3,
                                    title = "Lock Tempo in Recent Apps",
                                    description = "Open Recents → pull down or tap Lock on Tempo",
                                    icon = Icons.Default.Lock,
                                    showOpenButton = false
                                )
                            }

                            OemBackgroundHelper.OemVendor.HUAWEI_HONOR -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "App Launch → Manage Manually",
                                    description = "Enable Auto-launch, Secondary launch & Run in background",
                                    icon = Icons.Default.PlayArrow,
                                    onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Disable Battery Optimization",
                                    description = "Set Tempo to Don't allow optimization",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt,
                                    onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                                )
                            }

                            OemBackgroundHelper.OemVendor.ASUS -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "Allow in Auto-start Manager",
                                    description = "Allow Tempo to run persistently in the background",
                                    icon = Icons.Default.PlayArrow,
                                    onClick = { OemBackgroundHelper.openOemAutostartSettings(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Disable Battery Optimization",
                                    description = "Allow unrestricted background battery usage",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt,
                                    onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                                )
                            }

                            OemBackgroundHelper.OemVendor.OTHER -> {
                                SettingsStep(
                                    stepNumber = 1,
                                    title = "Set Battery Usage to Unrestricted",
                                    description = "Allow Tempo to stay connected without draining battery",
                                    icon = Icons.Default.BatteryFull,
                                    isCompleted = batteryExempt,
                                    onClick = { PermissionUtils.requestBatteryOptimizationExemption(context) }
                                )
                                HorizontalDivider(color = GlassBorderSoft)
                                SettingsStep(
                                    stepNumber = 2,
                                    title = "Allow Background Activity",
                                    description = "App info > App battery usage > Unrestricted",
                                    icon = Icons.Default.Settings,
                                    isCompleted = !backgroundRestricted,
                                    onClick = { OemBackgroundHelper.openAppBatterySettings(context) }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Help Link
                OutlinedButton(
                    onClick = { OemBackgroundHelper.openDontKillMyAppForDevice(context) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = TextPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("More help on dontkillmyapp.com")
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun StatusActionRow(
    label: String,
    statusText: String,
    isHealthy: Boolean,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isHealthy) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (isHealthy) TempoSuccess else TempoWarning,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isHealthy) TempoSuccess else TempoWarning
            )
        }
        if (actionLabel != null) {
            TextButton(
                onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = TempoPrimary)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun WarningBanner(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = TempoError.copy(alpha = 0.2f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = TempoError,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun SettingsStep(
    stepNumber: Int,
    title: String,
    description: String,
    icon: ImageVector,
    isCompleted: Boolean = false,
    showOpenButton: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Step number circle
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(
                    color = if (isCompleted) TempoSuccess else TempoPrimary.copy(alpha = 0.3f),
                    shape = RoundedCornerShape(16.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isCompleted) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Completed",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = stepNumber.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        }
        
        Spacer(modifier = Modifier.width(12.dp))
        
        // Icon
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(24.dp)
        )
        
        Spacer(modifier = Modifier.width(12.dp))
        
        // Text content
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
        
        // Open button
        if (showOpenButton && onClick != null) {
            TextButton(
                onClick = onClick,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = TempoPrimary
                )
            ) {
                Text("Open")
            }
        }
    }
}
