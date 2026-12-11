package me.avinas.tempo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.theme.AppFontFamily
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TextTertiary
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostMedium
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.GlassHighlightTop
import me.avinas.tempo.ui.theme.GlassShadowTeal
import me.avinas.tempo.ui.theme.GlassTintTeal
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.TempoDarkSurface
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TempoPrimary

/* GlassCard surface roles (one per job, never mixed):
 *  - Obsidian     solid near-black anchor — structural stat blocks.
 *  - QuietGlass   ~90% opaque glass + ≤5% accent — analytic cards that must
 *                 stay legible over the art atmosphere.
 *  - TintedSolid  opaque dark + ~12% pastel tint — identity/emotion cards.
 *  - High/LowProminence — legacy translucent frost for the rest of the app.
 */

enum class GlassCardVariant {
    HighProminence,
    LowProminence,
    Obsidian,
    QuietGlass,
    TintedSolid,
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    backgroundColor: Color = GlassFrostMedium,
    accentColor: Color? = null,
    accentStrength: Float = 0.07f,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    variant: GlassCardVariant = GlassCardVariant.HighProminence,
    contentAlignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.CenterStart,
    borderColor: Color? = null,
    borderWidth: Dp? = null,
    shadowElevation: Dp = 0.dp,
    shadowSpotColor: Color = GlassShadowTeal,
    fillMaxWidth: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!me.avinas.tempo.ui.theme.Tempo.colors.isFrosted) {
        // Night Studio: one card treatment everywhere (DESIGN.md §6.6). Accent tints are dropped:
        // one accent per screen.
        val c = me.avinas.tempo.ui.theme.Tempo.colors
        val edge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.015f)))
        androidx.compose.foundation.layout.Box(
            modifier = modifier
                .then(if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier)
                .clip(shape)
                .background(if (variant == GlassCardVariant.Obsidian) c.surface1 else c.surface1)
                .border(1.dp, edge, shape)
                .padding(contentPadding),
            contentAlignment = contentAlignment,
        ) { content() }
        return
    }
    val accent = accentColor ?: TempoPrimary

    val surface =
        remember(backgroundColor, accentColor, accentStrength, variant) {
            when {
                // Explicit surface wins; accent then only tints the border.
                backgroundColor != GlassFrostMedium -> backgroundColor

                variant == GlassCardVariant.Obsidian -> TempoDarkSurfaceSunken

                variant == GlassCardVariant.QuietGlass ->
                    lerp(TempoDarkSurfaceElevated, accent, 0.05f).copy(alpha = 0.88f)

                variant == GlassCardVariant.TintedSolid ->
                    lerp(TempoDarkSurface, accent, 0.12f)

                accentColor != null -> accentColor.copy(alpha = accentStrength)

                variant == GlassCardVariant.HighProminence -> GlassFrostMedium

                else -> GlassFrostSoft
            }
        }

    val isTinted = accentColor != null || backgroundColor != GlassFrostMedium

    val borderBrush =
        remember(variant, borderColor, accentColor, isTinted) {
            when {
                borderColor != null -> {
                    null
                }

                variant == GlassCardVariant.Obsidian -> {
                    Brush.verticalGradient(
                        colors = listOf(GlassBorderMedium, GlassBorderSoft),
                    )
                }

                variant == GlassCardVariant.QuietGlass -> {
                    Brush.verticalGradient(
                        colors = listOf(accent.copy(alpha = 0.14f), accent.copy(alpha = 0.04f)),
                    )
                }

                variant == GlassCardVariant.TintedSolid -> {
                    Brush.verticalGradient(
                        colors = listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.10f)),
                    )
                }

                accentColor != null -> {
                    Brush.verticalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.20f), accentColor.copy(alpha = 0.06f)),
                    )
                }

                isTinted && variant == GlassCardVariant.HighProminence -> {
                    Brush.verticalGradient(
                        colors = listOf(GlassBorderMedium, GlassBorderSoft),
                    )
                }

                isTinted -> {
                    Brush.verticalGradient(
                        colors = listOf(GlassBorderSoft, GlassBorderSoft),
                    )
                }

                variant == GlassCardVariant.HighProminence -> {
                    Brush.verticalGradient(
                        colors = listOf(Color(0x14E8EEEC), Color(0x08E8EEEC)),
                    )
                }

                else -> {
                    Brush.verticalGradient(
                        colors = listOf(Color(0x0DE8EEEC), Color(0x0DE8EEEC)),
                    )
                }
            }
        }

    val borderStroke =
        remember(variant, borderColor, borderWidth, borderBrush) {
            val width = borderWidth ?: (if (variant == GlassCardVariant.HighProminence) 1.dp else 0.5.dp)
            if (borderColor != null) {
                BorderStroke(width, borderColor)
            } else {
                BorderStroke(width, borderBrush!!)
            }
        }

    val bgBrush =
        remember(surface, variant, accentColor) {
            val bottom = when (variant) {
                GlassCardVariant.QuietGlass -> TempoDarkSurfaceSunken.copy(alpha = 0.92f)
                GlassCardVariant.TintedSolid -> lerp(TempoDarkSurfaceSunken, accent, 0.07f)
                GlassCardVariant.Obsidian -> Color(0xFF060808)
                else -> GlassTintTeal.copy(alpha = 0.32f)
            }
            Brush.verticalGradient(
                colors = listOf(surface, bottom),
            )
        }

    val showsSheen = variant == GlassCardVariant.HighProminence ||
        variant == GlassCardVariant.Obsidian ||
        variant == GlassCardVariant.TintedSolid

    Box(
        modifier =
            modifier
                .shadow(elevation = shadowElevation, shape = shape, ambientColor = Color.Transparent, spotColor = shadowSpotColor)
                .clip(shape)
                .background(bgBrush, shape)
                .drawBehind {
                    // Top sheen drawn in the same pass — no nested layout node
                    if (showsSheen) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, GlassHighlightTop, Color.Transparent),
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, 1.dp.toPx()),
                        )
                    }
                }
                .border(borderStroke, shape = shape),
        contentAlignment = contentAlignment,
    ) {
        Box(
            modifier =
                Modifier
                    .then(if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier)
                    .padding(contentPadding),
        ) {
            content()
        }
    }
}

/**
 * Shared G1 · Machined Frosted Glass circular icon button for top bars —
 * 48dp touch target, 40dp convex frosted alabaster disc with specular sheen,
 * top catch-light, and high-contrast dark ink (18dp icon).
 */
@Composable
fun FrostedIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color? = null,
    isActive: Boolean = false,
    containerColor: Color? = null,
    borderColor: Color? = null,
) {
    val palette = LocalFrostedGlassPalette.current
    val resolvedTint = iconTint ?: if (isActive) palette.accentInk else palette.ink
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var surfaceOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            }
            .premiumClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .shadow(
                    elevation = 4.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.20f),
                    spotColor = Color.Black.copy(alpha = 0.30f),
                )
                .clip(CircleShape)
                .onGloballyPositioned { coords ->
                    surfaceOriginInRoot = coords.positionInRoot()
                }
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val radius = size.minDimension / 2f

                    val hasLiveBlur = drawG1BlurredBackdrop(
                        state = backdropState,
                        blurLayer = blurLayer,
                        surfaceOriginInRoot = surfaceOriginInRoot,
                        blurRadius = palette.compactBlurRadius,
                        saturation = palette.saturation,
                        brightness = palette.brightness,
                    )

                    if (containerColor != null) {
                        drawCircle(color = containerColor)
                    } else {
                        val top = when {
                            isActive -> palette.discActiveTop
                            hasLiveBlur -> palette.discTop
                            else -> palette.fallbackDiscTop
                        }
                        val bottom = when {
                            isActive -> palette.discActiveBottom
                            hasLiveBlur -> palette.discBottom
                            else -> palette.fallbackDiscBottom
                        }
                        drawCircle(
                            brush = Brush.verticalGradient(
                                0.0f to top,
                                1.0f to bottom,
                            ),
                        )
                    }

                    // Restrained diagonal glass sheen.
                    drawCircle(
                        brush = Brush.linearGradient(
                            0.0f to palette.sheenColor.copy(alpha = palette.sheenAlpha),
                            0.45f to palette.sheenColor.copy(alpha = palette.sheenAlpha * 0.14f),
                            1.0f to palette.sheenColor.copy(alpha = palette.sheenAlpha * 0.42f),
                            start = Offset.Zero,
                            end = Offset(w, h),
                        ),
                    )

                    // Low-glare top inner catch-light & bottom shadow rim.
                    val strokeInset = 0.45.dp.toPx()
                    if (borderColor != null) {
                        drawCircle(
                            color = borderColor,
                            radius = radius - strokeInset,
                            style = Stroke(width = 0.85.dp.toPx()),
                        )
                    } else {
                        drawCircle(
                            brush = Brush.verticalGradient(
                                0.0f to palette.topRimColor,
                                0.48f to Color.Transparent,
                                1.0f to palette.bottomRimShadow,
                            ),
                            radius = radius - strokeInset,
                            style = Stroke(width = 0.9.dp.toPx()),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Shared catalog kicker for section indexing across Tempo screens.
 * Displays bold number, fine horizontal hairline, and uppercase tracked label.
 */
@Composable
fun SectionCatalogKicker(
    @Suppress("UNUSED_PARAMETER") number: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    // Numbered markers were retired in DESIGN.md revision 2; cards carry a plain caps heading.
    Text(
        text = label.uppercase(me.avinas.tempo.ui.design.currentLocale()),
        style = me.avinas.tempo.ui.design.TempoType.section,
        color = me.avinas.tempo.ui.theme.Tempo.colors.textTertiary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * Shared telemetry cell for structured stat breakdowns.
 * Kicker label over display-family metric value.
 */
@Composable
fun TelemetryMiniCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
) {
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label.uppercase(me.avinas.tempo.ui.design.currentLocale()),
            style = KickerSmall,
            color = TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium.copy(
                fontFamily = AppFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
