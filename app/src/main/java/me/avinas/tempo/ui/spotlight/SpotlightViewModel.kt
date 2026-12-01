package me.avinas.tempo.ui.spotlight

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.PreferencesRepository
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import me.avinas.tempo.data.spotify.SpotifyHistoryReconstructionService
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.stats.TimeRange
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class SpotlightViewModel @Inject constructor(
    private val cardGenerator: InsightCardGenerator,
    private val statsRepository: StatsRepository,
    private val imageLoader: ImageLoader,
    private val preferencesRepository: PreferencesRepository,
    private val spotifyReconstructionService: SpotifyHistoryReconstructionService,
    private val lastFmImportService: LastFmImportService,
    private val tracker: AnalyticsTracker,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SpotlightUiState())
    val uiState: StateFlow<SpotlightUiState> = _uiState.asStateFlow()
    private var cardsJob: Job? = null
    private var storyJob: Job? = null
    private var lastLoadedRange: TimeRange? = null

    private val isSyncActive = combine(
        spotifyReconstructionService.isReconstructing,
        lastFmImportService.progress,
        preferencesRepository.preferences()
    ) { spotifyReconstructing, lastFmProgress, prefs ->
        val spotifyLinked = prefs?.spotifyLinked ?: false
        val spotifyImportCompleted = prefs?.lastSpotifyImportTimestamp != null
        val spotifyInitialImportPending = spotifyLinked && !spotifyImportCompleted
        
        val lastFmImportActive = lastFmProgress !is LastFmImportService.ImportProgress.Idle &&
                                 lastFmProgress !is LastFmImportService.ImportProgress.Completed &&
                                 lastFmProgress !is LastFmImportService.ImportProgress.Failed
                                 
        spotifyReconstructing || lastFmImportActive || spotifyInitialImportPending
    }.distinctUntilChanged()

    init {
        observeDataChanges()
        observeSyncStatus()
        observeStoryVisibilitySettings()
    }

    private fun observeStoryVisibilitySettings() {
        viewModelScope.launch {
            var initialized = false
            preferencesRepository.preferences()
                .map { (it?.hideStreaks ?: false) to (it?.isGamificationEnabled ?: true) }
                .distinctUntilChanged()
                .collect { (hideStreaks, gamificationEnabled) ->
                    _uiState.value = _uiState.value.copy(
                        hideStreaks = hideStreaks,
                        isGamificationEnabled = gamificationEnabled,
                    )
                    if (initialized &&
                        lastLoadedRange == _uiState.value.selectedTimeRange &&
                        cardsJob?.isActive != true &&
                        !_uiState.value.isStoryLocked
                    ) {
                        loadStory(_uiState.value.selectedTimeRange)
                    }
                    initialized = true
                }
        }
    }

    private fun observeSyncStatus() {
        viewModelScope.launch {
            var wasSyncActive = false
            isSyncActive.collect { active ->
                if (active) {
                    wasSyncActive = true
                    if (_uiState.value.cards.isEmpty()) {
                        _uiState.value = _uiState.value.copy(isLoading = true)
                    }
                } else if (wasSyncActive) {
                    wasSyncActive = false
                    val range = _uiState.value.selectedTimeRange
                    val hasCards = _uiState.value.cards.isNotEmpty()
                    loadCards(range, silent = hasCards)
                }
            }
        }
    }

    
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeDataChanges() {
        viewModelScope.launch {
            // flatMapLatest cancels the in-flight query when selectedTimeRange changes,
            // preventing stale results from an earlier filter overwriting the active one.
            _uiState
                .map { it.selectedTimeRange }
                .distinctUntilChanged()
                .flatMapLatest { range ->
                    statsRepository.observeListeningOverview(range)
                }
                // one emission per batch of writes is enough; conflate drops the ones that piled up
                // while the previous loadCards() was still running instead of queueing another.
                .conflate()
                .collect { _ ->
                    val range = _uiState.value.selectedTimeRange
                    // The Room Flow emits the current DB state immediately on collection (and whenever
                    // selectedTimeRange changes). Use silent mode only when refreshing visible cards
                    // for the same range so switching tabs shows the loading state cleanly.
                    val isSameRangeWithCards = lastLoadedRange == range && _uiState.value.cards.isNotEmpty()
                    lastLoadedRange = range
                    loadCards(range, silent = isSameRangeWithCards)
                }
        }
    }

    fun onTimeRangeSelected(timeRange: TimeRange) {
        if (timeRange == _uiState.value.selectedTimeRange) return
        _uiState.value = _uiState.value.copy(
            selectedTimeRange = timeRange,
            isLoading = true,
            storyPages = emptyList(),
            storyLoading = true,
            isStoryLocked = false,
            storyLockMessage = "",
        )
    }

    /**
     * Records a single spotlight feature usage event and, when gamification is enabled,
     * marks story milestones as seen when story playback actually starts.
     */
    fun trackStoryOpened(markMilestones: Boolean = true) {
        tracker.track(FeatureFirstUsed(TempoFeature.SPOTLIGHT))
        if (!markMilestones) return
        viewModelScope.launch {
            cardGenerator.markStoryMilestonesSeen()
        }
    }

    /**
     * Load cards first (fast path), then load story in background.
     * User sees cards immediately while story loads.
     *
     * @param silent When `true`, cards are re-fetched without flashing the loading
     *   state over already-visible content (e.g. reactive data-change refresh).
     *   When `false` (initial load, time-range switch), the loading indicator is shown.
     */
    private fun loadCards(timeRange: TimeRange, silent: Boolean = false) {
        cardsJob?.cancel()
        storyJob?.cancel()
        cardsJob = viewModelScope.launch {
            if (!silent) {
                _uiState.value = _uiState.value.copy(
                    isLoading = true,
                    storyLoading = true,
                    storyPages = emptyList(),
                    cards = emptyList(),
                )
            }
            try {
                val (isLocked, lockMessage) = evaluateStoryLock(timeRange)
                if (_uiState.value.selectedTimeRange != timeRange) return@launch
                _uiState.value = _uiState.value.copy(
                    isStoryLocked = isLocked,
                    storyLockMessage = lockMessage,
                    storyLoading = if (isLocked) false else _uiState.value.storyLoading,
                    storyPages = if (isLocked) emptyList() else _uiState.value.storyPages,
                )

                // Cards load first (parallelized)
                val generatedCards = cardGenerator.generateCards(timeRange)
                if (_uiState.value.selectedTimeRange != timeRange) return@launch
                val cards = stabilizeCardOrder(
                    existingCards = _uiState.value.cards,
                    freshCards = generatedCards,
                    preserveOrder = silent,
                )
                
                // Pre-warm image cache in background (non-blocking)
                prefetchCardImages(cards)
                
                // Background-enrich missing artist images so they're cached for next load
                val artistNamesForEnrichment = cards.mapNotNull { card ->
                    when (card) {
                        is SpotlightCardData.NewObsession -> if (card.artistImageUrl.isNullOrBlank()) card.artistName else null
                        is SpotlightCardData.EarlyAdopter -> if (card.artistImageUrl.isNullOrBlank()) card.artistName else null
                        is SpotlightCardData.ArtistLoyalty -> if (card.artistImageUrl.isNullOrBlank()) card.artistName else null
                        else -> null
                    }
                }.distinct()
                if (artistNamesForEnrichment.isNotEmpty()) {
                    viewModelScope.launch {
                        statsRepository.enrichMissingArtistImagesInBackground(artistNamesForEnrichment)
                    }
                }
                
                val syncActive = isSyncActive.first()
                _uiState.value = _uiState.value.copy(
                    cards = cards,
                    isLoading = syncActive && cards.isEmpty()
                )
                
                // Story loads in background only when unlocked - skip wasted DB work for locked periods
                if (isLocked) {
                    storyJob?.cancel()
                } else {
                    loadStory(timeRange)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_uiState.value.selectedTimeRange != timeRange) return@launch
                val syncActive = isSyncActive.first()
                _uiState.value = _uiState.value.copy(
                    isLoading = syncActive && _uiState.value.cards.isEmpty(),
                    storyLoading = false
                )
            }
        }
    }
    
    /**
     * Pre-warm the image cache by prefetching all card images in background.
     * This starts loading images before the UI renders, so they're often 
     * already cached when the cards are displayed.
     */
    private fun prefetchCardImages(cards: List<SpotlightCardData>) {
        viewModelScope.launch {
            // Extract all image URLs from cards
            val imageUrls = cards.mapNotNull { card ->
                when (card) {
                    is SpotlightCardData.ForgottenFavorite -> card.albumArtUrl
                    is SpotlightCardData.NewObsession -> card.artistImageUrl
                    is SpotlightCardData.EarlyAdopter -> card.artistImageUrl
                    is SpotlightCardData.ArtistLoyalty -> card.artistImageUrl
                    else -> null
                }
            }.distinct().filterNot { it.isBlank() }
            
            // Enqueue prefetch requests for each image
            imageUrls.forEach { url ->
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    // Use typical card display size to reduce memory and decode time
                    .size(300, 300)
                    .build()
                
                imageLoader.enqueue(request)
            }
        }
    }
    
    /**
     * Load story pages in background.
     * Called after cards display - story is usually ready before user taps "Your Wrapped".
     */
    private fun loadStory(timeRange: TimeRange) {
        storyJob?.cancel()
        if (_uiState.value.isStoryLocked || _uiState.value.selectedTimeRange != timeRange) return
        _uiState.value = _uiState.value.copy(storyLoading = true)
        storyJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(storyLoading = true, storyError = false)
            try {
                val prefs = preferencesRepository.preferences().first()
                val hideStreaks = prefs?.hideStreaks ?: _uiState.value.hideStreaks
                val gamificationEnabled = prefs?.isGamificationEnabled ?: _uiState.value.isGamificationEnabled
                val storyPages = cardGenerator.generateStory(
                    timeRange = timeRange,
                    hideStreaks = hideStreaks,
                    isGamificationEnabled = gamificationEnabled,
                )
                if (_uiState.value.selectedTimeRange != timeRange || _uiState.value.isStoryLocked) return@launch
                _uiState.value = _uiState.value.copy(
                    storyPages = storyPages,
                    storyLoading = false,
                    storyError = storyPages.isEmpty(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_uiState.value.selectedTimeRange != timeRange) return@launch
                _uiState.value = _uiState.value.copy(
                    storyLoading = false,
                    storyError = true,
                )
            }
        }
    }

    fun retryStory() {
        val state = _uiState.value
        if (!state.isStoryLocked) {
            loadStory(state.selectedTimeRange)
        }
    }

    private suspend fun evaluateStoryLock(timeRange: TimeRange): Pair<Boolean, String> {
        val now = java.time.LocalDate.now()
        val locale = Locale.getDefault()

        return when (timeRange) {
            TimeRange.THIS_MONTH -> {
                if (!SpotlightPeriodFormatter.isStoryUnlocked(timeRange, now)) {
                    val lastDay = now.lengthOfMonth()
                    val monthName = now.format(DateTimeFormatter.ofPattern("MMMM", locale))
                    val shortMonth = now.format(DateTimeFormatter.ofPattern("MMM", locale))
                    true to context.getString(R.string.spotlight_lock_monthly, monthName, shortMonth, lastDay)
                } else {
                    false to ""
                }
            }
            TimeRange.THIS_YEAR -> {
                if (!SpotlightPeriodFormatter.isStoryUnlocked(timeRange, now)) {
                    true to context.getString(R.string.spotlight_lock_yearly, now.year)
                } else {
                    false to ""
                }
            }
            TimeRange.ALL_TIME -> {
                // Lock if data is less than 6 months old
                val earliestTimestamp = statsRepository.getEarliestDataTimestamp()
                if (earliestTimestamp != null) {
                    val earliestDate = java.time.Instant.ofEpochMilli(earliestTimestamp)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalDate()

                    val sixMonthsAgo = now.minusMonths(6)

                    if (earliestDate.isAfter(sixMonthsAgo)) {
                        val unlockDate = earliestDate.plusMonths(6)
                        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
                        true to context.getString(
                            R.string.spotlight_lock_all_time_unlocks,
                            unlockDate.format(formatter)
                        )
                    } else {
                        false to ""
                    }
                } else {
                    true to context.getString(R.string.spotlight_lock_all_time_empty)
                }
            }
            TimeRange.THIS_WEEK -> {
                if (!SpotlightPeriodFormatter.isStoryUnlocked(timeRange, now)) {
                    true to context.getString(R.string.spotlight_lock_weekly)
                } else {
                    false to ""
                }
            }
            else -> false to ""
        }
    }
}

@Immutable
data class SpotlightUiState(
    val cards: List<SpotlightCardData> = emptyList(),
    val storyPages: List<SpotlightStoryPage> = emptyList(),
    val isLoading: Boolean = true,
    val storyLoading: Boolean = true,
    val selectedTimeRange: TimeRange = TimeRange.THIS_MONTH,
    val isStoryLocked: Boolean = false,
    val storyLockMessage: String = "",
    val hideStreaks: Boolean = false,
    val isGamificationEnabled: Boolean = true,
    val storyError: Boolean = false,
)

/**
 * Keeps card positions stable during silent background refreshes on the same time range:
 * existing cards stay in their current order with freshly computed values, dropped cards
 * are removed, and newly unlocked cards are appended at the end. On initial loads and
 * time-range switches (`preserveOrder = false`), [freshCards]'s new shuffle is used as-is.
 */
internal fun stabilizeCardOrder(
    existingCards: List<SpotlightCardData>,
    freshCards: List<SpotlightCardData>,
    preserveOrder: Boolean,
): List<SpotlightCardData> {
    if (!preserveOrder || existingCards.isEmpty()) return freshCards
    val freshById = freshCards.associateBy { it.id }
    val orderedExisting = existingCards.mapNotNull { freshById[it.id] }
    val existingIds = existingCards.mapTo(HashSet(existingCards.size)) { it.id }
    val newlyQualified = freshCards.filter { it.id !in existingIds }
    return orderedExisting + newlyQualified
}
