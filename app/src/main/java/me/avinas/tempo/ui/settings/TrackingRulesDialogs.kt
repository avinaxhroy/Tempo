package me.avinas.tempo.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.AppPreference
import me.avinas.tempo.data.local.entities.ManualContentMark
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.data.preferences.TrackingRulesPreferences.ContentOverrideType
import me.avinas.tempo.data.preferences.TrackingRulesPreferences.DurationMode
import me.avinas.tempo.data.repository.ContentOverrideManager
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.SettingsSearchBar
import me.avinas.tempo.ui.components.TactileActionButton
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogButtonRow
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTextField
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoTactileSwitch
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary

private val DialogOptionShape = RoundedCornerShape(12.dp)
private val OverrideRowShape = RoundedCornerShape(12.dp)
private val AppRowShape = RoundedCornerShape(10.dp)

@Composable
internal fun MinimumPlayDurationDialog(
    initialMs: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
) {
    var secondsText by remember(initialMs) { mutableStateOf((initialMs / 1000L).toString()) }
    val seconds = secondsText.toLongOrNull()
    val isValid = seconds != null && seconds in 1L..600L

    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TempoDialogIcon(
                    icon = Icons.Rounded.HourglassBottom,
                    tint = TempoPrimary,
                    size = 48,
                )
                Spacer(modifier = Modifier.height(14.dp))
                TempoDialogTitle(text = stringResource(R.string.tracking_minimum_listening_time))
                Spacer(modifier = Modifier.height(6.dp))
                TempoDialogBody(text = stringResource(R.string.tracking_minimum_listening_description))
                Spacer(modifier = Modifier.height(18.dp))

                TempoDialogTextField(
                    value = secondsText,
                    onValueChange = { secondsText = it.filter(Char::isDigit).take(3) },
                    label = stringResource(R.string.tracking_seconds),
                    supportingText = stringResource(R.string.tracking_minimum_range),
                    isError = secondsText.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )

                Spacer(modifier = Modifier.height(22.dp))
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.tracking_save),
                    onPrimary = { seconds?.let { onSave(it * 1000L) } },
                    secondaryText = stringResource(R.string.tracking_cancel),
                    onSecondary = onDismiss,
                    primaryEnabled = isValid,
                )
            }
        }
    }
}

@Composable
internal fun DefaultMaxDurationDialog(
    initialMs: Long?,
    onDismiss: () -> Unit,
    onSave: (Long?) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        DefaultMaxDurationDialogContent(
            initialMs = initialMs,
            onDismiss = onDismiss,
            onSave = onSave,
        )
    }
}

@Composable
internal fun DefaultMaxDurationDialogContent(
    initialMs: Long?,
    onDismiss: () -> Unit,
    onSave: (Long?) -> Unit,
) {
    var noLimit by remember(initialMs) { mutableStateOf(initialMs == null) }
    var minutesText by remember(initialMs) {
        mutableStateOf(((initialMs ?: TrackingRulesPreferences.DEFAULT_MAX_MUSIC_DURATION_MS) / 60_000L).toString())
    }
    var secondsText by remember(initialMs) {
        mutableStateOf((((initialMs ?: TrackingRulesPreferences.DEFAULT_MAX_MUSIC_DURATION_MS) / 1000L) % 60L).toString())
    }

    val customMs = durationFieldsToMs(minutesText, secondsText)
    val isValid = noLimit || (customMs != null && customMs in 1_000L..86_400_000L)

    TempoDialogSurface {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TempoDialogIcon(
                icon = Icons.Rounded.Timer,
                tint = TempoPrimary,
                size = 48,
            )
            Spacer(modifier = Modifier.height(14.dp))
            TempoDialogTitle(text = stringResource(R.string.tracking_default_max_duration))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = stringResource(R.string.tracking_default_max_description))
            Spacer(modifier = Modifier.height(18.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DialogOptionShape)
                    .background(if (noLimit) TempoDarkSurfaceElevated else TempoDarkSurfaceSunken.copy(alpha = 0.5f))
                    .toggleable(
                        value = noLimit,
                        role = Role.Switch,
                        onValueChange = { noLimit = it },
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.tracking_no_maximum_duration),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                TempoTactileSwitch(checked = noLimit)
            }

            if (!noLimit) {
                Spacer(modifier = Modifier.height(14.dp))
                DurationFields(
                    minutesText = minutesText,
                    secondsText = secondsText,
                    isError = !isValid,
                    onMinutesChange = { minutesText = it },
                    onSecondsChange = { secondsText = it },
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        if (isValid) R.string.tracking_default_twenty_minutes else R.string.tracking_duration_invalid_error,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isValid) TextTertiary else TempoError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(22.dp))
            TempoDialogButtonRow(
                primaryText = stringResource(R.string.tracking_save),
                onPrimary = { onSave(if (noLimit) null else customMs) },
                secondaryText = stringResource(R.string.tracking_cancel),
                onSecondary = onDismiss,
                primaryEnabled = isValid,
            )
        }
    }
}

@Composable
internal fun AppDurationDialog(
    app: AppPreference,
    trackingRules: TrackingRulesPreferences,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var mode by remember(app.packageName) {
        mutableStateOf(trackingRules.getAppDurationMode(app.packageName))
    }
    val initialCustom = remember(app.packageName) {
        trackingRules.getAppCustomMaxMusicDurationMs(app.packageName)
            ?: trackingRules.defaultMaxMusicDurationMs
            ?: TrackingRulesPreferences.DEFAULT_MAX_MUSIC_DURATION_MS
    }
    var minutesText by remember(app.packageName) {
        mutableStateOf((initialCustom / 60_000L).toString())
    }
    var secondsText by remember(app.packageName) {
        mutableStateOf(((initialCustom / 1000L) % 60L).toString())
    }
    val customMs = durationFieldsToMs(minutesText, secondsText)
    val validCustom = customMs != null && customMs in 1_000L..86_400_000L

    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TempoDialogIcon(
                    icon = Icons.Rounded.Timer,
                    tint = TempoPrimary,
                    size = 48,
                )
                Spacer(modifier = Modifier.height(14.dp))
                TempoDialogTitle(text = stringResource(R.string.tracking_app_duration_limit, app.displayName))
                Spacer(modifier = Modifier.height(16.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DurationModeRow(
                        selected = mode == DurationMode.GLOBAL,
                        title = stringResource(R.string.tracking_use_global_limit),
                        subtitle = trackingRules.defaultMaxMusicDurationMs?.let(::formatDuration)
                            ?: stringResource(R.string.tracking_no_limit),
                        onClick = { mode = DurationMode.GLOBAL },
                    )
                    DurationModeRow(
                        selected = mode == DurationMode.NO_LIMIT,
                        title = stringResource(R.string.tracking_no_limit),
                        subtitle = stringResource(R.string.tracking_no_limit_app_description),
                        onClick = { mode = DurationMode.NO_LIMIT },
                    )
                    DurationModeRow(
                        selected = mode == DurationMode.CUSTOM,
                        title = stringResource(R.string.tracking_custom_limit),
                        subtitle = stringResource(R.string.tracking_custom_limit_description),
                        onClick = { mode = DurationMode.CUSTOM },
                    )
                }

                if (mode == DurationMode.CUSTOM) {
                    Spacer(modifier = Modifier.height(14.dp))
                    DurationFields(
                        minutesText = minutesText,
                        secondsText = secondsText,
                        onMinutesChange = { minutesText = it },
                        onSecondsChange = { secondsText = it },
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.tracking_save),
                    onPrimary = {
                        when (mode) {
                            DurationMode.GLOBAL -> trackingRules.setAppUseGlobal(app.packageName)
                            DurationMode.NO_LIMIT -> trackingRules.setAppNoLimit(app.packageName)
                            DurationMode.CUSTOM -> trackingRules.setAppCustomMaxMusicDurationMs(
                                app.packageName,
                                customMs!!,
                            )
                        }
                        onSaved()
                    },
                    secondaryText = stringResource(R.string.tracking_cancel),
                    onSecondary = onDismiss,
                    primaryEnabled = mode != DurationMode.CUSTOM || validCustom,
                )
            }
        }
    }
}

@Composable
private fun DurationModeRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(DialogOptionShape)
            .background(if (selected) TempoDarkSurfaceElevated else Color.Transparent)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = TempoPrimary),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun DurationFields(
    minutesText: String,
    secondsText: String,
    isError: Boolean = false,
    onMinutesChange: (String) -> Unit,
    onSecondsChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = minutesText,
            onValueChange = { onMinutesChange(it.filter(Char::isDigit).take(4)) },
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.tracking_minutes), style = MaterialTheme.typography.bodyMedium) },
            singleLine = true,
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = DialogOptionShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = TempoPrimary,
                unfocusedBorderColor = GlassBorderSoft,
                focusedLabelColor = TempoPrimary,
                unfocusedLabelColor = TextTertiary,
                cursorColor = TempoPrimary,
                focusedContainerColor = TempoDarkSurfaceSunken,
                unfocusedContainerColor = TempoDarkSurfaceSunken,
                errorBorderColor = TempoError,
                errorContainerColor = TempoDarkSurfaceSunken,
            ),
        )
        OutlinedTextField(
            value = secondsText,
            onValueChange = {
                val digits = it.filter(Char::isDigit).take(2)
                val parsed = digits.toIntOrNull()
                if (parsed == null || parsed <= 59) onSecondsChange(digits)
            },
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.tracking_seconds), style = MaterialTheme.typography.bodyMedium) },
            singleLine = true,
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = DialogOptionShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = TempoPrimary,
                unfocusedBorderColor = GlassBorderSoft,
                focusedLabelColor = TempoPrimary,
                unfocusedLabelColor = TextTertiary,
                cursorColor = TempoPrimary,
                focusedContainerColor = TempoDarkSurfaceSunken,
                unfocusedContainerColor = TempoDarkSurfaceSunken,
                errorBorderColor = TempoError,
                errorContainerColor = TempoDarkSurfaceSunken,
            ),
        )
    }
}

@Composable
internal fun ContentOverridesDialog(
    rules: List<ManualContentMark>,
    onAdd: (String, String, ContentOverrideType) -> Unit,
    onDelete: (ManualContentMark) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        ContentOverridesDialogContent(
            rules = rules,
            onAdd = onAdd,
            onDelete = onDelete,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun ContentOverridesDialogContent(
    rules: List<ManualContentMark>,
    onAdd: (String, String, ContentOverrideType) -> Unit,
    onDelete: (ManualContentMark) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ContentOverrideType.MUSIC) }
    val canAdd = title.isNotBlank() || artist.isNotBlank()

    TempoDialogSurface {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TempoDialogIcon(
                icon = Icons.Rounded.FilterAlt,
                tint = TempoPrimary,
                size = 48,
            )
            Spacer(modifier = Modifier.height(14.dp))
            TempoDialogTitle(text = stringResource(R.string.tracking_content_exceptions))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = stringResource(R.string.tracking_content_exceptions_description))
            Spacer(modifier = Modifier.height(16.dp))

            TempoDialogTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.tracking_title_optional),
            )
            Spacer(modifier = Modifier.height(10.dp))
            TempoDialogTextField(
                value = artist,
                onValueChange = { artist = it },
                label = stringResource(R.string.tracking_artist_optional),
            )

            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DurationModeRow(
                    selected = type == ContentOverrideType.MUSIC,
                    title = stringResource(R.string.tracking_always_music),
                    subtitle = stringResource(R.string.tracking_always_music_description),
                    onClick = { type = ContentOverrideType.MUSIC },
                )
                DurationModeRow(
                    selected = type == ContentOverrideType.VIDEO,
                    title = stringResource(R.string.tracking_video_non_music),
                    subtitle = stringResource(R.string.tracking_video_non_music_description),
                    onClick = { type = ContentOverrideType.VIDEO },
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!canAdd) {
                    Text(
                        text = stringResource(R.string.tracking_content_override_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                TactileActionButton(
                    text = stringResource(R.string.tracking_add_rule),
                    enabled = canAdd,
                    onClick = {
                        if (canAdd) {
                            onAdd(title, artist, type)
                            title = ""
                            artist = ""
                        }
                    },
                )
            }

            if (rules.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = GlassBorderSoft)
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rules.forEach { rule ->
                        key(rule.id) {
                            ContentOverrideItem(
                                rule = rule,
                                onDelete = { onDelete(rule) },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            TempoDialogSecondaryButton(
                text = stringResource(R.string.tracking_done),
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun ContentOverrideItem(
    rule: ManualContentMark,
    onDelete: () -> Unit,
) {
    val isAlwaysMusic = rule.contentType == ContentOverrideManager.CONTENT_TYPE_ALWAYS_MUSIC
    val anyTitle = stringResource(R.string.tracking_any_title)
    val anyArtist = stringResource(R.string.tracking_any_artist)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OverrideRowShape)
            .background(TempoDarkSurfaceSunken)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isAlwaysMusic) {
                    stringResource(R.string.tracking_always_music)
                } else {
                    stringResource(R.string.tracking_video_non_music)
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isAlwaysMusic) TempoPrimary else TextSecondary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(if (rule.originalTitle.isBlank()) anyTitle else rule.originalTitle)
                    append(" • ")
                    append(if (rule.originalArtist.isBlank()) anyArtist else rule.originalArtist)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.tracking_delete_rule),
                tint = TextTertiary,
            )
        }
    }
}

@Composable
internal fun AddAppDialog(
    onDismiss: () -> Unit,
    onAddApp: (packageName: String, displayName: String) -> Unit,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }

    // PackageManager queries + loadLabel() do binder calls and APK asset loads
    // per app; run once on IO, show a spinner until ready.
    var installedApps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(Unit) {
        val apps = withContext(Dispatchers.IO) {
            try {
                val pm = context.packageManager
                val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                pm.queryIntentActivities(mainIntent, 0)
                    .mapNotNull { resolveInfo ->
                        try {
                            Pair(
                                resolveInfo.activityInfo.packageName,
                                resolveInfo.loadLabel(pm).toString(),
                            )
                        } catch (_: Exception) {
                            null
                        }
                    }
                    .distinctBy { it.first }
                    .sortedBy { it.second }
            } catch (_: Exception) {
                emptyList()
            }
        }
        installedApps = apps
    }

    val filteredApps = remember(searchQuery, installedApps) {
        val apps = installedApps.orEmpty()
        if (searchQuery.isBlank()) {
            apps.take(30)
        } else {
            apps.filter {
                it.first.contains(searchQuery, ignoreCase = true) ||
                    it.second.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            TempoDialogIcon(
                icon = Icons.Rounded.Apps,
                tint = TempoPrimary,
                size = 44,
            )
            Spacer(modifier = Modifier.height(12.dp))
            TempoDialogTitle(text = stringResource(R.string.supported_apps_add_title))
            Spacer(modifier = Modifier.height(4.dp))
            TempoDialogBody(text = stringResource(R.string.supported_apps_add_desc))
            Spacer(modifier = Modifier.height(14.dp))

            SettingsSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = stringResource(R.string.supported_apps_add_search_placeholder),
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    items = filteredApps,
                    key = { (packageName, _) -> packageName },
                ) { (packageName, displayName) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppRowShape)
                            .clickable { onAddApp(packageName, displayName) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(
                            packageName = packageName,
                            modifier = Modifier.size(36.dp),
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.supported_apps_allow),
                            tint = TempoPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                if (installedApps == null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = TempoPrimary,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                        }
                    }
                } else if (filteredApps.isEmpty()) {
                    item {
                        NeoSearchEmptyState(
                            title = stringResource(R.string.supported_apps_empty_title),
                            compact = true,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogSecondaryButton(
                text = stringResource(R.string.settings_cancel),
                onClick = onDismiss,
            )
        }
    }
}

internal fun durationFieldsToMs(minutesText: String, secondsText: String): Long? {
    val minutes = if (minutesText.isBlank()) 0L else minutesText.toLongOrNull() ?: return null
    val seconds = if (secondsText.isBlank()) 0L else secondsText.toLongOrNull() ?: return null
    if (minutes !in 0L..1440L || seconds !in 0L..59L) return null
    val totalSeconds = minutes * 60L + seconds
    if (totalSeconds <= 0L) return null
    return totalSeconds * 1000L
}

internal fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "%dh %02dm %02ds".format(hours, minutes, seconds)
        minutes > 0L -> "%dm %02ds".format(minutes, seconds)
        else -> "${seconds}s"
    }
}

@Composable
internal fun appDurationSummary(
    trackingRules: TrackingRulesPreferences,
    packageName: String,
    @Suppress("UNUSED_PARAMETER") revision: Int = 0,
): String {
    return when (trackingRules.getAppDurationMode(packageName)) {
        DurationMode.GLOBAL -> {
            val global = trackingRules.defaultMaxMusicDurationMs
            stringResource(
                R.string.tracking_music_limit_global,
                global?.let(::formatDuration) ?: stringResource(R.string.tracking_no_limit),
            )
        }
        DurationMode.NO_LIMIT -> stringResource(R.string.tracking_music_limit_no_limit)
        DurationMode.CUSTOM -> {
            val custom = trackingRules.getAppCustomMaxMusicDurationMs(packageName)
            stringResource(
                R.string.tracking_music_limit_custom,
                custom?.let(::formatDuration) ?: stringResource(R.string.tracking_global),
            )
        }
    }
}
