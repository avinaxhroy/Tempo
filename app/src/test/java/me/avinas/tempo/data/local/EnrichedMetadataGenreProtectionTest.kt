package me.avinas.tempo.data.local

import me.avinas.tempo.data.local.dao.cleanUserGenres
import me.avinas.tempo.data.local.dao.mergeAutomaticEnrichmentGenres
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.GenreSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrichedMetadataGenreProtectionTest {

    @Test
    fun `user selected genres are never overwritten by automatic enrichment`() {
        val current = EnrichedMetadata(
            trackId = 1L,
            genres = listOf("Ballad", "Pop"),
            tags = emptyList(),
            genreSource = GenreSource.USER_SELECTED,
        )
        val incoming = EnrichedMetadata(
            trackId = 1L,
            genres = listOf("Rock"),
            tags = listOf("indie"),
            genreSource = GenreSource.MUSICBRAINZ,
        )

        val merged = mergeAutomaticEnrichmentGenres(current, incoming)

        assertEquals(listOf("Ballad", "Pop"), merged.genres)
        assertEquals(emptyList<String>(), merged.tags)
        assertEquals(GenreSource.USER_SELECTED, merged.genreSource)
    }

    @Test
    fun `stale automatic snapshot carrying USER_SELECTED cannot hijack automatic row`() {
        val current = EnrichedMetadata(
            trackId = 2L,
            genres = listOf("Jazz"),
            tags = listOf("smooth"),
            genreSource = GenreSource.LASTFM,
        )
        val staleIncoming = EnrichedMetadata(
            trackId = 2L,
            genres = listOf("Pop"),
            tags = emptyList(),
            genreSource = GenreSource.USER_SELECTED,
        )

        val merged = mergeAutomaticEnrichmentGenres(current, staleIncoming)

        assertEquals(listOf("Jazz"), merged.genres)
        assertEquals(listOf("smooth"), merged.tags)
        assertEquals(GenreSource.LASTFM, merged.genreSource)
    }

    @Test
    fun `GenreSource replacement guards protect USER_SELECTED`() {
        assertFalse(GenreSource.USER_SELECTED.shouldBeReplacedBy(GenreSource.MUSICBRAINZ))
        assertFalse(GenreSource.MUSICBRAINZ.shouldBeReplacedBy(GenreSource.USER_SELECTED))
        assertTrue(GenreSource.LASTFM.shouldBeReplacedBy(GenreSource.MUSICBRAINZ))

        assertFalse(
            GenreSource.shouldReplace(
                existingGenres = listOf("Ballad"),
                existingSource = GenreSource.USER_SELECTED,
                newGenres = listOf("Rock"),
                newSource = GenreSource.MUSICBRAINZ,
            ),
        )
    }

    @Test
    fun `cleanUserGenres trims blanks and deduplicates case-insensitively`() {
        val cleaned = cleanUserGenres(listOf("  Ballad ", "", "ballad", "Pop", "  ", "POP"))
        assertEquals(listOf("Ballad", "Pop"), cleaned)
    }
}
