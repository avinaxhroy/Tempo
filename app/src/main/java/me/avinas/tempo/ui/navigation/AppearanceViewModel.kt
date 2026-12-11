package me.avinas.tempo.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.avinas.tempo.data.preferences.AppearancePreference
import me.avinas.tempo.data.preferences.MusicAccentHolder
import me.avinas.tempo.ui.theme.Appearance
import me.avinas.tempo.ui.theme.TempoTokens
import javax.inject.Inject

/**
 * Publishes the active [Appearance] at the composition root and keeps [TempoTokens] in step,
 * so every token, bar and card follows a change in Settings → Appearance immediately.
 */
@HiltViewModel
class AppearanceViewModel @Inject constructor(
    private val preference: AppearancePreference,
    private val musicAccent: MusicAccentHolder,
) : ViewModel() {
    val appearance: StateFlow<Appearance> =
        preference.appearance.stateIn(viewModelScope, SharingStarted.Eagerly, Appearance.Default)

    init {
        combine(appearance, musicAccent.accent) { a, m -> a to m }
            .onEach { (a, m) -> TempoTokens.apply(a, m) }
            .launchIn(viewModelScope)
    }

    fun update(transform: (Appearance) -> Appearance) {
        viewModelScope.launch { preference.update(transform) }
    }

    fun reset() {
        viewModelScope.launch { preference.reset() }
    }

    fun publishMusicAccent(color: androidx.compose.ui.graphics.Color?) = musicAccent.publish(color)
}
