package me.avinas.tempo.ui.details

import me.avinas.tempo.data.local.dao.isLocalBackupArtwork

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.enrichment.CoverArtCandidate
import me.avinas.tempo.data.enrichment.CoverArtLookupStatus
import me.avinas.tempo.data.enrichment.CoverArtPickerService
import me.avinas.tempo.data.enrichment.CoverArtProvider
import me.avinas.tempo.data.enrichment.UserCoverArtStore
import me.avinas.tempo.data.enrichment.isUserCoverArtUrl
import me.avinas.tempo.data.enrichment.DeezerEnrichmentService
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.TrackArtistDao
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.GenreSource
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.TrackArtist
import me.avinas.tempo.data.repository.ChallengeRepository
import me.avinas.tempo.data.repository.EditableArtistCredit
import me.avinas.tempo.data.repository.EnrichedMetadataRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackAliasRepository
import me.avinas.tempo.data.repository.TrackCreditRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.data.stats.TagBasedMoodAnalyzer
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.repository.TrackAudioFeatures
import me.avinas.tempo.data.stats.TrackDetails
import me.avinas.tempo.data.stats.TrackEngagement
import me.avinas.tempo.worker.EnrichmentWorker
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import me.avinas.tempo.utils.ArtistParser

/**
 * ViewModel for Song Details screen.
 *
 * Data Flow Pattern: Enrichment → Database → UI
 * - Normal screen rendering reads cached metadata from the database
 * - Remote artwork lookup runs only after the user explicitly opens the cover picker
 * - Track metadata is fetched from database cache
 * - Mood/genre derived from MusicBrainz tags & Spotify audio features
 * - Engagement metrics computed from listening behavior
 * - Audio preview handled locally via Media3 ExoPlayer
 */
@HiltViewModel
class SongDetailsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val statsRepository: StatsRepository,
    private val enrichedMetadataRepository: EnrichedMetadataRepository,
    private val trackRepository: TrackRepository,
    private val trackAliasRepository: TrackAliasRepository,
    private val trackCreditRepository: TrackCreditRepository,
    private val challengeRepository: ChallengeRepository,
    private val listeningEventDao: ListeningEventDao,
    private val trackArtistDao: TrackArtistDao,
    private val coverArtPickerService: CoverArtPickerService,
    private val userCoverArtStore: UserCoverArtStore,
    private val tracker: AnalyticsTracker,
    private val deezerEnrichmentService: DeezerEnrichmentService,
    private val enrichedMetadataDao: EnrichedMetadataDao,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val trackId: Long = checkNotNull(savedStateHandle["trackId"])

    private val _uiState = MutableStateFlow(SongDetailsUiState())
    val uiState: StateFlow<SongDetailsUiState> = _uiState.asStateFlow()

    // ExoPlayer for 30-second audio preview
    private var exoPlayer: ExoPlayer? = null
    private var previewProgressJob: Job? = null
    private var coverLookupJob: Job? = null
    private var artistSearchJob: Job? = null

    private val _isPlayingPreview = MutableStateFlow(false)
    val isPlayingPreview: StateFlow<Boolean> = _isPlayingPreview.asStateFlow()

    private val _previewProgress = MutableStateFlow(0f)
    val previewProgress: StateFlow<Float> = _previewProgress.asStateFlow()

    private val _previewPositionMs = MutableStateFlow(0L)
    val previewPositionMs: StateFlow<Long> = _previewPositionMs.asStateFlow()

    // Guards on-demand enrichment so it fires once per screen entry, not on every reload
    private var hasTriggeredOnDemandEnrichment = false
    private var trackDetailsLoadGeneration = 0L

    init {
        loadTrackDetails()
        // Auto-refresh when enrichment completes so newly fetched album art/metadata appears
        viewModelScope.launch {
            statsRepository.observeMetadataUpdates().collect {
                if (_uiState.value.trackDetails?.track?.albumArtUrl.isNullOrBlank() ||
                    _uiState.value.audioFeatures == null
                ) {
                    loadTrackDetails(quiet = true)
                }
            }
        }
    }

    /**
     * Load track details from database cache.
     */
    private fun loadTrackDetails(quiet: Boolean = false, rollbackRange: TimeRange? = null) {
        val currentGeneration = ++trackDetailsLoadGeneration
        val range = _uiState.value.selectedTimeRange
        val (rangeStart, rangeEnd) =
            if (range == TimeRange.ALL_TIME) 0L to Long.MAX_VALUE
            else range.getStartTimestamp() to range.getEndTimestamp()
        viewModelScope.launch {
            if (!quiet) _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                // Fetch stats and metadata queries concurrently.
                lateinit var details: TrackDetails
                lateinit var history: List<DailyListening>
                var enrichedMetadata: EnrichedMetadata? = null
                var audioFeatures: TrackAudioFeatures? = null
                var engagement: TrackEngagement? = null
                lateinit var events: List<ListeningEvent>
                lateinit var linkedArtists: List<Artist>
                lateinit var artistRelationships: List<TrackArtist>
                coroutineScope {
                    val detailsDeferred = async { statsRepository.getTrackDetails(trackId, range) }
                    val historyDeferred = async { statsRepository.getTrackListeningHistory(trackId, range) }
                    val enrichedDeferred = async { enrichedMetadataRepository.forTrackSync(trackId) }
                    val featuresDeferred = async { statsRepository.getTrackAudioFeatures(trackId) }
                    val engagementDeferred = async { statsRepository.getTrackEngagement(trackId, range) }
                    val eventsDeferred = async { listeningEventDao.getEventsForTrack(trackId) }
                    val artistsDeferred = async { trackArtistDao.getArtistsForTrack(trackId) }
                    val artistRelsDeferred = async { trackArtistDao.getRelationshipsForTrack(trackId) }
                    details = detailsDeferred.await()
                    history = historyDeferred.await()
                    enrichedMetadata = enrichedDeferred.await()
                    audioFeatures = featuresDeferred.await()
                    engagement = engagementDeferred.await()
                    events = eventsDeferred.await().filter { it.timestamp in rangeStart..rangeEnd }
                    linkedArtists = artistsDeferred.await()
                    artistRelationships = artistRelsDeferred.await()
                }
                val resolvedArtists = resolveTrackArtistCredits(
                    rawArtist = details.track.artist,
                    primaryArtistId = details.track.primaryArtistId,
                    linkedArtists = linkedArtists,
                    relationships = artistRelationships,
                )

                // Derive mood from MusicBrainz tags if available
                val moodSummary = if (enrichedMetadata != null) {
                    val tags = enrichedMetadata.tags
                    val genres = enrichedMetadata.genres
                    if (tags.isNotEmpty() || genres.isNotEmpty()) {
                        TagBasedMoodAnalyzer.getMoodSummary(tags, genres)
                    } else null
                } else null

                // Reported only when a mood was actually derived, and not on the quiet reload that
                // fires when metadata arrives late, so a user reading this track is counted once.
                if (!quiet && moodSummary != null) {
                    tracker.track(FeatureFirstUsed(TempoFeature.MOOD_ANALYSIS))
                }

                // Compute peak binge day
                val peakBinge = history.maxByOrNull { it.playCount }?.let {
                    if (it.playCount > 0) Pair(it.date, it.playCount) else null
                }

                // Compute peak listening hour across all recorded events
                var habitualHour: String? = null
                var habitualHourOfDay: Int? = null
                if (events.isNotEmpty()) {
                    val hourHistogram = IntArray(24)
                    for (event in events) {
                        val hour = try {
                            Instant.ofEpochMilli(event.timestamp)
                                .atZone(ZoneId.systemDefault())
                                .hour
                        } catch (_: Exception) {
                            12
                        }
                        hourHistogram[hour.coerceIn(0, 23)]++
                    }
                    val peakHour = hourHistogram.indices.maxByOrNull { hourHistogram[it] }
                    if (peakHour != null && hourHistogram[peakHour] > 0) {
                        habitualHourOfDay = peakHour
                        val h12 = when {
                            peakHour == 0 -> 12
                            peakHour > 12 -> peakHour - 12
                            else -> peakHour
                        }
                        val amPm = if (peakHour < 12) "AM" else "PM"
                        habitualHour = "$h12 $amPm"
                    }
                }

                // Audio preview URL
                // A preview found while the song was credited to a placeholder ("Release") was
                // matched on the title alone and is often a different song, so don't offer it.
                val previewUrl = (enrichedMetadata?.previewUrl ?: enrichedMetadata?.spotifyPreviewUrl)
                    ?.takeUnless { ArtistParser.isPlaceholderArtistName(details.track.artist) }

                // Streaming URLs
                val spotifyTrackUrl = details.spotifyUrl 
                    ?: enrichedMetadata?.spotifyTrackUrl 
                    ?: enrichedMetadata?.spotifyId?.let { "https://open.spotify.com/track/$it" }
                val appleMusicUrl = details.appleMusicUrl ?: enrichedMetadata?.appleMusicUrl

                val combinedTags = buildList {
                    val seen = HashSet<String>()
                    for (item in (enrichedMetadata?.genres.orEmpty() + enrichedMetadata?.tags.orEmpty())) {
                        val trimmed = item.trim()
                        if (trimmed.isNotEmpty() && seen.add(trimmed.lowercase())) {
                            add(trimmed)
                        }
                    }
                }

                if (currentGeneration != trackDetailsLoadGeneration) return@launch

                _uiState.update { 
                    it.copy(
                        isLoading = false,
                        isRangeLoading = false,
                        trackDetails = details,
                        artists = resolvedArtists,
                        trackGenresAndTags = combinedTags,
                        isManualGenres = enrichedMetadata?.genreSource == GenreSource.USER_SELECTED,
                        listeningHistory = history,
                        moodSummary = moodSummary,
                        audioFeatures = audioFeatures,
                        engagement = engagement,
                        genre = enrichedMetadata?.genres?.firstOrNull() 
                            ?: enrichedMetadata?.tags?.firstOrNull(),
                        releaseDate = enrichedMetadata?.releaseDateFull ?: enrichedMetadata?.releaseDate,
                        releaseYear = enrichedMetadata?.releaseYear,
                        recordLabel = enrichedMetadata?.recordLabel,
                        previewUrl = previewUrl,
                        youtubeMusicUrl = details.track.youtubeId?.takeIf { id -> id.isNotBlank() }
                            ?.let { id -> "https://music.youtube.com/watch?v=$id" },
                        spotifyTrackUrl = spotifyTrackUrl,
                        appleMusicUrl = appleMusicUrl,
                        peakBingeDay = peakBinge,
                        habitualHour = habitualHour,
                        habitualHourOfDay = habitualHourOfDay,
                        isManualCover = enrichedMetadata?.albumArtSource == AlbumArtSource.USER_SELECTED
                    ) 
                }

                // On-demand enrichment trigger
                if (!hasTriggeredOnDemandEnrichment
                    && (details.track.albumArtUrl.isNullOrBlank() || enrichedMetadata?.enrichmentStatus == EnrichmentStatus.PENDING)
                    && enrichedMetadata?.enrichmentStatus != EnrichmentStatus.ENRICHED) {
                    hasTriggeredOnDemandEnrichment = true
                    enrichedMetadataRepository.markForReEnrichment(trackId)
                    EnrichmentWorker.enqueueImmediate(context, trackId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (currentGeneration != trackDetailsLoadGeneration) return@launch
                _uiState.update { state ->
                    if (quiet && rollbackRange != null && state.trackDetails != null) {
                        state.copy(
                            selectedTimeRange = rollbackRange,
                            isRangeLoading = false,
                            snackbarMessage = context.getString(R.string.details_error_range_load),
                        )
                    } else {
                        state.copy(
                            isLoading = false,
                            isRangeLoading = false,
                            error = context.getString(R.string.details_error_load_song),
                        )
                    }
                }
            }
        }
    }

    fun refresh() {
        loadTrackDetails()
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    /**
     * Switch the time filter. Reloads quietly so the page, its scroll position and
     * the filter bar stay put; the newest request wins via the load generation.
     */
    fun onTimeRangeSelected(range: TimeRange) {
        val previousRange = _uiState.value.selectedTimeRange
        if (previousRange == range) return
        _uiState.update { it.copy(selectedTimeRange = range, isRangeLoading = true) }
        loadTrackDetails(quiet = true, rollbackRange = previousRange)
    }

    fun setSelectedCoverProvider(provider: CoverArtProvider?) {
        _uiState.update { it.copy(selectedCoverProvider = provider) }
    }

    fun showCoverPicker() {
        if (_uiState.value.showCoverPicker) return
        _uiState.update {
            it.copy(
                showCoverPicker = true,
                isLoadingCoverCandidates = true,
                isSavingCover = false,
                isResettingCover = false,
                selectedCoverProvider = null,
                coverPickerError = null,
                coverCandidates = emptyList(),
                coverProviderStatuses = CoverArtPickerService.REMOTE_PROVIDERS
                    .associateWith { CoverArtLookupStatus.LOADING },
            )
        }
        loadCoverCandidates()
    }

    fun dismissCoverPicker() {
        if (_uiState.value.isSavingCover || _uiState.value.isResettingCover) return
        coverLookupJob?.cancel()
        coverLookupJob = null
        _uiState.update {
            it.copy(
                showCoverPicker = false,
                isLoadingCoverCandidates = false,
                isSavingCover = false,
                isResettingCover = false,
                selectedCoverProvider = null,
                coverPickerError = null,
            )
        }
    }

    fun retryCoverCandidates(providerToRetry: CoverArtProvider? = null) {
        if (_uiState.value.showCoverPicker) loadCoverCandidates(providerToRetry)
    }

    private fun loadCoverCandidates(providerToRetry: CoverArtProvider? = null) {
        val track = _uiState.value.trackDetails?.track ?: return
        coverLookupJob?.cancel()
        coverLookupJob = viewModelScope.launch {
            val providersToSearch = if (providerToRetry != null) {
                listOf(providerToRetry)
            } else {
                val currentStatuses = _uiState.value.coverProviderStatuses
                val failedProviders = CoverArtPickerService.REMOTE_PROVIDERS.filter {
                    currentStatuses[it] == CoverArtLookupStatus.ERROR
                }
                if (failedProviders.isNotEmpty()) failedProviders else CoverArtPickerService.REMOTE_PROVIDERS
            }

            _uiState.update { state ->
                val newStatuses = state.coverProviderStatuses.toMutableMap()
                providersToSearch.forEach { newStatuses[it] = CoverArtLookupStatus.LOADING }
                state.copy(
                    isLoadingCoverCandidates = true,
                    coverPickerError = null,
                    selectedCoverProvider = if (state.selectedCoverProvider in providersToSearch) null else state.selectedCoverProvider,
                    coverCandidates = state.coverCandidates.filterNot { it.provider in providersToSearch },
                    coverProviderStatuses = newStatuses,
                )
            }

            try {
                val metadata = enrichedMetadataRepository.forTrackSync(trackId)
                _uiState.update { state ->
                    if (state.coverCandidates.none { it.provider == CoverArtProvider.CURRENT }) {
                        val current = coverArtPickerService.currentCandidate(track, metadata)
                        if (current != null) {
                            state.copy(coverCandidates = listOf(current) + state.coverCandidates)
                        } else state
                    } else state
                }
                coroutineScope {
                    providersToSearch.forEach { provider ->
                        launch {
                            val result = coverArtPickerService.searchProvider(provider, track, metadata)
                            _uiState.update { state ->
                                val candidates = result.candidate?.let { candidate ->
                                    (state.coverCandidates.filterNot { it.provider == provider } + candidate)
                                        .sortedBy { item ->
                                            when (item.provider) {
                                                CoverArtProvider.CURRENT -> -1
                                                else -> CoverArtPickerService.REMOTE_PROVIDERS.indexOf(item.provider)
                                            }
                                        }
                                } ?: state.coverCandidates.filterNot { it.provider == provider }

                                val statuses = state.coverProviderStatuses + (provider to result.status)
                                state.copy(
                                    coverCandidates = candidates,
                                    coverProviderStatuses = statuses,
                                    isLoadingCoverCandidates =
                                        statuses.values.any { it == CoverArtLookupStatus.LOADING },
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        isLoadingCoverCandidates = false,
                        coverPickerError = e.message ?: context.getString(R.string.details_cover_load_error),
                        coverProviderStatuses = state.coverProviderStatuses.mapValues { (_, status) ->
                            if (status == CoverArtLookupStatus.LOADING) {
                                CoverArtLookupStatus.ERROR
                            } else {
                                status
                            }
                        },
                    )
                }
            }
        }
    }

    /**
     * Retire the exact local fallback after the remote artwork has loaded.
     *
     * The repository atomically promotes Track.albumArtUrl back to the current
     * canonical remote URL before deleting the local file. Delayed local writers
     * are guarded from persisting a file:// path that no longer exists.
     */
    fun consumeLocalArtworkBackup(localBackupArtUrl: String?) {
        val expectedLocalUrl =
            localBackupArtUrl?.takeIf(::isLocalBackupArtwork) ?: return

        viewModelScope.launch {
            try {
                val canonicalRemote =
                    trackRepository.consumeLocalAlbumArtBackup(
                        trackId = trackId,
                        expectedLocalUrl = expectedLocalUrl,
                    )
                if (canonicalRemote != null) {
                    statsRepository.invalidateCache()
                    _uiState.update { state ->
                        val details = state.trackDetails
                        if (details?.localBackupArtUrl == expectedLocalUrl) {
                            state.copy(
                                trackDetails =
                                    details.copy(
                                        track = details.track.copy(albumArtUrl = canonicalRemote),
                                        localBackupArtUrl = null,
                                    ),
                            )
                        } else {
                            state
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cleanup is best-effort; artwork display has already succeeded.
            }
        }
    }

    private suspend fun discardObsoleteLocalArtworkBackup(localBackupArtUrl: String?) {
        val expectedLocalUrl =
            localBackupArtUrl?.takeIf(::isLocalBackupArtwork) ?: return

        try {
            trackRepository.discardLocalAlbumArtBackup(expectedLocalUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort storage cleanup. Artwork persistence already succeeded.
        }
    }

    fun selectCover(candidate: CoverArtCandidate) {
        if (_uiState.value.trackDetails == null) return
        if (_uiState.value.isSavingCover || _uiState.value.isResettingCover) return

        coverLookupJob?.cancel()
        coverLookupJob = null
        trackDetailsLoadGeneration++
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingCover = true, coverPickerError = null) }
            try {
                val selectedUrl = me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
                    .fixHttpUrl(
                        candidate.albumArtUrlLarge
                            ?.takeIf { it.isNotBlank() }
                            ?: candidate.albumArtUrl
                    )
                    ?: candidate.albumArtUrl
                val selectedSmallUrl = me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
                    .fixHttpUrl(candidate.albumArtUrlSmall ?: selectedUrl)
                    ?: selectedUrl
                val selectedLargeUrl = me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
                    .fixHttpUrl(candidate.albumArtUrlLarge ?: selectedUrl)
                    ?: selectedUrl
                val obsoleteLocalBackup = _uiState.value.trackDetails?.localBackupArtUrl
                enrichedMetadataRepository.setUserSelectedArtwork(
                    trackId = trackId,
                    albumArtUrl = selectedUrl,
                    albumArtUrlSmall = selectedSmallUrl,
                    albumArtUrlLarge = selectedLargeUrl,
                )
                discardObsoleteLocalArtworkBackup(obsoleteLocalBackup)

                statsRepository.invalidateCache()
                statsRepository.notifyMetadataUpdate()
                _uiState.update { state ->
                    state.copy(
                        trackDetails = state.trackDetails?.copy(
                            track = state.trackDetails.track.copy(albumArtUrl = selectedUrl),
                            localBackupArtUrl = null,
                        ),
                        isManualCover = true,
                        showCoverPicker = false,
                        isLoadingCoverCandidates = false,
                        isSavingCover = false,
                        isResettingCover = false,
                        selectedCoverProvider = null,
                        coverPickerError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingCoverCandidates = false,
                        isSavingCover = false,
                        isResettingCover = false,
                        coverPickerError = e.message ?: context.getString(R.string.details_cover_save_error),
                        coverProviderStatuses = it.coverProviderStatuses.mapValues { (_, status) ->
                            if (status == CoverArtLookupStatus.LOADING) {
                                CoverArtLookupStatus.ERROR
                            } else {
                                status
                            }
                        },
                    )
                }
            }
        }
    }

    /**
     * Save a cover the user picked from their own gallery.
     *
     * The image is copied into Tempo's managed artwork directory and locked with
     * [AlbumArtSource.USER_SELECTED], so no automatic provider can replace it.
     * This path performs no network work.
     */
    fun selectCoverFromGallery(source: Uri) {
        val details = _uiState.value.trackDetails ?: return
        if (_uiState.value.isSavingCover || _uiState.value.isResettingCover) return

        coverLookupJob?.cancel()
        coverLookupJob = null
        trackDetailsLoadGeneration++
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingCover = true, coverPickerError = null) }
            try {
                val previousUrl = details.track.albumArtUrl
                val savedUrl = userCoverArtStore.saveGalleryCover(trackId, source)

                enrichedMetadataRepository.setUserSelectedArtwork(
                    trackId = trackId,
                    albumArtUrl = savedUrl,
                    albumArtUrlSmall = savedUrl,
                    albumArtUrlLarge = savedUrl,
                )
                discardObsoleteLocalArtworkBackup(details.localBackupArtUrl)
                if (previousUrl != savedUrl) discardGalleryCoverIfOurs(previousUrl)

                statsRepository.invalidateCache()
                statsRepository.notifyMetadataUpdate()
                _uiState.update { state ->
                    state.copy(
                        trackDetails = state.trackDetails?.copy(
                            track = state.trackDetails.track.copy(albumArtUrl = savedUrl),
                            localBackupArtUrl = null,
                        ),
                        isManualCover = true,
                        showCoverPicker = false,
                        isLoadingCoverCandidates = false,
                        isSavingCover = false,
                        isResettingCover = false,
                        selectedCoverProvider = null,
                        coverPickerError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The gallery path has one user-facing failure mode, so show the
                // localised string rather than the decoder's internal message.
                // UserCoverArtStore logs the underlying cause.
                _uiState.update {
                    it.copy(
                        isLoadingCoverCandidates = false,
                        isSavingCover = false,
                        coverPickerError = context.getString(R.string.details_cover_gallery_error),
                    )
                }
            }
        }
    }

    /**
     * Delete a gallery cover this track no longer uses, once the database stops
     * referencing it. The repository re-checks references, so a file still shared
     * by another row is kept, and refuses any path outside managed artwork.
     */
    private suspend fun discardGalleryCoverIfOurs(url: String?) {
        if (!isUserCoverArtUrl(url, trackId)) return
        try {
            trackRepository.discardLocalAlbumArtBackup(url!!)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort cleanup; the artwork change is already persisted.
        }
    }

    fun resetCoverToAutomatic() {
        if (_uiState.value.trackDetails == null) return
        if (_uiState.value.isSavingCover || _uiState.value.isResettingCover) return

        coverLookupJob?.cancel()
        coverLookupJob = null
        trackDetailsLoadGeneration++
        viewModelScope.launch {
            _uiState.update { it.copy(isResettingCover = true, coverPickerError = null) }
            try {
                val details = _uiState.value.trackDetails
                val obsoleteLocalBackup = details?.localBackupArtUrl
                val obsoleteGalleryCover = details?.track?.albumArtUrl
                    ?.takeIf { isUserCoverArtUrl(it, trackId) }
                enrichedMetadataRepository.resetArtworkToAutomatic(trackId)
                discardObsoleteLocalArtworkBackup(obsoleteLocalBackup)
                discardGalleryCoverIfOurs(obsoleteGalleryCover)
                statsRepository.invalidateCache()
                statsRepository.notifyMetadataUpdate()
                EnrichmentWorker.enqueueImmediate(
                    context = context,
                    trackId = trackId,
                    appendAfterExisting = true,
                )

                // Preserve the currently displayed image during transition to prevent blank screen flashing.
                // The post-reset enrichment worker will repopulate Track.albumArtUrl once ready.
                _uiState.update {
                    it.copy(
                        isManualCover = false,
                        showCoverPicker = false,
                        isLoadingCoverCandidates = false,
                        isSavingCover = false,
                        isResettingCover = false,
                        selectedCoverProvider = null,
                        coverPickerError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingCoverCandidates = false,
                        isSavingCover = false,
                        isResettingCover = false,
                        coverPickerError = e.message ?: context.getString(R.string.details_cover_restore_auto_error),
                        coverProviderStatuses = it.coverProviderStatuses.mapValues { (_, status) ->
                            if (status == CoverArtLookupStatus.LOADING) {
                                CoverArtLookupStatus.ERROR
                            } else {
                                status
                            }
                        },
                    )
                }
            }
        }
    }

    // Audio Preview Controls
    fun toggleAudioPreview() {
        val url = _uiState.value.previewUrl ?: return
        if (_isPlayingPreview.value) {
            pauseAudioPreview()
        } else {
            playAudioPreview(url)
        }
    }

    fun pauseAudioPreview() {
        _isPlayingPreview.value = false
        previewProgressJob?.cancel()
        exoPlayer?.pause()
    }

    private fun playAudioPreview(url: String) {
        if (exoPlayer == null) {
            exoPlayer = ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            _isPlayingPreview.value = false
                            _previewProgress.value = 0f
                            _previewPositionMs.value = 0L
                            previewProgressJob?.cancel()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        android.util.Log.w("SongDetailsViewModel", "Preview playback failed: ${error.errorCodeName}", error)
                        onPreviewFailed()
                    }
                })
            }
        }

        val player = exoPlayer ?: return
        val currentMedia = player.currentMediaItem?.localConfiguration?.uri?.toString()
        if (currentMedia != url) {
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
        }
        player.play()
        _isPlayingPreview.value = true

        previewProgressJob?.cancel()
        previewProgressJob = viewModelScope.launch {
            while (_isPlayingPreview.value) {
                val current = player.currentPosition
                val duration = player.duration.coerceAtLeast(30_000L)
                _previewPositionMs.value = current
                _previewProgress.value = if (duration > 0) (current.toFloat() / duration).coerceIn(0f, 1f) else 0f
                // 4Hz is enough for the timecode (second precision) — the UI
                // tweens the fill between samples, and skipping 20Hz state
                // churn keeps the whole screen from recomposing constantly.
                delay(250)
            }
        }
    }

    /** Set once a refresh was tried for the current page, so a dead preview can't loop. */
    private var previewRefreshAttempted = false

    /**
     * A stored preview stopped working. Deezer preview links are signed and expire, so look the
     * song up again once and retry with the fresh link. If that fails too, drop the preview
     * button and say so, instead of a play button that silently does nothing.
     */
    private fun onPreviewFailed() {
        stopAudioPreview()
        val details = _uiState.value.trackDetails ?: return
        if (previewRefreshAttempted) {
            markPreviewUnavailable()
            return
        }
        previewRefreshAttempted = true
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingPreview = true) }
            val track = details.track
            val fresh = runCatching {
                (deezerEnrichmentService.getAudioPreview(track.artist, track.title, track.album)
                    as? DeezerEnrichmentService.DeezerResult.Success)?.previewUrl
            }.getOrNull()?.takeIf { it.isNotBlank() && it != _uiState.value.previewUrl }
            if (fresh == null) {
                markPreviewUnavailable()
                return@launch
            }
            runCatching { enrichedMetadataDao.updatePreviewUrl(trackId, fresh) }
                .onFailure { android.util.Log.w("SongDetailsViewModel", "Could not store refreshed preview", it) }
            _uiState.update { it.copy(previewUrl = fresh, isRefreshingPreview = false) }
            playAudioPreview(fresh)
        }
    }

    private fun markPreviewUnavailable() {
        _uiState.update {
            it.copy(
                previewUrl = null,
                isRefreshingPreview = false,
                snackbarMessage = context.getString(R.string.le_preview_unavailable),
            )
        }
        viewModelScope.launch {
            runCatching { enrichedMetadataDao.updatePreviewUrl(trackId, null) }
        }
    }

    fun stopAudioPreview() {
        _isPlayingPreview.value = false
        _previewProgress.value = 0f
        _previewPositionMs.value = 0L
        previewProgressJob?.cancel()
        exoPlayer?.stop()
    }

    override fun onCleared() {
        super.onCleared()
        coverLookupJob?.cancel()
        coverLookupJob = null
        stopAudioPreview()
        exoPlayer?.release()
        exoPlayer = null
    }

    /**
     * Delete the track and all its associated data from the database.
     */
    fun deleteTrack() {
        viewModelScope.launch {
            _uiState.update { it.copy(isDeleting = true) }
            try {
                val result = trackRepository.deleteTrackWithAllData(trackId)
                if (result.success) {
                    _uiState.update { it.copy(isDeleting = false, showDeleteDialog = false, trackDetails = null) }
                } else {
                    _uiState.update {
                        it.copy(
                            isDeleting = false,
                            error = result.error ?: "Failed to delete song"
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isDeleting = false,
                        error = e.message ?: "Failed to delete song"
                    )
                }
            }
        }
    }

    fun showDeleteDialog() {
        _uiState.update { it.copy(showDeleteDialog = true) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(showDeleteDialog = false) }
    }

    fun showEditTitleDialog() {
        _uiState.update {
            it.copy(
                showEditTitleDialog = true,
                editTitleError = null,
                mergeTargetTrack = null
            )
        }
    }

    fun dismissEditTitleDialog() {
        _uiState.update {
            it.copy(
                showEditTitleDialog = false,
                isSavingTitle = false,
                editTitleError = null,
                mergeTargetTrack = null
            )
        }
    }

    fun clearEditTitleWarnings() {
        _uiState.update {
            if (it.editTitleError == null) it
            else it.copy(editTitleError = null)
        }
    }

    /**
     * Update the track title with duplicate check.
     */
    fun updateTrackTitle(newTitle: String) {
        val trimmed = newTitle.trim()
        val currentTitle = _uiState.value.trackDetails?.track?.title

        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(editTitleError = "Title cannot be empty") }
            return
        }
        if (currentTitle != null && trimmed == currentTitle) {
            _uiState.update { it.copy(editTitleError = "Title is unchanged") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTitle = true, editTitleError = null, mergeTargetTrack = null) }
            try {
                val artist = _uiState.value.trackDetails?.track?.artist.orEmpty()
                val existing = trackRepository.findByTitleAndArtist(trimmed, artist)
                if (existing != null && existing.id != trackId) {
                    _uiState.update {
                        it.copy(isSavingTitle = false, mergeTargetTrack = existing)
                    }
                    return@launch
                }

                if (currentTitle == null) {
                    // The track stopped being loaded mid-dialog; without the previous
                    // title there is nothing to alias the old name to.
                    _uiState.update {
                        it.copy(
                            isSavingTitle = false,
                            editTitleError = "Couldn't save the title. Reopen the song and try again."
                        )
                    }
                    return@launch
                }

                val renamed = trackAliasRepository.renameTrack(
                    trackId = trackId,
                    previousTitle = currentTitle,
                    newTitle = trimmed,
                    artist = artist,
                )

                if (!renamed) {
                    // Zero rows rewritten means the row is gone (deleted or merged
                    // away elsewhere). Closing the dialog here would read as a save
                    // that silently did nothing.
                    _uiState.update {
                        it.copy(
                            isSavingTitle = false,
                            editTitleError = "Couldn't save the title. The song may have been removed from your library."
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        showEditTitleDialog = false,
                        mergeTargetTrack = null,
                        editTitleError = null,
                        // Paint the new title right away; the reload below only confirms it.
                        trackDetails = it.trackDetails?.let { details ->
                            details.copy(track = details.track.copy(title = trimmed))
                        }
                    )
                }
                // quiet: the row is already showing the new title, so a skeleton
                // flash would be a step backwards.
                loadTrackDetails(quiet = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        editTitleError = context.getString(R.string.error_generic)
                    )
                }
            }
        }
    }

    /**
     * Confirm merging track into existing duplicate.
     */
    fun confirmEditTitleMerge() {
        val target = _uiState.value.mergeTargetTrack ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTitle = true, editTitleError = null) }
            try {
                // mergeTracks reports its own failures as false. Treating that as
                // success closed the dialog, nulled the details and navigated back, so
                // a merge that changed nothing looked exactly like one that worked.
                val merged = trackAliasRepository.mergeTracks(trackId, target.id)
                if (!merged) {
                    _uiState.update {
                        it.copy(
                            isSavingTitle = false,
                            editTitleError = "Couldn't merge these songs. Nothing was changed."
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        showEditTitleDialog = false,
                        mergeTargetTrack = null,
                        editTitleError = null,
                        trackDetails = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        editTitleError = context.getString(R.string.error_generic)
                    )
                }
            }
        }
    }

    fun cancelEditTitleMerge() {
        _uiState.update { it.copy(mergeTargetTrack = null, editTitleError = null) }
    }

    // Multi-artist editing

    fun showEditArtistsSheet() {
        val state = _uiState.value
        val track = state.trackDetails?.track ?: return
        val seed = state.artists.ifEmpty {
            listOf(
                TrackArtistCredit(
                    id = track.primaryArtistId,
                    name = track.artist,
                    role = ArtistRole.PRIMARY,
                ),
            )
        }.map { credit ->
            EditableArtistCredit(
                artistId = credit.id,
                name = credit.name,
                role = credit.role,
            )
        }
        artistSearchJob?.cancel()
        _uiState.update {
            it.copy(
                showEditArtistsSheet = true,
                draftArtists = seed,
                artistSearchQuery = "",
                artistSearchResults = emptyList(),
                isSearchingArtists = false,
                isSavingArtists = false,
                editArtistsError = null,
            )
        }
    }

    fun dismissEditArtistsSheet() {
        if (_uiState.value.isSavingArtists) return
        artistSearchJob?.cancel()
        artistSearchJob = null
        _uiState.update {
            it.copy(
                showEditArtistsSheet = false,
                artistSearchQuery = "",
                artistSearchResults = emptyList(),
                isSearchingArtists = false,
                editArtistsError = null,
            )
        }
    }

    fun onArtistSearchQueryChange(query: String) {
        _uiState.update { it.copy(artistSearchQuery = query, editArtistsError = null) }
        artistSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(artistSearchResults = emptyList(), isSearchingArtists = false) }
            return
        }
        artistSearchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingArtists = true) }
            delay(180)
            try {
                val results = trackCreditRepository.searchLibraryArtists(trimmed)
                _uiState.update { state ->
                    val existingIds = state.draftArtists.mapNotNull { it.artistId }.toSet()
                    val existingNames = state.draftArtists.map { Artist.normalizeName(it.name) }.toSet()
                    val filtered = results.filter { artist ->
                        artist.id !in existingIds &&
                            Artist.normalizeName(artist.name) !in existingNames
                    }
                    state.copy(
                        artistSearchResults = filtered,
                        isSearchingArtists = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isSearchingArtists = false) }
            }
        }
    }

    fun addExistingArtistToDraft(artist: Artist, role: ArtistRole = ArtistRole.PRIMARY) {
        _uiState.update { state ->
            val normalized = Artist.normalizeName(artist.name)
            if (state.draftArtists.any { it.artistId == artist.id || Artist.normalizeName(it.name) == normalized }) {
                return@update state
            }
            state.copy(
                draftArtists = state.draftArtists + EditableArtistCredit(
                    artistId = artist.id,
                    name = artist.name,
                    role = role,
                ),
                artistSearchQuery = "",
                artistSearchResults = emptyList(),
                isSearchingArtists = false,
                editArtistsError = null,
            )
        }
    }

    fun addCustomArtistToDraft(name: String, role: ArtistRole = ArtistRole.PRIMARY) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val normalized = Artist.normalizeName(trimmed)
        _uiState.update { state ->
            if (state.draftArtists.any { Artist.normalizeName(it.name) == normalized }) {
                return@update state
            }
            state.copy(
                draftArtists = state.draftArtists + EditableArtistCredit(
                    artistId = null,
                    name = trimmed,
                    role = role,
                ),
                artistSearchQuery = "",
                artistSearchResults = emptyList(),
                isSearchingArtists = false,
                editArtistsError = null,
            )
        }
    }

    fun removeArtistFromDraft(index: Int) {
        _uiState.update { state ->
            if (state.draftArtists.size <= 1 || index !in state.draftArtists.indices) return@update state
            val updated = state.draftArtists.toMutableList().apply { removeAt(index) }
            state.copy(draftArtists = updated, editArtistsError = null)
        }
    }

    fun cycleArtistRoleInDraft(index: Int) {
        _uiState.update { state ->
            if (index !in state.draftArtists.indices) return@update state
            val current = state.draftArtists[index]
            val nextRole = when (current.role) {
                ArtistRole.PRIMARY -> ArtistRole.FEATURED
                ArtistRole.FEATURED -> ArtistRole.REMIXER
                else -> ArtistRole.PRIMARY
            }
            val updated = state.draftArtists.toMutableList().apply {
                set(index, current.copy(role = nextRole))
            }
            state.copy(draftArtists = updated)
        }
    }

    fun moveArtistUpInDraft(index: Int) {
        _uiState.update { state ->
            if (index <= 0 || index !in state.draftArtists.indices) return@update state
            val updated = state.draftArtists.toMutableList().apply {
                val item = removeAt(index)
                add(index - 1, item)
            }
            state.copy(draftArtists = updated)
        }
    }

    fun saveTrackArtists() {
        val draft = _uiState.value.draftArtists
        if (draft.isEmpty()) {
            _uiState.update { it.copy(editArtistsError = context.getString(R.string.ln_edit_artists_empty_error)) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingArtists = true, editArtistsError = null) }
            val result = trackCreditRepository.updateTrackArtists(trackId, draft)
            result.fold(
                onSuccess = { outcome ->
                    _uiState.update { state ->
                        state.copy(
                            isSavingArtists = false,
                            showEditArtistsSheet = false,
                            editArtistsError = null,
                            artists = outcome.credits,
                            trackDetails = state.trackDetails?.let { details ->
                                details.copy(track = details.track.copy(artist = outcome.updatedArtistDisplay))
                            },
                            snackbarMessage = context.getString(R.string.ln_edit_artists_saved),
                        )
                    }
                    loadTrackDetails(quiet = true)
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isSavingArtists = false,
                            editArtistsError = e.message ?: context.getString(R.string.error_generic),
                        )
                    }
                },
            )
        }
    }

    // Track genre/tag editing

    fun showEditTagsSheet() {
        _uiState.update { it.copy(showEditTagsSheet = true, editTagsError = null) }
        viewModelScope.launch {
            val librarySuggestions = runCatching {
                enrichedMetadataRepository.getLibraryGenreSuggestions(30)
            }.getOrDefault(emptyList())
            val curated = listOf(
                "Ballad", "Pop", "Rock", "Indie", "R&B", "Soul",
                "Hip Hop", "Electronic", "Acoustic", "Folk", "Jazz",
                "Classical", "Metal", "Ambient", "Dance",
            )
            val seen = HashSet<String>()
            val merged = buildList {
                for (item in (curated + librarySuggestions)) {
                    val trimmed = item.trim()
                    if (trimmed.isNotEmpty() && seen.add(trimmed.lowercase())) {
                        add(trimmed)
                    }
                }
            }
            _uiState.update { it.copy(suggestedGenres = merged) }
        }
    }

    fun dismissEditTagsSheet() {
        if (_uiState.value.isSavingTags) return
        _uiState.update { it.copy(showEditTagsSheet = false, editTagsError = null) }
    }

    fun saveTrackGenres(genres: List<String>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTags = true, editTagsError = null) }
            try {
                enrichedMetadataRepository.setUserSelectedGenres(trackId, genres)
                statsRepository.invalidateCache()
                statsRepository.notifyMetadataUpdate()
                runCatching { challengeRepository.refreshChallengeProgress() }
                _uiState.update {
                    it.copy(
                        isSavingTags = false,
                        showEditTagsSheet = false,
                        trackGenresAndTags = genres,
                        isManualGenres = true,
                        genre = genres.firstOrNull(),
                        snackbarMessage = context.getString(R.string.ln_edit_tags_saved),
                    )
                }
                loadTrackDetails(quiet = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingTags = false,
                        editTagsError = e.message ?: context.getString(R.string.error_generic),
                    )
                }
            }
        }
    }

    fun resetGenresToAutomatic() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTags = true, editTagsError = null) }
            try {
                enrichedMetadataRepository.resetGenresToAutomatic(trackId)
                statsRepository.invalidateCache()
                statsRepository.notifyMetadataUpdate()
                EnrichmentWorker.enqueueImmediate(
                    context = context,
                    trackId = trackId,
                    appendAfterExisting = true,
                )
                runCatching { challengeRepository.refreshChallengeProgress() }
                _uiState.update {
                    it.copy(
                        isSavingTags = false,
                        showEditTagsSheet = false,
                        trackGenresAndTags = emptyList(),
                        isManualGenres = false,
                        genre = null,
                        snackbarMessage = context.getString(R.string.ln_edit_tags_reset_done),
                    )
                }
                loadTrackDetails(quiet = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingTags = false,
                        editTagsError = e.message ?: context.getString(R.string.error_generic),
                    )
                }
            }
        }
    }
}

@androidx.compose.runtime.Immutable
data class TrackArtistCredit(
    val id: Long?,
    val name: String,
    val role: ArtistRole = ArtistRole.PRIMARY,
) {
    val navigationIdentifier: String
        get() = if (id != null && id > 0) "id:$id" else name
}

/**
 * Resolve clickable artist credits for a song detail page.
 *
 * Uses linked [TrackArtist] rows when available so merged/canonical names and IDs
 * match the library, and falls back to [ArtistParser] for unlinked or partially
 * linked tracks.
 */
internal fun resolveTrackArtistCredits(
    rawArtist: String,
    primaryArtistId: Long?,
    linkedArtists: List<Artist>,
    relationships: List<TrackArtist>,
): List<TrackArtistCredit> {
    val roleByArtistId = relationships.associate { it.artistId to it.role }
    val mappedLinked = linkedArtists
        .distinctBy { it.id }
        .map { artist ->
            TrackArtistCredit(
                id = artist.id,
                name = artist.name,
                role = roleByArtistId[artist.id] ?: ArtistRole.PRIMARY,
            )
        }

    if (mappedLinked.size > 1) {
        return mappedLinked
    }

    val parsed = ArtistParser.parse(rawArtist)
    val parsedPrimary = parsed.primaryArtists
        .filter { it.isNotBlank() && !ArtistParser.isUnknownArtist(it) }
    val primaryKeys = parsedPrimary.mapTo(mutableSetOf()) { Artist.normalizeName(it) }
    val parsedFeatured = parsed.featuredArtists
        .filter { it.isNotBlank() && !ArtistParser.isUnknownArtist(it) }
        .filterNot { Artist.normalizeName(it) in primaryKeys }

    if (mappedLinked.size == 1) {
        val single = mappedLinked.first()
        val parsedTotal = parsedPrimary.size + parsedFeatured.size
        if (parsedTotal <= 1 || single.name.equals(rawArtist.trim(), ignoreCase = true)) {
            return mappedLinked
        }
        val linkedByNormalizedName = mappedLinked.associateBy { Artist.normalizeName(it.name) }
        return buildCreditsFromParsed(
            parsedPrimary = parsedPrimary,
            parsedFeatured = parsedFeatured,
            linkedByNormalizedName = linkedByNormalizedName,
            singlePrimaryArtistId = null,
        )
    }

    if (parsedPrimary.isEmpty() && parsedFeatured.isEmpty()) {
        val trimmed = rawArtist.trim()
        return if (trimmed.isNotEmpty()) {
            listOf(
                TrackArtistCredit(
                    id = primaryArtistId?.takeIf { it > 0 },
                    name = trimmed,
                    role = ArtistRole.PRIMARY,
                )
            )
        } else {
            emptyList()
        }
    }

    val singlePrimaryId = if (parsedPrimary.size == 1 && parsedFeatured.isEmpty()) {
        primaryArtistId?.takeIf { it > 0 }
    } else {
        null
    }
    return buildCreditsFromParsed(
        parsedPrimary = parsedPrimary,
        parsedFeatured = parsedFeatured,
        linkedByNormalizedName = emptyMap(),
        singlePrimaryArtistId = singlePrimaryId,
    )
}

private fun buildCreditsFromParsed(
    parsedPrimary: List<String>,
    parsedFeatured: List<String>,
    linkedByNormalizedName: Map<String, TrackArtistCredit>,
    singlePrimaryArtistId: Long?,
): List<TrackArtistCredit> {
    val seen = HashSet<String>(parsedPrimary.size + parsedFeatured.size)
    val result = ArrayList<TrackArtistCredit>(parsedPrimary.size + parsedFeatured.size)
    parsedPrimary.forEachIndexed { index, name ->
        val normalized = Artist.normalizeName(name)
        if (seen.add(normalized)) {
            val existing = linkedByNormalizedName[normalized]
            result.add(
                TrackArtistCredit(
                    id = existing?.id ?: if (index == 0) singlePrimaryArtistId else null,
                    name = existing?.name ?: name,
                    role = existing?.role ?: ArtistRole.PRIMARY,
                )
            )
        }
    }
    parsedFeatured.forEach { name ->
        val normalized = Artist.normalizeName(name)
        if (seen.add(normalized)) {
            val existing = linkedByNormalizedName[normalized]
            result.add(
                TrackArtistCredit(
                    id = existing?.id,
                    name = existing?.name ?: name,
                    role = ArtistRole.FEATURED,
                )
            )
        }
    }
    return result
}

@androidx.compose.runtime.Immutable
data class SongDetailsUiState(
    val isLoading: Boolean = true,
    val trackDetails: TrackDetails? = null,
    val artists: List<TrackArtistCredit> = emptyList(),
    val listeningHistory: List<DailyListening> = emptyList(),
    val selectedTimeRange: TimeRange = TimeRange.ALL_TIME,
    val isRangeLoading: Boolean = false,
    val moodSummary: TagBasedMoodAnalyzer.MoodSummary? = null,
    val audioFeatures: TrackAudioFeatures? = null,
    val engagement: TrackEngagement? = null,
    val genre: String? = null,
    val releaseDate: String? = null,
    val releaseYear: Int? = null,
    val recordLabel: String? = null,
    val previewUrl: String? = null,
    /** True while a failed preview is being re-fetched. */
    val isRefreshingPreview: Boolean = false,
    val youtubeMusicUrl: String? = null,
    val spotifyTrackUrl: String? = null,
    val appleMusicUrl: String? = null,
    val peakBingeDay: Pair<String, Int>? = null,
    val habitualHour: String? = null,
    val habitualHourOfDay: Int? = null,
    val error: String? = null,
    val snackbarMessage: String? = null,
    val showDeleteDialog: Boolean = false,
    val isDeleting: Boolean = false,
    val showEditTitleDialog: Boolean = false,
    val isSavingTitle: Boolean = false,
    val editTitleError: String? = null,
    val mergeTargetTrack: Track? = null,
    val showCoverPicker: Boolean = false,
    val isLoadingCoverCandidates: Boolean = false,
    val isSavingCover: Boolean = false,
    val isResettingCover: Boolean = false,
    val selectedCoverProvider: CoverArtProvider? = null,
    val coverPickerError: String? = null,
    val coverCandidates: List<CoverArtCandidate> = emptyList(),
    val coverProviderStatuses: Map<CoverArtProvider, CoverArtLookupStatus> = emptyMap(),
    val isManualCover: Boolean = false,
    // Multi-artist edit sheet
    val showEditArtistsSheet: Boolean = false,
    val draftArtists: List<EditableArtistCredit> = emptyList(),
    val artistSearchQuery: String = "",
    val artistSearchResults: List<Artist> = emptyList(),
    val isSearchingArtists: Boolean = false,
    val isSavingArtists: Boolean = false,
    val editArtistsError: String? = null,
    // Tag/genre edit sheet
    val trackGenresAndTags: List<String> = emptyList(),
    val isManualGenres: Boolean = false,
    val showEditTagsSheet: Boolean = false,
    val suggestedGenres: List<String> = emptyList(),
    val isSavingTags: Boolean = false,
    val editTagsError: String? = null,
)
