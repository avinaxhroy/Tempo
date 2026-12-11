package me.avinas.tempo.data.preferences

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import me.avinas.tempo.ui.onboarding.dataStore
import me.avinas.tempo.ui.theme.AccentChoice
import me.avinas.tempo.ui.theme.Appearance
import me.avinas.tempo.ui.theme.AppearanceStyle
import me.avinas.tempo.ui.theme.BackgroundMotion
import me.avinas.tempo.ui.theme.BackgroundStyle
import me.avinas.tempo.ui.theme.BaseTheme
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import me.avinas.tempo.ui.theme.SurfaceMaterial
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the user's [Appearance]. Shares the "settings" DataStore with
 * [FrostedGlassPreference], whose stored value decides the one-time migration:
 * someone who explicitly picked Dusty Rose Smoke keeps the Frosted look, everyone
 * else (Warm Blush Cream was the default) moves to Night Studio.
 */
@Singleton
class AppearancePreference @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    companion object {
        private val STYLE = stringPreferencesKey("appearance_style")
        private val BASE = stringPreferencesKey("appearance_base")
        private val ACCENT = stringPreferencesKey("appearance_accent")
        private val SURFACES = stringPreferencesKey("appearance_surfaces")
        private val BACKGROUND = stringPreferencesKey("appearance_background")
        private val MOTION = stringPreferencesKey("appearance_motion")
        private val PHOTO = stringPreferencesKey("appearance_photo_uri")

        fun decode(prefs: Preferences): Appearance {
            val legacyFrosted = prefs[FrostedGlassPreference.PREFERENCE_KEY]
            val style = prefs[STYLE]?.let(AppearanceStyle::decode)
                ?: if (legacyFrosted == FrostedGlassStyle.DUSTY_ROSE_SMOKE.storageKey) {
                    AppearanceStyle.FROSTED
                } else {
                    AppearanceStyle.NIGHT_STUDIO
                }
            return Appearance(
                style = style,
                base = BaseTheme.decode(prefs[BASE]),
                accent = AccentChoice.decode(prefs[ACCENT]),
                surfaces = SurfaceMaterial.decode(prefs[SURFACES]),
                frostedVariant = FrostedGlassStyle.decode(legacyFrosted),
                background = BackgroundStyle.decode(prefs[BACKGROUND]),
                motion = BackgroundMotion.decode(prefs[MOTION]),
                photoUri = prefs[PHOTO],
            )
        }
    }

    val appearance: Flow<Appearance> = context.dataStore.data.map(::decode)

    suspend fun update(transform: (Appearance) -> Appearance) {
        context.dataStore.edit { prefs ->
            val next = transform(decode(prefs))
            prefs[STYLE] = next.style.storageKey
            prefs[BASE] = next.base.storageKey
            prefs[ACCENT] = next.accent.storageKey
            prefs[SURFACES] = next.surfaces.storageKey
            prefs[FrostedGlassPreference.PREFERENCE_KEY] = next.frostedVariant.storageKey
            prefs[BACKGROUND] = next.background.storageKey
            prefs[MOTION] = next.motion.storageKey
            if (next.photoUri != null) prefs[PHOTO] = next.photoUri else prefs.remove(PHOTO)
        }
    }

    suspend fun reset() = update { Appearance.Default }
}

/**
 * The accent sampled from the current top artist's art, for [AccentChoice.FROM_MUSIC].
 * Home publishes it when artwork resolves; null means "no art yet" and the theme falls back.
 */
@Singleton
class MusicAccentHolder @Inject constructor() {
    private val _accent = MutableStateFlow<Color?>(null)
    val accent: StateFlow<Color?> = _accent.asStateFlow()

    fun publish(color: Color?) {
        if (color != null) _accent.value = color
    }
}
