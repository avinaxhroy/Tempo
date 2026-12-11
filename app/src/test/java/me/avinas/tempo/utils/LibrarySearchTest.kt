package me.avinas.tempo.utils

import me.avinas.tempo.utils.LibrarySearch.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {

    @Test
    fun `accents and punctuation do not have to be typed`() {
        val candidates = listOf(Candidate(1, "Beyoncé"), Candidate(2, "P!nk"), Candidate(3, "AC/DC"))
        assertEquals(listOf(1L), LibrarySearch.rank("beyonce", candidates).map { it.id })
        assertEquals(listOf(2L), LibrarySearch.rank("pnk", candidates).map { it.id })
        assertEquals(listOf(3L), LibrarySearch.rank("acdc", candidates).map { it.id })
    }

    @Test
    fun `exact artist ranks above collaborations that contain its name`() {
        val candidates = listOf(
            Candidate(1, "21 Savage & Drake"),
            Candidate(2, "Drake & Future"),
            Candidate(3, "Drake"),
        )
        val ranked = LibrarySearch.rank("drake", candidates)
        assertEquals(3L, ranked.first().id)
        assertEquals(LibrarySearch.Tier.EXACT, ranked.first().tier)
        assertEquals(LibrarySearch.Tier.WORD_PREFIX, ranked.last().tier)
    }

    @Test
    fun `aliases find the artist they point at and the best match per artist wins`() {
        val candidates = listOf(Candidate(7, "Billie Eilish"), Candidate(7, "Billie Eilish - Topic"))
        val ranked = LibrarySearch.rank("billie eilish topic", candidates)
        assertEquals(1, ranked.size)
        assertEquals(7L, ranked.single().id)
    }

    @Test
    fun `underscore is literal, excluded ids are skipped, blank query matches nothing`() {
        val candidates = listOf(Candidate(1, "a_b"), Candidate(2, "axb"), Candidate(3, "a b"))
        assertTrue(LibrarySearch.rank("   ", candidates).isEmpty())
        assertEquals(setOf(1L, 3L), LibrarySearch.rank("a_b", candidates).map { it.id }.toSet())
        assertEquals(listOf(3L), LibrarySearch.rank("a_b", candidates, excludeIds = setOf(1L)).map { it.id })
    }

    @Test
    fun `non latin names keep their letters`() {
        val candidates = listOf(Candidate(1, "米津玄師"), Candidate(2, "Кино"))
        assertEquals(listOf(1L), LibrarySearch.rank("米津", candidates).map { it.id })
        assertEquals(listOf(2L), LibrarySearch.rank("кино", candidates).map { it.id })
    }
}
