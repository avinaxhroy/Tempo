package me.avinas.tempo.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.local.entities.UserLevel
import me.avinas.tempo.data.profile.ProfileIdentityManager
import me.avinas.tempo.data.repository.ChallengeRepository
import me.avinas.tempo.data.repository.GamificationRepository
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.stats.GamificationEngine

import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val tracker: AnalyticsTracker
) : ViewModel() {
    
    
    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val activeDateFlow = MutableStateFlow(LocalDate.now().toString())
    
    init {
        observeData()
        refreshGamification()
        observeRefreshEvents()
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
                        challengeXpTotal = challengeXpTotal
                    )
                }
            }
        }
        
        viewModelScope.launch {
            gamificationRepository.observeAllBadges().collect { badges ->
                _uiState.update { state ->
                    val filteredBadges = if (state.selectedCategory == null) badges
                        else badges.filter { it.category == state.selectedCategory }
                    state.copy(
                        allBadges = badges,
                        filteredBadges = filteredBadges,
                        earnedCount = badges.count { it.isEarned },
                        totalCount = badges.size,
                        categories = badges.map { it.category }.distinct().sorted(),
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
                    _uiState.update {
                        it.copy(
                            challenges = challenges,
                            challengeXpTotal = challenges.sumOf { challenge -> challenge.xpReward },
                        )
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
        _uiState.update { it.copy(isRefreshing = true) }
        try {
            syncActiveDate()
            challengeRepository.refreshChallengeProgress()
            gamificationRepository.fullRefresh()
        } catch (e: Exception) {
            _uiState.update { it.copy(error = e.message) }
        } finally {
            // Keep spinner visible for at least 600ms to prevent flicker
            val elapsed = System.currentTimeMillis() - startTime
            if (elapsed < 600) delay(600 - elapsed)
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }
    
    private fun refreshGamification() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                syncActiveDate()
                challengeRepository.refreshChallengeProgress()
                gamificationRepository.fullRefresh()
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }
    
    fun onCategorySelected(category: String?) {
        _uiState.update { state ->
            val filteredBadges = if (category == null) state.allBadges
                else state.allBadges.filter { it.category == category }
            state.copy(selectedCategory = category, filteredBadges = filteredBadges)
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
    val maxPossibleStars: Int = computeMaxPossibleStars(allBadges)
) {
    companion object {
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
