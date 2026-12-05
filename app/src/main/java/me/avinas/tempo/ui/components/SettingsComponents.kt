package me.avinas.tempo.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassBorderTint
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.util.Locale

private val PillShape = RoundedCornerShape(999.dp)
private val IconBadgeShape = RoundedCornerShape(10.dp)
private val OptionBadgeShape = RoundedCornerShape(9.dp)
private val HubIconShape = RoundedCornerShape(11.dp)
private val BannerActionShape = RoundedCornerShape(10.dp)
private val BannerAccentBarShape = RoundedCornerShape(999.dp)
private val GroupCardShape = RoundedCornerShape(20.dp)

private val TactileButtonFill = Brush.verticalGradient(
    colors = listOf(Color(0xFF1F2525), Color(0xFF131818)),
)
private val TactileButtonDisabledFill = Brush.verticalGradient(
    colors = listOf(Color(0xFF151919), Color(0xFF101414)),
)
private val TactileButtonBorder = Brush.verticalGradient(
    colors = listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f)),
)
private val TactileButtonDisabledBorder = Brush.verticalGradient(
    colors = listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.02f)),
)

private val SwitchTrackOffFill = Brush.verticalGradient(
    colors = listOf(Color(0xFF070A0A), Color(0xFF121717)),
)
private val SwitchTrackOffBorder = Brush.verticalGradient(
    colors = listOf(Color.Black.copy(alpha = 0.55f), Color.White.copy(alpha = 0.09f)),
)
private val SwitchTrackOnFill = Brush.verticalGradient(
    colors = listOf(Color(0xFF733B51), Color(0xFFA6667F)),
)
private val SwitchTrackOnBorder = Brush.verticalGradient(
    colors = listOf(Color.Black.copy(alpha = 0.35f), Color(0xFFE4B8C9).copy(alpha = 0.24f)),
)
private val SwitchThumbOffFill = Brush.verticalGradient(
    colors = listOf(Color(0xFF889292), Color(0xFF616A6A)),
)
private val SwitchThumbOnFill = Brush.verticalGradient(
    colors = listOf(Color(0xFFF2F6F6), Color(0xFFC9D3D3)),
)
private val SwitchThumbRim = Brush.verticalGradient(
    colors = listOf(Color.White.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.25f)),
)

@Composable
fun SettingsSectionHeader(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = KickerSmall,
        color = TextTertiary,
        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
    )
}

@Composable
fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassCard(
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        variant = GlassCardVariant.LowProminence,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun SettingsInsetDivider(
    hasLeadingIcon: Boolean = false,
    startIndent: Dp = if (hasLeadingIcon) 52.dp else 16.dp,
) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        color = GlassBorderSoft,
    )
}

@Composable
fun SettingsStatusPill(
    text: String,
    color: Color = TempoPrimary,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = PillShape,
        color = GlassFrostSoft,
        border = BorderStroke(1.dp, GlassBorderSoft),
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun SettingsIconBadge(
    icon: ImageVector,
    tint: Color = TextSecondary,
    containerColor: Color = GlassFrostSoft,
    size: Int = 36,
) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(IconBadgeShape)
            .background(containerColor)
            .border(1.dp, GlassBorderSoft, IconBadgeShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun SettingsHubRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    iconTint: Color = TextPrimary.copy(alpha = 0.85f),
    iconContainerColor: Color = GlassFrostSoft,
    iconBorderColor: Color = GlassBorderSoft,
    statusDotColor: Color? = null,
    badgeText: String? = null,
    badgeColor: Color = TempoPrimary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(HubIconShape)
                .background(iconContainerColor)
                .border(1.dp, iconBorderColor, HubIconShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (statusDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clearAndSetSemantics {}
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badgeText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            SettingsStatusPill(text = badgeText, color = badgeColor)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun TactileActionPill(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .shadow(
                elevation = if (enabled) 3.dp else 0.dp,
                shape = BannerActionShape,
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.6f),
            )
            .clip(BannerActionShape)
            .background(if (enabled) TactileButtonFill else TactileButtonDisabledFill, BannerActionShape)
            .border(1.dp, if (enabled) TactileButtonBorder else TactileButtonDisabledBorder, BannerActionShape)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) TextPrimary else TextTertiary,
        )
    }
}

@Composable
fun TactileActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(BannerActionShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        TactileActionPill(
            text = text,
            enabled = enabled,
        )
    }
}

@Composable
fun TempoTactileSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 0.dp,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
        label = "TactileSwitchThumb",
    )

    Box(
        modifier = modifier
            .size(width = 50.dp, height = 28.dp)
            .clip(CircleShape)
            .background(if (checked) SwitchTrackOnFill else SwitchTrackOffFill, CircleShape)
            .border(1.dp, if (checked) SwitchTrackOnBorder else SwitchTrackOffBorder, CircleShape)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(
                    elevation = 3.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.55f),
                    spotColor = Color.Black.copy(alpha = 0.70f),
                )
                .clip(CircleShape)
                .background(if (checked) SwitchThumbOnFill else SwitchThumbOffFill, CircleShape)
                .border(0.5.dp, SwitchThumbRim, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = if (checked) 0.18f else 0.28f)),
            )
        }
    }
}

@Composable
fun SettingsStatusBanner(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .clip(GroupCardShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {},
        contentPadding = PaddingValues(14.dp),
        variant = GlassCardVariant.Obsidian,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(BannerAccentBarShape)
                    .background(accentColor.copy(alpha = 0.85f)),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(IconBadgeShape)
                    .background(GlassFrostSoft)
                    .border(1.dp, GlassBorderSoft, IconBadgeShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            TactileActionPill(text = actionLabel)
        }
    }
}

@Composable
fun SettingsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    NeoSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = placeholder,
        modifier = modifier,
        clearContentDescription = stringResource(R.string.settings_search_clear),
        clearFocusOnClear = true,
    )
}

@Composable
fun SettingsOption(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    textColor: Color = TextPrimary,
    showArrow: Boolean = true,
    icon: ImageVector? = null,
    iconTint: Color = TextSecondary,
    badgeText: String? = null,
    badgeColor: Color = TempoPrimary,
    useIconBadge: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = onClick != null, role = if (onClick != null) Role.Button else null, onClick = onClick ?: {})
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            val resolvedTint = if (textColor != TextPrimary) textColor else iconTint
            if (useIconBadge) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(OptionBadgeShape)
                        .background(GlassFrostSoft)
                        .border(1.dp, GlassBorderSoft, OptionBadgeShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = resolvedTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedTint,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(16.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = textColor,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
        if (badgeText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            SettingsStatusPill(text = badgeText, color = badgeColor)
        }
        if (showArrow && onClick != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = TextTertiary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun SettingsSwitch(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    iconTint: Color = TextSecondary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        TempoTactileSwitch(checked = checked)
    }
}
