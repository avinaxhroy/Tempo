package me.avinas.tempo.ui.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.spotify.SpotifyJsonImportService
import me.avinas.tempo.worker.SpotifyJsonImportWorker
import javax.inject.Inject

@HiltViewModel
class SpotifyJsonImportViewModel @Inject constructor(
    private val spotifyJsonImportService: SpotifyJsonImportService,
) : ViewModel() {

    private val _uiState = MutableStateFlow<SpotifyJsonImportUiState>(SpotifyJsonImportUiState.Idle)
    val uiState: StateFlow<SpotifyJsonImportUiState> = _uiState.asStateFlow()

    val importState = spotifyJsonImportService.importState

    init {
        viewModelScope.launch {
            spotifyJsonImportService.importState.collect { state ->
                when (state) {
                    is SpotifyJsonImportService.ImportState.Parsing,
                    is SpotifyJsonImportService.ImportState.Importing,
                    -> {
                        _uiState.value = SpotifyJsonImportUiState.Importing
                    }
                    is SpotifyJsonImportService.ImportState.Completed -> {
                        if (_uiState.value is SpotifyJsonImportUiState.Importing) {
                            _uiState.value = if (state.result.isSuccess) {
                                SpotifyJsonImportUiState.Completed(state.result)
                            } else {
                                SpotifyJsonImportUiState.Error(
                                    state.result.errors.take(5).joinToString("; ")
                                        .ifBlank { "Import failed" },
                                )
                            }
                        }
                    }
                    is SpotifyJsonImportService.ImportState.Error -> {
                        if (_uiState.value is SpotifyJsonImportUiState.Importing) {
                            _uiState.value = SpotifyJsonImportUiState.Error(state.message)
                        }
                    }
                    is SpotifyJsonImportService.ImportState.Idle -> Unit
                }
            }
        }
    }

    fun importFiles(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) {
            _uiState.value = SpotifyJsonImportUiState.Error("No files selected")
            return
        }

        _uiState.value = SpotifyJsonImportUiState.Importing

        val appContext = context.applicationContext
        uris.forEach { uri ->
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Grant not persistable — fine; the worker stages the files immediately.
            }
        }

        viewModelScope.launch {
            try {
                val manifest = withContext(Dispatchers.IO) {
                    spotifyJsonImportService.writeImportManifest(appContext, uris)
                }
                val accepted = SpotifyJsonImportWorker.enqueueImportManifest(appContext, manifest.absolutePath)
                if (!accepted) {
                    withContext(Dispatchers.IO) {
                        spotifyJsonImportService.cleanupImportManifest(appContext, manifest.absolutePath)
                    }
                }
            } catch (e: Exception) {
                Log.e("SpotifyJsonImportVM", "Could not start Spotify import", e)
                _uiState.value = SpotifyJsonImportUiState.Error("Could not start Spotify import")
            }
        }
    }

    fun cancelImport(context: Context) {
        SpotifyJsonImportWorker.cancel(context.applicationContext)
        resetState()
    }

    fun resetState() {
        _uiState.value = SpotifyJsonImportUiState.Idle
        spotifyJsonImportService.resetState()
    }
}

sealed class SpotifyJsonImportUiState {
    object Idle : SpotifyJsonImportUiState()
    object Importing : SpotifyJsonImportUiState()
    data class Completed(val result: SpotifyJsonImportService.ImportResult) : SpotifyJsonImportUiState()
    data class Error(val message: String) : SpotifyJsonImportUiState()
}
