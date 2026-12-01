package me.avinas.tempo.ui.spotlight

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotlightCardOrderTest {

    private fun deepDive(minutes: Int) = SpotlightCardData.DeepDive(
        durationMinutes = minutes,
        date = "Nov 26",
        timeOfDay = "Evening",
        topArtist = "Artist",
    )

    private fun listeningPeak(minutes: Int) = SpotlightCardData.ListeningPeak(
        peakTime = "10 PM",
        peakTimeRange = "22:00 - 00:00",
        totalMinutes = minutes,
    )

    private fun discovery(percent: Int) = SpotlightCardData.Discovery(
        discoveryType = "Explorer",
        newContentPercentage = percent,
        varietyScore = 80,
        topNewArtist = "New Artist",
        description = "Exploring",
    )

    private fun newObsession(plays: Int) = SpotlightCardData.NewObsession(
        artistName = "Artist",
        artistImageUrl = null,
        playCount = plays,
        daysKnown = 5,
        percentOfListening = 20,
    )

    @Test
    fun `non-silent load uses fresh shuffled order`() {
        val existing = listOf(deepDive(40), listeningPeak(60), discovery(30))
        val fresh = listOf(discovery(35), deepDive(45), listeningPeak(65))

        val result = stabilizeCardOrder(
            existingCards = existing,
            freshCards = fresh,
            preserveOrder = false,
        )

        assertEquals(fresh, result)
    }

    @Test
    fun `silent refresh preserves existing order while updating card payloads`() {
        val existing = listOf(deepDive(40), listeningPeak(60), discovery(30))
        val fresh = listOf(discovery(42), listeningPeak(75), deepDive(50))

        val result = stabilizeCardOrder(
            existingCards = existing,
            freshCards = fresh,
            preserveOrder = true,
        )

        assertEquals(listOf("deep_dive", "listening_peak", "discovery"), result.map { it.id })
        assertEquals(50, (result[0] as SpotlightCardData.DeepDive).durationMinutes)
        assertEquals(75, (result[1] as SpotlightCardData.ListeningPeak).totalMinutes)
        assertEquals(42, (result[2] as SpotlightCardData.Discovery).newContentPercentage)
    }

    @Test
    fun `silent refresh drops disqualified cards and appends newly qualified cards`() {
        val existing = listOf(deepDive(40), listeningPeak(60), discovery(30))
        val fresh = listOf(newObsession(12), discovery(35), deepDive(45))

        val result = stabilizeCardOrder(
            existingCards = existing,
            freshCards = fresh,
            preserveOrder = true,
        )

        assertEquals(listOf("deep_dive", "discovery", "new_obsession"), result.map { it.id })
        assertEquals(45, (result[0] as SpotlightCardData.DeepDive).durationMinutes)
        assertEquals(35, (result[1] as SpotlightCardData.Discovery).newContentPercentage)
        assertEquals(12, (result[2] as SpotlightCardData.NewObsession).playCount)
    }

    @Test
    fun `silent refresh with empty existing list uses fresh order`() {
        val fresh = listOf(discovery(35), deepDive(45))

        val result = stabilizeCardOrder(
            existingCards = emptyList(),
            freshCards = fresh,
            preserveOrder = true,
        )

        assertEquals(fresh, result)
    }
}
