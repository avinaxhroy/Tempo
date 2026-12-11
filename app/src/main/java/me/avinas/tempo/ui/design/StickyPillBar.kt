package me.avinas.tempo.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.drawG1BlurredBackdrop
import me.avinas.tempo.ui.components.drawG1MachinedSurface
import me.avinas.tempo.ui.theme.FrostedGlassPalette
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion

private val PillBarHeight = 52.dp

/** The pill lets more of the blurred page through than the shared glass body does. */
// A light glass keeps its full body: thinned over a dark page it turns mid-grey, where neither ink reads.
private fun Color.thinned(palette: FrostedGlassPalette) = if (palette.isDarkGlass) copy(alpha = alpha * 0.68f) else this

/**
 * The sticky top bar of a scrolling screen. At rest (progress 0) it is just the actions floating
 * over the page; as the user scrolls (progress 1) a light frosted-glass capsule blooms behind them
 * and the bar settles into a pill pinned under the status bar. The glass blurs whatever the
 * enclosing [LocalFrostedBackdrop] records, and falls back to a near-opaque body without one. Callers fill [content] with [PillBarAction]s
 * and a [PillBarTitle]; the capsule itself is drawn here.
 */
@Composable
fun StickyPillBar(
    collapseProgressProvider: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalFrostedGlassPalette.current
    val reduced = rememberReducedMotion()
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var originInRoot by remember { mutableStateOf(Offset.Unspecified) }
    Box(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .height(PillBarHeight),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val p = collapseProgressProvider().coerceIn(0f, 1f)
                    alpha = p
                    if (!reduced) {
                        val s = 0.94f + 0.06f * p
                        scaleX = s
                        scaleY = s
                    }
                }
                .shadow(12.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.4f), spotColor = Color.Black.copy(alpha = 0.5f))
                .clip(CircleShape)
                .onGloballyPositioned { originInRoot = it.positionInRoot() }
                .drawBehind {
                    if (collapseProgressProvider() <= 0.01f) return@drawBehind
                    val live = drawG1BlurredBackdrop(
                        state = backdropState,
                        blurLayer = blurLayer,
                        surfaceOriginInRoot = originInRoot,
                        blurRadius = palette.blurRadius,
                        saturation = palette.saturation,
                        brightness = palette.brightness,
                    )
                    drawG1MachinedSurface(
                        topColor = if (live) palette.bodyTop.thinned(palette) else palette.fallbackBodyTop,
                        midColor = if (live) palette.bodyMid.thinned(palette) else palette.fallbackBodyMid,
                        bottomColor = if (live) palette.bodyBottom.thinned(palette) else palette.fallbackBodyBottom,
                        cornerRadiusPx = size.height / 2f,
                        sheenColor = palette.sheenColor,
                        sheenAlpha = maxOf(palette.sheenAlpha, 0.07f),
                        topRimColor = palette.topRimColor,
                        softBevelColor = palette.softBevelColor,
                        bottomRimShadow = palette.bottomRimShadow,
                        rimWidth = 1.dp,
                    )
                },
        )
        // Once the capsule is mostly in, the actions and title take the glass's ink (dark on a light glass).
        val onGlass by remember { derivedStateOf { collapseProgressProvider() > 0.5f } }
        OnGlass(enabled = onGlass) {
            Row(Modifier.matchParentSize().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

/**
 * 48dp round icon action. While the bar is at rest it carries a soft disc so the icon stays legible
 * over bright artwork; the disc fades out once the capsule takes over.
 */
@Composable
fun PillBarAction(
    icon: ImageVector,
    contentDescription: String,
    collapseProgressProvider: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .graphicsLayer { alpha = 1f - collapseProgressProvider().coerceIn(0f, 1f) }
                .clip(CircleShape)
                .background(c.bg.copy(alpha = 0.34f)),
        )
        Icon(icon, null, tint = c.textPrimary, modifier = Modifier.size(22.dp))
    }
}

/** The pill's title: fades in with the capsule, with an optional thumbnail and subtitle. */
@Composable
fun RowScope.PillBarTitle(
    title: String,
    collapseProgressProvider: () -> Float,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    centered: Boolean = false,
) {
    val c = Tempo.colors
    val reduced = rememberReducedMotion()
    Row(
        Modifier
            .weight(1f)
            .padding(horizontal = 6.dp)
            .graphicsLayer {
                val t = ((collapseProgressProvider() - 0.25f) / 0.75f).coerceIn(0f, 1f)
                alpha = t
                translationY = if (reduced) 0f else (1f - t) * 4.dp.toPx()
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f), horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
            Text(
                title,
                style = TempoType.bodyStrong.copy(fontWeight = FontWeight.SemiBold),
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = TempoType.caption,
                    color = c.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                )
            }
        }
    }
}
