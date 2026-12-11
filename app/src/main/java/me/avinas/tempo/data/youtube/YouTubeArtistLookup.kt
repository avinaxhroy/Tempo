package me.avinas.tempo.data.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.utils.ArtistParser
import me.avinas.tempo.utils.LibrarySearch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds the real artist of a YouTube video from its public oEmbed record (no key, no account).
 *
 * Used only when the user asks Tempo to fix songs filed under a placeholder artist such as
 * "Release": every one of those songs came from YouTube and kept its video id, and the video's
 * channel names the artist far more reliably than a title search can.
 */
@Singleton
class YouTubeArtistLookup @Inject constructor(private val client: OkHttpClient) {

    data class VideoInfo(val title: String?, val channel: String?)

    /** Null when the video is gone, private, or the network failed. */
    suspend fun lookup(videoId: String): VideoInfo? = withContext(Dispatchers.IO) {
        val url = "https://www.youtube.com/oembed".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("url", "https://www.youtube.com/watch?v=$videoId")
            .build()
        runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = JSONObject(response.body?.string() ?: return@use null)
                VideoInfo(json.optString("title").takeIf { it.isNotBlank() }, json.optString("author_name").takeIf { it.isNotBlank() })
            }
        }.getOrNull()
    }
}

/** Turns a video's channel and title into an artist credit, with how sure we are. */
object YouTubeCreditParser {

    enum class Confidence { HIGH, MEDIUM, LOW }

    data class Suggestion(val artist: String, val confidence: Confidence)

    // YouTube's auto-generated artist channels: "Artist - Topic" (localized).
    private val TOPIC_SUFFIXES = listOf(
        " - topic", " - thema", " - thème", " - theme", " - sujet", " - tema", " - argomento",
        " - тема", " - トピック", " - 주제", " - temat", " - téma", " - konu",
    )
    private val TITLE_SEPARATORS = listOf(" - ", " – ", " — ")

    fun suggest(info: YouTubeArtistLookup.VideoInfo, trackTitle: String): Suggestion? {
        val channel = info.channel?.trim().orEmpty()
        topicArtist(channel)?.let { return usable(it, Confidence.HIGH) }

        // "Artist - Song (Official Video)" on a label or VEVO channel.
        val fromTitle = info.title?.let { artistFromTitle(it, trackTitle) }
        if (fromTitle != null) return usable(fromTitle, Confidence.MEDIUM)

        val vevo = channel.removeSuffix("VEVO").takeIf { it != channel && it.isNotBlank() }
        return usable(vevo ?: channel, Confidence.LOW)
    }

    internal fun topicArtist(channel: String): String? {
        val trimmed = channel.trim().removeSuffix(".")
        val suffix = TOPIC_SUFFIXES.firstOrNull { trimmed.length > it.length && trimmed.endsWith(it, ignoreCase = true) }
            ?: return null
        return trimmed.dropLast(suffix.length).trim()
    }

    internal fun artistFromTitle(videoTitle: String, trackTitle: String): String? {
        val wanted = LibrarySearch.fold(ArtistParser.cleanTrackTitle(trackTitle))
        if (wanted.isEmpty()) return null
        for (separator in TITLE_SEPARATORS) {
            val index = videoTitle.indexOf(separator)
            if (index <= 0) continue
            val left = videoTitle.substring(0, index).trim()
            val right = LibrarySearch.fold(videoTitle.substring(index + separator.length))
            if (right.isNotEmpty() && (right.contains(wanted) || wanted.contains(right))) return left
        }
        return null
    }

    private fun usable(name: String, confidence: Confidence): Suggestion? {
        val clean = name.trim()
        if (clean.isEmpty() || ArtistParser.isPlaceholderArtistName(clean) || ArtistParser.isUnknownArtist(clean)) return null
        return Suggestion(clean, confidence)
    }
}
