package me.avinas.tempo.ui.design

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.LocalTempoColors
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.onGlass

/**
 * Wrap whatever sits on a glass body (bar, pill, capsule) so it reads [Tempo.colors] for that glass.
 * With [enabled] false the content keeps the page tokens, e.g. while a bar's glass is still hidden.
 */
@Composable
fun OnGlass(enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) return content()
    val colors = Tempo.colors.onGlass(LocalFrostedGlassPalette.current)
    CompositionLocalProvider(
        LocalTempoColors provides colors,
        LocalContentColor provides colors.textPrimary,
        content = content,
    )
}
