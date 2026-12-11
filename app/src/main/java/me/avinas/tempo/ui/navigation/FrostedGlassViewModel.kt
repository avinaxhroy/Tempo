package me.avinas.tempo.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import me.avinas.tempo.data.preferences.FrostedGlassPreference
import me.avinas.tempo.ui.theme.FrostedGlassStyle
import javax.inject.Inject

/**
 * Publishes the active [FrostedGlassStyle] at the composition root so every
 * floating bar, pill, button, and card reacts immediately when changed in Settings.
 */
@HiltViewModel
class FrostedGlassViewModel
    @Inject
    constructor(
        frostedGlassPreference: FrostedGlassPreference,
    ) : ViewModel() {
        val style: StateFlow<FrostedGlassStyle> =
            frostedGlassPreference.style.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = FrostedGlassStyle.DEFAULT,
            )
    }
