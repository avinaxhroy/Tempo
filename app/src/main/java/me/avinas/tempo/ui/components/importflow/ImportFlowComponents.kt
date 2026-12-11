package me.avinas.tempo.ui.components.importflow

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.AuroraBackground
import me.avinas.tempo.ui.design.BodyText
import me.avinas.tempo.ui.design.ButtonTone
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.SettingsPageBody
import me.avinas.tempo.ui.design.SettingsTopBar
import me.avinas.tempo.ui.design.StatColumn
import me.avinas.tempo.ui.design.TempoCard
import me.avinas.tempo.ui.design.TempoIndeterminateBar
import me.avinas.tempo.ui.design.TempoProgressBar
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.text.NumberFormat
import java.util.Locale

private const val MAX_DISPLAY_NAME_CHARS = 80
private val EXCEPTION_PREFIX_REGEX = Regex("^(?:[a-z]+\\.)+[A-Za-z0-9_]+Exception:\\s*")

// The import flow (DESIGN.md §7.4). Every importer — files or accounts — is the same page: the
// service's mark and headline, one lead card for the current step (choose → progress → result),
// and a how-to card underneath. One accent; the service's own brand colour never leaves its icon.

/** Saveable [Saver] for `List<Uri>` that avoids Bundle serialization issues on Kotlin list subclasses. */
val UriListSaver: Saver<List<Uri>, Any> =
    listSaver(
        save = { uris -> uris.map(Uri::toString) },
        restore = { raw -> raw.map(Uri::parse) },
    )

/** Saveable [Saver] for nullable single [Uri]. */
val NullableUriSaver: Saver<Uri?, Any> =
    Saver(
        save = { uri -> uri?.toString() ?: "" },
        restore = { raw -> (raw as? String)?.takeIf { it.isNotEmpty() }?.let(Uri::parse) },
    )

data class ImportNote(
    val text: String,
    val isWarning: Boolean = false,
)

/**
 * Shared scaffold for every standalone import screen: settings page chrome (Aurora, back, headline
 * that hands over to the top bar on scroll), an IME-safe body, and an optional back override for
 * sub-steps and terminal states.
 */
@Composable
fun ImportScreenScaffold(
    title: String,
    serviceIcon: ImageVector,
    onNavigateBack: () -> Unit,
    onBackOverride: (() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = onBackOverride != null) {
        onBackOverride?.invoke()
    }
    val scrollState = rememberScrollState()

    Box(Modifier.fillMaxSize()) {
        AuroraBackground()
        Column(Modifier.fillMaxSize().imePadding()) {
            SettingsTopBar(
                title = title,
                onBack = onBackOverride ?: onNavigateBack,
                scrollProvider = { scrollState.value },
            )
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier),
            ) {
                SettingsPageBody(title = title) { content() }
            }
        }
    }
}

/** The service's own mark, drawn plain in `textSecondary`: brand colour stays out of the UI. */
@Composable
fun ImportServiceMark(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    Icon(imageVector = icon, contentDescription = null, tint = Tempo.colors.textSecondary, modifier = modifier.size(size))
}

/** Primary CTA: the app's accent capsule at full width, with a spinner while [loading]. */
@Composable
fun ImportPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    PrimaryButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), icon = icon, enabled = enabled, loading = loading)
}

/** Secondary action: the quiet capsule at full width. */
@Composable
fun ImportSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    SecondaryButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), icon = icon, enabled = enabled)
}

/** Selected-file indicator with an accessible 48dp clear button. */
@Composable
fun ImportSelectedFileChip(
    label: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    val clearLabel = stringResource(R.string.import_common_clear_selection)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(TempoShapes.md)
            .background(c.surface2)
            .border(1.dp, c.hairline, TempoShapes.md)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.FileOpen, null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = TempoType.bodyStrong,
            color = c.textPrimary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 14.dp),
        )
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClear)
                .semantics { contentDescription = clearLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * The lead of a file import: the service's mark, what this import does, its options, and the
 * Pick → Review → Start interaction.
 */
@Composable
fun ImportFileHeroCard(
    serviceIcon: ImageVector,
    title: String,
    description: AnnotatedString,
    selectLabel: String,
    startImportLabel: String,
    selectedLabel: String?,
    onSelect: () -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    changeFileLabel: String = stringResource(R.string.import_common_change_file),
    optionsContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Tempo.colors
    HeroCard(modifier = modifier) {
        ImportServiceMark(serviceIcon)
        Spacer(Modifier.height(14.dp))
        Text(title, style = TempoType.title, color = c.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(description, style = TempoType.body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = c.textSecondary)

        if (optionsContent != null) {
            Spacer(Modifier.height(16.dp))
            HairlineDivider()
            Spacer(Modifier.height(12.dp))
            optionsContent()
        }

        Spacer(Modifier.height(20.dp))

        if (selectedLabel == null) {
            ImportPrimaryButton(text = selectLabel, onClick = onSelect, icon = Icons.Rounded.FileOpen)
        } else {
            ImportSelectedFileChip(label = selectedLabel, onClear = onClear)
            Spacer(Modifier.height(12.dp))
            ImportPrimaryButton(text = startImportLabel, onClick = onImport)
            Spacer(Modifier.height(10.dp))
            ImportSecondaryButton(text = changeFileLabel, onClick = onSelect, icon = Icons.Rounded.FileOpen)
        }
    }
}

@Composable
fun ImportFileHeroCard(
    serviceIcon: ImageVector,
    title: String,
    description: String,
    selectLabel: String,
    startImportLabel: String,
    selectedLabel: String?,
    onSelect: () -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    changeFileLabel: String = stringResource(R.string.import_common_change_file),
    optionsContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    ImportFileHeroCard(
        serviceIcon = serviceIcon,
        title = title,
        description = AnnotatedString(description),
        selectLabel = selectLabel,
        startImportLabel = startImportLabel,
        selectedLabel = selectedLabel,
        onSelect = onSelect,
        onClear = onClear,
        onImport = onImport,
        modifier = modifier,
        changeFileLabel = changeFileLabel,
        optionsContent = optionsContent,
    )
}

/** Single-indicator progress card with optional Cancel. */
@Composable
fun ImportProgressCard(
    serviceIcon: ImageVector,
    title: String,
    message: String,
    progress: Float?,
    modifier: Modifier = Modifier,
    stats: List<Pair<String, String>> = emptyList(),
    hint: String? = null,
    cancelLabel: String = stringResource(R.string.import_common_cancel),
    onCancel: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    HeroCard(modifier = modifier) {
        ImportServiceMark(serviceIcon)
        Spacer(Modifier.height(14.dp))
        Text(title, style = TempoType.title, color = c.textPrimary)
        Spacer(Modifier.height(6.dp))

        if (progress != null) {
            val clamped = progress.coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(message, style = TempoType.body, color = c.textSecondary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text("${(clamped * 100).toInt()}%", style = TempoType.bodyStrongNum, color = c.textPrimary)
            }
            Spacer(Modifier.height(14.dp))
            TempoProgressBar(progress = clamped, height = 6.dp)
        } else {
            Text(message, style = TempoType.body, color = c.textSecondary)
            Spacer(Modifier.height(16.dp))
            TempoIndeterminateBar()
        }

        if (stats.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                stats.forEach { (label, value) -> StatColumn(value = value, label = label) }
            }
        }

        if (!hint.isNullOrBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(hint, style = TempoType.caption, color = c.textTertiary)
        }

        if (onCancel != null) {
            Spacer(Modifier.height(20.dp))
            ImportSecondaryButton(text = cancelLabel, onClick = onCancel)
        }
    }
}

/** Key-value summary row used inside [ImportCompletedCard]. */
@Composable
fun ImportStatRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TempoType.body, color = c.textSecondary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = TempoType.bodyStrongNum, color = c.textPrimary)
    }
}

/** A status glyph for the end of a flow: a ring with a check (done) or an exclamation (failed). */
@Composable
private fun ResultGlyph(success: Boolean) {
    val c = Tempo.colors
    val tint = if (success) c.positive else c.negative
    Box(
        Modifier.size(44.dp).clip(CircleShape).border(1.5.dp, tint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (success) Icons.Rounded.Check else Icons.Rounded.ErrorOutline, null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/** Completion card: the result's headline, a ledger of counts, notes and warnings, then the way out. */
@Composable
fun ImportCompletedCard(
    title: String,
    stats: List<Pair<String, String>>,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isSuccess: Boolean = true,
    notes: List<ImportNote> = emptyList(),
    warningsTitle: String? = null,
    warnings: List<String> = emptyList(),
    doneLabel: String = stringResource(R.string.import_common_done),
    importAnotherLabel: String? = null,
    onImportAnother: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    HeroCard(modifier = modifier) {
        ResultGlyph(isSuccess)
        Spacer(Modifier.height(14.dp))
        Text(title, style = TempoType.title, color = c.textPrimary)

        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = TempoType.body, color = c.textSecondary)
        }

        if (stats.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            stats.forEachIndexed { index, (label, value) ->
                if (index > 0) HairlineDivider()
                ImportStatRow(label = label, value = value)
            }
        }

        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                notes.forEach { note ->
                    Text(note.text, style = TempoType.caption, color = if (note.isWarning) c.warning else c.textTertiary)
                }
            }
        }

        if (warnings.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(TempoShapes.md)
                    .background(c.surface2)
                    .padding(14.dp),
            ) {
                if (!warningsTitle.isNullOrBlank()) {
                    Text(warningsTitle, style = TempoType.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = c.warning)
                    Spacer(Modifier.height(6.dp))
                }
                warnings.forEach { warning ->
                    Text("• $warning", style = TempoType.caption, color = c.textSecondary, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        ImportPrimaryButton(text = doneLabel, onClick = onDone)

        if (onImportAnother != null && !importAnotherLabel.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            ImportSecondaryButton(text = importAnotherLabel, onClick = onImportAnother)
        }
    }
}

/** Error card with plain guidance and the two ways out. */
@Composable
fun ImportErrorCard(
    title: String,
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String = stringResource(R.string.import_common_try_again),
    backLabel: String = stringResource(R.string.settings_back),
) {
    val c = Tempo.colors
    HeroCard(modifier = modifier) {
        ResultGlyph(success = false)
        Spacer(Modifier.height(14.dp))
        Text(title, style = TempoType.title, color = c.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(friendlyImportErrorMessage(message), style = TempoType.body, color = c.textSecondary)
        Spacer(Modifier.height(22.dp))
        ImportPrimaryButton(text = retryLabel, onClick = onRetry)
        Spacer(Modifier.height(10.dp))
        ImportSecondaryButton(text = backLabel, onClick = onBack)
    }
}

/** A message that sits above the lead card: caution, error or info, with an optional dismiss. */
@Composable
fun ImportNoticeCard(
    message: String,
    modifier: Modifier = Modifier,
    tone: NoticeTone = NoticeTone.Neutral,
    icon: ImageVector = Icons.Rounded.Info,
    onDismiss: (() -> Unit)? = null,
) {
    Notice(text = message, icon = icon, modifier = modifier, tone = tone, onDismiss = onDismiss)
}

/**
 * Guided instructions card with an optional collapsible "Good to know" caveat list
 * so walls of caveats never compete with the primary walkthrough.
 */
@Composable
fun ImportHowToCard(
    title: String,
    modifier: Modifier = Modifier,
    notes: List<String> = emptyList(),
    notesDefaultExpanded: Boolean = notes.size <= 1,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    var notesExpanded by rememberSaveable(notesDefaultExpanded) { mutableStateOf(notesDefaultExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (notesExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "notes_chevron",
    )

    TempoCard(modifier = modifier) {
        Text(title, style = TempoType.bodyStrong, color = c.textPrimary)
        Spacer(Modifier.height(10.dp))
        content()

        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            HairlineDivider()

            if (notes.size == 1) {
                Spacer(Modifier.height(10.dp))
                Text(notes.single(), style = TempoType.caption, color = c.textTertiary)
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(TempoShapes.sm)
                        .clickable { notesExpanded = !notesExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.import_common_good_to_know), style = TempoType.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = c.textSecondary)
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRotation },
                    )
                }

                AnimatedVisibility(
                    visible = notesExpanded,
                    enter = expandVertically(tween(if (reducedMotion) 0 else 240, easing = FastOutSlowInEasing)) + fadeIn(tween(if (reducedMotion) 0 else 180)),
                    exit = shrinkVertically(tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing)) + fadeOut(tween(if (reducedMotion) 0 else 140)),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        notes.forEach { note -> Text("• $note", style = TempoType.caption, color = c.textTertiary) }
                    }
                }
            }
        }
    }
}

/** Resolves a clean, safe display label for one or more picked [Uri]s. */
@Composable
fun rememberImportSelectionLabel(
    context: Context,
    uris: List<Uri>,
): String? {
    if (uris.isEmpty()) return null
    val firstName = queryDisplayName(context, uris.first())
    return when {
        uris.size == 1 -> firstName ?: stringResource(R.string.import_common_one_file_selected)
        firstName != null ->
            stringResource(R.string.import_common_files_selected_named, uris.size, firstName, uris.size - 1)
        else -> stringResource(R.string.import_common_files_selected, uris.size)
    }
}

private fun queryDisplayName(
    context: Context,
    uri: Uri,
): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx < 0) return@use null
            cursor.getString(idx)?.let(::sanitizeDisplayName)
        }
    }.getOrNull()

private fun sanitizeDisplayName(raw: String): String? {
    val cleaned =
        buildString(raw.length) {
            for (ch in raw) {
                if (ch >= ' ' && ch != '\u007F') append(ch)
            }
        }.trim()
    if (cleaned.isEmpty()) return null
    return if (cleaned.length > MAX_DISPLAY_NAME_CHARS) {
        cleaned.take(MAX_DISPLAY_NAME_CHARS - 1) + "…"
    } else {
        cleaned
    }
}

/** Locale-formatted integer count for stats and progress indicators. */
fun formatImportCount(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

fun formatImportCount(value: Int): String = formatImportCount(value.toLong())

/**
 * Translates raw service/exception messages into plain, actionable copy while
 * preserving already-localized error messages.
 */
@Composable
fun friendlyImportErrorMessage(rawMessage: String): String {
    val trimmed = rawMessage.trim().replace(EXCEPTION_PREFIX_REGEX, "")
    return when {
        trimmed.isEmpty() ->
            stringResource(R.string.import_common_error_generic)
        trimmed.contains("already running", ignoreCase = true) ->
            stringResource(R.string.import_common_error_busy)
        trimmed.contains("No files selected", ignoreCase = true) ||
            trimmed.contains("No file selected", ignoreCase = true) ->
            stringResource(R.string.import_common_error_no_file)
        trimmed.contains("OutOfMemory", ignoreCase = true) ||
            trimmed.contains("not enough memory", ignoreCase = true) ->
            stringResource(R.string.import_common_error_memory)
        trimmed.contains("too large", ignoreCase = true) ||
            trimmed.contains("oversized", ignoreCase = true) ->
            stringResource(R.string.import_common_error_too_large)
        trimmed.contains("could not open", ignoreCase = true) ||
            trimmed.contains("Permission Denial", ignoreCase = true) ||
            trimmed.contains("Invalid file URI", ignoreCase = true) ->
            stringResource(R.string.import_common_error_unreadable_uri)
        trimmed.contains("timed out", ignoreCase = true) ||
            trimmed.contains("Unable to resolve host", ignoreCase = true) ||
            trimmed.contains("Failed to connect", ignoreCase = true) ||
            trimmed.contains("SocketTimeout", ignoreCase = true) ->
            stringResource(R.string.import_common_error_network)
        trimmed.contains("rate limit", ignoreCase = true) ||
            trimmed.contains("429", ignoreCase = true) ->
            stringResource(R.string.import_common_error_rate_limit)
        else -> trimmed
    }
}
