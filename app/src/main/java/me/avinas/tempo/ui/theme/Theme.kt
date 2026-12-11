package me.avinas.tempo.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color


private fun TempoColors.toColorScheme() = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accentContainer,
    onPrimaryContainer = accent,

    secondary = accentMuted,
    onSecondary = onAccent,
    secondaryContainer = accentContainer,
    onSecondaryContainer = textPrimary,

    tertiary = accent,
    onTertiary = onAccent,
    tertiaryContainer = accentContainer,
    onTertiaryContainer = textPrimary,

    error = negative,
    onError = onAccent,
    errorContainer = TempoErrorDeep,
    onErrorContainer = TempoErrorSoft,

    background = bg,
    onBackground = textPrimary,
    surface = surface1,
    onSurface = textPrimary,
    surfaceVariant = surface2,
    onSurfaceVariant = textSecondary,
    surfaceContainerLowest = sunken,
    surfaceContainerLow = surface1,
    surfaceContainer = surface1,
    surfaceContainerHigh = surface2,
    surfaceContainerHighest = surface3,
    surfaceDim = sunken,
    surfaceBright = surface2,
    inverseSurface = textPrimary,
    inverseOnSurface = bg,
    inversePrimary = accentDeep,
    surfaceTint = accent,

    outline = hairlineStrong,
    outlineVariant = hairline
)

/** Entry point for new code: `Tempo.colors.accent`, `Tempo.appearance.isFrosted`. */
object Tempo {
    val colors: TempoColors
        @Composable @ReadOnlyComposable get() = LocalTempoColors.current
    val appearance: Appearance
        @Composable @ReadOnlyComposable get() = LocalAppearance.current
}

@Composable
fun TempoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false, // Disabled to enforce Premium Brand
    /** Tests and previews pin an appearance; the app passes null and follows [TempoTokens]. */
    appearance: Appearance? = null,
    content: @Composable () -> Unit
) {
    if (appearance != null) TempoTokens.apply(appearance, musicAccent = null)
    val tempoColors = TempoTokens.colors
    val colorScheme = remember(tempoColors) { tempoColors.toColorScheme() }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = false // Always light text (for dark bg)
            insetsController.isAppearanceLightNavigationBars = false // Always light icons (for dark bg)
        }
    }

    CompositionLocalProvider(
        LocalTempoColors provides tempoColors,
        LocalAppearance provides TempoTokens.appearance,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
