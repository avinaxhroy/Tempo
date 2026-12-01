package me.avinas.tempo.data.importexport

import me.avinas.tempo.data.local.DeviceTimeZone
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.UserLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportExportManagerTest {

    @Test
    fun `resolve restored profile image path returns extracted file mapping`() {
        val exportedPath = "file:///old/profile/profile_avatar.jpg"
        val restoredPath = "file:///new/profile/profile_avatar.jpg"

        val result = resolveRestoredProfileImagePath(
            exportedProfileImagePath = exportedPath,
            pathMapping = mapOf(exportedPath to restoredPath)
        )

        assertEquals(restoredPath, result)
    }

    @Test
    fun `resolve restored profile image path clears missing bundled file`() {
        val result = resolveRestoredProfileImagePath(
            exportedProfileImagePath = "file:///old/profile/profile_avatar.jpg",
            pathMapping = emptyMap()
        )

        assertNull(result)
    }

    @Test
    fun `resolve restored profile image path clears absent profile image`() {
        val result = resolveRestoredProfileImagePath(
            exportedProfileImagePath = null,
            pathMapping = mapOf("file:///old/path" to "file:///new/path")
        )

        assertNull(result)
    }

    @Test
    fun `mergeUserLevelForImport preserves higher longestStreak and bankedChallengeXp on REPLACE`() {
        val existing = UserLevel(
            id = 1,
            totalXp = 50_000L,
            currentLevel = 52,
            currentStreak = 3,
            longestStreak = 289,
            lastStreakDate = "2026-11-26",
            bankedChallengeXp = 2_000L,
        )
        val imported = UserLevel(
            id = 1,
            totalXp = 40_000L,
            currentLevel = 45,
            currentStreak = 120,
            longestStreak = 120,
            lastStreakDate = "2026-06-01",
            bankedChallengeXp = 1_500L,
        )

        val merged = mergeUserLevelForImport(existing, imported, ImportConflictStrategy.REPLACE)

        assertEquals(289, merged.longestStreak)
        assertEquals(2_000L, merged.bankedChallengeXp)
        assertEquals(120, merged.currentStreak)
    }

    @Test
    fun `mergeUserLevelForImport keeps existing level and merges watermarks on SKIP`() {
        val existing = UserLevel(
            id = 1,
            totalXp = 60_000L,
            currentLevel = 59,
            currentStreak = 20,
            longestStreak = 100,
            lastStreakDate = "2026-11-26",
            bankedChallengeXp = 1_000L,
        )
        val imported = UserLevel(
            id = 1,
            totalXp = 45_000L,
            currentLevel = 49,
            currentStreak = 150,
            longestStreak = 290,
            lastStreakDate = "2026-10-01",
            bankedChallengeXp = 3_000L,
        )

        val merged = mergeUserLevelForImport(existing, imported, ImportConflictStrategy.SKIP)

        assertEquals(60_000L, merged.totalXp)
        assertEquals(59, merged.currentLevel)
        assertEquals(20, merged.currentStreak)
        assertEquals(290, merged.longestStreak)
        assertEquals(3_000L, merged.bankedChallengeXp)
    }

    @Test
    fun `normalizeRestoredEventOffset preserves valid offset and repairs null or out-of-range offsets`() {
        val ts = 1_700_000_000_000L
        val expectedFallback = DeviceTimeZone.offsetMinutesAt(ts)

        val valid = ListeningEvent(
            track_id = 1L,
            timestamp = ts,
            playDuration = 60_000L,
            completionPercentage = 90,
            source = "com.spotify.music",
            tzOffsetMinutes = 330,
        )
        assertEquals(330, normalizeRestoredEventOffset(valid).tzOffsetMinutes)

        val missing = valid.copy(tzOffsetMinutes = null)
        assertEquals(expectedFallback, normalizeRestoredEventOffset(missing).tzOffsetMinutes)

        val corrupt = valid.copy(tzOffsetMinutes = 99_999)
        assertEquals(expectedFallback, normalizeRestoredEventOffset(corrupt).tzOffsetMinutes)
    }

    @Test
    fun `mergeUserLevelForImport clamps negative values in corrupt backups`() {
        val corruptImported = UserLevel(
            id = 99,
            totalXp = -500L,
            currentLevel = -3,
            xpForCurrentLevel = -10L,
            xpForNextLevel = -20L,
            lastXpAwardedAt = -1L,
            currentStreak = -7,
            longestStreak = -12,
            lastStreakDate = "2026-11-26",
            bankedChallengeXp = -100L,
        )

        val merged = mergeUserLevelForImport(null, corruptImported, ImportConflictStrategy.REPLACE)

        assertEquals(1, merged.id)
        assertEquals(0L, merged.totalXp)
        assertEquals(0, merged.currentLevel)
        assertEquals(0L, merged.xpForCurrentLevel)
        assertEquals(0L, merged.xpForNextLevel)
        assertEquals(0L, merged.lastXpAwardedAt)
        assertEquals(0, merged.currentStreak)
        assertEquals(0, merged.longestStreak)
        assertEquals(0L, merged.bankedChallengeXp)
    }
}
