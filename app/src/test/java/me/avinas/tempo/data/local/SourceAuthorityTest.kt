package me.avinas.tempo.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceAuthorityTest {

    @Test
    fun deezerXlsxExportHasFirstPartyExportAuthority() {
        assertEquals(
            70,
            SourceAuthority.rank("com.deezer.music.import.xlsx"),
        )
    }

    @Test
    fun appleMusicCsvExportHasFirstPartyExportAuthority() {
        assertEquals(
            70,
            SourceAuthority.rank("com.apple.android.music.import.csv"),
        )
        assertEquals(
            100,
            SourceAuthority.rank("com.apple.android.music"),
        )
    }

    @Test
    fun liveDeezerPlaybackStillOutranksImportedHistory() {
        assertEquals(
            100,
            SourceAuthority.rank("deezer.android.app"),
        )
    }

    @Test
    fun listenBrainzAuthoritySitsBetweenFirstPartyExportsAndLastFm() {
        val apiRank = SourceAuthority.rank("org.listenbrainz.import")
        val fileRank = SourceAuthority.rank("org.listenbrainz.import.file")
        assertEquals(55, apiRank)
        assertEquals(60, fileRank)
        assert(apiRank > SourceAuthority.rank("fm.last.import"))
        assert(fileRank < SourceAuthority.rank("com.spotify.music.import.json"))
        assert(fileRank < SourceAuthority.rank("com.spotify.music"))
    }

    @Test
    fun spotifyExtendedOutranksSpotifyBasicAccountData() {
        val extendedRank = SourceAuthority.rank("com.spotify.music.import.json")
        val basicRank = SourceAuthority.rank("com.spotify.music.import.json.basic")
        val liveRank = SourceAuthority.rank("com.spotify.music")
        assertEquals(70, extendedRank)
        assertEquals(65, basicRank)
        assertEquals(100, liveRank)
        assert(basicRank > SourceAuthority.rank("org.listenbrainz.import.file"))
        assert(basicRank > SourceAuthority.rank("fm.last.import"))
    }
}
