package me.avinas.tempo.ui.home.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.InsightCardData
import me.avinas.tempo.data.stats.InsightPayload
import me.avinas.tempo.data.stats.InsightType
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.theme.*
import kotlin.math.cos
import kotlin.math.sin

/**
 * The insight feed: an orbit map, and one card at a time.
 *
 * The map is the index. Nothing is shown until a star is chosen, because six insights stacked at
 * once is six cards to scroll past before reaching the rest of the screen; picking a star opens
 * its card and picking another replaces it. Each star carries its card's own label and colour, so
 * the map is a legend for the card rather than a second taxonomy, and the composition of the card
 * that appears is shaped by its own payload.
 */
@Composable
fun InsightFeed(
    insights: List<InsightCardData>,
    onNavigateToArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The level card is gamification state, not a listening insight, and it has its own surface
    // in VibeHeader.
    val cards = remember(insights) {
        insights.filter { it.payload !is InsightPayload.GamificationProgress }
    }
    var selected by remember(cards) { mutableStateOf<InsightType?>(cards.firstOrNull()?.type) }
    val selectedCard = cards.firstOrNull { it.type == selected }

    Column(modifier = modifier) {
        if (cards.size > 1) {
            ConstellationWeb(
                insights = cards,
                selectedType = selected,
                onTypeSelected = { type ->
                    selected = type
                },
            )
        } else {
            // A single insight has no map to navigate: show it directly.
            cards.firstOrNull()?.let { InsightCard(it, onNavigateToArtist = onNavigateToArtist) }
        }

        Crossfade(
            targetState = selectedCard,
            animationSpec = tween(durationMillis = 260),
            label = "insight_card",
        ) { card ->
            if (card != null && cards.size > 1) {
                Box(modifier = Modifier.padding(top = 18.dp)) {
                    InsightCard(card, onNavigateToArtist = onNavigateToArtist)
                }
            }
        }
    }
}

/**
 * The orbit map.
 *
 * Every star is one card: its label is that card's own value ("Arya", "8 PM", "12x", "Pop Icon")
 * and its colour is that card's accent, so the map and the card share one vocabulary. Selecting a
 * star sends a packet down its spoke and opens that card underneath; with nothing selected the map
 * carries a one-line hint, because a map whose cards are all hidden has to say that it opens.
 */
@Composable
fun ConstellationWeb(
    insights: List<InsightCardData>,
    selectedType: InsightType?,
    onTypeSelected: (InsightType?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val nodes = remember(insights) { insights.take(6) }
    if (nodes.isEmpty()) return

    val angles = remember(nodes.size) {
        nodes.indices.map { index -> (index * (2f * Math.PI) / nodes.size).toFloat() }
    }

    val reducedMotion = rememberReducedMotion()
    val packetAnim = remember { Animatable(1f) }
    LaunchedEffect(selectedType, reducedMotion) {
        if (selectedType == null || reducedMotion) {
            packetAnim.snapTo(1f)
        } else {
            packetAnim.snapTo(0f)
            packetAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
            )
        }
    }
    val packetProgress = packetAnim.value

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val cx = maxWidth / 2
            val cy = maxHeight / 2
            val radius = (minOf(maxWidth, maxHeight) / 2) * 0.66f

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cxPx = size.width / 2
                val cyPx = size.height / 2
                val radiusPx = (minOf(size.width, size.height) / 2) * 0.66f
                val centre = Offset(cxPx, cyPx)

                for (ring in listOf(0.45f, 0.75f, 1f)) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.03f),
                        radius = radiusPx * ring,
                        center = centre,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                val positions = nodes.mapIndexed { index, _ ->
                    Offset(
                        x = cxPx + radiusPx * cos(angles[index]),
                        y = cyPx + radiusPx * sin(angles[index]),
                    )
                }

                positions.forEachIndexed { index, start ->
                    val end = positions[(index + 1) % positions.size]
                    drawLine(
                        color = Color.White.copy(alpha = 0.05f),
                        start = start,
                        end = end,
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                positions.forEachIndexed { index, position ->
                    val insight = nodes[index]
                    val accent = accentOf(insight.payload)
                    val isSelected = insight.type == selectedType
                    drawLine(
                        color = if (isSelected) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.05f),
                        start = centre,
                        end = position,
                        strokeWidth = if (isSelected) 2.dp.toPx() else 1.dp.toPx(),
                    )
                }

                // Core marker: the origin of every spoke.
                drawCircle(color = Color.White.copy(alpha = 0.55f), radius = 3.dp.toPx(), center = centre)

                val selectedIndex = nodes.indexOfFirst { it.type == selectedType }
                if (selectedIndex >= 0) {
                    val target = positions[selectedIndex]
                    val packet = Offset(
                        x = centre.x + (target.x - centre.x) * packetProgress,
                        y = centre.y + (target.y - centre.y) * packetProgress,
                    )
                    val accent = accentOf(nodes[selectedIndex].payload)
                    drawCircle(
                        color = TempoDarkSurfaceSunken,
                        radius = 4.5.dp.toPx(),
                        center = packet,
                    )
                    drawCircle(color = accent, radius = 3.2.dp.toPx(), center = packet)
                }
            }

            nodes.forEachIndexed { index, insight ->
                val accent = accentOf(insight.payload)
                val isSelected = insight.type == selectedType
                val nodeX = cx + radius * cos(angles[index])
                val nodeY = cy + radius * sin(angles[index])
                val nodeLabel = labelOf(insight)

                Column(
                    modifier = Modifier
                        // 34dp puts the disc's centre on the orbit point: label 13 + gap 4 + radius 17.
                        .offset(x = nodeX - 40.dp, y = nodeY - 34.dp)
                        .sizeIn(minWidth = 80.dp, minHeight = 52.dp)
                        .width(80.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                            contentDescription = nodeLabel
                        }
                        .clickable {
                            onTypeSelected(insight.type)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = nodeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            letterSpacing = 0.sp,
                        ),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color.White.copy(alpha = 0.92f) else TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) accent.copy(alpha = 0.14f)
                                else TempoDarkSurfaceElevated
                            )
                            .border(
                                width = if (isSelected) 1.2.dp else 0.8.dp,
                                color = if (isSelected) accent.copy(alpha = 0.75f) else accent.copy(alpha = 0.30f),
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = iconOf(insight.payload),
                            contentDescription = null,
                            tint = if (isSelected) accent else accent.copy(alpha = 0.75f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            }
        }

        Text(
            text = stringResource(R.string.constellation_hint),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            style = CaptionSmall,
            fontWeight = FontWeight.Medium,
            color = TextTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

private fun iconOf(payload: InsightPayload): ImageVector = when (payload) {
    is InsightPayload.PersonalityData -> Icons.Filled.AutoAwesome
    is InsightPayload.MoodData -> Icons.Filled.Person
    is InsightPayload.TopArtistData -> Icons.Filled.Star
    is InsightPayload.BingeData -> Icons.Filled.Bolt
    is InsightPayload.EngagementData -> Icons.Filled.Favorite
    is InsightPayload.StreakData -> Icons.Filled.LocalFireDepartment
    is InsightPayload.PeakTimeData -> Icons.Filled.AccessTime
    is InsightPayload.DiscoveryData -> Icons.Filled.Celebration
    is InsightPayload.AudioProfileData -> Icons.Filled.Tune
    else -> Icons.Filled.Star
}

@Composable
fun VibeHeader(
    energy: Float,
    valence: Float,
    userName: String,
    profileImagePath: String? = null,
    isNewUser: Boolean = false,
    userLevel: Int? = null,
    levelProgress: Float = 0f,
    levelTitle: String? = null,
    isGamificationEnabled: Boolean = true,
    onLevelClick: () -> Unit = {},
    onSettingsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val c = me.avinas.tempo.ui.theme.Tempo.colors
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = stringResource(
        when (hour) {
            in 5..11 -> R.string.home_greeting_morning
            in 12..16 -> R.string.home_greeting_afternoon
            in 17..21 -> R.string.home_greeting_evening
            else -> R.string.home_greeting_night
        }
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = me.avinas.tempo.ui.design.TempoSpace.screenMargin(), vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(greeting, style = me.avinas.tempo.ui.design.TempoType.body, color = c.textSecondary, maxLines = 1)
            ResponsiveText(
                text = userName,
                style = me.avinas.tempo.ui.design.TempoType.headline,
                color = c.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        val showRing = isGamificationEnabled && userLevel != null
        val openProfile = stringResource(R.string.home_open_profile)
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .clickable(onClick = onLevelClick)
                .semantics {
                    role = Role.Button
                    contentDescription = if (showRing) "$openProfile, Level $userLevel" else openProfile
                },
            contentAlignment = Alignment.Center
        ) {
            if (showRing) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 3.dp.toPx()
                    val radius = (size.minDimension - strokeWidth) / 2
                    val topLeft = Offset((size.width - radius * 2) / 2, (size.height - radius * 2) / 2)
                    val arcSize = Size(radius * 2, radius * 2)
                    drawArc(c.surface3, -90f, 360f, false, topLeft, arcSize, style = Stroke(strokeWidth))
                    drawArc(c.accent, -90f, 360f * levelProgress.coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(strokeWidth, cap = StrokeCap.Round))
                }
            }
            Box(
                modifier = Modifier
                    .size(if (showRing) 42.dp else 48.dp)
                    .clip(CircleShape)
                    .background(c.surface2)
                    .border(1.dp, c.hairline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (profileImagePath.isNullOrBlank()) {
                    Text(
                        text = userName.firstOrNull()?.toString()?.uppercase() ?: "U",
                        style = me.avinas.tempo.ui.design.TempoType.title,
                        color = c.textPrimary,
                        maxLines = 1
                    )
                } else {
                    CachedAsyncImage(
                        imageUrl = profileImagePath,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
    }
}

/**
 * Shrinks type until it fits rather than clipping a name mid-word.
 *
 * Used only where the string is user-generated and its length is unbounded (display name, level
 * title); everywhere else the layout gives type a fixed size and lets it wrap.
 */
@Composable
private fun ResponsiveText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
    softWrap: Boolean = false,
    overflow: TextOverflow = TextOverflow.Clip
) {
    var fontSize by remember(text, style.fontSize, maxLines, softWrap) { mutableStateOf(style.fontSize) }

    Text(
        text = text,
        modifier = modifier,
        style = style.copy(fontSize = fontSize),
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = overflow,
        onTextLayout = { textLayoutResult ->
            if (textLayoutResult.hasVisualOverflow && fontSize.value > 12f) {
                fontSize = (fontSize.value * 0.9f).sp
            }
        }
    )
}
