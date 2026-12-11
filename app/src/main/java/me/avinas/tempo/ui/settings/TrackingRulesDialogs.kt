package me.avinas.tempo.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogButtonRow
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTextField
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.design.ButtonTone
import me.avinas.tempo.ui.design.FormField
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.OptionRow
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.SwitchRow
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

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
                TempoDialogIcon(icon = Icons.Rounded.HourglassBottom, tint = Tempo.colors.accent)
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
    val c = Tempo.colors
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
            TempoDialogIcon(icon = Icons.Rounded.Timer, tint = c.accent)
            Spacer(modifier = Modifier.height(14.dp))
            TempoDialogTitle(text = stringResource(R.string.tracking_default_max_duration))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = stringResource(R.string.tracking_default_max_description))
            Spacer(modifier = Modifier.height(18.dp))

            Column(Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.surface2)) {
                SwitchRow(
                    title = stringResource(R.string.tracking_no_maximum_duration),
                    checked = noLimit,
                    onCheckedChange = { noLimit = it },
                )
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
                    style = TempoType.caption,
                    color = if (isValid) c.textTertiary else c.negative,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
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
    val c = Tempo.colors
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
                TempoDialogIcon(icon = Icons.Rounded.Timer, tint = c.accent)
                Spacer(modifier = Modifier.height(14.dp))
                TempoDialogTitle(text = stringResource(R.string.tracking_app_duration_limit, app.displayName))
                Spacer(modifier = Modifier.height(16.dp))

                Column(Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.surface2)) {
                    OptionRow(
                        selected = mode == DurationMode.GLOBAL,
                        title = stringResource(R.string.tracking_use_global_limit),
                        subtitle = trackingRules.defaultMaxMusicDurationMs?.let(::formatDuration)
                            ?: stringResource(R.string.tracking_no_limit),
                        onClick = { mode = DurationMode.GLOBAL },
                    )
                    HairlineDivider(startIndent = 16.dp)
                    OptionRow(
                        selected = mode == DurationMode.NO_LIMIT,
                        title = stringResource(R.string.tracking_no_limit),
                        subtitle = stringResource(R.string.tracking_no_limit_app_description),
                        onClick = { mode = DurationMode.NO_LIMIT },
                    )
                    HairlineDivider(startIndent = 16.dp)
                    OptionRow(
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
        FormField(
            value = minutesText,
            onValueChange = { onMinutesChange(it.filter(Char::isDigit).take(4)) },
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.tracking_minutes),
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        FormField(
            value = secondsText,
            onValueChange = {
                val digits = it.filter(Char::isDigit).take(2)
                val parsed = digits.toIntOrNull()
                if (parsed == null || parsed <= 59) onSecondsChange(digits)
            },
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.tracking_seconds),
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
    val c = Tempo.colors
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
            TempoDialogIcon(icon = Icons.Rounded.FilterAlt, tint = c.accent)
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
            Column(Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.surface2)) {
                OptionRow(
                    selected = type == ContentOverrideType.MUSIC,
                    title = stringResource(R.string.tracking_always_music),
                    subtitle = stringResource(R.string.tracking_always_music_description),
                    onClick = { type = ContentOverrideType.MUSIC },
                )
                HairlineDivider(startIndent = 16.dp)
                OptionRow(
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
                        style = TempoType.caption,
                        color = c.textTertiary,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                RowButton(
                    text = stringResource(R.string.tracking_add_rule),
                    tone = ButtonTone.Primary,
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
                Spacer(modifier = Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.surface2)) {
                    rules.forEachIndexed { index, rule ->
                        key(rule.id) {
                            if (index > 0) HairlineDivider(startIndent = 16.dp)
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
    val c = Tempo.colors
    val isAlwaysMusic = rule.contentType == ContentOverrideManager.CONTENT_TYPE_ALWAYS_MUSIC
    val anyTitle = stringResource(R.string.tracking_any_title)
    val anyArtist = stringResource(R.string.tracking_any_artist)
    val deleteLabel = stringResource(R.string.tracking_delete_rule)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isAlwaysMusic) {
                    stringResource(R.string.tracking_always_music)
                } else {
                    stringResource(R.string.tracking_video_non_music)
                },
                style = TempoType.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                color = c.textSecondary,
            )
            Text(
                text = buildString {
                    append(if (rule.originalTitle.isBlank()) anyTitle else rule.originalTitle)
                    append(" • ")
                    append(if (rule.originalArtist.isBlank()) anyArtist else rule.originalArtist)
                },
                style = TempoType.body,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .size(48.dp)
                .clip(TempoShapes.full)
                .clickable(role = Role.Button, onClick = onDelete)
                .semantics { contentDescription = deleteLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.DeleteOutline, null, tint = c.textTertiary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun AddAppDialog(
    onDismiss: () -> Unit,
    onAddApp: (packageName: String, displayName: String) -> Unit,
) {
    val c = Tempo.colors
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
            TempoDialogIcon(icon = Icons.Rounded.Apps, tint = c.accent)
            Spacer(modifier = Modifier.height(12.dp))
            TempoDialogTitle(text = stringResource(R.string.supported_apps_add_title))
            Spacer(modifier = Modifier.height(4.dp))
            TempoDialogBody(text = stringResource(R.string.supported_apps_add_desc))
            Spacer(modifier = Modifier.height(14.dp))

            SearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = stringResource(R.string.supported_apps_add_search_placeholder),
                clearDescription = stringResource(R.string.settings_search_clear),
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 280.dp),
            ) {
                items(
                    items = filteredApps,
                    key = { (packageName, _) -> packageName },
                ) { (packageName, displayName) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(TempoShapes.sm)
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
                                style = TempoType.bodyStrong,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = packageName,
                                style = TempoType.caption,
                                color = c.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.supported_apps_allow),
                            tint = c.textSecondary,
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
                            TempoSpinner(size = 28.dp)
                        }
                    }
                } else if (filteredApps.isEmpty()) {
                    item {
                        InlineMessage(
                            icon = Icons.Rounded.SearchOff,
                            text = stringResource(R.string.supported_apps_empty_title),
                            modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp),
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
