package me.avinas.tempo.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.design.AuroraBackground
import me.avinas.tempo.ui.design.CardShapes
import me.avinas.tempo.ui.design.DurationText
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.GroupLabel
import me.avinas.tempo.ui.design.OnGlass
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.SettingsGroupGap
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.TempoCard
import me.avinas.tempo.ui.design.TempoProgressBar
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.gradientBackdrop
import me.avinas.tempo.ui.navigation.AppearanceViewModel
import me.avinas.tempo.ui.theme.AccentChoice
import me.avinas.tempo.ui.theme.Appearance
import me.avinas.tempo.ui.theme.AppearanceStyle
import me.avinas.tempo.ui.theme.BackgroundMotion
import me.avinas.tempo.ui.theme.BackgroundStyle
import me.avinas.tempo.ui.theme.BaseTheme
import me.avinas.tempo.ui.theme.FrostedGlassPalette
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.SurfaceMaterial
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.TempoColors
import me.avinas.tempo.ui.theme.colors
import me.avinas.tempo.ui.theme.glassPalette
import me.avinas.tempo.ui.theme.onGlass

/** Short label for the Settings hub row, e.g. "Ink · Brass" or "Frosted · Blush Cream". */
@Composable
fun appearanceSummary(appearance: Appearance): String =
    if (appearance.isFrosted) {
        "${stringResource(R.string.appearance_style_frosted)} · ${frostedName(appearance.frostedVariant)}"
    } else {
        "${baseName(appearance.base)} · ${accentName(appearance.accent)}"
    }

@Composable
private fun baseName(base: BaseTheme) = stringResource(
    when (base) {
        BaseTheme.INK -> R.string.appearance_base_ink
        BaseTheme.MIDNIGHT -> R.string.appearance_base_midnight
        BaseTheme.GRAPHITE -> R.string.appearance_base_graphite
        BaseTheme.OBSIDIAN -> R.string.appearance_base_obsidian
        BaseTheme.NEBULA -> R.string.appearance_base_nebula
    }
)

@Composable
private fun accentName(accent: AccentChoice) = stringResource(
    when (accent) {
        AccentChoice.BRASS -> R.string.appearance_accent_brass
        AccentChoice.ICE -> R.string.appearance_accent_ice
        AccentChoice.LILAC -> R.string.appearance_accent_lilac
        AccentChoice.CORAL -> R.string.appearance_accent_coral
        AccentChoice.SAGE -> R.string.appearance_accent_sage
        AccentChoice.SILVER -> R.string.appearance_accent_silver
        AccentChoice.FROM_MUSIC -> R.string.appearance_accent_from_music
    }
)

@Composable
private fun frostedName(variant: FrostedGlassStyle) = stringResource(
    when (variant) {
        FrostedGlassStyle.WARM_BLUSH_CREAM -> R.string.settings_frosted_glass_warm_blush_cream
        FrostedGlassStyle.DUSTY_ROSE_SMOKE -> R.string.settings_frosted_glass_dusty_rose_smoke
    }
)

@Composable
private fun backgroundName(style: BackgroundStyle) = stringResource(
    when (style) {
        BackgroundStyle.AURORA -> R.string.appearance_background_aurora
        BackgroundStyle.GRADIENT -> R.string.appearance_background_gradient
        BackgroundStyle.SOLID -> R.string.appearance_background_solid
        BackgroundStyle.PHOTO -> R.string.appearance_background_photo
    }
)

@Composable
internal fun AppearanceSettingsPage(
    viewModel: AppearanceViewModel = hiltViewModel(),
) {
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.update { it.copy(background = BackgroundStyle.PHOTO, photoUri = uri.toString()) }
        }
    }
    AppearanceSettingsContent(
        appearance = appearance,
        onChange = viewModel::update,
        onPickPhoto = { photoPicker.launch(arrayOf("image/*")) },
        onReset = viewModel::reset,
    )
}

/**
 * Appearance, top to bottom: a live preview of the current look, one theme grid (the five Night
 * bases and the two Frosted glasses), the accent (Night only), the page background, and the
 * glass/solid and motion details that only apply to some of those choices.
 */
@Composable
internal fun AppearanceSettingsContent(
    appearance: Appearance,
    onChange: ((Appearance) -> Appearance) -> Unit,
    onPickPhoto: () -> Unit,
    onReset: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(SettingsGroupGap)) {
        LivePreview()

        Section(
            title = stringResource(R.string.appearance_theme),
            hint = if (appearance.isFrosted) stringResource(R.string.appearance_frosted_hint) else null,
        ) {
            ThemeGrid(appearance, onChange)
        }

        if (!appearance.isFrosted) {
            Section(stringResource(R.string.appearance_accent)) {
                AccentGrid(appearance, onChange)
            }
        }

        Section(stringResource(R.string.appearance_background)) {
            BackgroundGrid(appearance, onChange, onPickPhoto)
            if (appearance.background == BackgroundStyle.PHOTO && appearance.photoUri != null) {
                Spacer(Modifier.height(12.dp))
                GhostButton(stringResource(R.string.appearance_background_change_photo), onPickPhoto)
            }
        }

        if (appearance.background == BackgroundStyle.AURORA) {
            Section(stringResource(R.string.appearance_motion), stringResource(R.string.appearance_motion_hint)) {
                SegmentedToggle(
                    options = BackgroundMotion.entries.toList(),
                    selected = appearance.motion,
                    label = {
                        stringResource(
                            when (it) {
                                BackgroundMotion.ON -> R.string.appearance_motion_on
                                BackgroundMotion.SUBTLE -> R.string.appearance_motion_subtle
                                BackgroundMotion.OFF -> R.string.appearance_motion_off
                            },
                        )
                    },
                    onSelect = { m -> onChange { it.copy(motion = m) } },
                )
            }
        }

        if (!appearance.isFrosted) {
            Section(stringResource(R.string.appearance_surfaces), stringResource(R.string.appearance_surfaces_hint)) {
                SegmentedToggle(
                    options = SurfaceMaterial.entries.toList(),
                    selected = appearance.surfaces,
                    label = { stringResource(if (it == SurfaceMaterial.GLASS) R.string.appearance_surfaces_glass else R.string.appearance_surfaces_solid) },
                    onSelect = { m -> onChange { it.copy(surfaces = m) } },
                )
            }
        }

        RowGroup {
            SettingsRow(
                title = stringResource(R.string.appearance_reset),
                icon = Icons.Rounded.Refresh,
                showChevron = false,
                onClick = onReset,
            )
        }
    }
}

/** A labelled card of controls; [hint] explains the choice underneath. */
@Composable
private fun Section(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Column {
        GroupLabel(title)
        TempoCard(contentPadding = PaddingValues(16.dp)) { content() }
        if (hint != null) {
            Text(hint, style = TempoType.caption, color = Tempo.colors.textTertiary, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp))
        }
    }
}

/** Equal-width cells, [columns] to a row; a short last row keeps the cell width. */
@Composable
private fun <T> Grid(items: List<T>, columns: Int, modifier: Modifier = Modifier, spacing: Dp = 12.dp, cell: @Composable BoxScope.(T) -> Unit) {
    Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                row.forEach { item -> Box(Modifier.weight(1f)) { cell(item) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val TileShape = RoundedCornerShape(16.dp)

/**
 * The shared selectable cell: a picture with its name under it. Selection is an accent ring with a
 * check badge, so it never depends on the picture's own colours.
 */
@Composable
private fun ChoiceTile(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    aspectRatio: Float,
    picture: @Composable BoxScope.() -> Unit,
) {
    val c = Tempo.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .border(2.dp, if (selected) c.accent else Color.Transparent, TileShape)
                .padding(4.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, c.hairlineStrong, RoundedCornerShape(12.dp)),
        ) {
            picture()
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(c.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(14.dp))
                }
            }
        }
        Text(
            name,
            style = TempoType.caption,
            color = if (selected) c.textPrimary else c.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
        )
    }
}

// ── Theme ─────────────────────────────────────────────────────

private data class ThemeOption(
    val key: String,
    val preview: Appearance,
    val selected: Boolean,
    val apply: (Appearance) -> Appearance,
)

@Composable
private fun ThemeGrid(appearance: Appearance, onChange: ((Appearance) -> Appearance) -> Unit) {
    val options = BaseTheme.entries.map { base ->
        ThemeOption(
            key = base.storageKey,
            preview = appearance.copy(style = AppearanceStyle.NIGHT_STUDIO, base = base),
            selected = !appearance.isFrosted && appearance.base == base,
            apply = { it.copy(style = AppearanceStyle.NIGHT_STUDIO, base = base) },
        )
    } + FrostedGlassStyle.entries.map { variant ->
        ThemeOption(
            key = variant.storageKey,
            preview = appearance.copy(style = AppearanceStyle.FROSTED, frostedVariant = variant),
            selected = appearance.isFrosted && appearance.frostedVariant == variant,
            apply = { it.copy(style = AppearanceStyle.FROSTED, frostedVariant = variant) },
        )
    }
    val musicAccent = if (appearance.accent == AccentChoice.FROM_MUSIC && !appearance.isFrosted) Tempo.colors.accent else null
    Grid(options, columns = 4, spacing = 8.dp) { option ->
        val colors = option.preview.colors(musicAccent)
        val glass = option.preview.glassPalette(colors)
        val name = if (option.preview.isFrosted) frostedName(option.preview.frostedVariant) else baseName(option.preview.base)
        ChoiceTile(name, option.selected, onClick = { onChange(option.apply) }, aspectRatio = 0.86f) {
            ThemeSketch(colors, glass, isFrosted = option.preview.isFrosted)
        }
    }
}

/** A thumbnail of a screen in that theme: a headline, a card with a progress line, the tab bar. */
@Composable
private fun BoxScope.ThemeSketch(colors: TempoColors, glass: FrostedGlassPalette, isFrosted: Boolean) {
    val onBar = colors.onGlass(glass)
    Column(Modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.weight(1f).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.fillMaxWidth(0.62f).height(6.dp).clip(CircleShape).background(colors.textPrimary))
            Box(Modifier.fillMaxWidth(0.42f).height(4.dp).clip(CircleShape).background(colors.textTertiary))
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.surface1)
                    .border(1.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .padding(6.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth(0.5f).height(3.dp).clip(CircleShape).background(colors.textSecondary))
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(colors.surface3)) {
                        Box(Modifier.fillMaxWidth(0.6f).height(3.dp).clip(CircleShape).background(colors.accent))
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(14.dp)
                .background(if (isFrosted) glass.fallbackBodyTop else colors.surface1),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(4) { i ->
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (i == 0) onBar.accent else onBar.textTertiary))
            }
        }
    }
}

// ── Accent ────────────────────────────────────────────────────

@Composable
private fun AccentGrid(appearance: Appearance, onChange: ((Appearance) -> Appearance) -> Unit) {
    val c = Tempo.colors
    val fixed = AccentChoice.entries.mapNotNull { a -> a.color?.let { a to it } }
    val musicBrush = Brush.sweepGradient(fixed.map { it.second } + fixed.first().second)
    Grid(AccentChoice.entries.toList(), columns = 4, spacing = 8.dp) { accent ->
        val color = accent.color
        AccentSwatch(
            name = accentName(accent),
            fill = if (color != null) Brush.linearGradient(listOf(color, color)) else musicBrush,
            ink = c.bg,
            icon = if (color == null) Icons.Rounded.MusicNote else null,
            selected = appearance.accent == accent,
            onClick = { onChange { it.copy(accent = accent) } },
        )
    }
}

@Composable
private fun AccentSwatch(
    name: String,
    fill: Brush,
    ink: Color,
    icon: ImageVector?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = Tempo.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .border(2.dp, if (selected) c.textPrimary else Color.Transparent, CircleShape)
                .padding(5.dp)
                .clip(CircleShape)
                .background(fill),
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> Icon(Icons.Rounded.Check, null, tint = ink, modifier = Modifier.size(20.dp))
                icon != null -> Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            name,
            style = TempoType.caption,
            color = if (selected) c.textPrimary else c.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

// ── Background ────────────────────────────────────────────────

@Composable
private fun BackgroundGrid(appearance: Appearance, onChange: ((Appearance) -> Appearance) -> Unit, onPickPhoto: () -> Unit) {
    val c = Tempo.colors
    Grid(BackgroundStyle.entries.toList(), columns = 4, spacing = 8.dp) { style ->
        val selected = appearance.background == style
        val onClick = when {
            style != BackgroundStyle.PHOTO -> { { onChange { it.copy(background = style) } } }
            appearance.photoUri != null && !selected -> { { onChange { it.copy(background = BackgroundStyle.PHOTO) } } }
            else -> onPickPhoto
        }
        ChoiceTile(backgroundName(style), selected, onClick, aspectRatio = 0.72f) {
            when (style) {
                BackgroundStyle.AURORA -> Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.verticalGradient(listOf(c.surface1, c.bg, c.sunken)))
                    drawRect(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.30f), Color.Transparent), center = Offset(size.width * 0.85f, size.height * 0.12f), radius = size.maxDimension * 0.6f))
                    drawRect(Brush.radialGradient(listOf(lerp(c.surface3, c.accent, 0.25f).copy(alpha = 0.45f), Color.Transparent), center = Offset(size.width * 0.1f, size.height * 0.6f), radius = size.maxDimension * 0.5f))
                }
                BackgroundStyle.GRADIENT -> Box(Modifier.fillMaxSize().background(gradientBackdrop(c)))
                BackgroundStyle.SOLID -> Box(Modifier.fillMaxSize().background(c.bg))
                BackgroundStyle.PHOTO -> PhotoSketch(appearance.photoUri)
            }
        }
    }
}

@Composable
private fun PhotoSketch(photoUri: String?) {
    val c = Tempo.colors
    Box(Modifier.fillMaxSize().background(c.surface2), contentAlignment = Alignment.Center) {
        if (photoUri != null) {
            CachedAsyncImage(imageUrl = photoUri, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, targetSizeDp = 96)
            Box(Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.35f)))
        } else {
            Icon(Icons.Rounded.Photo, null, tint = c.textSecondary, modifier = Modifier.size(22.dp))
        }
    }
}

// ── Preview ───────────────────────────────────────────────────

/**
 * The current look in miniature, drawn with the tokens applied app-wide: the real background,
 * the lead number on a card, and the tab bar in its own material (cream glass takes dark ink).
 */
@Composable
private fun LivePreview() {
    val c = Tempo.colors
    val glass = LocalFrostedGlassPalette.current
    val description = stringResource(R.string.appearance_preview_description)
    Box(
        Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(CardShapes.hero)
            .border(1.dp, c.hairlineStrong, CardShapes.hero)
            .semantics { contentDescription = description },
    ) {
        AuroraBackground()
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
            Text(stringResource(R.string.period_this_week).uppercase(), style = TempoType.section, color = c.textTertiary)
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CardShapes.card)
                    .background(c.surface1)
                    .border(1.dp, c.hairline, CardShapes.card)
                    .padding(16.dp),
            ) {
                DurationText("16h 42m", numberStyle = TempoType.numeral.copy(fontSize = TempoType.numeral.fontSize * 0.6f, lineHeight = TempoType.numeral.lineHeight * 0.6f))
                Spacer(Modifier.height(12.dp))
                TempoProgressBar(progress = 0.64f)
            }
        }
        PreviewTabBar(c, glass, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun PreviewTabBar(c: TempoColors, glass: FrostedGlassPalette, modifier: Modifier) {
    val body = if (c.isFrosted) {
        Brush.verticalGradient(listOf(glass.fallbackBodyTop, glass.fallbackBodyMid, glass.fallbackBodyBottom))
    } else {
        Brush.linearGradient(listOf(c.surface1.copy(alpha = 0.97f), c.surface1.copy(alpha = 0.97f)))
    }
    Box(modifier.fillMaxWidth().height(56.dp).background(body)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        OnGlass(enabled = c.isFrosted) {
            val t = Tempo.colors
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    Triple(Icons.Rounded.Home, R.string.nav_home, true),
                    Triple(Icons.Outlined.Leaderboard, R.string.nav_stats, false),
                    Triple(Icons.Outlined.History, R.string.nav_history, false),
                    Triple(Icons.Outlined.Person, R.string.nav_you, false),
                ).forEach { (icon, label, on) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, null, tint = if (on) t.accent else t.textTertiary, modifier = Modifier.size(20.dp))
                        Text(stringResource(label), style = TempoType.caption, color = if (on) t.textPrimary else t.textTertiary, maxLines = 1)
                    }
                }
            }
        }
    }
}
