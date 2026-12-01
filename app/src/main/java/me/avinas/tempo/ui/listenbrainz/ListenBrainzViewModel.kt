package me.avinas.tempo.ui.listenbrainz

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FailureClassifier
import me.avinas.tempo.data.analytics.ImportProvider
import me.avinas.tempo.data.analytics.ImportRun
import me.avinas.tempo.data.analytics.RunPhase
import me.avinas.tempo.data.listenbrainz.ListenBrainzImportService
import me.avinas.tempo.data.local.dao.ListenBrainzImportMetadataDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.ListenBrainzImportMetadata
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzTokenStorage
import me.avinas.tempo.worker.ListenBrainzImportWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class ListenBrainzViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val importService: ListenBrainzImportService,
        private val tokenStorage: ListenBrainzTokenStorage,
        private val userPreferencesDao: UserPreferencesDao,
        private val importMetadataDao: ListenBrainzImportMetadataDao,
        private val tracker: AnalyticsTracker,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(ListenBrainzUiState())
        val uiState: StateFlow<ListenBrainzUiState> = _uiState.asStateFlow()

        val importProgress = importService.progress

        private var importStartedAt = 0L

        init {
            loadConnectionState()
            observeImportProgress()
        }

        private fun observeImportProgress() {
            viewModelScope.launch {
                importService.progress.collect { progress ->
                    when (progress) {
                        is ListenBrainzImportService.ImportProgress.Discovering,
                        is ListenBrainzImportService.ImportProgress.ScanningFile,
                        is ListenBrainzImportService.ImportProgress.Importing,
                        is ListenBrainzImportService.ImportProgress.RateLimited,
                        -> {
                            _uiState.value = _uiState.value.copy(isImporting = true)
                        }

                        is ListenBrainzImportService.ImportProgress.Completed -> {
                            if (_uiState.value.isImporting) {
                                val result = progress.result
                                tracker.track(
                                    ImportRun(
                                        provider = ImportProvider.LISTENBRAINZ,
                                        phase = if (result.success) RunPhase.COMPLETED else RunPhase.FAILED,
                                        records = result.totalImported.toInt(),
                                        failure =
                                            result.errorMessage?.let {
                                                FailureClassifier.of(IllegalStateException(it))
                                            },
                                        durationMillis = System.currentTimeMillis() - importStartedAt,
                                    ),
                                )
                                _uiState.value =
                                    _uiState.value.copy(
                                        isImporting = false,
                                        importResult = result,
                                        error = if (result.success) null else result.errorMessage,
                                    )
                                loadConnectionState()
                            }
                        }

                        is ListenBrainzImportService.ImportProgress.Failed -> {
                            if (_uiState.value.isImporting) {
                                tracker.track(
                                    ImportRun(
                                        provider = ImportProvider.LISTENBRAINZ,
                                        phase = RunPhase.FAILED,
                                        records = 0,
                                        failure = FailureClassifier.of(IllegalStateException(progress.error)),
                                        durationMillis = System.currentTimeMillis() - importStartedAt,
                                    ),
                                )
                            }
                            _uiState.value =
                                _uiState.value.copy(
                                    isImporting = false,
                                    error = progress.error,
                                )
                        }

                        ListenBrainzImportService.ImportProgress.Idle -> {
                            _uiState.value = _uiState.value.copy(isImporting = false)
                        }
                    }
                }
            }
        }

        private fun loadConnectionState() {
            viewModelScope.launch {
                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                val lastSyncDisplay =
                    if (prefs.listenbrainzConnected) {
                        importMetadataDao.getLatestCompleted()?.let { meta ->
                            val syncedAt = meta.lastSyncTimestamp ?: meta.importCompletedAt
                            if (syncedAt != null) {
                                val fmt = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
                                "Last synced ${fmt.format(Date(syncedAt))}"
                            } else {
                                null
                            }
                        }
                    } else {
                        null
                    }
                val isRunning = ListenBrainzImportWorker.isImportRunning(context)
                val resumable = if (!isRunning) importService.getResumableApiImport() else null
                _uiState.value =
                    _uiState.value.copy(
                        isConnected = prefs.listenbrainzConnected,
                        username = prefs.listenbrainzUsername,
                        syncFrequency = prefs.listenbrainzSyncFrequency,
                        hasTokenSaved = tokenStorage.hasToken(),
                        lastSyncResult = lastSyncDisplay,
                        resumableImport = resumable,
                    )
            }
        }

        fun discoverUser(
            username: String,
            token: String?,
        ) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isLoading = true, error = null)
                importService.discoverUser(username, token).fold(
                    onSuccess = { discovery ->
                        _uiState.value =
                            _uiState.value.copy(
                                isLoading = false,
                                discoveryResult = discovery,
                                showTierSelection = true,
                                hasTokenSaved = tokenStorage.hasToken(),
                            )
                    },
                    onFailure = { err ->
                        _uiState.value =
                            _uiState.value.copy(
                                isLoading = false,
                                error = err.message ?: "Failed to connect to ListenBrainz",
                            )
                    },
                )
            }
        }

        fun startApiImport(tier: ListenBrainzImportService.TierConfig) {
            val discovery = _uiState.value.discoveryResult ?: return
            _uiState.value =
                _uiState.value.copy(
                    isImporting = true,
                    showTierSelection = false,
                    resumableImport = null,
                    error = null,
                )
            importStartedAt = System.currentTimeMillis()
            ListenBrainzImportWorker.enqueueApiImport(
                context = context,
                username = discovery.username,
                tier = tier.name,
                totalListens = discovery.totalListens,
            )
        }

        fun resumeInterruptedImport() {
            val resumable = _uiState.value.resumableImport ?: return
            _uiState.value =
                _uiState.value.copy(
                    isImporting = true,
                    resumableImport = null,
                    error = null,
                )
            importStartedAt = System.currentTimeMillis()
            ListenBrainzImportWorker.enqueueApiImport(
                context = context,
                username = resumable.listenbrainzUsername,
                tier = resumable.importTier,
                totalListens = resumable.totalListensFound,
            )
        }

        fun discardInterruptedImport() {
            val resumable = _uiState.value.resumableImport ?: return
            viewModelScope.launch {
                importService.discardResumableImport(resumable.id)
                _uiState.value = _uiState.value.copy(resumableImport = null)
            }
        }

        fun selectExportFile(uri: Uri) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isStagingFile = true, error = null)
                try {
                    val staged = importService.stageImportFile(uri)
                    val displayName = resolveDisplayName(uri) ?: "listenbrainz-export"
                    // Replace any previously staged file that wasn't started yet
                    _uiState.value.stagedFilePath?.let { oldPath ->
                        if (oldPath != staged.absolutePath) {
                            importService.deleteStagedImportFile(oldPath)
                        }
                    }
                    _uiState.value =
                        _uiState.value.copy(
                            isStagingFile = false,
                            stagedFilePath = staged.absolutePath,
                            selectedFileName = displayName,
                        )
                } catch (e: Exception) {
                    _uiState.value =
                        _uiState.value.copy(
                            isStagingFile = false,
                            error = e.message ?: "Failed to read selected file",
                        )
                }
            }
        }

        fun clearSelectedFile() {
            importService.deleteStagedImportFile(_uiState.value.stagedFilePath)
            _uiState.value =
                _uiState.value.copy(
                    stagedFilePath = null,
                    selectedFileName = null,
                )
        }

        fun startFileImport(tier: ListenBrainzImportService.TierConfig) {
            val path = _uiState.value.stagedFilePath ?: return
            val displayName = _uiState.value.selectedFileName ?: "listenbrainz-export"
            _uiState.value =
                _uiState.value.copy(
                    isImporting = true,
                    stagedFilePath = null,
                    selectedFileName = null,
                    error = null,
                )
            importStartedAt = System.currentTimeMillis()
            ListenBrainzImportWorker.enqueueFileImport(
                context = context,
                stagedFilePath = path,
                displayName = displayName,
                tier = tier.name,
            )
        }

        fun setSyncFrequency(frequency: String) {
            viewModelScope.launch {
                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                userPreferencesDao.upsert(prefs.copy(listenbrainzSyncFrequency = frequency))
                if (frequency != "NONE") {
                    ListenBrainzImportWorker.scheduleIncrementalSync(context, frequency)
                } else {
                    ListenBrainzImportWorker.cancelIncrementalSync(context)
                }
                _uiState.value = _uiState.value.copy(syncFrequency = frequency)
            }
        }

        fun syncNow() {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isSyncing = true, error = null)
                importService.syncNewListens().fold(
                    onSuccess = { count ->
                        val fmt = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
                        val nowLabel = fmt.format(Date())
                        _uiState.value =
                            _uiState.value.copy(
                                isSyncing = false,
                                lastSyncResult =
                                    if (count > 0) {
                                        "Synced $count new listens — $nowLabel"
                                    } else {
                                        "Up to date as of $nowLabel"
                                    },
                            )
                    },
                    onFailure = { err ->
                        _uiState.value =
                            _uiState.value.copy(
                                isSyncing = false,
                                error = err.message ?: "Sync failed",
                            )
                    },
                )
            }
        }

        fun clearToken() {
            tokenStorage.clearToken()
            _uiState.value = _uiState.value.copy(hasTokenSaved = false)
        }

        fun disconnect() {
            viewModelScope.launch {
                tokenStorage.clearToken()
                ListenBrainzImportWorker.cancelAll(context)
                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                userPreferencesDao.upsert(
                    prefs.copy(
                        listenbrainzConnected = false,
                        listenbrainzUsername = null,
                        listenbrainzSyncFrequency = "NONE",
                    ),
                )
                _uiState.value =
                    ListenBrainzUiState(
                        isConnected = false,
                        hasTokenSaved = false,
                    )
            }
        }

        fun cancelImport() {
            importService.cancelImport()
            ListenBrainzImportWorker.cancelAll(context)
            clearSelectedFile()
            _uiState.value =
                _uiState.value.copy(
                    isImporting = false,
                    showTierSelection = false,
                )
        }

        fun backToInput() {
            _uiState.value =
                _uiState.value.copy(
                    showTierSelection = false,
                    discoveryResult = null,
                    error = null,
                )
        }

        fun clearError() {
            _uiState.value = _uiState.value.copy(error = null)
        }

        fun reset() {
            importService.resetProgress()
            clearSelectedFile()
            _uiState.value =
                ListenBrainzUiState(
                    isConnected = _uiState.value.isConnected,
                    username = _uiState.value.username,
                    syncFrequency = _uiState.value.syncFrequency,
                    hasTokenSaved = tokenStorage.hasToken(),
                    lastSyncResult = _uiState.value.lastSyncResult,
                )
        }

        override fun onCleared() {
            super.onCleared()
            _uiState.value.stagedFilePath?.let { importService.deleteStagedImportFile(it) }
        }

        private fun resolveDisplayName(uri: Uri): String? =
            try {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) cursor.getString(idx) else null
                        } else {
                            null
                        }
                    }
            } catch (_: Exception) {
                null
            }
    }

data class ListenBrainzUiState(
    val isConnected: Boolean = false,
    val username: String? = null,
    val syncFrequency: String = "NONE",
    val hasTokenSaved: Boolean = false,
    val isLoading: Boolean = false,
    val isStagingFile: Boolean = false,
    val stagedFilePath: String? = null,
    val selectedFileName: String? = null,
    val discoveryResult: ListenBrainzImportService.DiscoveryResult? = null,
    val showTierSelection: Boolean = false,
    val isImporting: Boolean = false,
    val importResult: ListenBrainzImportService.ImportResult? = null,
    val isSyncing: Boolean = false,
    val lastSyncResult: String? = null,
    val resumableImport: ListenBrainzImportMetadata? = null,
    val error: String? = null,
)
