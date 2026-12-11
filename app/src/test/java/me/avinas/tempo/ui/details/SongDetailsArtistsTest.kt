package me.avinas.tempo.ui.details

import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.local.entities.TrackArtist
import org.junit.Assert.assertEquals
import org.junit.Test

class SongDetailsArtistsTest {

    @Test
    fun multipleLinkedArtistsPreserveOrderIdsAndRoles() {
        val artistA = Artist(id = 11L, name = "Karan Aujla", imageUrl = null)
        val artistB = Artist(id = 22L, name = "Ikky", imageUrl = null)
        val artistC = Artist(id = 33L, name = "Diljit Dosanjh", imageUrl = null)
        val relationships = listOf(
            TrackArtist(trackId = 1L, artistId = 11L, role = ArtistRole.PRIMARY, creditOrder = 0),
            TrackArtist(trackId = 1L, artistId = 22L, role = ArtistRole.PRIMARY, creditOrder = 1),
            TrackArtist(trackId = 1L, artistId = 33L, role = ArtistRole.FEATURED, creditOrder = 2),
        )

        val credits = resolveTrackArtistCredits(
            rawArtist = "Karan Aujla, Ikky feat. Diljit Dosanjh",
            primaryArtistId = 11L,
            linkedArtists = listOf(artistA, artistB, artistC),
            relationships = relationships,
        )

        assertEquals(
            listOf(
                TrackArtistCredit(id = 11L, name = "Karan Aujla", role = ArtistRole.PRIMARY),
                TrackArtistCredit(id = 22L, name = "Ikky", role = ArtistRole.PRIMARY),
                TrackArtistCredit(id = 33L, name = "Diljit Dosanjh", role = ArtistRole.FEATURED),
            ),
            credits,
        )
        assertEquals("id:11", credits[0].navigationIdentifier)
        assertEquals("id:22", credits[1].navigationIdentifier)
        assertEquals("id:33", credits[2].navigationIdentifier)
    }

    @Test
    fun remixerRoleIsPreservedAlongsidePrimaryAndFeatured() {
        val main = Artist(id = 1L, name = "Dua Lipa", imageUrl = null)
        val feat = Artist(id = 2L, name = "DaBaby", imageUrl = null)
        val remixer = Artist(id = 3L, name = "Kaytranada", imageUrl = null)
        val relationships = listOf(
            TrackArtist(trackId = 5L, artistId = 1L, role = ArtistRole.PRIMARY, creditOrder = 0),
            TrackArtist(trackId = 5L, artistId = 2L, role = ArtistRole.FEATURED, creditOrder = 1),
            TrackArtist(trackId = 5L, artistId = 3L, role = ArtistRole.REMIXER, creditOrder = 2),
        )

        val credits = resolveTrackArtistCredits(
            rawArtist = "Dua Lipa, Kaytranada feat. DaBaby",
            primaryArtistId = 1L,
            linkedArtists = listOf(main, feat, remixer),
            relationships = relationships,
        )

        assertEquals(
            listOf(
                TrackArtistCredit(id = 1L, name = "Dua Lipa", role = ArtistRole.PRIMARY),
                TrackArtistCredit(id = 2L, name = "DaBaby", role = ArtistRole.FEATURED),
                TrackArtistCredit(id = 3L, name = "Kaytranada", role = ArtistRole.REMIXER),
            ),
            credits,
        )
    }

    @Test
    fun singleLinkedKnownBandIsNotSplit() {
        val band = Artist(id = 42L, name = "Simon & Garfunkel", imageUrl = null)
        val rel = TrackArtist(trackId = 1L, artistId = 42L, role = ArtistRole.PRIMARY, creditOrder = 0)

        val credits = resolveTrackArtistCredits(
            rawArtist = "Simon & Garfunkel",
            primaryArtistId = 42L,
            linkedArtists = listOf(band),
            relationships = listOf(rel),
        )

        assertEquals(
            listOf(TrackArtistCredit(id = 42L, name = "Simon & Garfunkel", role = ArtistRole.PRIMARY)),
            credits,
        )
    }

    @Test
    fun unlinkedMultiArtistStringFallsBackToParsedCreditsWithoutLockingToFirstId() {
        val credits = resolveTrackArtistCredits(
            rawArtist = "The Weeknd, Playboi Carti feat. Madonna",
            primaryArtistId = 7L,
            linkedArtists = emptyList(),
            relationships = emptyList(),
        )

        assertEquals(
            listOf(
                TrackArtistCredit(id = null, name = "The Weeknd", role = ArtistRole.PRIMARY),
                TrackArtistCredit(id = null, name = "Playboi Carti", role = ArtistRole.PRIMARY),
                TrackArtistCredit(id = null, name = "Madonna", role = ArtistRole.FEATURED),
            ),
            credits,
        )
        assertEquals("The Weeknd", credits[0].navigationIdentifier)
        assertEquals("Playboi Carti", credits[1].navigationIdentifier)
        assertEquals("Madonna", credits[2].navigationIdentifier)
    }

    @Test
    fun partialSingleLinkExpandsAdditionalParsedCollaboratorsAndKeepsLinkedId() {
        val drake = Artist(id = 10L, name = "Drake", imageUrl = null)
        val rel = TrackArtist(trackId = 1L, artistId = 10L, role = ArtistRole.PRIMARY, creditOrder = 0)

        val credits = resolveTrackArtistCredits(
            rawArtist = "Drake feat. 21 Savage",
            primaryArtistId = 10L,
            linkedArtists = listOf(drake),
            relationships = listOf(rel),
        )

        assertEquals(
            listOf(
                TrackArtistCredit(id = 10L, name = "Drake", role = ArtistRole.PRIMARY),
                TrackArtistCredit(id = null, name = "21 Savage", role = ArtistRole.FEATURED),
            ),
            credits,
        )
    }

    @Test
    fun singleUnlinkedArtistUsesPrimaryArtistId() {
        val credits = resolveTrackArtistCredits(
            rawArtist = "Frank Ocean",
            primaryArtistId = 99L,
            linkedArtists = emptyList(),
            relationships = emptyList(),
        )

        assertEquals(
            listOf(TrackArtistCredit(id = 99L, name = "Frank Ocean", role = ArtistRole.PRIMARY)),
            credits,
        )
        assertEquals("id:99", credits[0].navigationIdentifier)
    }

    @Test
    fun blankArtistStringReturnsEmptyCredits() {
        val credits = resolveTrackArtistCredits(
            rawArtist = "   ",
            primaryArtistId = null,
            linkedArtists = emptyList(),
            relationships = emptyList(),
        )

        assertEquals(emptyList<TrackArtistCredit>(), credits)
    }
}
