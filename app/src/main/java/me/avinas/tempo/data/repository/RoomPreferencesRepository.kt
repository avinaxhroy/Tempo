package me.avinas.tempo.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.UserPreferences
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomPreferencesRepository @Inject constructor(private val dao: UserPreferencesDao) : PreferencesRepository {
    private val writeMutex = Mutex()

    override fun preferences(): Flow<UserPreferences?> = dao.preferences()
    override suspend fun upsert(prefs: UserPreferences) = writeMutex.withLock {
        dao.upsert(prefs)
    }

    override suspend fun updateLastWeeklyReminderShown(date: String) = writeMutex.withLock {
        val prefs = dao.getSync() ?: UserPreferences()
        dao.upsert(prefs.copy(lastWeeklyReminderShown = date))
    }

    override suspend fun updateLastMonthlyReminderShown(date: String) = writeMutex.withLock {
        val prefs = dao.getSync() ?: UserPreferences()
        dao.upsert(prefs.copy(lastMonthlyReminderShown = date))
    }

    override suspend fun updateLastYearlyReminderShown(date: String) = writeMutex.withLock {
        val prefs = dao.getSync() ?: UserPreferences()
        dao.upsert(prefs.copy(lastYearlyReminderShown = date))
    }

    override suspend fun updateLastAllTimeReminderShown(date: String) = writeMutex.withLock {
        val prefs = dao.getSync() ?: UserPreferences()
        dao.upsert(prefs.copy(lastAllTimeReminderShown = date))
    }

    override suspend fun updateLastSpotlightStoryViewed(periodKey: String) = writeMutex.withLock {
        val prefs = dao.getSync() ?: UserPreferences()
        dao.upsert(prefs.copy(lastSpotlightStoryViewed = periodKey))
    }
}
