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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoSurfaceChip
import me.avinas.tempo.ui.theme.TempoWarningBright
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.text.NumberFormat
import java.util.Locale

private val CardShape = RoundedCornerShape(20.dp)
private val ControlShape = RoundedCornerShape(12.dp)
private const val MAX_DISPLAY_NAME_CHARS = 80
private val EXCEPTION_PREFIX_REGEX = Regex("^(?:[a-z]+\\.)+[A-Za-z0-9_]+Exception:\\s*")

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
 * Shared scaffold for every standalone import screen: studio-obsidian backdrop,
 * consistent TopAppBar with a rounded-square service badge, optional BackHandler
 * hook for sub-steps / terminal reset, and edge-to-edge IME-safe body column.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreenScaffold(
    title: String,
    serviceIcon: ImageVector,
    serviceAccent: Color,
    onNavigateBack: () -> Unit,
    onBackOverride: (() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = onBackOverride != null) {
        onBackOverride?.invoke()
    }

    DeepOceanBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ImportServiceBadge(
                                icon = serviceIcon,
                                accent = serviceAccent,
                                size = 32.dp,
                                iconSize = 18.dp,
                                cornerRadius = 10.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { (onBackOverride ?: onNavigateBack).invoke() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                                tint = TextPrimary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { padding ->
            val columnModifier =
                if (scrollable) {
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                } else {
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .imePadding()
                }
            Column(
                modifier = columnModifier,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (scrollable) {
                    Spacer(modifier = Modifier.height(12.dp))
                }
                content()
                if (scrollable) {
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}

/** Rounded-square tinted service badge matching Tempo's settings & restore language. */
@Composable
fun ImportServiceBadge(
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    cornerRadius: Dp = 14.dp,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier =
            modifier
                .size(size)
                .clip(shape)
                .background(accent.copy(alpha = 0.14f))
                .border(1.dp, accent.copy(alpha = 0.26f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** Primary CTA meeting WCAG AA contrast (`TextOnAccent` on `TempoPrimary`, ~8.3:1) and 48dp touch height. */
@Composable
fun ImportPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        shape = ControlShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = TempoPrimary,
                contentColor = TextOnAccent,
                disabledContainerColor = TempoPrimary.copy(alpha = 0.35f),
                disabledContentColor = TextOnAccent.copy(alpha = 0.55f),
            ),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = TextOnAccent,
            )
            Spacer(modifier = Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Secondary outlined button with subtle glass border and 48dp touch height. */
@Composable
fun ImportSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        shape = ControlShape,
        border = BorderStroke(1.dp, GlassBorderMedium),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Flat, non-nested selected-file indicator with an accessible 48dp clear button. */
@Composable
fun ImportSelectedFileChip(
    label: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(ControlShape)
                .background(TempoSurfaceChip)
                .border(1.dp, GlassBorderSoft, ControlShape)
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.FileOpen,
            contentDescription = null,
            tint = TempoPrimary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onClear,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.import_common_clear_selection),
                tint = TextSecondary,
                modifier = Modifier.size(18.dp),
            )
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

/** Primary file-selection hero card with unified Pick → Review → Start Import interaction. */
@Composable
fun ImportFileHeroCard(
    serviceIcon: ImageVector,
    serviceAccent: Color,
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
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = CardShape,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ImportServiceBadge(
                icon = serviceIcon,
                accent = serviceAccent,
                size = 52.dp,
                iconSize = 26.dp,
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )

            if (optionsContent != null) {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = GlassBorderSoft, thickness = 1.dp)
                Spacer(modifier = Modifier.height(12.dp))
                optionsContent()
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (selectedLabel == null) {
                ImportPrimaryButton(
                    text = selectLabel,
                    onClick = onSelect,
                    icon = Icons.Default.FileOpen,
                )
            } else {
                ImportSelectedFileChip(
                    label = selectedLabel,
                    onClear = onClear,
                )
                Spacer(modifier = Modifier.height(12.dp))
                ImportPrimaryButton(
                    text = startImportLabel,
                    onClick = onImport,
                )
                Spacer(modifier = Modifier.height(10.dp))
                ImportSecondaryButton(
                    text = changeFileLabel,
                    onClick = onSelect,
                    icon = Icons.Default.FileOpen,
                )
            }
        }
    }
}

@Composable
fun ImportFileHeroCard(
    serviceIcon: ImageVector,
    serviceAccent: Color,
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
        serviceAccent = serviceAccent,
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

/** Single-indicator progress card (no duplicate circular + linear bars) with optional Cancel button. */
@Composable
fun ImportProgressCard(
    serviceIcon: ImageVector,
    serviceAccent: Color,
    title: String,
    message: String,
    progress: Float?,
    modifier: Modifier = Modifier,
    stats: List<Pair<String, String>> = emptyList(),
    hint: String? = null,
    cancelLabel: String = stringResource(R.string.import_common_cancel),
    onCancel: (() -> Unit)? = null,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = CardShape,
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ImportServiceBadge(
                icon = serviceIcon,
                accent = serviceAccent,
                size = 52.dp,
                iconSize = 26.dp,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))

            if (progress != null) {
                val clamped = progress.coerceIn(0f, 1f)
                val animatedProgress by animateFloatAsState(
                    targetValue = clamped,
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    label = "import_progress",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${(clamped * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = serviceAccent,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                    color = serviceAccent,
                    trackColor = GlassFrostSoft,
                )
            } else {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(14.dp))
                LinearProgressIndicator(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                    color = serviceAccent,
                    trackColor = GlassFrostSoft,
                )
            }

            if (stats.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(ControlShape)
                            .background(TempoSurfaceChip)
                            .border(1.dp, GlassBorderSoft, ControlShape)
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    stats.forEach { (label, value) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = value,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }

            if (!hint.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }

            if (onCancel != null) {
                Spacer(modifier = Modifier.height(20.dp))
                ImportSecondaryButton(
                    text = cancelLabel,
                    onClick = onCancel,
                )
            }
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
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
    }
}

/** Locale-formatted integer count for stats and progress indicators. */
fun formatImportCount(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

fun formatImportCount(value: Int): String = formatImportCount(value.toLong())

/** Unified completion card with key-value stats, structured notes/warnings, and spaced actions. */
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
    val statusColor = if (isSuccess) TempoSuccess else TempoError
    val statusIcon = if (isSuccess) Icons.Rounded.Check else Icons.Default.Error

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = CardShape,
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.14f))
                        .border(1.dp, statusColor.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(26.dp),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )

            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            if (stats.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(ControlShape)
                            .background(TempoSurfaceChip)
                            .border(1.dp, GlassBorderSoft, ControlShape)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    stats.forEachIndexed { index, (label, value) ->
                        ImportStatRow(label = label, value = value)
                        if (index < stats.lastIndex) {
                            HorizontalDivider(color = GlassBorderSoft, thickness = 0.5.dp)
                        }
                    }
                }
            }

            if (notes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    notes.forEach { note ->
                        Text(
                            text = note.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (note.isWarning) TempoWarningBright else TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (warnings.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(ControlShape)
                            .background(TempoWarningBright.copy(alpha = 0.08f))
                            .border(1.dp, TempoWarningBright.copy(alpha = 0.24f), ControlShape)
                            .padding(12.dp),
                ) {
                    if (!warningsTitle.isNullOrBlank()) {
                        Text(
                            text = warningsTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TempoWarningBright,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    warnings.forEach { warning ->
                        Text(
                            text = "• $warning",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            ImportPrimaryButton(
                text = doneLabel,
                onClick = onDone,
            )

            if (onImportAnother != null && !importAnotherLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                ImportSecondaryButton(
                    text = importAnotherLabel,
                    onClick = onImportAnother,
                )
            }
        }
    }
}

/** Unified error card with plain guidance and 12dp-spaced recovery actions. */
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
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = CardShape,
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(TempoError.copy(alpha = 0.14f))
                        .border(1.dp, TempoError.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Error,
                    contentDescription = null,
                    tint = TempoError,
                    modifier = Modifier.size(26.dp),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = friendlyImportErrorMessage(message),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(22.dp))

            ImportPrimaryButton(
                text = retryLabel,
                onClick = onRetry,
            )

            Spacer(modifier = Modifier.height(12.dp))

            ImportSecondaryButton(
                text = backLabel,
                onClick = onBack,
            )
        }
    }
}

/** Subtle bordered notice card (caution, error, or info) with optional 48dp dismiss button. */
@Composable
fun ImportNoticeCard(
    message: String,
    accent: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Default.Info,
    textColor: Color = TextSecondary,
    onDismiss: (() -> Unit)? = null,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = RoundedCornerShape(16.dp),
        borderColor = accent.copy(alpha = 0.30f),
        borderWidth = 1.dp,
        contentPadding =
            PaddingValues(
                start = 14.dp,
                top = if (onDismiss != null) 6.dp else 14.dp,
                bottom = if (onDismiss != null) 6.dp else 14.dp,
                end = if (onDismiss != null) 4.dp else 14.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = if (onDismiss != null) Alignment.CenterVertically else Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = textColor,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.import_common_dismiss),
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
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
    val reducedMotion = rememberReducedMotion()
    var notesExpanded by rememberSaveable(notesDefaultExpanded) { mutableStateOf(notesDefaultExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (notesExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "notes_chevron",
    )

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = CardShape,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()

            if (notes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = GlassBorderSoft, thickness = 1.dp)

                if (notes.size == 1) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = notes.single(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                } else {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { notesExpanded = !notesExpanded }
                                .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.import_common_good_to_know),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary,
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier =
                                Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = chevronRotation },
                        )
                    }

                    AnimatedVisibility(
                        visible = notesExpanded,
                        enter =
                            expandVertically(
                                animationSpec = tween(if (reducedMotion) 0 else 240, easing = FastOutSlowInEasing),
                            ) + fadeIn(tween(if (reducedMotion) 0 else 180)),
                        exit =
                            shrinkVertically(
                                animationSpec = tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing),
                            ) + fadeOut(tween(if (reducedMotion) 0 else 140)),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            notes.forEach { note ->
                                Text(
                                    text = "• $note",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextTertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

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
