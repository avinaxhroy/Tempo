package me.avinas.tempo.ui.youtube

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.TempoFeature
import me.avinas.tempo.data.youtube.YouTubeMusicImportService
import me.avinas.tempo.worker.YouTubeMusicImportWorker
import javax.inject.Inject

@HiltViewModel
class YouTubeMusicImportViewModel
    @Inject
    constructor(
        private val youTubeMusicImportService: YouTubeMusicImportService,
        private val tracker: AnalyticsTracker,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow<YouTubeMusicImportUiState>(YouTubeMusicImportUiState.Idle)
        val uiState: StateFlow<YouTubeMusicImportUiState> = _uiState.asStateFlow()

        val importState = youTubeMusicImportService.importState

        init {
            // The import itself runs in YouTubeMusicImportWorker (foreground, survives
            // navigation and process death). This shared singleton service's state flow
            // drives both this UI and the worker's notification, so translate its states
            // into UI state here — same mapping the old inline path used.
            //
            // Completed and Error are only honored while an import is in flight: a stale
            // terminal state (finished while this screen was closed) would otherwise flash
            // the old result and block a new import. In-process a Parsing/Importing state
            // always means the worker is genuinely running.
            viewModelScope.launch {
                youTubeMusicImportService.importState.collect { state ->
                    when (state) {
                        is YouTubeMusicImportService.ImportState.Parsing,
                        is YouTubeMusicImportService.ImportState.Importing,
                        -> {
                            _uiState.value = YouTubeMusicImportUiState.Importing
                        }

                        is YouTubeMusicImportService.ImportState.Completed -> {
                            if (_uiState.value is YouTubeMusicImportUiState.Importing) {
                                _uiState.value =
                                    if (state.result.isSuccess) {
                                        YouTubeMusicImportUiState.Completed(state.result)
                                    } else {
                                        YouTubeMusicImportUiState.Error(state.result.errors.joinToString("; "))
                                    }
                            }
                        }

                        is YouTubeMusicImportService.ImportState.Error -> {
                            if (_uiState.value is YouTubeMusicImportUiState.Importing) {
                                _uiState.value = YouTubeMusicImportUiState.Error(state.message)
                            }
                        }

                        is YouTubeMusicImportService.ImportState.Idle -> {
                            Unit
                        }
                    }
                }
            }
        }

        fun importFiles(
            context: Context,
            uris: List<Uri>,
        ) {
            if (uris.isEmpty()) {
                _uiState.value = YouTubeMusicImportUiState.Error("No files selected")
                return
            }

            _uiState.value = YouTubeMusicImportUiState.Importing

            val appContext = context.applicationContext
            // Persist the SAF grants so the worker can still read the parts if
            // WorkManager restarts it before staging completes.
            uris.forEach { uri ->
                try {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                    // Grant not persistable — fine; the worker stages watch-history immediately.
                }
            }

            // Write the URI list to a small manifest file so WorkManager never hits its
            // 10KB inputData limit when users select dozens of split Takeout ZIPs.
            viewModelScope.launch {
                try {
                    val manifest =
                        withContext(Dispatchers.IO) {
                            youTubeMusicImportService.writeImportManifest(appContext, uris)
                        }
                    val accepted = YouTubeMusicImportWorker.enqueueImportManifest(appContext, manifest.absolutePath)
                    if (!accepted) {
                        // Another import is already running; clean up the unused manifest.
                        withContext(Dispatchers.IO) {
                            youTubeMusicImportService.cleanupImportManifest(appContext, manifest.absolutePath)
                        }
                    }
                } catch (e: Exception) {
                    _uiState.value =
                        YouTubeMusicImportUiState.Error(
                            e.message ?: "Could not start YouTube Music import",
                        )
                }
            }
        }

        fun cancelImport(context: Context) {
            YouTubeMusicImportWorker.cancel(context.applicationContext)
            resetState()
        }

        fun resetState() {
            _uiState.value = YouTubeMusicImportUiState.Idle
            youTubeMusicImportService.resetState()
        }
    }

sealed class YouTubeMusicImportUiState {
    object Idle : YouTubeMusicImportUiState()

    object Importing : YouTubeMusicImportUiState()

    data class Completed(
        val result: YouTubeMusicImportService.ImportResult,
    ) : YouTubeMusicImportUiState()

    data class Error(
        val message: String,
    ) : YouTubeMusicImportUiState()
}
