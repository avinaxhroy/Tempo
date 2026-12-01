package me.avinas.tempo.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.widget.utils.markTodayRefreshed
import me.avinas.tempo.widget.utils.scheduleMidnightWidgetRefresh

/**
 * Refreshes only the widgets that show today's figures: three small queries, one state write and
 * one render per placed widget.
 *
 * It runs shortly after a listening event is saved, on the first screen wake after a quiet
 * stretch, and just after midnight. [WidgetWorker] rebuilds all nine widgets and runs the full
 * aggregate set, which is far too heavy to run per listening event.
 */
@HiltWorker
class TodayRefreshWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted params: WorkerParameters,
        private val statsRepository: StatsRepository,
    ) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result =
            try {
                val manager = GlanceAppWidgetManager(applicationContext)
                val totalIds = manager.getGlanceIds(TempoTodayTotalWidget::class.java)
                val rhythmIds = manager.getGlanceIds(TempoListeningRhythmWidget::class.java)

                if (totalIds.isNotEmpty() || rhythmIds.isNotEmpty()) {
                    val snapshot = statsRepository.loadTodaySnapshot()
                    (totalIds + rhythmIds).forEach { id ->
                        updateAppWidgetState(applicationContext, id) { prefs -> prefs.putToday(snapshot) }
                    }
                    if (totalIds.isNotEmpty()) TempoTodayTotalWidget().updateAll(applicationContext)
                    if (rhythmIds.isNotEmpty()) TempoListeningRhythmWidget().updateAll(applicationContext)
                    markTodayRefreshed(applicationContext)
                    scheduleMidnightWidgetRefresh(applicationContext)
                }

                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Today refresh failed", e)
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }

        companion object {
            private const val TAG = "TodayRefreshWorker"
        }
    }
