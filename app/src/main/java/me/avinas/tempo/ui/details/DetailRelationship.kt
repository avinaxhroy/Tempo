package me.avinas.tempo.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.ui.design.AreaChart
import me.avinas.tempo.ui.design.BarDatum
import me.avinas.tempo.ui.design.CardHeading
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.Numeral
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/** One fact in the standing line of a [RelationshipCard]: an icon and a short phrase. */
internal data class StandingFact(val icon: ImageVector, val text: String)

/**
 * "You and this song / album / artist" (DESIGN.md §7.6, block 2): the one place a detail page
 * says what the thing is to you. Play count as the numeral, total time and first play as the
 * phrase, plays over the chosen period as an area chart (when there is history), and one line of
 * standing facts. Replaces the separate stats, timeline, trends and tier cards.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelationshipCard(
    heading: String,
    plays: Int,
    phrase: String,
    glow: Color,
    modifier: Modifier = Modifier,
    history: List<DailyListening> = emptyList(),
    standing: List<StandingFact> = emptyList(),
) {
    val c = Tempo.colors
    var scrub by remember(history) { mutableStateOf<Int?>(null) }
    // The line shows a 3-day rolling average so single-play days read as a trend; scrubbing
    // reports the real day.
    val points = remember(history) {
        history.mapIndexed { i, d ->
            val window = history.subList((i - 1).coerceAtLeast(0), (i + 2).coerceAtMost(history.size))
            BarDatum(
                value = window.sumOf { it.playCount }.toFloat() / window.size,
                label = if (i == 0 || i == history.lastIndex) formatDetailChartDate(d.date) else null,
                description = formatDetailChartDate(d.date),
                isCurrent = i == history.lastIndex,
            )
        }
    }
    val day = scrub?.let { history.getOrNull(it) }
    HeroCard(modifier, glow = glow) {
        CardHeading(heading)
        Numeral(
            value = me.avinas.tempo.ui.design.formatCount(day?.playCount ?: plays),
            phrase = if (day != null) formatDetailChartDate(day.date) else phrase,
        )
        if (points.size >= 2 && history.any { it.playCount > 0 }) {
            Spacer(Modifier.height(16.dp))
            AreaChart(points, summary = phrase, height = 110.dp, onScrub = { scrub = it })
        }
        if (standing.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                standing.forEach { fact ->
                    Row(
                        Modifier.clip(CircleShape).background(c.surface3.copy(alpha = 0.7f)).padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(fact.icon, null, tint = c.accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(fact.text, style = TempoType.caption, color = c.textPrimary, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** One labelled edit action under a detail page's identity block. */
internal data class HeroEditAction(val icon: ImageVector, val label: String, val onClick: () -> Unit, val busy: Boolean = false)

/**
 * Edits stay visible and one tap away, but labelled and quiet: small outlined chips under the
 * identity instead of unlabelled pencil buttons on the artwork and title.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeroEditActions(actions: List<HeroEditAction>, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.forEach { action ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .androidxBorder(c.hairlineStrong)
                    .androidxClickable(enabled = !action.busy, onClick = action.onClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(action.icon, null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(action.label, style = TempoType.caption, color = if (action.busy) c.textTertiary else c.textSecondary, maxLines = 1)
            }
        }
    }
}

private fun Modifier.androidxBorder(color: Color) = this.border(1.dp, color, CircleShape)

private fun Modifier.androidxClickable(enabled: Boolean, onClick: () -> Unit) =
    this.clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
