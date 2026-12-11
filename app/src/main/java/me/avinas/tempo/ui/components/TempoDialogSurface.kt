package me.avinas.tempo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.design.DangerButton
import me.avinas.tempo.ui.design.FormField
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/**
 * Dialogs share the card family's language (DESIGN.md §6.6): `surface1`, a lit top edge, 28dp corners,
 * no drop shadow (the scrim does the separating). Their buttons are the app's buttons, their fields
 * are [FormField]s.
 */
object TempoDialogShape {
    val radius = 28.dp
    val shape = RoundedCornerShape(radius)
}

@Composable
fun TempoDialogSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = Tempo.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(TempoDialogShape.shape)
            .background(c.surface1)
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.02f))),
                TempoDialogShape.shape,
            )
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/**
 * Header icon for dialogs: a neutral disc with the glyph in [tint]. Colour is for meaning only
 * (the accent for a choice, `negative` for something destructive).
 */
@Composable
fun TempoDialogIcon(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Int = 48
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Tempo.colors.surface2),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size((size * 0.5).dp)
        )
    }
}

/** Standard dialog title. */
@Composable
fun TempoDialogTitle(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = TempoType.title.copy(fontSize = 20.sp, lineHeight = 26.sp),
        color = Tempo.colors.textPrimary,
        textAlign = TextAlign.Center,
        modifier = modifier
    )
}

/** Standard dialog body text. */
@Composable
fun TempoDialogBody(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Tempo.colors.textSecondary
) {
    Text(
        text = text,
        style = TempoType.body.copy(fontSize = 15.sp, lineHeight = 22.sp),
        color = color,
        textAlign = TextAlign.Center,
        modifier = modifier
    )
}

/** Primary action: the accent capsule, full width. */
@Composable
fun TempoDialogPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    PrimaryButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), icon = icon, enabled = enabled)
}

/** Secondary or dismiss action: the quiet capsule, full width. */
@Composable
fun TempoDialogSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SecondaryButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), enabled = enabled)
}

/** Two-button row: secondary left, primary right. */
@Composable
fun TempoDialogButtonRow(
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
    primaryEnabled: Boolean = true,
    secondaryEnabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SecondaryButton(text = secondaryText, onClick = onSecondary, modifier = Modifier.weight(1f), enabled = secondaryEnabled)
        PrimaryButton(text = primaryText, onClick = onPrimary, modifier = Modifier.weight(1f), enabled = primaryEnabled)
    }
}

/** Destructive action: the tonal `negative` capsule. */
@Composable
fun TempoDialogDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") icon: ImageVector? = null
) {
    DangerButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), enabled = enabled)
}

/** Text field for dialog inputs such as renaming, editing titles, or custom tags. */
@Composable
fun TempoDialogTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    maxLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    FormField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        placeholder = placeholder,
        supporting = supportingText,
        isError = isError,
        singleLine = singleLine && maxLines <= 1,
        keyboardOptions = keyboardOptions,
    )
}

/**
 * A yes/no dialog: icon, title, body, then the confirm action over a cancel action. [destructive]
 * paints the confirm button as the tonal `negative` capsule.
 */
@Composable
fun TempoConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    destructive: Boolean = false,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface(modifier) {
            if (icon != null) {
                TempoDialogIcon(icon = icon, tint = if (destructive) Tempo.colors.negative else Tempo.colors.accent)
                Spacer(Modifier.height(14.dp))
            }
            TempoDialogTitle(text = title)
            Spacer(Modifier.height(8.dp))
            TempoDialogBody(text = body)
            Spacer(Modifier.height(22.dp))
            if (destructive) {
                TempoDialogDangerButton(text = confirmLabel, onClick = onConfirm)
            } else {
                TempoDialogPrimaryButton(text = confirmLabel, onClick = onConfirm)
            }
            Spacer(Modifier.height(8.dp))
            TempoDialogSecondaryButton(text = cancelLabel, onClick = onDismiss)
        }
    }
}
