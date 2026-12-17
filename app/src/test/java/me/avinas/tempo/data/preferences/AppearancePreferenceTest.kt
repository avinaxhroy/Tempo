package me.avinas.tempo.data.preferences

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import me.avinas.tempo.ui.theme.AccentChoice
import me.avinas.tempo.ui.theme.Appearance
import me.avinas.tempo.ui.theme.AppearanceStyle
import me.avinas.tempo.ui.theme.BaseTheme
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearancePreferenceTest {
    private val legacy = FrostedGlassPreference.PREFERENCE_KEY

    @Test
    fun freshInstallGetsNightStudioDefaults() {
        assertEquals(Appearance.Default, AppearancePreference.decode(mutablePreferencesOf()))
    }

    @Test
    fun defaultBlushCreamUsersMoveToNightStudio() {
        val a = AppearancePreference.decode(mutablePreferencesOf(legacy to FrostedGlassStyle.WARM_BLUSH_CREAM.storageKey))
        assertEquals(AppearanceStyle.NIGHT_STUDIO, a.style)
    }

    @Test
    fun usersWhoPickedRoseSmokeKeepFrosted() {
        val a = AppearancePreference.decode(mutablePreferencesOf(legacy to FrostedGlassStyle.DUSTY_ROSE_SMOKE.storageKey))
        assertEquals(AppearanceStyle.FROSTED, a.style)
        assertEquals(FrostedGlassStyle.DUSTY_ROSE_SMOKE, a.frostedVariant)
    }

    @Test
    fun savedChoiceWinsOverMigration() {
        val a = AppearancePreference.decode(
            mutablePreferencesOf(
                legacy to FrostedGlassStyle.DUSTY_ROSE_SMOKE.storageKey,
                stringPreferencesKey("appearance_style") to "night_studio",
                stringPreferencesKey("appearance_base") to "nebula",
                stringPreferencesKey("appearance_accent") to "lilac",
            )
        )
        assertEquals(AppearanceStyle.NIGHT_STUDIO, a.style)
        assertEquals(BaseTheme.NEBULA, a.base)
        assertEquals(AccentChoice.LILAC, a.accent)
    }

    @Test
    fun unknownValuesFallBackToDefaults() {
        val a = AppearancePreference.decode(mutablePreferencesOf(stringPreferencesKey("appearance_base") to "neon"))
        assertEquals(BaseTheme.OBSIDIAN, a.base)
    }
}
