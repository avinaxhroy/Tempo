package me.avinas.tempo.ui.navigation

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ArtistDetailsNavigationTest {

    @Test
    fun `artist query round trips ampersands and spaces`() {
        val artistName = "Echo & The Bunnymen"
        val route = Screen.ArtistDetails.createRouteByName(artistName)
        val uri = Uri.parse("app://tempo/$route")

        assertEquals(artistName, uri.getQueryParameter("artistName"))
    }

    @Test
    fun `artist query preserves a literal plus sign`() {
        val artistName = "Florence + The Machine"
        val route = Screen.ArtistDetails.createRouteByName(artistName)
        val uri = Uri.parse("app://tempo/$route")

        assertEquals(artistName, uri.getQueryParameter("artistName"))
    }

    @Test
    fun `artist query preserves unicode punctuation and percent signs`() {
        val artistName = "Björk 100% [Live]"
        val route = Screen.ArtistDetails.createRouteByName(artistName)
        val uri = Uri.parse("app://tempo/$route")

        assertEquals(artistName, uri.getQueryParameter("artistName"))
    }
}
