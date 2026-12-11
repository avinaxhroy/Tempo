package me.avinas.tempo.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion

// The search field and its companion button (DESIGN.md §7.8). One field, one height (48dp), one
// shape (capsule). It lives on `surface1` like every card, takes the accent only as its focus
// ring and caret, and carries nothing else: filters sit beside it in a [FieldButton].

/**
 * A capsule text field for finding things in a list. Search icon, the query, a clear button when
 * there is one. The keyboard's search action closes the keyboard and calls [onSearch]. [bare] drops
 * the fill and ring, for a field that sits inside another surface (the glass pill).
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    clearDescription: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    bare: Boolean = false,
) {
    val c = Tempo.colors
    val reduced = rememberReducedMotion()
    val focusManager = LocalFocusManager.current
    val requester = focusRequester ?: remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val ring by animateColorAsState(if (focused) c.accent else c.hairline, tween(if (reduced) 0 else 160), label = "searchRing")
    val fill by animateColorAsState(if (focused) c.surface2 else c.surface1, tween(if (reduced) 0 else 160), label = "searchFill")

    Row(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .then(if (bare) Modifier else Modifier.background(fill).border(if (focused) 1.5.dp else 1.dp, ring, CircleShape))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { requester.requestFocus() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = c.textSecondary, modifier = Modifier.padding(start = 16.dp).size(20.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).semantics(mergeDescendants = true) {}, contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(placeholder, style = TempoType.bodyStrong, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TempoType.bodyStrong.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focusManager.clearFocus()
                    onSearch?.invoke()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(requester)
                    .onFocusChanged {
                        focused = it.isFocused
                        onFocusChange?.invoke(it.isFocused)
                    },
            )
        }
        AnimatedVisibility(visible = query.isNotEmpty(), enter = fadeIn(tween(if (reduced) 0 else 120)), exit = fadeOut(tween(if (reduced) 0 else 100))) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onQueryChange("") }
                    .semantics { contentDescription = clearDescription },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        if (query.isEmpty()) Spacer(Modifier.width(16.dp))
    }
}

/**
 * A round 48dp button that sits beside a [SearchField] (filters, sort). When [active] the icon
 * takes the accent and a small dot marks it, so the state is readable without opening anything.
 */
@Composable
fun FieldButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    bare: Boolean = false,
) {
    val c = Tempo.colors
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .then(if (bare) Modifier else Modifier.background(c.surface1).border(1.dp, if (active) c.accent.copy(alpha = 0.5f) else c.hairline, CircleShape))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (active) c.accent else c.textSecondary, modifier = Modifier.size(20.dp))
        if (active) {
            Box(Modifier.align(Alignment.TopEnd).offset(x = (-11).dp, y = 11.dp).size(8.dp).clip(CircleShape).background(c.accent))
        }
    }
}
