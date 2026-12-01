package me.avinas.tempo.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import me.avinas.tempo.data.DefaultMusicApps
import me.avinas.tempo.data.InstalledApp
import me.avinas.tempo.data.InstalledAppsProvider
import me.avinas.tempo.data.local.entities.AppPreference
import me.avinas.tempo.data.repository.AppPreferenceRepository
import javax.inject.Inject

@Immutable
data class AppPreferenceUiState(
    val preinstalledApps: List<AppPreference> = emptyList(),
    val userAddedApps: List<AppPreference> = emptyList(),
    val blockedApps: List<AppPreference> = emptyList(),
    /** Rejected-but-installed apps awaiting an Allow decision. */
    val detectedApps: List<DetectedAppUi> = emptyList(),
    /** Apps that can never be tracked (voice notes, dialers, recorders), shown read-only. */
    val neverTrackedApps: List<InstalledApp> = emptyList(),
    /**
     * Installed apps on no list at all, matched against the current search.
     */
    val searchResults: List<InstalledApp> = emptyList(),
    val installedPackageNames: Set<String> = emptySet(),
    val searchQuery: String = "",
    val isLoading: Boolean = true,
)

/**
 * An inbox entry: an app Tempo refused to track, plus enough context for the user to recognize
 * what it was doing ("Voice message", 4 times).
 */
@Immutable
data class DetectedAppUi(
    val packageName: String,
    val displayName: String,
    val lastTitle: String?,
    val detectionCount: Int,
)

/** Snapshot of the Room-backed lists, combined before the query-dependent projection. */
private data class AppLists(
    val preinstalled: List<AppPreference>,
    val userAdded: List<AppPreference>,
    val blocked: List<AppPreference>,
    val detected: List<me.avinas.tempo.data.local.entities.DetectedApp>,
)

@HiltViewModel
class AppPreferenceViewModel @Inject constructor(
    private val repository: AppPreferenceRepository,
    private val installedAppsProvider: InstalledAppsProvider,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")

    private val _uiState = MutableStateFlow(AppPreferenceUiState())
    val uiState: StateFlow<AppPreferenceUiState> = _uiState.asStateFlow()

    /**
     * Every launchable app on the device, with labels.
     *
     * Populated from [InstalledAppsProvider], which memoises the scan.
     */
    private val installedApps = MutableStateFlow<List<InstalledApp>>(emptyList())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedDefaultAppsIfNeeded()
            installedApps.value = installedAppsProvider.get()
        }

        viewModelScope.launch {
            val appLists =
                combine(
                    repository.getPreinstalledApps(),
                    repository.getUserAddedApps(),
                    repository.getBlockedApps(),
                    repository.getDetectedApps(),
                ) { preinstalled, userAdded, blocked, detected ->
                    AppLists(preinstalled, userAdded, blocked, detected)
                }

            combine(
                appLists,
                _searchQuery,
                installedApps,
            ) { lists, query, installed ->
                buildUiState(lists, query, installed)
            }
                .flowOn(Dispatchers.Default)
                .collect { state ->
                    _uiState.value = state
                }
        }
    }

    private fun buildUiState(
        lists: AppLists,
        query: String,
        installed: List<InstalledApp>,
    ): AppPreferenceUiState {
        val installedPackages = installed.mapTo(mutableSetOf()) { it.packageName }
        val matches: (String, String) -> Boolean = { displayName, packageName ->
            query.isBlank() ||
                displayName.contains(query, ignoreCase = true) ||
                packageName.contains(query, ignoreCase = true)
        }

        val preinstalled = lists.preinstalled
            .filter { matches(it.displayName, it.packageName) }
            .sortedWith(
                compareByDescending<AppPreference> { it.packageName in installedPackages }
                    .thenBy { it.displayName },
            )

        val userAdded = lists.userAdded
            .filter { matches(it.displayName, it.packageName) }
            .sortedWith(
                compareByDescending<AppPreference> { it.packageName in installedPackages }
                    .thenBy { it.displayName },
            )

        val neverTracked = installed
            .filter { it.packageName in DefaultMusicApps.NEVER_TRACK_PACKAGES }
            .filter { matches(it.displayName, it.packageName) }

        val known = buildSet {
            lists.preinstalled.mapTo(this) { it.packageName }
            lists.userAdded.mapTo(this) { it.packageName }
            lists.blocked.mapTo(this) { it.packageName }
            lists.detected.mapTo(this) { it.packageName }
            addAll(DefaultMusicApps.NEVER_TRACK_PACKAGES)
        }

        val searchResults = if (query.isBlank()) {
            emptyList()
        } else {
            installed
                .filter { it.packageName !in known }
                .filter { matches(it.displayName, it.packageName) }
        }

        val blocked = lists.blocked
            .filter { it.packageName !in DefaultMusicApps.NEVER_TRACK_PACKAGES }
            .filter { matches(it.displayName, it.packageName) }

        val detectedApps = lists.detected
            .map { detected ->
                val installedApp = installed.firstOrNull { it.packageName == detected.packageName }
                DetectedAppUi(
                    packageName = detected.packageName,
                    displayName = installedApp?.displayName
                        ?: DefaultMusicApps.getDisplayName(detected.packageName),
                    lastTitle = detected.lastTitle,
                    detectionCount = detected.detectionCount,
                )
            }
            .filter { matches(it.displayName, it.packageName) }
            .distinctBy { it.packageName }

        return AppPreferenceUiState(
            preinstalledApps = preinstalled,
            userAddedApps = userAdded,
            blockedApps = blocked,
            detectedApps = detectedApps,
            neverTrackedApps = neverTracked,
            searchResults = searchResults,
            installedPackageNames = installedPackages,
            searchQuery = query,
            isLoading = false,
        )
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun allowDetectedApp(packageName: String) {
        viewModelScope.launch {
            repository.allowDetectedApp(packageName, resolveDisplayName(packageName))
        }
    }

    fun allowApp(packageName: String) {
        viewModelScope.launch {
            repository.addCustomApp(packageName, resolveDisplayName(packageName))
        }
    }

    fun blockApp(packageName: String) {
        viewModelScope.launch {
            repository.blockApp(packageName, resolveDisplayName(packageName))
        }
    }

    private fun resolveDisplayName(packageName: String): String =
        installedApps.value.firstOrNull { it.packageName == packageName }?.displayName
            ?: DefaultMusicApps.getDisplayName(packageName)

    fun toggleAppEnabled(packageName: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setAppEnabled(packageName, enabled)
        }
    }

    fun unblockApp(packageName: String) {
        viewModelScope.launch {
            repository.setAppBlocked(packageName, false)
        }
    }

    fun addCustomApp(packageName: String, displayName: String) {
        viewModelScope.launch {
            repository.addCustomApp(packageName, displayName)
        }
    }

    fun removeApp(packageName: String) {
        viewModelScope.launch {
            repository.removeApp(packageName)
        }
    }
}
