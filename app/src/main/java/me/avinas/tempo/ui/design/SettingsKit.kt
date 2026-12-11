package me.avinas.tempo.ui.design

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.theme.Tempo

// The settings kit (DESIGN.md §7.4). Every page behind Settings — sub-pages, full-screen routes,
// import flows, dialogs — is assembled from these and from the card family. Nothing in here is
// specific to one screen; if a page needs something else, it is added here first.

// ──────────────────────────────────────────────────────────────
// Page chrome
// ──────────────────────────────────────────────────────────────

/**
 * Top bar of a settings page: back, a compact title that fades in once the page headline has
 * scrolled away, optional actions and a hairline that appears with it. [scrollProvider] returns
 * the scroll offset in px; read inside a graphics layer so scrolling never recomposes the bar.
 */
@Composable
fun SettingsTopBar(
    title: String,
    onBack: () -> Unit,
    scrollProvider: () -> Int,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Tempo.colors
    val fadePx = with(LocalDensity.current) { 56.dp.toPx() }
    val backLabel = stringResource(R.string.settings_back)
    Column(modifier.fillMaxWidth().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .graphicsLayer { alpha = if (backEnabled) 1f else 0.4f }
                    .clickable(enabled = backEnabled, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = backLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = c.textPrimary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = TempoType.title,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).graphicsLayer { alpha = (scrollProvider() / fadePx).coerceIn(0f, 1f) },
            )
            actions()
        }
        Box(Modifier.fillMaxWidth().height(1.dp).graphicsLayer { alpha = (scrollProvider() / fadePx).coerceIn(0f, 1f) }.background(c.hairline))
    }
}

/**
 * The scrolling body of a settings page: the page headline (plain, no serif: Settings is the one
 * screen without an italic word), an optional lead sentence, then [content] in the reading column.
 */
@Composable
fun SettingsPageBody(
    title: String,
    modifier: Modifier = Modifier,
    lead: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    Column(modifier.readingColumn(margin)) {
        Masthead(headline = AnnotatedString(title))
        if (lead != null) {
            Text(lead, style = TempoType.body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = c.textSecondary, modifier = Modifier.padding(top = 6.dp, end = 12.dp))
        }
        Spacer(Modifier.height(if (lead != null) 24.dp else 16.dp))
        content()
        Spacer(Modifier.height(rememberContentBottomPadding(withNavBar = false, extra = 32.dp)))
    }
}

/**
 * A complete settings page: Aurora, the top bar, and a scrolling body. [snackbarHost] floats
 * above the system bar. Pages that animate between several bodies (the Settings hub and its
 * sub-pages) compose [SettingsTopBar] and [SettingsPageBody] themselves.
 */
@Composable
fun SettingsPageScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    lead: String? = null,
    backEnabled: Boolean = true,
    scrollState: ScrollState = rememberScrollState(),
    snackbarHost: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        AuroraBackground()
        Column(Modifier.fillMaxSize()) {
            SettingsTopBar(title = title, onBack = onBack, scrollProvider = { scrollState.value }, backEnabled = backEnabled, actions = actions)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState)) {
                SettingsPageBody(title = title, lead = lead, content = content)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { snackbarHost() }
    }
}

// ──────────────────────────────────────────────────────────────
// Controls
// ──────────────────────────────────────────────────────────────

/** The one switch: `surface3` track off, accent on. Drive it from a [SwitchRow] so the whole row toggles. */
@Composable
fun TempoSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Tempo.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onAccent,
            checkedTrackColor = c.accent,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = c.textSecondary,
            uncheckedTrackColor = c.surface3,
            uncheckedBorderColor = c.hairlineStrong,
            disabledCheckedThumbColor = c.onAccent.copy(alpha = 0.6f),
            disabledCheckedTrackColor = c.accent.copy(alpha = 0.35f),
            disabledCheckedBorderColor = Color.Transparent,
            disabledUncheckedThumbColor = c.textDisabled,
            disabledUncheckedTrackColor = c.surface2,
            disabledUncheckedBorderColor = c.hairline,
        ),
    )
}

/** A [SettingsRow] whose whole surface toggles a [TempoSwitch]. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    SettingsRow(
        title = title,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        icon = icon,
        leading = leading,
        subtitle = subtitle,
        enabled = enabled,
        onClick = null,
        trailing = { TempoSwitch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** A row where one option of several is chosen: a check marks the current one. */
@Composable
fun OptionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val c = Tempo.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TempoType.bodyStrong.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium), color = c.textPrimary)
            if (subtitle != null) Text(subtitle, style = TempoType.body, color = c.textTertiary)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(20.dp)) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = c.accent, modifier = Modifier.size(20.dp))
        }
    }
}

enum class ButtonTone { Primary, Tonal, Danger }

/**
 * A compact capsule for the action at the end of a row ("Allow", "Backup now", "Choose folder").
 * 36dp to look at, 48dp to hit. The full-width actions of a page use the buttons in `TempoDesign`.
 */
@Composable
fun RowButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: ButtonTone = ButtonTone.Tonal,
    enabled: Boolean = true,
) {
    val c = Tempo.colors
    val fill: Color
    val ink: Color
    val edge: Color
    when {
        !enabled -> { fill = c.surface2; ink = c.textDisabled; edge = c.hairline }
        tone == ButtonTone.Primary -> { fill = c.accent; ink = c.onAccent; edge = Color.Transparent }
        tone == ButtonTone.Danger -> { fill = c.negative.copy(alpha = 0.16f); ink = c.negative; edge = c.negative.copy(alpha = 0.45f) }
        else -> { fill = c.surface2; ink = c.textPrimary; edge = c.hairline }
    }
    Box(
        modifier.heightIn(min = 48.dp).clip(TempoShapes.full).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(36.dp).clip(TempoShapes.full).background(fill).border(1.dp, edge, TempoShapes.full).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = TempoType.caption.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp), color = ink, maxLines = 1)
        }
    }
}

/** Indeterminate spinner in the app's colours. */
@Composable
fun TempoSpinner(modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val c = Tempo.colors
    CircularProgressIndicator(modifier.size(size), color = c.accent, trackColor = c.surface3, strokeWidth = 2.dp)
}

/** Indeterminate bar for work with no known length: same track and height as [TempoProgressBar]. */
@Composable
fun TempoIndeterminateBar(modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val c = Tempo.colors
    androidx.compose.material3.LinearProgressIndicator(
        modifier = modifier.fillMaxWidth().height(height).clip(TempoShapes.full),
        color = c.accent,
        trackColor = c.surface3,
    )
}

// ──────────────────────────────────────────────────────────────
// Forms
// ──────────────────────────────────────────────────────────────

/**
 * Text input for settings and dialogs: caption label above, 52dp field on `surface2`, accent ring
 * while focused, `negative` ring and message on error. One look for every field in the app's
 * configuration surfaces.
 */
@Composable
fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supporting: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Tempo.colors
    var focused by remember { mutableStateOf(false) }
    val ring = when {
        isError -> c.negative
        focused -> c.accent
        else -> c.hairline
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        textStyle = TempoType.bodyStrong.copy(color = if (enabled) c.textPrimary else c.textDisabled),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        // The label and message live inside the decoration so they merge into the field's own semantics.
        decorationBox = { inner ->
            Column(Modifier.fillMaxWidth()) {
                if (label != null) {
                    Text(label, style = TempoType.caption, color = c.textSecondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(TempoShapes.md)
                        .background(c.surface2)
                        .border(if (focused || isError) 1.5.dp else 1.dp, ring, TempoShapes.md)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leadingIcon != null) {
                        Icon(leadingIcon, null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = TempoType.bodyStrong, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    }
                }
                if (supporting != null) {
                    Text(supporting, style = TempoType.caption, color = if (isError) c.negative else c.textTertiary, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                }
            }
        },
    )
}

/** 40dp icon button for the end of a [FormField] (show/hide a secret, clear). */
@Composable
fun FieldIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Tempo.colors.textSecondary, modifier = Modifier.size(20.dp))
    }
}

// ──────────────────────────────────────────────────────────────
// Guides
// ──────────────────────────────────────────────────────────────

/**
 * One step of a guide: a numbered ring (a green check once done), the instruction, and an optional
 * text action at the end. Steps live inside a [RowGroup], so the card, hairlines and spacing are
 * the group's.
 */
@Composable
fun StepRow(
    number: Int,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    done: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    val marker: @Composable () -> Unit = {
        Box(
            Modifier.size(28.dp).clip(CircleShape).border(1.5.dp, if (done) c.positive else c.hairlineStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Rounded.Check, null, tint = c.positive, modifier = Modifier.size(16.dp))
            else Text("$number", style = TempoType.captionNum.copy(fontWeight = FontWeight.SemiBold), color = c.textSecondary)
        }
    }
    SettingsRow(
        title = title,
        subtitle = description,
        modifier = modifier,
        leading = marker,
        showChevron = false,
        onClick = null,
        trailing = if (actionLabel != null && onAction != null) {
            { GhostButton(actionLabel, onAction, color = c.textPrimary) }
        } else null,
    )
}

/**
 * A card that shows a title and one-line description and reveals [content] when tapped. The open
 * state survives rotation; [onExpand] fires each time it opens so stale content can refresh.
 */
@Composable
fun Disclosure(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    onExpand: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "disclosureTurn")
    TempoCard(modifier.animateContentSize(), contentPadding = PaddingValues(0.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) {
                    expanded = !expanded
                    if (expanded) onExpand()
                }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = TempoType.bodyStrong, color = c.textPrimary)
                Spacer(Modifier.height(2.dp))
                Text(description, style = TempoType.body, color = c.textTertiary)
            }
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = c.textTertiary, modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn })
        }
        if (expanded) {
            HairlineDivider()
            Column(Modifier.fillMaxWidth().padding(18.dp), content = content)
        }
    }
}

/** Plain paragraph for explanatory copy inside a card. */
@Composable
fun BodyText(text: String, modifier: Modifier = Modifier, color: Color = Tempo.colors.textSecondary) {
    Text(text, style = TempoType.body, color = color, modifier = modifier)
}

/** Vertical rhythm between groups on a settings page. */
val SettingsGroupGap = 28.dp

/** A stack of groups with the page's group gap between them. */
@Composable
fun GroupStack(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SettingsGroupGap), content = content)
}

/** Section label used above content that is not a [RowGroup] (cards, free-form blocks). */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = TempoType.section,
        color = Tempo.colors.textTertiary,
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() },
    )
}
