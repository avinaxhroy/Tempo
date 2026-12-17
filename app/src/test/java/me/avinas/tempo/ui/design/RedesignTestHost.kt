package me.avinas.tempo.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.avinas.tempo.ui.theme.AccentChoice
import me.avinas.tempo.ui.theme.Appearance
import me.avinas.tempo.ui.theme.AppearanceStyle
import me.avinas.tempo.ui.theme.BackgroundMotion
import me.avinas.tempo.ui.theme.BaseTheme
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.LocalFrostedGlassStyle
import me.avinas.tempo.ui.theme.SurfaceMaterial
import me.avinas.tempo.ui.theme.TempoTheme
import me.avinas.tempo.ui.theme.TempoTokens
import me.avinas.tempo.ui.theme.glassPalette

/** The appearances every redesign screenshot is rendered in. */
val RedesignAppearances: List<Pair<String, Appearance>> = listOf(
    "ink_brass" to Appearance(base = BaseTheme.INK),
    "obsidian_silver" to Appearance(base = BaseTheme.OBSIDIAN, accent = AccentChoice.SILVER),
    "nebula_lilac" to Appearance(base = BaseTheme.NEBULA, accent = AccentChoice.LILAC),
    "midnight_ice_solid" to Appearance(base = BaseTheme.MIDNIGHT, accent = AccentChoice.ICE, surfaces = SurfaceMaterial.SOLID),
    "frosted_blush" to Appearance(style = AppearanceStyle.FROSTED, frostedVariant = FrostedGlassStyle.WARM_BLUSH_CREAM),
).map { (name, a) -> name to a.copy(motion = BackgroundMotion.OFF) } // a moving background never lets the test clock idle

/** Full-screen host: theme, glass palette and the Aurora background for [appearance]. */
@Composable
fun RedesignTestHost(appearance: Appearance, tag: String, content: @Composable BoxScope.() -> Unit) {
    TempoTheme(appearance = appearance) {
        val palette = appearance.glassPalette(TempoTokens.colors)
        CompositionLocalProvider(
            LocalFrostedGlassStyle provides appearance.frostedVariant,
            LocalFrostedGlassPalette provides palette,
        ) {
            Box(Modifier.fillMaxSize().testTag(tag)) {
                AuroraBackground()
                content()
            }
        }
    }
}
