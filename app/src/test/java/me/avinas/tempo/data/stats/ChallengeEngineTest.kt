package me.avinas.tempo.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ChallengeEngineTest {
    private fun richMetrics(
        typicalStartHour: Int? = 8,
        peakListeningHour: Int? = 20,
        recentCompletionRate: Float? = null,
    ) = ChallengeEngine.UserHistoryMetrics(
        avgSongsPerDay = 24,
        avgMinutesPerDay = 75,
        avgUniqueArtistsPerDay = 10,
        topArtists = listOf("Artist A", "Artist B", "Artist C", "Artist D", "Artist E", "Artist F", "Artist G", "Artist H"),
        topGenres = listOf("Rock", "Pop", "Indie", "Jazz", "Electronic", "Ambient", "Soul", "Folk"),
        typicalStartHour = typicalStartHour,
        peakListeningHour = peakListeningHour,
        activeDaysInWindow = 12,
        topAlbums =
            listOf(
                ChallengeEngine.AlbumCandidate("Album One", 8),
                ChallengeEngine.AlbumCandidate("Album Two", 6),
                ChallengeEngine.AlbumCandidate("Album Three", 5),
                ChallengeEngine.AlbumCandidate("Album Four", 7),
            ),
        dormantArtists = listOf("Vault Artist 1", "Vault Artist 2", "Vault Artist 3", "Vault Artist 4"),
        dormantTrackCount = 25,
        availableDecadesCount = 4,
        recentCompletionRate = recentCompletionRate,
        hasHistoricalBaseline = true,
    )

    @Test
    fun `generateChallenges produces 4 challenges on active day`() {
        val dateString = "2023-10-27"
        val challenges = ChallengeEngine.generateChallenges(dateString, richMetrics())

        assertEquals(4, challenges.size)
        assertTrue(challenges.all { it.date == dateString })
        assertEquals(1, challenges.count { it.difficulty == ChallengeEngine.Difficulty.EASY })
        assertEquals(2, challenges.count { it.difficulty == ChallengeEngine.Difficulty.MEDIUM })
        assertEquals(1, challenges.count { it.difficulty == ChallengeEngine.Difficulty.HARD })
    }

    @Test
    fun `generateChallenges produces 4 challenges with fallback metrics`() {
        val dateString = "2023-10-27"
        val challenges = ChallengeEngine.generateChallenges(dateString, null)

        assertEquals(4, challenges.size)
        val volumeChallenge = challenges.find { it.category == ChallengeEngine.Category.VOLUME }
        assertTrue((volumeChallenge?.targetValue ?: 0) >= 5)
    }

    @Test
    fun `discovery targets scale with listening history and stay within caps`() {
        val heavy =
            ChallengeEngine.UserHistoryMetrics(
                avgSongsPerDay = 60,
                avgMinutesPerDay = 240,
                avgUniqueArtistsPerDay = 30,
                topArtists = listOf("A"),
                topGenres = listOf("Rock"),
            )
        val light =
            ChallengeEngine.UserHistoryMetrics(
                avgSongsPerDay = 4,
                avgMinutesPerDay = 10,
                avgUniqueArtistsPerDay = 2,
                topArtists = emptyList(),
                topGenres = emptyList(),
            )

        for (day in 1..30) {
            val date = "2023-01-%02d".format(day)
            val heavyCh = ChallengeEngine.generateChallenges(date, heavy)
            val lightCh = ChallengeEngine.generateChallenges(date, light)

            (heavyCh + lightCh).filter { it.challengeId.startsWith("discovery_artists") }.forEach {
                assertTrue("new-artist target ${it.targetValue} out of range", it.targetValue in 2..5)
            }
            (heavyCh + lightCh).filter { it.challengeId.startsWith("discovery_genres") }.forEach {
                assertTrue("new-genre target ${it.targetValue} out of range", it.targetValue in 1..3)
            }
        }
    }

    @Test
    fun `xp reward is deterministic for a given date and difficulty`() {
        val metrics = richMetrics()
        val date = "2023-06-15"

        val first = ChallengeEngine.generateChallenges(date, metrics)
        val second = ChallengeEngine.generateChallenges(date, metrics)

        assertEquals(
            first.map { it.challengeId to it.xpReward },
            second.map { it.challengeId to it.xpReward },
        )
        first.forEach { c ->
            when (c.difficulty) {
                ChallengeEngine.Difficulty.EASY -> assertTrue(c.xpReward in listOf(15, 20, 25))
                ChallengeEngine.Difficulty.MEDIUM -> assertTrue(c.xpReward in listOf(30, 40, 50))
                ChallengeEngine.Difficulty.HARD -> assertTrue(c.xpReward in listOf(60, 80, 100))
            }
        }
    }

    @Test
    fun `time challenge is personalised to the typical start hour`() {
        val nightOwl =
            ChallengeEngine.UserHistoryMetrics(
                avgSongsPerDay = 20,
                avgMinutesPerDay = 65,
                avgUniqueArtistsPerDay = 10,
                topArtists = listOf("Artist A"),
                topGenres = listOf("Rock"),
                typicalStartHour = 20,
            )
        val challenges =
            (1..31).flatMap { day ->
                ChallengeEngine.generateChallenges("2023-01-%02d".format(day), nightOwl)
            }
        val timeChallenges = challenges.filter { ChallengeEngine.typeKeyFor(it.challengeId) == "time_window" }
        assertTrue("expected at least one time_window challenge", timeChallenges.isNotEmpty())
        timeChallenges.forEach { c ->
            val meta = c.targetMetadata
            assertTrue("time challenge should carry a window in metadata, got $meta", !meta.isNullOrBlank())
            val start = meta!!.split(",")[0].trim().toInt()
            assertTrue("night-owl window start $start should be in the evening", start >= 16)
        }
    }

    @Test
    fun `same-day uniqueness and multi-day cooldowns hold across 60 days`() {
        val metrics = richMetrics()
        val startDate = LocalDate.of(2025, 1, 1)
        val historyByDate = mutableMapOf<LocalDate, List<me.avinas.tempo.data.local.entities.DailyChallenge>>()

        for (offset in 0 until 60) {
            val date = startDate.plusDays(offset.toLong())
            val recent =
                (1..14).flatMap { ago ->
                    val pastDate = date.minusDays(ago.toLong())
                    historyByDate[pastDate].orEmpty().map { ch ->
                        ChallengeEngine.RecentChallengeRecord(
                            challengeId = ch.challengeId,
                            category = ch.category,
                            targetMetadata = ch.targetMetadata,
                            daysAgo = ago,
                            isCompleted = offset % 3 == 0,
                        )
                    }
                }
            val yesterdayKeys =
                historyByDate[date.minusDays(1)]
                    .orEmpty()
                    .map { ChallengeEngine.typeKeyFor(it.challengeId) }
                    .toSet()

            val generated = ChallengeEngine.generateChallenges(date.toString(), metrics, yesterdayKeys, recent)
            assertEquals(4, generated.size)

            val typeKeys = generated.map { ChallengeEngine.typeKeyFor(it.challengeId) }
            val categories = generated.map { it.category }
            assertEquals("Expected 4 distinct type keys on $date: $typeKeys", 4, typeKeys.toSet().size)
            assertEquals("Expected 4 distinct categories on $date: $categories", 4, categories.toSet().size)

            // With 20 types available, yesterday's types should not repeat back-to-back
            val backToBack = typeKeys.intersect(yesterdayKeys)
            assertTrue("Back-to-back repeat on $date: $backToBack", backToBack.isEmpty())

            historyByDate[date] = generated
        }
    }

    @Test
    fun `exploration artists and genres rotate across full candidate pool without parity lock-in`() {
        val metrics = richMetrics()
        val startDate = LocalDate.of(2025, 3, 1)
        val seenArtists = mutableSetOf<String>()
        val seenGenres = mutableSetOf<String>()
        val historyByDate = mutableMapOf<LocalDate, List<me.avinas.tempo.data.local.entities.DailyChallenge>>()

        for (offset in 0 until 90) {
            val date = startDate.plusDays(offset.toLong())
            val recent =
                (1..7).flatMap { ago ->
                    historyByDate[date.minusDays(ago.toLong())].orEmpty().map { ch ->
                        ChallengeEngine.RecentChallengeRecord(
                            challengeId = ch.challengeId,
                            category = ch.category,
                            targetMetadata = ch.targetMetadata,
                            daysAgo = ago,
                            isCompleted = true,
                        )
                    }
                }
            val generated = ChallengeEngine.generateChallenges(date.toString(), metrics, emptySet(), recent)
            historyByDate[date] = generated

            generated.forEach { ch ->
                when (ChallengeEngine.typeKeyFor(ch.challengeId)) {
                    "explore_artist" -> ch.targetMetadata?.let { seenArtists.add(it) }
                    "explore_genre" -> ch.targetMetadata?.let { seenGenres.add(it) }
                }
            }
        }

        assertTrue("Expected at least 4 distinct artists rotated, saw $seenArtists", seenArtists.size >= 4)
        assertTrue("Expected at least 4 distinct genres rotated, saw $seenGenres", seenGenres.size >= 4)
        // Old parity bug only picked even indices (0, 2, 4, 6) for artists — verify odd index artists appear too
        assertTrue(
            "Expected odd-indexed artists to appear in rotation, saw $seenArtists",
            seenArtists.any { it in setOf("Artist B", "Artist D", "Artist F", "Artist H") },
        )
    }

    @Test
    fun `profile gating suppresses inapplicable genre, decade, and vault challenges`() {
        val sparse =
            ChallengeEngine.UserHistoryMetrics(
                avgSongsPerDay = 15,
                avgMinutesPerDay = 45,
                avgUniqueArtistsPerDay = 6,
                topArtists = listOf("Solo Artist"),
                topGenres = emptyList(),
                topAlbums = emptyList(),
                dormantArtists = emptyList(),
                dormantTrackCount = 0,
                availableDecadesCount = 1,
            )

        val generated =
            (1..30).flatMap { day ->
                ChallengeEngine.generateChallenges("2025-05-%02d".format(day), sparse)
            }

        assertFalse(generated.any { ChallengeEngine.typeKeyFor(it.challengeId) in setOf("variety_genres", "discovery_genres", "explore_genre") })
        assertFalse(generated.any { ChallengeEngine.typeKeyFor(it.challengeId) == "variety_decades" })
        assertFalse(generated.any { ChallengeEngine.typeKeyFor(it.challengeId) in setOf("discovery_vault", "explore_throwback") })
        assertFalse(generated.any { ChallengeEngine.typeKeyFor(it.challengeId) == "explore_album" })
    }

    @Test
    fun `robust baseline ignores outlier binge days and adaptive multiplier scales targets`() {
        val baseline = ChallengeEngine.computeRobustBaseline(listOf(10, 12, 11, 13, 14, 15, 200, 1))
        assertTrue("Trimmed baseline $baseline should ignore 200 and 1 outliers", baseline in 11..15)

        val smallMedian = ChallengeEngine.computeRobustBaseline(listOf(10, 12, 100))
        assertEquals(12, smallMedian)

        val highCompletionChallenges =
            (1..20).flatMap { day ->
                ChallengeEngine.generateChallenges("2025-07-%02d".format(day), richMetrics(recentCompletionRate = 0.90f))
            }.filter { ChallengeEngine.typeKeyFor(it.challengeId) == "volume_songs" }

        val lowCompletionChallenges =
            (1..20).flatMap { day ->
                ChallengeEngine.generateChallenges("2025-07-%02d".format(day), richMetrics(recentCompletionRate = 0.10f))
            }.filter { ChallengeEngine.typeKeyFor(it.challengeId) == "volume_songs" }

        assertTrue(highCompletionChallenges.isNotEmpty() && lowCompletionChallenges.isNotEmpty())
        val avgHigh = highCompletionChallenges.map { it.targetValue }.average()
        val avgLow = lowCompletionChallenges.map { it.targetValue }.average()
        assertTrue("High completion rate avg ($avgHigh) should exceed low ($avgLow)", avgHigh > avgLow)
    }

    @Test
    fun `no-skip streak and longest session helpers evaluate timelines accurately`() {
        val events =
            listOf(
                ChallengeEngine.PlayFocusSample(timestamp = 1_000L, playDurationMs = 180_000L, completionPercentage = 95, wasSkipped = false, sessionId = "s1"),
                ChallengeEngine.PlayFocusSample(timestamp = 182_000L, playDurationMs = 180_000L, completionPercentage = 100, wasSkipped = false, sessionId = "s1"),
                ChallengeEngine.PlayFocusSample(timestamp = 365_000L, playDurationMs = 20_000L, completionPercentage = 15, wasSkipped = true, sessionId = "s1"),
                ChallengeEngine.PlayFocusSample(timestamp = 400_000L, playDurationMs = 240_000L, completionPercentage = 85, wasSkipped = false, sessionId = "s1"),
                ChallengeEngine.PlayFocusSample(timestamp = 645_000L, playDurationMs = 240_000L, completionPercentage = 90, wasSkipped = false, sessionId = "s1"),
                ChallengeEngine.PlayFocusSample(timestamp = 890_000L, playDurationMs = 240_000L, completionPercentage = 88, wasSkipped = false, sessionId = "s1"),
                // Partial play (<80%) interrupts the no-skip full-play streak before a later session
                ChallengeEngine.PlayFocusSample(timestamp = 1_200_000L, playDurationMs = 90_000L, completionPercentage = 55, wasSkipped = false, sessionId = "s1"),
                // Separate session 2 hours later
                ChallengeEngine.PlayFocusSample(timestamp = 9_000_000L, playDurationMs = 300_000L, completionPercentage = 100, wasSkipped = false, sessionId = null),
            )

        assertEquals(3, ChallengeEngine.computeMaxNoSkipStreak(events))
        // Session s1 total duration = 180s + 180s + 20s + 240s + 240s + 240s + 90s = 1190s = 19 mins
        assertEquals(19, ChallengeEngine.computeLongestSessionMinutes(events))
    }

    @Test
    fun `all 20 challenge types are generated and titles carry no emoji`() {
        val metrics = richMetrics()
        val startDate = LocalDate.of(2025, 1, 1)
        val challenges = mutableListOf<me.avinas.tempo.data.local.entities.DailyChallenge>()

        for (offset in 0 until 150) {
            val date = startDate.plusDays(offset.toLong()).toString()
            challenges.addAll(ChallengeEngine.generateChallenges(date, metrics))
        }
        challenges.addAll(ChallengeEngine.generateChallenges("2025-01-01", null))

        assertTrue(challenges.isNotEmpty())

        val expectedTypes =
            setOf(
                "volume_songs",
                "volume_mins",
                "volume_unique_tracks",
                "focus_full_plays",
                "focus_no_skip_streak",
                "focus_session",
                "variety_artists",
                "variety_genres",
                "variety_albums",
                "variety_decades",
                "discovery_tracks",
                "discovery_artists",
                "discovery_genres",
                "discovery_vault",
                "explore_artist",
                "explore_genre",
                "explore_album",
                "explore_throwback",
                "time_window",
                "time_dayparts",
            )
        val generatedTypes = challenges.map { ChallengeEngine.typeKeyFor(it.challengeId) }.toSet()
        val missing = expectedTypes - generatedTypes
        assertTrue("Challenge types not exercised: $missing", missing.isEmpty())

        challenges.forEach { challenge ->
            assertTrue(
                "Title '${challenge.title}' still contains an emoji",
                challenge.title.none { Character.getType(it).toInt() == Character.OTHER_SYMBOL.toInt() },
            )
            assertTrue(
                "Title '${challenge.title}' does not start with a letter or digit",
                challenge.title.first().isLetterOrDigit(),
            )
        }
    }
}
