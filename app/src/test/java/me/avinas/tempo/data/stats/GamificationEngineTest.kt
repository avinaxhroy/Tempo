package me.avinas.tempo.data.stats

import me.avinas.tempo.data.local.entities.UserLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GamificationEngineTest {
    @Test
    fun `computeLevel closed form matches reference scan for levels 0 through 300`() {
        fun referenceLevel(xp: Long): Int {
            if (xp <= 0L) return 0
            var level = 0
            while (GamificationEngine.cumulativeXpForLevel(level + 1) <= xp) {
                level++
            }
            return level
        }

        assertEquals(0, GamificationEngine.computeLevel(-100L))
        assertEquals(0, GamificationEngine.computeLevel(0L))
        assertEquals(0, GamificationEngine.computeLevel(129L))
        assertEquals(1, GamificationEngine.computeLevel(130L))

        for (lvl in 1..300) {
            val threshold = GamificationEngine.cumulativeXpForLevel(lvl)
            assertEquals("at threshold - 1 for level $lvl", referenceLevel(threshold - 1), GamificationEngine.computeLevel(threshold - 1))
            assertEquals("at exact threshold for level $lvl", lvl, GamificationEngine.computeLevel(threshold))
            assertEquals("at threshold + 1 for level $lvl", referenceLevel(threshold + 1), GamificationEngine.computeLevel(threshold + 1))
        }
    }

    @Test
    fun `computeLevel and cumulativeXpForLevel handle extreme values without overflow`() {
        val extremeLevel = GamificationEngine.computeLevel(Long.MAX_VALUE)
        assertTrue("Expected positive bounded level, got $extremeLevel", extremeLevel in 1..1_000_000)
        assertTrue(GamificationEngine.cumulativeXpForLevel(1_000_000) > 0L)
        assertEquals(0L, GamificationEngine.cumulativeXpForLevel(-5))
    }

    @Test
    fun `UserLevel title matches GamificationEngine title progression order`() {
        assertEquals("Music Legend", UserLevel(currentLevel = 75).title)
        assertEquals("Music Legend", GamificationEngine.computeTitle(level = 75, uniqueArtists = 750))
        assertEquals("Audiophile", UserLevel(currentLevel = 100).title)
        assertEquals("Audiophile", GamificationEngine.computeTitle(level = 100, uniqueArtists = 1000))
        assertEquals("Sound God", UserLevel(currentLevel = 150).title)
        assertEquals("Sound God", GamificationEngine.computeTitle(level = 150, uniqueArtists = 2000))
    }

    @Test
    fun `starThresholds strictly increase and terminate at fiveStarThreshold`() {
        for (def in GamificationEngine.ALL_BADGE_DEFINITIONS) {
            if (def.badgeId in GamificationEngine.BEGINNER_BADGES) {
                assertEquals(1, GamificationEngine.computeStars(def.threshold, def))
                assertEquals(1, GamificationEngine.computeStars(def.threshold * 10, def))
                continue
            }
            val tiers = GamificationEngine.starThresholds(def)
            assertEquals(GamificationEngine.MAX_STARS, tiers.size)
            assertEquals(def.threshold, tiers.first())
            assertEquals(def.fiveStarThreshold, tiers.last())
            for (i in 1 until tiers.size) {
                assertTrue("Tiers not strictly increasing for ${def.badgeId}: ${tiers.toList()}", tiers[i] > tiers[i - 1])
            }
        }
    }
}
