package me.avinas.tempo.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.theme.Tempo

/** Round tick for multi-select lists: filled accent with a check when selected, an outline when not. */
@Composable
fun SelectionTick(selected: Boolean, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    Box(
        modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (selected) c.accent else c.surface2)
            .border(1.5.dp, if (selected) c.accent else c.textTertiary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(16.dp))
    }
}
