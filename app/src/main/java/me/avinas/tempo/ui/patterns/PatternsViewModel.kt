package me.avinas.tempo.ui.patterns

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.AudioFeaturesStats
import me.avinas.tempo.data.stats.DayOfWeekDistribution
import me.avinas.tempo.data.stats.DiscoveryStats
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.InsightCardData
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopGenre
import me.avinas.tempo.ui.navigation.SelectedPeriodStore
import javax.inject.Inject

/** Data behind the Patterns screen. Empty lists / nulls mean "omit that section". */
@Immutable
data class PatternsData(
    val hourly: List<HourlyDistribution>,
    val dayOfWeek: List<DayOfWeekDistribution>,
    val discovery: DiscoveryStats?,
    val genres: List<TopGenre>,
    val audio: AudioFeaturesStats?,
    val insights: List<InsightCardData>,
) {
    val isEmpty: Boolean
        get() = hourly.none { it.totalTimeMs > 0 } && dayOfWeek.none { it.totalTimeMs > 0 } &&
            discovery == null && genres.isEmpty() && audio == null && insights.isEmpty()
}

@Immutable
data class PatternsUiState(val range: TimeRange = TimeRange.THIS_WEEK, val data: PatternsData? = null)

/** Patterns follows the period shared with Home and Stats. */
@HiltViewModel
class PatternsViewModel @Inject constructor(
    private val statsRepository: StatsRepository,
    private val periodStore: SelectedPeriodStore,
) : ViewModel() {
    private val _state = MutableStateFlow(PatternsUiState(range = periodStore.period.value))
    val state: StateFlow<PatternsUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch { periodStore.period.collect { load(it) } }
    }

    fun onPeriodSelected(range: TimeRange) = periodStore.select(range)

    private fun load(range: TimeRange) {
        job?.cancel()
        _state.update { it.copy(range = range, data = if (it.range == range) it.data else null) }
        job = viewModelScope.launch {
            val data = fetch(range)
            _state.update { if (it.range == range) it.copy(data = data) else it }
        }
    }

    private suspend fun fetch(range: TimeRange): PatternsData {
        suspend fun <T> safe(block: suspend () -> T): T? =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        return coroutineScope {
            val hourly = async { safe { statsRepository.getHourlyDistribution(range) }.orEmpty() }
            val days = async { safe { statsRepository.getDayOfWeekDistribution(range) }.orEmpty() }
            val discovery = async { safe { statsRepository.getDiscoveryStats(range, withLeeway = false) } }
            val genres = async { safe { statsRepository.getTopGenres(range, 5) }.orEmpty() }
            val audio = async { safe { statsRepository.getAudioFeaturesStats(range, withLeeway = false) } }
            val insights = async { safe { statsRepository.getInsights(range, withLeeway = false) }.orEmpty() }
            PatternsData(hourly.await(), days.await(), discovery.await(), genres.await(), audio.await(), insights.await())
        }
    }
}
