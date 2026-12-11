package me.avinas.tempo.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import me.avinas.tempo.R
import me.avinas.tempo.data.importexport.ImportExportProgress
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogButtonRow
import me.avinas.tempo.ui.components.TempoDialogDangerButton
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogPrimaryButton
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTextField
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoIcons
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.LevelAvatar
import me.avinas.tempo.ui.design.OptionRow
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.TempoProgressBar
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
import androidx.compose.material3.Text

@Composable
internal fun ProfileEditDialog(
    initialName: String,
    profileImagePath: String?,
    onDismiss: () -> Unit,
    onSaveName: (String) -> Unit,
    onChangePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
) {
    val c = Tempo.colors
    var tempName by remember(initialName) { mutableStateOf(initialName) }
    val changePhotoLabel = stringResource(R.string.settings_change_photo)

    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(88.dp), contentAlignment = Alignment.BottomEnd) {
                    LevelAvatar(
                        imagePath = profileImagePath,
                        name = tempName.trim().ifBlank { "U" },
                        size = 88.dp,
                        onClick = onChangePhoto,
                        onClickLabel = changePhotoLabel,
                    )
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(c.surface3)
                            .border(1.dp, c.hairlineStrong, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PhotoCamera, null, tint = c.textPrimary, modifier = Modifier.size(14.dp))
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(text = stringResource(R.string.settings_profile_dialog_title))
                Spacer(modifier = Modifier.height(4.dp))
                TempoDialogBody(text = stringResource(R.string.settings_profile_dialog_body))
                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RowButton(text = changePhotoLabel, onClick = onChangePhoto)
                    if (!profileImagePath.isNullOrBlank()) {
                        GhostButton(stringResource(R.string.settings_remove_photo), onRemovePhoto, color = c.textSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTextField(
                    value = tempName,
                    onValueChange = { tempName = it },
                    label = stringResource(R.string.settings_display_name),
                )
                Spacer(modifier = Modifier.height(20.dp))
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.settings_save),
                    onPrimary = {
                        val trimmed = tempName.trim()
                        if (trimmed.isNotBlank()) onSaveName(trimmed)
                    },
                    secondaryText = stringResource(R.string.settings_cancel),
                    onSecondary = onDismiss,
                    primaryEnabled = tempName.isNotBlank(),
                )
            }
        }
    }
}

/** One pick out of a short list, applied with a button: the shape of every selector in Settings. */
@Composable
private fun <T> ChoiceDialog(
    icon: ImageVector,
    title: String,
    body: String,
    options: List<Pair<T, String>>,
    selected: T,
    onApply: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tempo.colors
    var pending by remember(selected) { mutableStateOf(selected) }

    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TempoDialogIcon(icon = icon, tint = c.accent)
                Spacer(modifier = Modifier.height(14.dp))
                TempoDialogTitle(text = title)
                Spacer(modifier = Modifier.height(6.dp))
                TempoDialogBody(text = body)
                Spacer(modifier = Modifier.height(16.dp))

                Column(Modifier.fillMaxWidth().clip(me.avinas.tempo.ui.design.TempoShapes.md).background(c.surface2)) {
                    options.forEachIndexed { index, (value, name) ->
                        if (index > 0) HairlineDivider(startIndent = 16.dp)
                        OptionRow(title = name, selected = value == pending, onClick = { pending = value })
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                TempoDialogButtonRow(
                    primaryText = stringResource(R.string.settings_apply),
                    onPrimary = { onApply(pending) },
                    secondaryText = stringResource(R.string.settings_cancel),
                    onSecondary = onDismiss,
                    primaryEnabled = pending != selected,
                )
            }
        }
    }
}

@Composable
internal fun LanguageSelectorDialog(
    languages: List<Pair<String, String>>,
    currentLocale: String,
    onSelectLanguage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        icon = Icons.Rounded.Language,
        title = stringResource(R.string.settings_select_language),
        body = stringResource(R.string.settings_language_subtitle),
        options = languages,
        selected = currentLocale,
        onApply = onSelectLanguage,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun CoverSourceSelectorDialog(
    options: List<Pair<AlbumArtSource?, String>>,
    selectedSource: AlbumArtSource?,
    onSelectSource: (AlbumArtSource?) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        icon = Icons.Rounded.Album,
        title = stringResource(R.string.settings_cover_source_title),
        body = stringResource(R.string.settings_cover_source_description),
        options = options,
        selected = selectedSource,
        onApply = onSelectSource,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun ClearDataConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isClearing: Boolean = false,
    onBackupFirst: (() -> Unit)? = null,
) {
    Dialog(onDismissRequest = { if (!isClearing) onDismiss() }) {
        TempoDialogSurface {
            TempoDialogIcon(icon = TempoIcons.Trash, tint = Tempo.colors.negative)
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.settings_clear_data_title))
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogBody(text = stringResource(R.string.settings_clear_data_msg))
            Spacer(modifier = Modifier.height(22.dp))
            if (onBackupFirst != null) {
                TempoDialogPrimaryButton(
                    text = stringResource(R.string.settings_backup_first),
                    onClick = onBackupFirst,
                    enabled = !isClearing,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            TempoDialogDangerButton(
                text = stringResource(
                    if (isClearing) R.string.settings_clearing_data else R.string.settings_clear_everything,
                ),
                onClick = onConfirm,
                enabled = !isClearing,
            )
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogSecondaryButton(
                text = stringResource(R.string.settings_cancel),
                onClick = onDismiss,
                enabled = !isClearing,
            )
        }
    }
}

@Composable
internal fun ResetAnalyticsIdConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            TempoDialogIcon(icon = Icons.Rounded.Refresh, tint = Tempo.colors.accent)
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.settings_analytics_reset_confirm_title))
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogBody(text = stringResource(R.string.settings_analytics_reset_confirm_body))
            Spacer(modifier = Modifier.height(22.dp))
            TempoDialogButtonRow(
                primaryText = stringResource(R.string.settings_analytics_reset_confirm_action),
                onPrimary = onConfirm,
                secondaryText = stringResource(R.string.settings_cancel),
                onSecondary = onDismiss,
            )
        }
    }
}

@Composable
internal fun ImportProgressDialog(
    progress: ImportExportProgress,
    onCancel: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    Dialog(onDismissRequest = { /* Cannot dismiss outside while in progress */ }) {
        TempoDialogSurface {
            TempoDialogIcon(icon = Icons.Rounded.Backup, tint = c.accent)
            Spacer(modifier = Modifier.height(14.dp))
            TempoDialogTitle(text = stringResource(R.string.settings_processing))
            Spacer(modifier = Modifier.height(6.dp))
            TempoDialogBody(text = progress.phase)
            Spacer(modifier = Modifier.height(18.dp))
            if (progress.isIndeterminate) {
                TempoSpinner(size = 28.dp)
            } else {
                TempoProgressBar(progress = progress.percentage, height = 6.dp)
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "${progress.current}%", style = TempoType.captionNum, color = c.textTertiary)
            }
            if (onCancel != null) {
                Spacer(modifier = Modifier.height(18.dp))
                TempoDialogSecondaryButton(
                    text = stringResource(R.string.settings_cancel),
                    onClick = onCancel,
                )
            }
        }
    }
}

@Composable
internal fun ImportConflictDialog(
    onReplace: () -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        TempoDialogSurface {
            TempoDialogIcon(icon = Icons.Rounded.Backup, tint = Tempo.colors.warning)
            Spacer(modifier = Modifier.height(14.dp))
            TempoDialogTitle(text = stringResource(R.string.settings_import_options))
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogBody(text = stringResource(R.string.settings_import_conflict_msg))
            Spacer(modifier = Modifier.height(22.dp))
            TempoDialogPrimaryButton(
                text = stringResource(R.string.settings_replace_existing),
                onClick = onReplace,
            )
            Spacer(modifier = Modifier.height(8.dp))
            TempoDialogSecondaryButton(
                text = stringResource(R.string.settings_skip_duplicates),
                onClick = onSkip,
            )
            Spacer(modifier = Modifier.height(4.dp))
            GhostButton(stringResource(R.string.settings_cancel), onCancel, color = Tempo.colors.textTertiary)
        }
    }
}
