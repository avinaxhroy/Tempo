package me.avinas.tempo.ui.navigation

import me.avinas.tempo.R
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.drawG1BlurredBackdrop
import me.avinas.tempo.ui.theme.FrostedGlassPalette
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy

@Composable
fun TempoBottomNavigation(
    currentDestination: NavDestination?,
    onNavigateToHome: () -> Unit,
    onNavigateToStats: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = me.avinas.tempo.ui.theme.Tempo.colors
    val backdropState = LocalFrostedBackdrop.current
    val palette = LocalFrostedGlassPalette.current
    val blurLayer = rememberGraphicsLayer()
    var barOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .onGloballyPositioned { coords -> barOriginInRoot = coords.positionInRoot() },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            if (colors.isFrosted) {
                // Frosted keeps its glass material; the layout is the same as Night Studio.
                val hasLiveBlur = drawG1BlurredBackdrop(
                    state = backdropState,
                    blurLayer = blurLayer,
                    surfaceOriginInRoot = barOriginInRoot,
                    blurRadius = palette.blurRadius,
                    saturation = palette.saturation,
                    brightness = palette.brightness,
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to if (hasLiveBlur) palette.bodyTop else palette.fallbackBodyTop,
                        0.55f to if (hasLiveBlur) palette.bodyMid else palette.fallbackBodyMid,
                        1.0f to if (hasLiveBlur) palette.bodyBottom else palette.fallbackBodyBottom,
                    ),
                )
            } else {
                drawRect(colors.surface1.copy(alpha = 0.97f))
            }
            drawLine(colors.hairline, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
        }

        // Frosted draws its glass behind the items, so they take that glass's ink.
        me.avinas.tempo.ui.design.OnGlass(enabled = colors.isFrosted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .height(me.avinas.tempo.ui.design.NavBarHeight)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                fun isOn(route: String) = currentDestination?.hierarchy?.any { it.route == route } == true
                TempoNavItem(isOn(Screen.Home.route), onNavigateToHome, Icons.Rounded.Home, Icons.Outlined.Home, stringResource(R.string.nav_home), Modifier.weight(1f))
                TempoNavItem(isOn(Screen.Stats.route), onNavigateToStats, Icons.Rounded.Leaderboard, Icons.Outlined.Leaderboard, stringResource(R.string.nav_stats), Modifier.weight(1f))
                TempoNavItem(isOn(Screen.History.route), onNavigateToHistory, Icons.Rounded.History, Icons.Outlined.History, stringResource(R.string.nav_history), Modifier.weight(1f))
                TempoNavItem(isOn(Screen.Profile.route), onNavigateToProfile, Icons.Rounded.Person, Icons.Outlined.Person, stringResource(R.string.nav_you), Modifier.weight(1f))
            }
        }
    }
}

/** Icon + label; selected = filled icon in the accent, label in primary, a short accent line on top. */
@Composable
private fun TempoNavItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    unselectedIcon: ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = me.avinas.tempo.ui.theme.Tempo.colors
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val iconTint by animateColorAsState(if (selected) colors.accent else colors.textTertiary, tween(160), label = "navIcon")
    val labelColor by animateColorAsState(if (selected) colors.textPrimary else colors.textTertiary, tween(160), label = "navLabel")
    val lineAlpha by animateFloatAsState(if (selected) 1f else 0f, tween(180, easing = FastOutSlowInEasing), label = "navLine")
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(90), label = "navPress")

    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics {
                role = Role.Tab
                this.selected = selected
                contentDescription = label
            },
    ) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .size(width = 24.dp, height = 2.dp)
                .graphicsLayer { alpha = lineAlpha }
                .clip(RoundedCornerShape(1.dp))
                .background(colors.accent),
        )
        Column(
            modifier = Modifier.align(Alignment.Center).scale(pressScale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(if (selected) icon else unselectedIcon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            Text(
                text = label,
                style = me.avinas.tempo.ui.design.TempoType.caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
