package me.avinas.tempo.ui.musicolet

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
import me.avinas.tempo.data.musicolet.MusicoletImportOptions
import me.avinas.tempo.data.musicolet.MusicoletImportService
import me.avinas.tempo.worker.MusicoletImportWorker
import javax.inject.Inject

@HiltViewModel
class MusicoletImportViewModel
    @Inject
    constructor(
        private val musicoletImportService: MusicoletImportService,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow<MusicoletImportUiState>(MusicoletImportUiState.Idle)
        val uiState: StateFlow<MusicoletImportUiState> = _uiState.asStateFlow()

        /**
         * Whether plays Musicolet counted but never dated are placed at the start of the
         * song's known history. Off by default: the timeline stays truthful, and the
         * plays are reported instead.
         */
        private val _includeUndatedPlays = MutableStateFlow(false)
        val includeUndatedPlays: StateFlow<Boolean> = _includeUndatedPlays.asStateFlow()

        val importState = musicoletImportService.importState

        init {
            // The import runs in MusicoletImportWorker so it survives navigation and
            // process death; this shared service's flow drives both the UI and the
            // worker's notification, so translate its states here.
            //
            // Completed and Error are honoured only while an import is in flight — a stale
            // result from a run that finished while this screen was closed must not flash
            // when reopening the screen for a new import.
            viewModelScope.launch {
                musicoletImportService.importState.collect { state ->
                    when (state) {
                        is MusicoletImportService.ImportState.Parsing,
                        is MusicoletImportService.ImportState.Importing,
                        -> {
                            _uiState.value = MusicoletImportUiState.Importing
                        }

                        is MusicoletImportService.ImportState.Completed -> {
                            if (_uiState.value is MusicoletImportUiState.Importing) {
                                _uiState.value =
                                    if (state.result.isSuccess) {
                                        MusicoletImportUiState.Completed(state.result)
                                    } else {
                                        MusicoletImportUiState.Error(
                                            state.result.errors.take(5).joinToString("; ")
                                                .ifBlank { "No Musicolet listening data found." },
                                        )
                                    }
                            }
                        }

                        is MusicoletImportService.ImportState.Error -> {
                            if (_uiState.value is MusicoletImportUiState.Importing) {
                                _uiState.value = MusicoletImportUiState.Error(state.message)
                            }
                        }

                        is MusicoletImportService.ImportState.Idle -> Unit
                    }
                }
            }
        }

        fun setIncludeUndatedPlays(value: Boolean) {
            _includeUndatedPlays.value = value
        }

        fun importFile(
            context: Context,
            uri: Uri,
        ) = importFiles(context, listOf(uri))

        fun importFiles(
            context: Context,
            uris: List<Uri>,
        ) {
            if (uris.isEmpty()) {
                _uiState.value = MusicoletImportUiState.Error("No files selected")
                return
            }

            _uiState.value = MusicoletImportUiState.Importing

            val appContext = context.applicationContext
            uris.forEach { uri ->
                // Persist the SAF grant when possible so the worker can still read the file
                // if WorkManager restarts before staging finishes.
                try {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                    // Not persistable — fine; the service stages the file on startup.
                }
            }

            val options = MusicoletImportOptions(includeUndatedPlays = _includeUndatedPlays.value)
            viewModelScope.launch {
                try {
                    val manifest =
                        withContext(Dispatchers.IO) {
                            musicoletImportService.writeImportManifest(appContext, uris)
                        }
                    val accepted =
                        MusicoletImportWorker.enqueueImportManifest(
                            context = appContext,
                            manifestPath = manifest.absolutePath,
                            options = options,
                        )
                    if (!accepted) {
                        withContext(Dispatchers.IO) {
                            musicoletImportService.cleanupImportManifest(appContext, manifest.absolutePath)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("MusicoletImportVM", "Could not start Musicolet import", e)
                    _uiState.value = MusicoletImportUiState.Error("Could not start Musicolet import.")
                }
            }
        }

        fun cancelImport(context: Context) {
            MusicoletImportWorker.cancel(context.applicationContext)
            resetState()
        }

        fun resetState() {
            _uiState.value = MusicoletImportUiState.Idle
            musicoletImportService.resetState()
        }
    }

sealed class MusicoletImportUiState {
    object Idle : MusicoletImportUiState()

    object Importing : MusicoletImportUiState()

    data class Completed(
        val result: MusicoletImportService.ImportResult,
    ) : MusicoletImportUiState()

    data class Error(
        val message: String,
    ) : MusicoletImportUiState()
}
