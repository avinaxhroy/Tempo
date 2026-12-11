package me.avinas.tempo.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.local.entities.UserLevel
import me.avinas.tempo.data.profile.ProfileIdentityManager
import me.avinas.tempo.data.repository.ChallengeInspection
import me.avinas.tempo.data.repository.ChallengeRepository
import me.avinas.tempo.data.repository.ChallengeTrackPreview
import me.avinas.tempo.data.repository.GamificationRepository
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.stats.GamificationEngine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import androidx.compose.runtime.Immutable

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val gamificationRepository: GamificationRepository,
    private val challengeRepository: ChallengeRepository,
    private val refreshCoordinator: RefreshCoordinator,
    private val profileIdentityManager: ProfileIdentityManager,
    private val tracker: AnalyticsTracker,
    private val statsRepository: me.avinas.tempo.data.repository.StatsRepository,
    private val preferencesRepository: me.avinas.tempo.data.repository.PreferencesRepository,
) : ViewModel() {
    
    
    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val activeDateFlow = MutableStateFlow(LocalDate.now().toString())
    private var inspectJob: Job? = null
    private var quickTagSearchJob: Job? = null
    
    init {
        observeData()
        refreshGamification()
        observeRefreshEvents()
        loadListening()
        viewModelScope.launch {
            preferencesRepository.preferences().collect { prefs ->
                val enabled = prefs?.isGamificationEnabled ?: true
                _uiState.update { if (it.gamificationEnabled == enabled) it else it.copy(gamificationEnabled = enabled) }
            }
        }
    }

    /** Days with music this month (streak calendar) and all-time totals for the ledger. */
    private fun loadListening() {
        viewModelScope.launch {
            try {
                val daily = statsRepository.getDailyListening(me.avinas.tempo.data.stats.TimeRange.THIS_MONTH, 31, withLeeway = false)
                val overview = statsRepository.getListeningOverview(me.avinas.tempo.data.stats.TimeRange.ALL_TIME, withLeeway = false)
                val earliest = statsRepository.getEarliestDataTimestamp()
                _uiState.update {
                    it.copy(
                        monthActiveDays = daily.filter { d -> d.totalTimeMs > 0 }.mapNotNull { d -> runCatching { LocalDate.parse(d.date) }.getOrNull() }.toSet(),
                        allTimeListeningMs = overview.totalListeningTimeMs,
                        allTimeArtists = overview.uniqueArtistsCount,
                        allTimeTracks = overview.uniqueTracksCount,
                        listeningSince = earliest,
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // The calendar and totals are optional; the rest of the page still loads.
            }
        }
    }
    
    private fun observeData() {
        viewModelScope.launch {
            gamificationRepository.observeUserLevel().collect { level ->
                val uniqueArtists = try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        gamificationRepository.getUniqueArtistCount()
                    }
                } catch (e: Exception) { 0 }
                
                val calculatedTitle = GamificationEngine.computeTitle(level?.currentLevel ?: 0, uniqueArtists)
                val currentLevel = level ?: UserLevel()

                // Streak days are bucketed in the zone each play was recorded in, so the day the
                // streak rolls over is that zone's midnight, not the phone's. After flying west the
                // recorded day sits ahead of the phone's date, and comparing against the phone
                // clock would flag a safe streak as at-risk (and print a countdown that disagrees
                // with it). Both are therefore read in the streak's own zone.
                val streakZone = try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        gamificationRepository.getStreakAnchorZone()
                    }
                } catch (e: Exception) { null } ?: java.time.ZoneId.systemDefault()

                val streakAtRisk = ProfileUiState.computeStreakAtRisk(
                    currentLevel,
                    java.time.LocalDate.now(streakZone).toString(),
                )

                val streakDurationMinutes = if (!streakAtRisk) Long.MAX_VALUE else try {
                    java.time.Duration.between(java.time.LocalTime.now(streakZone), java.time.LocalTime.MAX).toMinutes()
                } catch (e: Exception) { Long.MAX_VALUE }

                val streakTimeRemaining = if (!streakAtRisk) "" else ProfileUiState.formatStreakTimeRemaining(streakDurationMinutes)

                _uiState.update { state ->
                    val challengeXpTotal = state.challenges.sumOf { it.xpReward }
                    val shouldCelebrate = level != null &&
                        level.currentLevel > state.userLevel.currentLevel &&
                        state.userLevel.currentLevel > 0

                    state.copy(
                        userLevel = currentLevel,
                        isLoading = false,
                        showLevelUpCelebration = shouldCelebrate || state.showLevelUpCelebration,
                        userTitle = calculatedTitle,
                        streakAtRisk = streakAtRisk,
                        streakDurationMinutes = streakDurationMinutes,
                        streakTimeRemaining = streakTimeRemaining,
                        streakZoneId = streakZone.id,
                        challengeXpTotal = challengeXpTotal
                    )
                }
            }
        }
        
        viewModelScope.launch {
            gamificationRepository.observeAllBadges().collect { badges ->
                _uiState.update { state ->
                    val filteredBadges = ProfileUiState.filterBadges(badges, state.selectedCategory, state.badgeStatusFilter)
                    state.copy(
                        allBadges = badges,
                        filteredBadges = filteredBadges,
                        earnedCount = badges.count { it.isEarned },
                        totalCount = badges.size,
                        categories = ProfileUiState.sortCategories(badges.map { it.category }.distinct()),
                        almostUnlockedBadges = ProfileUiState.computeAlmostUnlockedBadges(badges),
                        totalStars = ProfileUiState.computeTotalStars(badges),
                        maxPossibleStars = ProfileUiState.computeMaxPossibleStars(badges)
                    )
                }
            }
        }
        
        viewModelScope.launch {
            gamificationRepository.observeUnacknowledgedBadges().collect { badges ->
                _uiState.update { it.copy(unacknowledgedBadges = badges) }
            }
        }
        
        @OptIn(ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            // Generate today's challenges before observing
            challengeRepository.generateDailyChallengesIfNeeded()

            // Re-subscribe automatically if the date rolls over past midnight
            activeDateFlow
                .flatMapLatest { date -> challengeRepository.observeChallengesForDate(date) }
                .collect { challenges ->
                    _uiState.update { state ->
                        val updatedSelected = state.selectedChallenge?.let { sel ->
                            challenges.firstOrNull { it.challengeId == sel.challengeId } ?: sel
                        }
                        state.copy(
                            challenges = challenges,
                            challengeXpTotal = challenges.sumOf { challenge -> challenge.xpReward },
                            selectedChallenge = updatedSelected,
                        )
                    }
                    if (_uiState.value.selectedChallenge != null && _uiState.value.challengeInspection != null) {
                        reloadSelectedChallengeInspection()
                    }
                }
        }
        
        viewModelScope.launch {
            profileIdentityManager.profileIdentity.collect { identity ->
                _uiState.update {
                    it.copy(
                        userName = identity.userName,
                        profileImagePath = identity.profileImagePath
                    )
                }
            }
        }
    }
    
    
    /**
     * Listen for "new track recorded" events from MusicTrackingService.
     * Uses debounce to avoid processing rapid-fire events (e.g., skips).
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeRefreshEvents() {
        viewModelScope.launch {
            refreshCoordinator.refreshEvents
                .debounce(1_000) // Wait 1s to batch rapid events
                .collect {
                    silentRefresh()
                    loadListening()
                }
        }
    }
    
    private suspend fun syncActiveDate() {
        val today = LocalDate.now().toString()
        if (activeDateFlow.value != today) {
            activeDateFlow.value = today
        }
        challengeRepository.generateDailyChallengesIfNeeded()
    }

    /** Refresh gamification without showing the full loading indicator. */
    private suspend fun silentRefresh() {
        try {
            syncActiveDate()
            challengeRepository.refreshChallengeProgress()
            gamificationRepository.fullRefresh()
        } catch (_: Exception) {
            // Silent — don't show errors for background refreshes
        }
    }
    
    /** Pull-to-refresh handler. */
    suspend fun refresh() {
        val startTime = System.currentTimeMillis()
        _uiState.update { it.copy(isRefreshing = true, error = null) }
        try {
            syncActiveDate()
            challengeRepository.refreshChallengeProgress()
            gamificationRepository.fullRefresh()
            loadListening()
        } catch (e: Exception) {
            _uiState.update { it.copy(error = e.message ?: "Couldn't refresh profile data.") }
        } finally {
            // Keep spinner visible for at least 600ms to prevent flicker
            val elapsed = System.currentTimeMillis() - startTime
            if (elapsed < 600) delay(600 - elapsed)
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }
    
    private fun refreshGamification() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                syncActiveDate()
                challengeRepository.refreshChallengeProgress()
                gamificationRepository.fullRefresh()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "Couldn't load profile data.",
                    )
                }
            }
        }
    }

    fun retry() {
        viewModelScope.launch { refresh() }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
    
    fun onCategorySelected(category: String?) {
        _uiState.update { state ->
            val filteredBadges = ProfileUiState.filterBadges(state.allBadges, category, state.badgeStatusFilter)
            state.copy(selectedCategory = category, filteredBadges = filteredBadges)
        }
    }

    fun onBadgeStatusFilterSelected(filter: BadgeStatusFilter) {
        _uiState.update { state ->
            val filteredBadges = ProfileUiState.filterBadges(state.allBadges, state.selectedCategory, filter)
            state.copy(badgeStatusFilter = filter, filteredBadges = filteredBadges)
        }
    }

    fun updateUserName(name: String) {
        viewModelScope.launch {
            runCatching { profileIdentityManager.updateUserName(name) }
                .onFailure { e ->
                    _uiState.update { it.copy(error = e.message ?: "Couldn't update display name.") }
                }
        }
    }

    fun updateProfileImage(uri: Uri) {
        viewModelScope.launch {
            runCatching { profileIdentityManager.updateProfileImage(uri) }
                .onFailure { e ->
                    _uiState.update { it.copy(error = e.message ?: "Couldn't update profile photo.") }
                }
        }
    }

    fun removeProfileImage() {
        viewModelScope.launch {
            runCatching { profileIdentityManager.clearProfileImage() }
                .onFailure { e ->
                    _uiState.update { it.copy(error = e.message ?: "Couldn't remove profile photo.") }
                }
        }
    }
    
    fun dismissLevelUpCelebration() {
        _uiState.update { it.copy(showLevelUpCelebration = false) }
    }
    
    fun acknowledgeBadges(badgeIds: List<String>) {
        if (badgeIds.isEmpty()) return
        tracker.track(FeatureFirstUsed(TempoFeature.GAMIFICATION_PROFILE))
        viewModelScope.launch {
            gamificationRepository.markBadgesAsAcknowledged(badgeIds)
        }
    }

    // Challenge inspection & quick-tagging

    fun openChallengeDetail(challenge: DailyChallenge) {
        inspectJob?.cancel()
        quickTagSearchJob?.cancel()
        _uiState.update {
            it.copy(
                selectedChallenge = challenge,
                challengeInspection = null,
                isLoadingChallengeInspection = true,
                showQuickTagView = false,
                quickTagQuery = "",
                quickTagSearchResults = emptyList(),
                isSearchingQuickTag = false,
            )
        }
        inspectJob = viewModelScope.launch {
            try {
                val inspection = challengeRepository.inspectChallenge(challenge)
                _uiState.update {
                    it.copy(
                        challengeInspection = inspection,
                        isLoadingChallengeInspection = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingChallengeInspection = false) }
            }
        }
    }

    fun dismissChallengeDetail() {
        inspectJob?.cancel()
        quickTagSearchJob?.cancel()
        _uiState.update {
            it.copy(
                selectedChallenge = null,
                challengeInspection = null,
                isLoadingChallengeInspection = false,
                showQuickTagView = false,
                quickTagQuery = "",
                quickTagSearchResults = emptyList(),
                isSearchingQuickTag = false,
                updatingTagTrackIds = emptySet(),
            )
        }
    }

    fun toggleQuickTagView(show: Boolean) {
        quickTagSearchJob?.cancel()
        _uiState.update {
            it.copy(
                showQuickTagView = show,
                quickTagQuery = if (show) it.quickTagQuery else "",
                quickTagSearchResults = if (show) it.quickTagSearchResults else emptyList(),
                isSearchingQuickTag = false,
            )
        }
    }

    fun onQuickTagQueryChange(query: String) {
        _uiState.update { it.copy(quickTagQuery = query) }
        quickTagSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(quickTagSearchResults = emptyList(), isSearchingQuickTag = false) }
            return
        }
        val targetGenre = _uiState.value.challengeInspection?.targetGenre
        quickTagSearchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingQuickTag = true) }
            delay(180)
            try {
                val results = challengeRepository.searchTracksForTagging(trimmed, targetGenre)
                _uiState.update {
                    it.copy(
                        quickTagSearchResults = results,
                        isSearchingQuickTag = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isSearchingQuickTag = false) }
            }
        }
    }

    fun toggleTrackGenreForChallenge(
        trackId: Long,
        genre: String,
        currentlyHasGenre: Boolean,
    ) {
        if (trackId in _uiState.value.updatingTagTrackIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(updatingTagTrackIds = it.updatingTagTrackIds + trackId) }
            try {
                challengeRepository.toggleGenreTagForTrack(
                    trackId = trackId,
                    genre = genre,
                    add = !currentlyHasGenre,
                )
                reloadSelectedChallengeInspection()
                val query = _uiState.value.quickTagQuery.trim()
                if (query.isNotEmpty()) {
                    val refreshedSearch = challengeRepository.searchTracksForTagging(query, genre)
                    _uiState.update { it.copy(quickTagSearchResults = refreshedSearch) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep UI responsive; toggle remains retryable.
            } finally {
                _uiState.update { it.copy(updatingTagTrackIds = it.updatingTagTrackIds - trackId) }
            }
        }
    }

    private fun reloadSelectedChallengeInspection() {
        val current = _uiState.value.selectedChallenge ?: return
        inspectJob?.cancel()
        inspectJob = viewModelScope.launch {
            try {
                val inspection = challengeRepository.inspectChallenge(current)
                _uiState.update {
                    it.copy(
                        challengeInspection = inspection,
                        isLoadingChallengeInspection = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort refresh.
            }
        }
    }
}

enum class BadgeStatusFilter(val label: String) {
    ALL("All"),
    EARNED("Earned"),
    IN_PROGRESS("In Progress"),
}

@Immutable
data class ProfileUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val userLevel: UserLevel = UserLevel(),
    val userTitle: String = "Newcomer",
    val userName: String = "User",
    val profileImagePath: String? = null,
    val allBadges: List<Badge> = emptyList(),
    val challenges: List<DailyChallenge> = emptyList(),
    val selectedCategory: String? = null,
    val showLevelUpCelebration: Boolean = false,
    val unacknowledgedBadges: List<Badge> = emptyList(),
    val challengeXpTotal: Int = 0,
    val streakDurationMinutes: Long = Long.MAX_VALUE,
    val streakTimeRemaining: String = "",
    val filteredBadges: List<Badge> = emptyList(),
    val earnedCount: Int = 0,
    val totalCount: Int = 0,
    val categories: List<String> = emptyList(),
    val streakAtRisk: Boolean = computeStreakAtRisk(userLevel),
    val almostUnlockedBadges: List<Badge> = computeAlmostUnlockedBadges(allBadges),
    val totalStars: Int = computeTotalStars(allBadges),
    val maxPossibleStars: Int = computeMaxPossibleStars(allBadges),
    val badgeStatusFilter: BadgeStatusFilter = BadgeStatusFilter.ALL,
    val streakZoneId: String = java.time.ZoneId.systemDefault().id,
    val monthActiveDays: Set<LocalDate> = emptySet(),
    val allTimeListeningMs: Long? = null,
    val allTimeArtists: Int? = null,
    val allTimeTracks: Int? = null,
    val listeningSince: Long? = null,
    val gamificationEnabled: Boolean = true,
    // Challenge inspection & quick-tagging
    val selectedChallenge: DailyChallenge? = null,
    val challengeInspection: ChallengeInspection? = null,
    val isLoadingChallengeInspection: Boolean = false,
    val showQuickTagView: Boolean = false,
    val quickTagQuery: String = "",
    val quickTagSearchResults: List<ChallengeTrackPreview> = emptyList(),
    val isSearchingQuickTag: Boolean = false,
    val updatingTagTrackIds: Set<Long> = emptySet(),
) {
    companion object {
        val CATEGORY_DISPLAY_ORDER = listOf(
            "MILESTONE",
            "STREAK",
            "TIME",
            "DISCOVERY",
            "ENGAGEMENT",
            "LEVEL",
        )

        fun sortCategories(categories: List<String>): List<String> {
            val rank = CATEGORY_DISPLAY_ORDER.withIndex().associate { (index, category) -> category to index }
            return categories.sortedWith(compareBy<String>({ rank[it] ?: Int.MAX_VALUE }, { it }))
        }

        fun filterBadges(
            allBadges: List<Badge>,
            selectedCategory: String?,
            statusFilter: BadgeStatusFilter = BadgeStatusFilter.ALL,
        ): List<Badge> {
            val categoryMatches = if (selectedCategory == null) {
                allBadges
            } else {
                allBadges.filter { it.category == selectedCategory }
            }
            return when (statusFilter) {
                BadgeStatusFilter.ALL -> categoryMatches
                BadgeStatusFilter.EARNED -> categoryMatches.filter { it.isEarned }
                BadgeStatusFilter.IN_PROGRESS ->
                    categoryMatches
                        .filter { !it.isMaxed }
                        .sortedByDescending { it.progressFraction }
            }
        }
        /**
         * [today] is the current date in the zone the streak is counted in -- see
         * [me.avinas.tempo.data.repository.GamificationRepository.getStreakAnchorZone].
         */
        fun computeStreakAtRisk(
            userLevel: UserLevel,
            today: String = java.time.LocalDate.now().toString(),
        ): Boolean {
            if (userLevel.currentStreak <= 0 || userLevel.lastStreakDate.isBlank()) return false
            val lastDate = runCatching { java.time.LocalDate.parse(userLevel.lastStreakDate) }.getOrNull()
                ?: return false
            val todayDate = runCatching { java.time.LocalDate.parse(today) }.getOrNull()
                ?: return false
            return lastDate == todayDate.minusDays(1)
        }

        fun formatStreakTimeRemaining(durationMinutes: Long): String = when {
            durationMinutes <= 0L -> "< 1m"
            durationMinutes < 60L -> "${durationMinutes}m"
            else -> "${durationMinutes / 60}h ${durationMinutes % 60}m"
        }

        fun computeAlmostUnlockedBadges(allBadges: List<Badge>): List<Badge> =
            allBadges.filter { !it.isMaxed && it.progressFraction >= 0.7f }

        fun computeTotalStars(allBadges: List<Badge>): Int =
            allBadges.filter { it.badgeId !in GamificationEngine.BEGINNER_BADGES }.sumOf { it.stars }

        fun computeMaxPossibleStars(allBadges: List<Badge>): Int =
            allBadges.filter { it.badgeId !in GamificationEngine.BEGINNER_BADGES }.size * 5
    }
}
