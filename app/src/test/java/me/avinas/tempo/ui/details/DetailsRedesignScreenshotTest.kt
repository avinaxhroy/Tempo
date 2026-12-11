package me.avinas.tempo.ui.details

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.Star
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.TrackAudioFeatures
import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.data.stats.TrackDetails
import me.avinas.tempo.data.stats.TrackEngagement
import me.avinas.tempo.ui.components.ArtAtmosphereLayer
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** The detail screens' sections in order, over their atmosphere (DESIGN.md §0). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1000dp-xhdpi", application = Application::class)
class DetailsRedesignScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun cover(name: String, colors: IntArray): String {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = File(context.cacheDir, "$name.png")
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawRect(0f, 0f, 256f, 256f, Paint().apply { shader = LinearGradient(0f, 0f, 256f, 256f, colors, null, Shader.TileMode.CLAMP) })
        canvas.drawCircle(80f, 90f, 36f, Paint().apply { color = 0xFFFFE0A0.toInt() })
        canvas.drawRect(150f, 150f, 236f, 236f, Paint().apply { color = 0xFF111111.toInt() })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "file://${file.absolutePath}"
    }

    private fun settle() = repeat(4) {
        Thread.sleep(250)
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    fun song_page() {
        val art = cover("detail_song", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        val now = System.currentTimeMillis()
        val track = Track(id = 1, title = "Fillet Mignion", artist = "KR\$NA, Seedhe Maut, Raftaar", album = "Don't Try This At Home", duration = 214_000, albumArtUrl = art, spotifyId = null, musicbrainzId = null)
        val details = TrackDetails(track = track, playCount = 41, totalTimeMs = 128 * 60_000L, peakRank = 2, firstPlayed = now - 86_400_000L * 120, lastPlayed = now - 3_600_000, isFavorite = false, spotifyUrl = "https://open.spotify.com/track/x")
        val engagement = TrackEngagement(1, track.title, track.artist, 41, 128 * 60_000L, 86f, 30, 7, 4, 6, now, averagePauseCount = 0.4f, totalPauseCount = 15, longestPlayDurationMs = 214_000, shortestPlayDurationMs = 61_000, firstPlayedTimestamp = now - 86_400_000L * 120, uniqueSessionsCount = 22)
        val today = LocalDate.now()
        val history = (0 until 30).map { i -> DailyListening(today.minusDays(29L - i).toString(), (i * 7) % 5, ((i * 13) % 9) * 3 * 60_000L, 1, 1) }
        val audio = TrackAudioFeatures(0.82f, 0.71f, 0.46f, 96f, 0.08f, 0f, 0.21f, 0.12f, -5f, 7, 0, 4)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "song") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(art, Color.Gray)
                    Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
                        SongHeroEditorialStage(
                            trackDetails = details, dominantColor = Color(0xFFB23A1E), previewUrl = "x", isPlayingPreview = false,
                            previewProgress = 0f, previewPositionMs = 0, onTogglePreview = {}, onNavigateToArtist = {}, onNavigateToAlbum = { _, _ -> },
                            onEditTitle = {}, onEditCover = {}, genre = "Desi Hip Hop", releaseYear = 2023, recordLabel = "Kalamkaar",
                            artists = listOf(TrackArtistCredit(1, "KR\$NA"), TrackArtistCredit(2, "Seedhe Maut")),
                        )
                        RelationshipCard(
                            heading = "You and this song", plays = 41, phrase = "2h 8m listened · since Aug 12, 2026", glow = Color(0xFFB23A1E),
                            history = history,
                            standing = listOf(
                                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "Steady Favorite"),
                                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "86% finished on average"),
                                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "#2 · Top 5 in library"),
                                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "Usually at 11 PM"),
                            ),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { AcousticDNASpecSheet(audio, null) }
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PlaybackFidelitySection(engagement) }
                    }
                }
            }
        }
        settle()
        compose.onNodeWithTag("song").captureRoboImage("build/outputs/roborazzi/liner_detail_song_page.png")
    }

    @Test
    @Config(qualifiers = "w411dp-h1300dp-xhdpi")
    fun artist_page() = renderArtist("page") {
        ArtistHeroSection(it, onRefreshImage = {})
        RelationshipCard(
            heading = "You and this artist", plays = 596, phrase = "40h listened · since Nov 5, 2025", glow = Color(0xFFC62828),
            standing = listOf(
                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "Top 5% Artist"),
                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "82 unique songs"),
                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "6-day streak"),
                StandingFact(androidx.compose.material.icons.Icons.Rounded.Star, "Usually at 11 PM"),
            ),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { TopSongsPanel(it.topSongs, {}) }
    }

    @Test
    fun song_hero() {
        val art = cover("detail_song", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        val now = System.currentTimeMillis()
        val track = Track(id = 1, title = "Fillet Mignion", artist = "KR\$NA, Seedhe Maut, Raftaar", album = "Don't Try This At Home", duration = 214_000, albumArtUrl = art, spotifyId = null, musicbrainzId = null)
        val details = TrackDetails(track = track, playCount = 41, totalTimeMs = 128 * 60_000L, peakRank = 2, firstPlayed = now - 86_400_000L * 120, lastPlayed = now - 3_600_000, isFavorite = false, spotifyUrl = "https://open.spotify.com/track/x")
        val engagement = TrackEngagement(1, track.title, track.artist, 41, 128 * 60_000L, 86f, 30, 7, 4, 6, now, averagePauseCount = 0.4f, totalPauseCount = 15, longestPlayDurationMs = 214_000, shortestPlayDurationMs = 61_000, firstPlayedTimestamp = now - 86_400_000L * 120, uniqueSessionsCount = 22)
        val today = LocalDate.now()
        val history = (0 until 30).map { i -> DailyListening(today.minusDays(29L - i).toString(), (i * 7) % 5, ((i * 13) % 9) * 3 * 60_000L, 1, 1) }
        val audio = TrackAudioFeatures(0.82f, 0.71f, 0.46f, 96f, 0.08f, 0f, 0.21f, 0.12f, -5f, 7, 0, 4)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "song") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(art, Color.Gray)
                    Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
                        SongHeroEditorialStage(
                            trackDetails = details, dominantColor = Color(0xFFB23A1E), previewUrl = "x", isPlayingPreview = false,
                            previewProgress = 0f, previewPositionMs = 0, onTogglePreview = {}, onNavigateToArtist = {}, onNavigateToAlbum = { _, _ -> },
                            onEditTitle = {}, onEditCover = {}, genre = "Desi Hip Hop", releaseYear = 2023, recordLabel = "Kalamkaar",
                            artists = listOf(TrackArtistCredit(1, "KR\$NA"), TrackArtistCredit(2, "Seedhe Maut")),
                        )
                    }
                }
            }
        }
        settle()
        compose.onNodeWithTag("song").captureRoboImage("build/outputs/roborazzi/liner_detail_song_hero.png")
    }

    @Test
    fun song_acoustic() {
        val art = cover("detail_song", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        val now = System.currentTimeMillis()
        val track = Track(id = 1, title = "Fillet Mignion", artist = "KR\$NA, Seedhe Maut, Raftaar", album = "Don't Try This At Home", duration = 214_000, albumArtUrl = art, spotifyId = null, musicbrainzId = null)
        val details = TrackDetails(track = track, playCount = 41, totalTimeMs = 128 * 60_000L, peakRank = 2, firstPlayed = now - 86_400_000L * 120, lastPlayed = now - 3_600_000, isFavorite = false, spotifyUrl = "https://open.spotify.com/track/x")
        val engagement = TrackEngagement(1, track.title, track.artist, 41, 128 * 60_000L, 86f, 30, 7, 4, 6, now, averagePauseCount = 0.4f, totalPauseCount = 15, longestPlayDurationMs = 214_000, shortestPlayDurationMs = 61_000, firstPlayedTimestamp = now - 86_400_000L * 120, uniqueSessionsCount = 22)
        val today = LocalDate.now()
        val history = (0 until 30).map { i -> DailyListening(today.minusDays(29L - i).toString(), (i * 7) % 5, ((i * 13) % 9) * 3 * 60_000L, 1, 1) }
        val audio = TrackAudioFeatures(0.82f, 0.71f, 0.46f, 96f, 0.08f, 0f, 0.21f, 0.12f, -5f, 7, 0, 4)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "song") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(art, Color.Gray)
                    Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
                        Box(Modifier.padding(horizontal = 16.dp)) { AcousticDNASpecSheet(audio, null) }
                    }
                }
            }
        }
        settle()
        compose.onNodeWithTag("song").captureRoboImage("build/outputs/roborazzi/liner_detail_song_acoustic.png")
    }

    @Test
    fun song_fidelity() {
        val art = cover("detail_song", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        val now = System.currentTimeMillis()
        val track = Track(id = 1, title = "Fillet Mignion", artist = "KR\$NA, Seedhe Maut, Raftaar", album = "Don't Try This At Home", duration = 214_000, albumArtUrl = art, spotifyId = null, musicbrainzId = null)
        val details = TrackDetails(track = track, playCount = 41, totalTimeMs = 128 * 60_000L, peakRank = 2, firstPlayed = now - 86_400_000L * 120, lastPlayed = now - 3_600_000, isFavorite = false, spotifyUrl = "https://open.spotify.com/track/x")
        val engagement = TrackEngagement(1, track.title, track.artist, 41, 128 * 60_000L, 86f, 30, 7, 4, 6, now, averagePauseCount = 0.4f, totalPauseCount = 15, longestPlayDurationMs = 214_000, shortestPlayDurationMs = 61_000, firstPlayedTimestamp = now - 86_400_000L * 120, uniqueSessionsCount = 22)
        val today = LocalDate.now()
        val history = (0 until 30).map { i -> DailyListening(today.minusDays(29L - i).toString(), (i * 7) % 5, ((i * 13) % 9) * 3 * 60_000L, 1, 1) }
        val audio = TrackAudioFeatures(0.82f, 0.71f, 0.46f, 96f, 0.08f, 0f, 0.21f, 0.12f, -5f, 7, 0, 4)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "song") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(art, Color.Gray)
                    Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
                        Box(Modifier.padding(horizontal = 16.dp)) { PlaybackFidelitySection(engagement) }
                    }
                }
            }
        }
        settle()
        compose.onNodeWithTag("song").captureRoboImage("build/outputs/roborazzi/liner_detail_song_fidelity.png")
    }

    @Test
    fun song_streaming() {
        val art = cover("detail_song", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        val now = System.currentTimeMillis()
        val track = Track(id = 1, title = "Fillet Mignion", artist = "KR\$NA, Seedhe Maut, Raftaar", album = "Don't Try This At Home", duration = 214_000, albumArtUrl = art, spotifyId = null, musicbrainzId = null)
        val details = TrackDetails(track = track, playCount = 41, totalTimeMs = 128 * 60_000L, peakRank = 2, firstPlayed = now - 86_400_000L * 120, lastPlayed = now - 3_600_000, isFavorite = false, spotifyUrl = "https://open.spotify.com/track/x")
        val engagement = TrackEngagement(1, track.title, track.artist, 41, 128 * 60_000L, 86f, 30, 7, 4, 6, now, averagePauseCount = 0.4f, totalPauseCount = 15, longestPlayDurationMs = 214_000, shortestPlayDurationMs = 61_000, firstPlayedTimestamp = now - 86_400_000L * 120, uniqueSessionsCount = 22)
        val today = LocalDate.now()
        val history = (0 until 30).map { i -> DailyListening(today.minusDays(29L - i).toString(), (i * 7) % 5, ((i * 13) % 9) * 3 * 60_000L, 1, 1) }
        val audio = TrackAudioFeatures(0.82f, 0.71f, 0.46f, 96f, 0.08f, 0f, 0.21f, 0.12f, -5f, 7, 0, 4)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "song") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(art, Color.Gray)
                    Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
                        Box(Modifier.padding(horizontal = 16.dp)) { StreamingHubSection("https://open.spotify.com/track/x", null, {}) }
                    }
                }
            }
        }
        settle()
        compose.onNodeWithTag("song").captureRoboImage("build/outputs/roborazzi/liner_detail_song_streaming.png")
    }


    private fun artistDetails(img: String) = me.avinas.tempo.data.stats.ArtistDetails(
        artist = me.avinas.tempo.data.local.entities.Artist(id = 7, name = "KR\$NA", imageUrl = img, genres = listOf("Desi Hip Hop")),
        listenersCount = 1_200_000,
        personalPlayCount = 596,
        personalTotalTimeMs = 40 * 3_600_000L,
        firstDiscovery = null,
        topSongs = me.avinas.tempo.ui.design.LinerFixtures.tracks.take(4),
        uniqueAlbumsPlayed = 9,
        uniqueTracksPlayed = 82,
        topGenres = listOf("Desi Hip Hop", "Rap"),
        firstListenedDate = System.currentTimeMillis() - 86_400_000L * 400,
        lastListenedDate = System.currentTimeMillis() - 3_600_000,
        listeningStreakDays = 6,
        peakListeningHour = 23,
    )

    private fun renderArtist(name: String, content: @androidx.compose.runtime.Composable (me.avinas.tempo.data.stats.ArtistDetails) -> Unit) {
        val img = cover("detail_artist", intArrayOf(0xFF0E0E0E.toInt(), 0xFFC62828.toInt(), 0xFF2A0A0A.toInt()))
        val details = artistDetails(img)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "artist") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(img, Color.Gray)
                    Column(Modifier.fillMaxSize().padding(top = 40.dp)) { content(details) }
                }
            }
        }
        settle()
        compose.onNodeWithTag("artist").captureRoboImage("build/outputs/roborazzi/liner_detail_artist_$name.png")
    }

    @Test fun artist_hero() = renderArtist("hero") { ArtistHeroSection(it, onRefreshImage = {}) }
    @Test fun artist_songs() = renderArtist("songs") { Box(Modifier.padding(horizontal = 16.dp)) { TopSongsPanel(it.topSongs, {}) } }
    @Test fun artist_album() = renderArtist("album") {
        Box(Modifier.padding(horizontal = 16.dp)) { TopAlbumCard(me.avinas.tempo.data.stats.TopAlbum("Don't Try This At Home", "KR\$NA", it.artist.imageUrl, 120, 9 * 3_600_000L, 14)) }
    }

    @Test
    @Config(qualifiers = "w411dp-h900dp-xhdpi")
    fun chrome() {
        val art = cover("detail_chrome", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "chrome") {
                Box(Modifier.fillMaxSize()) {
                    ArtAtmosphereLayer(art, Color.Gray)
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        DetailTopBar(title = "Fillet Mignion", subtitle = "KR\$NA", shareContentDescription = "Share", menuContentDescription = "More", onNavigateBack = {}, onShare = {}, onMenuClick = {})
                        DetailTopBar(showCollapsedTitle = true, title = "Fillet Mignion", subtitle = "KR\$NA", shareContentDescription = "Share", menuContentDescription = "More", onNavigateBack = {}, onShare = {}, onMenuClick = {})
                        HeroEditActions(listOf(
                            HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Star, "Edit title", {}),
                            HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Star, "Change cover", {}),
                        ))
                        HeroEditActions(listOf(
                            HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Star, "Rename artist", {}),
                            HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Star, "Change photo", {}),
                            HeroEditAction(androidx.compose.material.icons.Icons.Rounded.Star, "Refresh artist image", {}),
                        ))
                    }
                }
            }
        }
        settle()
        compose.onNodeWithTag("chrome").captureRoboImage("build/outputs/roborazzi/liner_detail_chrome.png")
    }
}
