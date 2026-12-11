package me.avinas.tempo.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.avinas.tempo.ui.onboarding.dataStore
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the user's chosen frosted glass comfort recipe (Warm Blush Cream by default,
 * or Dusty Rose Smoke for low-light dark smoked glass).
 */
@Singleton
class FrostedGlassPreference @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    companion object {
        val PREFERENCE_KEY = stringPreferencesKey("frosted_glass_style")

        fun decode(value: String?): FrostedGlassStyle = FrostedGlassStyle.decode(value)
    }

    val style: Flow<FrostedGlassStyle> =
        context.dataStore.data.map { decode(it[PREFERENCE_KEY]) }

    suspend fun setStyle(style: FrostedGlassStyle) {
        context.dataStore.edit { prefs ->
            prefs[PREFERENCE_KEY] = style.storageKey
        }
    }
}
