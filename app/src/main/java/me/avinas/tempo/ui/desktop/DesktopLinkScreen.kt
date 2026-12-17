package me.avinas.tempo.ui.desktop

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.BodyText
import me.avinas.tempo.ui.design.DangerButton
import me.avinas.tempo.ui.design.Disclosure
import me.avinas.tempo.ui.design.FormField
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.GroupLabel
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.SettingsPageScaffold
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.StatColumn
import me.avinas.tempo.ui.design.StatTile
import me.avinas.tempo.ui.design.TempoCard
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.ValueTone
import me.avinas.tempo.ui.design.localizedDatePattern
import me.avinas.tempo.ui.theme.Tempo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DesktopLinkScreen(
    onNavigateBack: () -> Unit,
    viewModel: DesktopLinkViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraPermissionGranted = granted
        if (granted) viewModel.startScanning()
    }

    // Full-screen scanning mode keeps its own camera chrome.
    if (uiState.phase == PairingPhase.SCANNING) {
        DesktopScanningScreen(
            scannerKey = uiState.scannerKey,
            onQrDetected = viewModel::onQrScanned,
            onCancel = viewModel::cancelScanning
        )
        return
    }

    DesktopLinkContent(
        uiState = uiState,
        context = context,
        onBack = onNavigateBack,
        onScanClick = {
            if (cameraPermissionGranted) {
                viewModel.startScanning()
            } else {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        },
        onGenerateQuickConnect = viewModel::prepareQuickConnectCode,
        onManualConnect = viewModel::connectManually,
        onDisconnect = viewModel::unpair,
    )
}

@Composable
internal fun DesktopLinkContent(
    uiState: DesktopLinkUiState,
    context: Context,
    onBack: () -> Unit,
    onScanClick: () -> Unit,
    onGenerateQuickConnect: ((String) -> Unit) -> Unit,
    onManualConnect: (ip: String, port: String, token: String) -> Unit,
    onDisconnect: () -> Unit,
) {
    SettingsPageScaffold(
        title = stringResource(R.string.desktop_link_title),
        onBack = onBack,
        lead = stringResource(R.string.desktop_link_description),
    ) {
        GroupStack {
            DesktopStatusCard(uiState = uiState)

            when (uiState.phase) {
                PairingPhase.CHECKING -> BusyCard(stringResource(R.string.ui_loading), null)

                PairingPhase.UNPAIRED -> UnpairedContent(
                    uiState = uiState,
                    context = context,
                    onScanClick = onScanClick,
                    onGenerateQuickConnect = onGenerateQuickConnect,
                    onManualConnect = onManualConnect
                )

                PairingPhase.PAIRED -> {
                    PairedContent(
                        uiState = uiState,
                        context = context,
                        onCopyQuickConnect = onGenerateQuickConnect,
                        onDisconnect = onDisconnect
                    )
                    uiState.desktopStats?.let { stats ->
                        if (stats.totalPlays > 0) DesktopStatsSection(stats = stats)
                    }
                    DangerButton(
                        text = stringResource(R.string.desktop_disconnect),
                        onClick = onDisconnect,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                PairingPhase.SCANNING -> Unit

                PairingPhase.PROCESSING -> BusyCard("Processing QR code...", "Please wait while we connect to your device")
            }

            uiState.errorMessage?.let { error ->
                Notice(icon = Icons.Rounded.LinkOff, tone = NoticeTone.Negative, text = error)
            }

            if (uiState.phase == PairingPhase.UNPAIRED || uiState.phase == PairingPhase.PAIRED) {
                DesktopAppDownloadRow(context = context)
            }
        }
    }
}

@Composable
private fun BusyCard(message: String, hint: String?) {
    val c = Tempo.colors
    TempoCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TempoSpinner()
            Column {
                Text(message, style = TempoType.bodyStrong, color = c.textPrimary)
                if (hint != null) Text(hint, style = TempoType.body, color = c.textTertiary)
            }
        }
    }
}

/** Where the link stands: one status word and the two addresses that matter. */
@Composable
private fun DesktopStatusCard(uiState: DesktopLinkUiState) {
    val c = Tempo.colors
    val isConnected = uiState.phase == PairingPhase.PAIRED
    val statusText = when {
        uiState.isBatteryCritical -> "Battery Low"
        isConnected && uiState.connectedClientsCount > 0 -> "Live"
        isConnected -> "Paired"
        else -> "Ready"
    }
    HeroCard {
        Text(statusText, style = TempoType.headline, color = c.textPrimary)
        Spacer(Modifier.height(10.dp))
        Text(
            if (uiState.isServerRunning) stringResource(R.string.desktop_receiver_running, uiState.phonePort) else stringResource(R.string.desktop_receiver_stopped),
            style = TempoType.body,
            color = if (uiState.isServerRunning) c.textSecondary else c.warning,
        )
        if (uiState.phoneIp.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "${uiState.phoneIp}:${uiState.phonePort}",
                style = TempoType.caption.copy(fontFamily = FontFamily.Monospace),
                color = c.textTertiary,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Full-screen scanner overlay
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DesktopScanningScreen(
    scannerKey: Int,
    onQrDetected: (String) -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tempo.colors.bg)
    ) {
        // Use key to force remount scanner when needed (for retry)
        key(scannerKey) {
            QrScannerView(
                modifier = Modifier.fillMaxSize(),
                onQrDetected = onQrDetected
            )
        }

        // Dimmed border outside the scanning frame
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(64.dp))

            // Scanning frame indicator
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .border(2.dp, Tempo.colors.textPrimary, TempoShapes.md)
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.desktop_scan_instruction),
                    color = Tempo.colors.textPrimary,
                    style = TempoType.body,
                    textAlign = TextAlign.Center
                )
                SecondaryButton(
                    text = stringResource(R.string.desktop_cancel_scan),
                    onClick = onCancel,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// UNPAIRED state
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnpairedContent(
    uiState: DesktopLinkUiState,
    context: Context,
    onScanClick: () -> Unit,
    onGenerateQuickConnect: ((String) -> Unit) -> Unit,
    onManualConnect: (ip: String, port: String, token: String) -> Unit
) {
    val c = Tempo.colors
    TempoCard {
        Text(stringResource(R.string.desktop_scan_qr_title), style = TempoType.bodyStrong, color = c.textPrimary)
        Spacer(Modifier.height(4.dp))
        BodyText(stringResource(R.string.desktop_scan_qr_subtitle), color = c.textTertiary)
        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            text = stringResource(R.string.desktop_scan_button),
            onClick = onScanClick,
            icon = Icons.Rounded.QrCodeScanner,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // Quick Connect works on Wi-Fi, hotspot, USB tethering and wired LAN.
    TempoCard {
        Text(stringResource(R.string.desktop_quick_connect_title), style = TempoType.bodyStrong, color = c.textPrimary)
        Spacer(Modifier.height(4.dp))
        BodyText(stringResource(R.string.desktop_quick_connect_subtitle), color = c.textTertiary)

        if (uiState.localEndpoints.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            LocalEndpointsList(endpoints = uiState.localEndpoints, port = uiState.phonePort)
        }

        if (uiState.quickConnectCode.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            CodeBlock(uiState.quickConnectCode)
        }

        Spacer(Modifier.height(16.dp))
        SecondaryButton(
            text = stringResource(R.string.desktop_quick_connect_button),
            onClick = {
                onGenerateQuickConnect { code ->
                    if (code.isNotBlank()) copyToClipboard(context, "Tempo Quick Connect", code, R.string.desktop_quick_connect_copied)
                }
            },
            icon = Icons.Rounded.ContentCopy,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    ManualEntrySection(onConnect = onManualConnect)
}

@Composable
private fun ManualEntrySection(
    onConnect: (ip: String, port: String, token: String) -> Unit
) {
    var ip by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("8765") }
    var token by remember { mutableStateOf("") }

    Disclosure(
        title = stringResource(R.string.desktop_manual_entry),
        description = stringResource(R.string.desktop_ip_hint),
    ) {
        FormField(
            value = ip,
            onValueChange = { ip = it },
            label = stringResource(R.string.desktop_ip_hint),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Spacer(Modifier.height(12.dp))
        FormField(
            value = port,
            onValueChange = { port = it },
            label = stringResource(R.string.desktop_port_hint),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Spacer(Modifier.height(12.dp))
        FormField(
            value = token,
            onValueChange = { token = it },
            label = stringResource(R.string.desktop_token_hint),
        )
        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            text = stringResource(R.string.desktop_connect),
            onClick = { onConnect(ip, port, token) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// PAIRED state
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PairedContent(
    uiState: DesktopLinkUiState,
    context: Context,
    onCopyQuickConnect: ((String) -> Unit) -> Unit,
    onDisconnect: () -> Unit
) {
    val c = Tempo.colors
    val session = uiState.session ?: return
    val displayToken = uiState.decryptedTokenPreview.ifBlank { session.authToken }

    if (uiState.connectedClientsCount == 0 && uiState.shortPairCode.isNotBlank()) {
        TempoCard(
            onClick = { copyToClipboard(context, "Tempo Pair Code", uiState.shortPairCode, R.string.desktop_short_pair_code_copied) },
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.desktop_short_pair_code_title), style = TempoType.bodyStrong, color = c.textPrimary, modifier = Modifier.weight(1f))
                androidx.compose.material3.Icon(Icons.Rounded.ContentCopy, stringResource(R.string.desktop_short_pair_code_copied), tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = uiState.shortPairCode,
                style = TempoType.ledgerValue.copy(fontFamily = FontFamily.Monospace, fontSize = 28.sp, letterSpacing = 2.sp),
                color = c.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            BodyText(stringResource(R.string.desktop_short_pair_code_hint), color = c.textTertiary)
        }
    }

    RowGroup {
        session.desktopIp?.let { ip ->
            Divider()
            SettingsRow(
                title = stringResource(R.string.desktop_connected_to),
                value = "$ip:${session.desktopPort ?: "?"}",
                showChevron = false,
            )
        }
        if (session.deviceName.isNotBlank()) {
            Divider()
            SettingsRow(title = stringResource(R.string.desktop_device_name), value = session.deviceName, showChevron = false)
        }
        Divider()
        SettingsRow(
            title = stringResource(R.string.desktop_phone_address),
            value = "${uiState.phoneIp}:${uiState.phonePort}",
            attention = !uiState.isServerRunning,
            showChevron = false,
        )
        session.lastSeenMs?.takeIf { it > 0L }?.let { lastSeen ->
            val formatted = remember(lastSeen) {
                val locale = Locale.getDefault()
                SimpleDateFormat(localizedDatePattern("MMM d, HH:mm", locale), locale).format(Date(lastSeen))
            }
            Divider()
            SettingsRow(title = stringResource(R.string.desktop_last_sync), value = formatted, showChevron = false)
        }
    }

    if (uiState.localEndpoints.size > 1) {
        TempoCard {
            Text(stringResource(R.string.desktop_active_interfaces), style = TempoType.caption, color = c.textTertiary)
            Spacer(Modifier.height(8.dp))
            LocalEndpointsList(endpoints = uiState.localEndpoints, port = uiState.phonePort)
        }
    }

    uiState.liveBrowserNowPlaying?.let { np ->
        TempoCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.desktop_live_browser_playing), style = TempoType.caption, color = c.textTertiary, modifier = Modifier.weight(1f))
                Pill(text = if (np.isPlaying) np.sourceApp.ifBlank { "Playing" } else "Paused")
            }
            Spacer(Modifier.height(6.dp))
            Text(np.title, style = TempoType.bodyStrong, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (np.artist.isNotBlank()) {
                Text(np.artist, style = TempoType.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    TempoCard {
        Text(stringResource(R.string.desktop_auth_token), style = TempoType.bodyStrong, color = c.textPrimary)
        Spacer(Modifier.height(10.dp))
        CodeBlock(displayToken)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            GhostButton(
                text = stringResource(R.string.desktop_copy_code),
                onClick = { copyToClipboard(context, "Tempo Token", displayToken, R.string.desktop_token_copied) },
                color = c.textPrimary,
            )
            GhostButton(
                text = stringResource(R.string.desktop_quick_connect_copy_paired),
                onClick = {
                    onCopyQuickConnect { code ->
                        if (code.isNotBlank()) copyToClipboard(context, "Tempo Quick Connect", code, R.string.desktop_quick_connect_copied)
                    }
                },
                color = c.textPrimary,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Desktop stats (shown when paired and has data)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DesktopStatsSection(stats: DesktopStats) {
    val c = Tempo.colors
    Column {
        GroupLabel(stringResource(R.string.desktop_stats_title))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stats.totalPlays.toString(), stringResource(R.string.desktop_stats_total_scrobbles), Modifier.weight(1f))
                StatTile(formatListeningTime(stats.totalListeningTimeMs), stringResource(R.string.desktop_stats_listening_time), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stats.last7DaysPlays.toString(), stringResource(R.string.desktop_stats_7day_scrobbles), Modifier.weight(1f))
                StatTile(formatListeningTime(stats.last7DaysListeningTimeMs), stringResource(R.string.desktop_stats_7day_time), Modifier.weight(1f))
            }

            if (stats.topArtist != null || stats.topTrack != null) {
                RowGroup {
                    stats.topArtist?.let { artist ->
                        Divider()
                        SettingsRow(title = artist, subtitle = stringResource(R.string.desktop_stats_top_artist), showChevron = false)
                    }
                    stats.topTrack?.let { track ->
                        Divider()
                        SettingsRow(
                            title = if (stats.topTrackArtist != null) "$track — ${stats.topTrackArtist}" else track,
                            subtitle = stringResource(R.string.desktop_stats_top_track),
                            showChevron = false,
                        )
                    }
                }
            }

            if (stats.sourceBreakdown.isNotEmpty()) {
                RowGroup(label = stringResource(R.string.desktop_stats_sources)) {
                    stats.sourceBreakdown.forEach { source ->
                        Divider()
                        SettingsRow(title = source.source.removePrefix("desktop:"), value = "${source.cnt}", showChevron = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(text: String) {
    val c = Tempo.colors
    Text(
        text = text,
        style = TempoType.caption.copy(fontFamily = FontFamily.Monospace, lineHeight = 18.sp),
        color = c.textSecondary,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(TempoShapes.md)
            .background(c.surface2)
            .padding(12.dp),
    )
}

@Composable
private fun LocalEndpointsList(
    endpoints: List<me.avinas.tempo.desktop.LocalEndpoint>,
    port: Int
) {
    val c = Tempo.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        endpoints.take(4).forEach { ep ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(TempoShapes.sm)
                    .background(c.surface2)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(ep.kind.label, style = TempoType.caption, color = c.textTertiary)
                Text("${ep.ip}:$port", style = TempoType.caption.copy(fontFamily = FontFamily.Monospace), color = c.textPrimary)
            }
        }
    }
}

private fun formatListeningTime(ms: Long): String {
    if (ms <= 0) return "0m"
    val totalMinutes = ms / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

private fun copyToClipboard(context: Context, label: String, text: String, toastRes: Int) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, context.getString(toastRes), Toast.LENGTH_SHORT).show()
}

@Composable
private fun DesktopAppDownloadRow(context: Context) {
    RowGroup {
        Divider()
        SettingsRow(
            title = stringResource(R.string.desktop_download_app),
            subtitle = stringResource(R.string.desktop_download_app_desc),
            icon = Icons.Rounded.Download,
            onClick = {
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://tempo.avinash.im/desktop/"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}
