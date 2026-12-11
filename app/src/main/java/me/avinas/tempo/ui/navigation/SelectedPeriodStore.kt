package me.avinas.tempo.ui.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.avinas.tempo.data.stats.TimeRange
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The period shared by Home and Stats (DESIGN.md §5.1): change it on one, the other follows.
 * Only the four tab periods are shared; Stats' one-off "today" filter stays local to Stats.
 */
@Singleton
class SelectedPeriodStore @Inject constructor() {
    private val _period = MutableStateFlow(TimeRange.THIS_WEEK)
    val period: StateFlow<TimeRange> = _period.asStateFlow()

    fun select(range: TimeRange) {
        if (range in SHARED) _period.value = range
    }

    companion object {
        val SHARED = listOf(TimeRange.THIS_WEEK, TimeRange.THIS_MONTH, TimeRange.THIS_YEAR, TimeRange.ALL_TIME)
    }
}
