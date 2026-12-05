package me.avinas.tempo.ui.lastfm

import android.content.Context
import android.net.Uri
import android.util.Log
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
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.local.dao.LastFmImportMetadataDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.LastFmImportMetadata
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.worker.LastFmImportWorker
import javax.inject.Inject

/**
 * ViewModel for Last.fm import UI (API import, resumable multi-year import, offline export files,
 * and manual/automatic incremental sync).
 */
@HiltViewModel
class LastFmViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val lastFmImportService: LastFmImportService,
        private val apiKeyStorage: LastFmApiKeyStorage,
        private val userPreferencesDao: UserPreferencesDao,
        private val importMetadataDao: LastFmImportMetadataDao,
        private val tracker: AnalyticsTracker,
    ) : ViewModel() {
        companion object {
            private const val TAG = "LastFmViewModel"
        }

        private val _uiState = MutableStateFlow(LastFmUiState())
        val uiState: StateFlow<LastFmUiState> = _uiState.asStateFlow()

        val importProgress = lastFmImportService.progress

        /** Wall-clock start of the current import, for ImportRun duration analytics. */
        private var importStartedAt = 0L

        init {
            loadConnectionState()
            observeImportProgress()
        }

        private fun observeImportProgress() {
            viewModelScope.launch {
                lastFmImportService.progress.collect { progress ->
                    when (progress) {
                        is LastFmImportService.ImportProgress.Discovering,
                        is LastFmImportService.ImportProgress.ScanningFile,
                        is LastFmImportService.ImportProgress.Importing,
                        is LastFmImportService.ImportProgress.Processing,
                        is LastFmImportService.ImportProgress.RateLimited,
                        -> {
                            // Discovering during `discoverUser` is tracked by `isLoading`, not `isImporting`
                            if (!_uiState.value.isLoading) {
                                _uiState.value = _uiState.value.copy(isImporting = true)
                            }
                        }

                        is LastFmImportService.ImportProgress.Completed -> {
                            if (_uiState.value.isImporting) {
                                val result = progress.result
                                val durationMs =
                                    if (importStartedAt > 0L) {
                                        (System.currentTimeMillis() - importStartedAt).coerceAtLeast(0L)
                                    } else {
                                        result.durationSeconds * 1000L
                                    }
                                tracker.track(
                                    ImportRun(
                                        provider = ImportProvider.LASTFM,
                                        phase = if (result.success) RunPhase.COMPLETED else RunPhase.FAILED,
                                        records = (result.activeSetCount + result.archivedCount).toInt(),
                                        failure =
                                            result.errorMessage?.let {
                                                FailureClassifier.of(IllegalStateException(it))
                                            },
                                        durationMillis = durationMs,
                                    ),
                                )
                                _uiState.value =
                                    _uiState.value.copy(
                                        isImporting = false,
                                        isConnected = if (result.success) true else _uiState.value.isConnected,
                                        importResult = if (result.success) result else null,
                                        error = if (result.success) null else (result.errorMessage ?: "Import failed"),
                                    )
                                loadConnectionState()
                            }
                        }

                        is LastFmImportService.ImportProgress.Failed -> {
                            if (_uiState.value.isImporting) {
                                val durationMs =
                                    if (importStartedAt > 0L) {
                                        (System.currentTimeMillis() - importStartedAt).coerceAtLeast(0L)
                                    } else {
                                        0L
                                    }
                                tracker.track(
                                    ImportRun(
                                        provider = ImportProvider.LASTFM,
                                        phase = RunPhase.FAILED,
                                        records = 0,
                                        failure = FailureClassifier.of(IllegalStateException(progress.error)),
                                        durationMillis = durationMs,
                                    ),
                                )
                            }
                            _uiState.value =
                                _uiState.value.copy(
                                    isImporting = false,
                                    error = progress.error,
                                )
                            loadConnectionState()
                        }

                        LastFmImportService.ImportProgress.Idle -> {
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
                    if (prefs.lastfmConnected && !prefs.lastfmUsername.isNullOrBlank()) {
                        val meta =
                            importMetadataDao.getLatestCompletedForUsername(prefs.lastfmUsername)
                                ?: importMetadataDao.getLatestCompleted()
                        meta?.let {
                            val syncedAt = it.lastSyncTimestamp ?: it.importCompletedAt
                            if (syncedAt != null) {
                                val date = java.util.Date(syncedAt)
                                val fmt = java.text.SimpleDateFormat("MMM d, yyyy 'at' h:mm a", java.util.Locale.getDefault())
                                "Last synced ${fmt.format(date)}"
                            } else {
                                null
                            }
                        }
                    } else {
                        null
                    }

                val isRunning = LastFmImportWorker.isImportRunning(context)
                val resumable = if (!isRunning) lastFmImportService.getResumableImport(prefs.lastfmUsername) else null

                _uiState.value =
                    _uiState.value.copy(
                        isConnected = prefs.lastfmConnected,
                        username = prefs.lastfmUsername,
                        syncFrequency = prefs.lastfmSyncFrequency ?: "NONE",
                        hasApiKeySaved = apiKeyStorage.hasApiKey(),
                        lastSyncResult = lastSyncDisplay,
                        resumableImport = resumable,
                    )
            }
        }

        fun discoverUser(
            username: String,
            apiKey: String? = null,
        ) {
            viewModelScope.launch {
                _uiState.value =
                    _uiState.value.copy(
                        isLoading = true,
                        error = null,
                    )

                val result = lastFmImportService.discoverUser(username, apiKey)

                result.fold(
                    onSuccess = { discovery ->
                        _uiState.value =
                            _uiState.value.copy(
                                isLoading = false,
                                discoveryResult = discovery,
                                // Use Last.fm's canonical username casing for consistent DB resume lookups.
                                inputUsername = discovery.username,
                                hasApiKeySaved = apiKeyStorage.hasApiKey(),
                                showTierSelection = true,
                            )
                    },
                    onFailure = { error ->
                        _uiState.value =
                            _uiState.value.copy(
                                isLoading = false,
                                error = error.message ?: "Failed to connect to Last.fm",
                            )
                    },
                )
            }
        }

        fun saveApiKey(rawApiKey: String) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isSavingApiKey = true, error = null)
                val result = lastFmImportService.verifyAndSaveApiKey(rawApiKey, _uiState.value.username)
                result.fold(
                    onSuccess = {
                        _uiState.value =
                            _uiState.value.copy(
                                isSavingApiKey = false,
                                hasApiKeySaved = apiKeyStorage.hasApiKey(),
                                apiKeyRevision = _uiState.value.apiKeyRevision + 1,
                                error = null,
                            )
                    },
                    onFailure = { error ->
                        _uiState.value =
                            _uiState.value.copy(
                                isSavingApiKey = false,
                                error = error.message ?: "Could not verify Last.fm API key",
                            )
                    },
                )
            }
        }

        fun clearApiKey() {
            apiKeyStorage.clearApiKey()
            _uiState.value = _uiState.value.copy(hasApiKeySaved = false)
        }

        fun startImportDirect(tier: LastFmImportService.TierConfig) {
            val discovery = _uiState.value.discoveryResult ?: return
            val username = discovery.username.ifBlank { _uiState.value.inputUsername ?: return }

            _uiState.value =
                _uiState.value.copy(
                    isImporting = true,
                    selectedTier = tier,
                    showTierSelection = false,
                    resumableImport = null,
                    error = null,
                )

            importStartedAt = System.currentTimeMillis()
            LastFmImportWorker.enqueueInitialImport(
                context = context,
                username = username,
                tier = tier.name,
                totalScrobbles = discovery.totalScrobbles,
            )

            Log.i(TAG, "Enqueued Last.fm import for $username with tier ${tier.name}")
        }

        fun resumeInterruptedImport() {
            val resumable = _uiState.value.resumableImport ?: return
            val tier = LastFmImportService.Companion.Tiers.fromName(resumable.importTier)
            _uiState.value =
                _uiState.value.copy(
                    isImporting = true,
                    selectedTier = tier,
                    resumableImport = null,
                    error = null,
                )
            importStartedAt = System.currentTimeMillis()
            LastFmImportWorker.enqueueInitialImport(
                context = context,
                username = resumable.lastfmUsername,
                tier = tier.name,
                totalScrobbles = resumable.totalScrobblesFound,
            )
            Log.i(TAG, "Resuming interrupted Last.fm import ${resumable.id} for ${resumable.lastfmUsername}")
        }

        fun selectExportFile(uri: Uri) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isStagingFile = true, error = null)
                lastFmImportService.stageImportFile(uri).fold(
                    onSuccess = { staged ->
                        _uiState.value.stagedFile?.stagedPath?.let { previous ->
                            lastFmImportService.deleteStagedImportFile(previous)
                        }
                        _uiState.value =
                            _uiState.value.copy(
                                isStagingFile = false,
                                stagedFile = staged,
                            )
                    },
                    onFailure = { error ->
                        _uiState.value =
                            _uiState.value.copy(
                                isStagingFile = false,
                                error = error.message ?: "Could not open export file",
                            )
                    },
                )
            }
        }

        fun startFileImport(tier: LastFmImportService.TierConfig) {
            val staged = _uiState.value.stagedFile ?: return
            _uiState.value =
                _uiState.value.copy(
                    isImporting = true,
                    selectedTier = tier,
                    stagedFile = null,
                    error = null,
                )
            importStartedAt = System.currentTimeMillis()
            LastFmImportWorker.enqueueFileImport(
                context = context,
                stagedFilePath = staged.stagedPath,
                displayName = staged.displayName,
                tier = tier.name,
            )
        }

        fun clearSelectedFile() {
            _uiState.value.stagedFile?.stagedPath?.let {
                lastFmImportService.deleteStagedImportFile(it)
            }
            _uiState.value = _uiState.value.copy(stagedFile = null)
        }

        fun disconnect() {
            viewModelScope.launch {
                apiKeyStorage.clearApiKey()
                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                userPreferencesDao.upsert(
                    prefs.copy(
                        lastfmConnected = false,
                        lastfmUsername = null,
                        lastfmSyncFrequency = "NONE",
                    ),
                )

                LastFmImportWorker.cancelIncrementalSync(context)

                _uiState.value =
                    _uiState.value.copy(
                        isConnected = false,
                        username = null,
                        syncFrequency = "NONE",
                        hasApiKeySaved = false,
                    )
            }
        }

        fun setSyncFrequency(frequency: String) {
            viewModelScope.launch {
                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                userPreferencesDao.upsert(prefs.copy(lastfmSyncFrequency = frequency))

                if (frequency != "NONE") {
                    LastFmImportWorker.scheduleIncrementalSync(context, frequency)
                } else {
                    LastFmImportWorker.cancelIncrementalSync(context)
                }

                _uiState.value = _uiState.value.copy(syncFrequency = frequency)
            }
        }

        fun syncNow() {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isSyncing = true, error = null)

                val result = lastFmImportService.syncNewScrobbles()

                result.fold(
                    onSuccess = { count ->
                        val now = java.util.Date()
                        val fmt = java.text.SimpleDateFormat("MMM d, yyyy 'at' h:mm a", java.util.Locale.getDefault())
                        _uiState.value =
                            _uiState.value.copy(
                                isSyncing = false,
                                lastSyncResult =
                                    if (count > 0) {
                                        "Synced $count new scrobbles — ${fmt.format(now)}"
                                    } else {
                                        "Up to date as of ${fmt.format(now)}"
                                    },
                            )
                    },
                    onFailure = { error ->
                        _uiState.value =
                            _uiState.value.copy(
                                isSyncing = false,
                                error = error.message ?: "Sync failed",
                            )
                    },
                )
            }
        }

        fun loadArchiveStats() {
            viewModelScope.launch {
                val stats = lastFmImportService.getArchiveStats()
                _uiState.value = _uiState.value.copy(archiveStats = stats)
            }
        }

        fun cancelImport() {
            // Cancel WorkManager FIRST so the worker stops before resetting UI/DB state.
            LastFmImportWorker.cancelAll(context)
            lastFmImportService.cancelImport()
            viewModelScope.launch {
                lastFmImportService.markActiveImportCancelled()
                loadConnectionState()
            }
            _uiState.value =
                _uiState.value.copy(
                    isImporting = false,
                    showTierSelection = false,
                )
        }

        fun clearError() {
            _uiState.value = _uiState.value.copy(error = null)
            if (!_uiState.value.isImporting) {
                lastFmImportService.resetProgress()
            }
        }

        override fun onCleared() {
            super.onCleared()
            if (
                !_uiState.value.isImporting &&
                lastFmImportService.progress.value is LastFmImportService.ImportProgress.Failed
            ) {
                lastFmImportService.resetProgress()
            }
        }

        fun clearSyncResult() {
            _uiState.value = _uiState.value.copy(lastSyncResult = null)
        }

        fun reset() {
            lastFmImportService.resetProgress()
            clearSelectedFile()
            _uiState.value =
                LastFmUiState(
                    isConnected = _uiState.value.isConnected,
                    username = _uiState.value.username,
                    syncFrequency = _uiState.value.syncFrequency,
                    hasApiKeySaved = apiKeyStorage.hasApiKey(),
                    apiKeyRevision = _uiState.value.apiKeyRevision,
                    resumableImport = _uiState.value.resumableImport,
                )
        }
    }

data class LastFmUiState(
    // Connection state
    val isConnected: Boolean = false,
    val username: String? = null,
    val syncFrequency: String = "NONE",
    val hasApiKeySaved: Boolean = false,
    val apiKeyRevision: Int = 0,
    val isSavingApiKey: Boolean = false,
    // Discovery state
    val isLoading: Boolean = false,
    val inputUsername: String? = null,
    val discoveryResult: LastFmImportService.DiscoveryResult? = null,
    val showTierSelection: Boolean = false,
    // Import state
    val isImporting: Boolean = false,
    val selectedTier: LastFmImportService.TierConfig? = null,
    val importResult: LastFmImportService.ImportResult? = null,
    val resumableImport: LastFmImportMetadata? = null,
    // Offline export file staging
    val isStagingFile: Boolean = false,
    val stagedFile: LastFmImportService.StagedImportFile? = null,
    // Sync state
    val isSyncing: Boolean = false,
    val lastSyncResult: String? = null,
    // Archive stats
    val archiveStats: LastFmImportService.ArchiveStats? = null,
    // Error state
    val error: String? = null,
)
