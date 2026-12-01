package me.avinas.tempo.data.spotify

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * Spotify data export JSON models.
 *
 * Spotify allows users to request their data export from account settings.
 * The export includes streaming history in two formats:
 *
 * 1. StreamingHistory*.json (older format, array of objects)
 * 2. endsong_*.json (newer format, one JSON object per line / ndjson)
 *
 * These models support both formats.
 */

private const val SPOTIFY_TRACK_PREFIX = "spotify:track:"

internal fun extractSpotifyTrackId(trackUri: String?): String? {
    if (trackUri.isNullOrEmpty()) return null
    val len = trackUri.length
    var start = 0
    var end = len
    while (start < end && trackUri[start] <= ' ') start++
    while (end > start && trackUri[end - 1] <= ' ') end--
    if (end - start <= SPOTIFY_TRACK_PREFIX.length) return null
    if (!trackUri.regionMatches(start, SPOTIFY_TRACK_PREFIX, 0, SPOTIFY_TRACK_PREFIX.length)) return null
    var idStart = start + SPOTIFY_TRACK_PREFIX.length
    while (idStart < end && trackUri[idStart] <= ' ') idStart++
    val idLen = end - idStart
    if (idLen == 0 || idLen > 64) return null
    for (i in idStart until end) {
        val ch = trackUri[i]
        val ok = (ch in '0'..'9') || (ch in 'A'..'Z') || (ch in 'a'..'z')
        if (!ok) return null
    }
    return trackUri.substring(idStart, end)
}

@JsonClass(generateAdapter = true)
data class SpotifyStreamingHistoryEntry(
    @Json(name = "endTime") val endTime: String,
    @Json(name = "artistName") val artistName: String?,
    @Json(name = "trackName") val trackName: String?,
    @Json(name = "albumName") val albumName: String?,
    @Json(name = "trackUri") val trackUri: String?,
    @Json(name = "msPlayed") val msPlayed: Long?
) {
    val spotifyTrackId: String?
        get() = extractSpotifyTrackId(trackUri)

    val endTimeMillis: Long
        get() = parseSpotifyTimestamp(endTime)
}

@JsonClass(generateAdapter = true)
data class SpotifyEndsongEntry(
    @Json(name = "ts") val timestamp: String?,
    @Json(name = "platform") val platform: String?,
    @Json(name = "ms_played") val msPlayed: Long?,
    @Json(name = "conn_country") val connCountry: String?,
    @Json(name = "master_metadata_track_name") val trackName: String?,
    @Json(name = "master_metadata_album_artist_name") val artistName: String?,
    @Json(name = "master_metadata_album_album_name") val albumName: String?,
    @Json(name = "spotify_track_uri") val trackUri: String?,
    @Json(name = "episode_name") val episodeName: String?,
    @Json(name = "episode_show_name") val episodeShowName: String?,
    @Json(name = "spotify_episode_uri") val episodeUri: String?,
    @Json(name = "audiobook_title") val audiobookTitle: String? = null,
    @Json(name = "audiobook_uri") val audiobookUri: String? = null,
    @Json(name = "audiobook_chapter_uri") val audiobookChapterUri: String? = null,
    @Json(name = "audiobook_chapter_title") val audiobookChapterTitle: String? = null,
    @Json(name = "reason_start") val reasonStart: String? = null,
    @Json(name = "reason_end") val reasonEnd: String? = null,
    @Json(name = "shuffle") val shuffle: Boolean? = null,
    @Json(name = "skipped") val skipped: Boolean? = null,
    @Json(name = "offline") val offline: Boolean? = null,
    @Json(name = "offline_timestamp") val offlineTimestamp: Long? = null,
    @Json(name = "incognito_mode") val incognitoMode: Boolean? = null
) {
    val spotifyTrackId: String?
        get() = extractSpotifyTrackId(trackUri)

    val timestampMillis: Long
        get() = parseSpotifyTimestamp(timestamp)

    val isPodcast: Boolean
        get() = !episodeUri.isNullOrBlank() || !episodeName.isNullOrBlank() || !episodeShowName.isNullOrBlank()

    val isAudiobook: Boolean
        get() = !audiobookUri.isNullOrBlank() ||
            !audiobookChapterUri.isNullOrBlank() ||
            !audiobookTitle.isNullOrBlank() ||
            !audiobookChapterTitle.isNullOrBlank()

    val wasCompleted: Boolean
        get() = reasonEnd == "trackdone" || (msPlayed ?: 0) > 30000
}

@JsonClass(generateAdapter = true)
data class SpotifyPlaylistEntry(
    @Json(name = "name") val name: String?,
    @Json(name = "lastModifiedDate") val lastModifiedDate: String?,
    @Json(name = "items") val items: List<SpotifyPlaylistItem>?,
    @Json(name = "description") val description: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyPlaylistItem(
    @Json(name = "track") val track: SpotifyPlaylistTrack?,
    @Json(name = "episode") val episode: SpotifyPlaylistEpisode?,
    @Json(name = "addedDate") val addedDate: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyPlaylistTrack(
    @Json(name = "trackName") val trackName: String?,
    @Json(name = "artistName") val artistName: String?,
    @Json(name = "albumName") val albumName: String?,
    @Json(name = "trackUri") val trackUri: String?
) {
    val spotifyTrackId: String?
        get() = extractSpotifyTrackId(trackUri)
}

@JsonClass(generateAdapter = true)
data class SpotifyPlaylistEpisode(
    @Json(name = "episodeName") val episodeName: String?,
    @Json(name = "episodeShowName") val episodeShowName: String?,
    @Json(name = "episodeUri") val episodeUri: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyYourLibrary(
    @Json(name = "tracks") val tracks: List<SpotifyLibraryTrack>?,
    @Json(name = "albums") val albums: List<SpotifyLibraryAlbum>?,
    @Json(name = "artists") val artists: List<SpotifyLibraryArtist>?,
    @Json(name = "episodes") val episodes: List<SpotifyLibraryEpisode>?,
    @Json(name = "shows") val shows: List<SpotifyLibraryShow>?
)

@JsonClass(generateAdapter = true)
data class SpotifyLibraryTrack(
    @Json(name = "trackName") val trackName: String?,
    @Json(name = "artistName") val artistName: String?,
    @Json(name = "albumName") val albumName: String?,
    @Json(name = "trackUri") val trackUri: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyLibraryAlbum(
    @Json(name = "albumName") val albumName: String?,
    @Json(name = "artistName") val artistName: String?,
    @Json(name = "albumUri") val albumUri: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyLibraryArtist(
    @Json(name = "artistName") val artistName: String?,
    @Json(name = "artistUri") val artistUri: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyLibraryEpisode(
    @Json(name = "episodeName") val episodeName: String?,
    @Json(name = "episodeShowName") val episodeShowName: String?,
    @Json(name = "episodeUri") val episodeUri: String?
)

@JsonClass(generateAdapter = true)
data class SpotifyLibraryShow(
    @Json(name = "showName") val showName: String?,
    @Json(name = "showUri") val showUri: String?
)

// Legacy "StreamingHistory*.json" files (Spotify's basic account-data export)
// use a space-separated local timestamp. Depending on the export revision the
// seconds are present ("2024-01-15 14:30:00") or absent ("2024-01-15 14:30").
// DateTimeFormatter is thread-safe, so these are built once and reused.
private val LEGACY_TIMESTAMP_FORMATTERS = listOf(
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT),
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)
)

internal fun parseSpotifyTimestamp(value: String?): Long {
    if (value.isNullOrEmpty()) return 0L
    val trimmed = trimIfNeeded(value)
    if (trimmed.isEmpty()) return 0L

    // Zero-allocation fast path for the exact formats Spotify emits across
    // Extended ("YYYY-MM-DDTHH:MM:SSZ") and Account Data ("YYYY-MM-DD HH:MM" / "YYYY-MM-DD HH:MM:SS").
    val fast = parseIsoOrLegacyAsciiUtc(trimmed)
    if (fast != Long.MIN_VALUE) return fast

    val hasT = trimmed.indexOf('T') >= 0
    if (hasT) {
        try {
            return Instant.parse(trimmed).toEpochMilli()
        } catch (_: DateTimeParseException) {}

        try {
            return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {}

        try {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        } catch (_: DateTimeParseException) {}
    } else {
        for (formatter in LEGACY_TIMESTAMP_FORMATTERS) {
            try {
                return LocalDateTime.parse(trimmed, formatter)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            } catch (_: DateTimeParseException) {}
        }
    }

    return 0L
}

private fun trimIfNeeded(value: String): String {
    val len = value.length
    if (len == 0) return value
    return if (value[0] <= ' ' || value[len - 1] <= ' ') value.trim() else value
}

private fun parse2Digits(s: String, offset: Int): Int {
    val d0 = s[offset].code - '0'.code
    val d1 = s[offset + 1].code - '0'.code
    if ((d0 or d1) < 0 || d0 > 9 || d1 > 9) return -1
    return d0 * 10 + d1
}

private fun parse4Digits(s: String, offset: Int): Int {
    val hi = parse2Digits(s, offset)
    val lo = parse2Digits(s, offset + 2)
    if (hi < 0 || lo < 0) return -1
    return hi * 100 + lo
}

/**
 * Allocation-free UTC parser for the fixed-width timestamps Spotify emits:
 * - `"YYYY-MM-DDTHH:MM:SSZ"` (length 20)
 * - `"YYYY-MM-DD HH:MM:SS"` / `"YYYY-MM-DDTHH:MM:SS"` (length 19)
 * - `"YYYY-MM-DD HH:MM"` (length 16)
 * Returns [Long.MIN_VALUE] if the string does not match one of these layouts.
 */
private fun parseIsoOrLegacyAsciiUtc(s: String): Long {
    val len = s.length
    val hasSeconds: Boolean
    when (len) {
        20 -> {
            if (s[10] != 'T' || s[19] != 'Z') return Long.MIN_VALUE
            hasSeconds = true
        }
        19 -> {
            val c10 = s[10]
            if (c10 != ' ' && c10 != 'T') return Long.MIN_VALUE
            hasSeconds = true
        }
        16 -> {
            if (s[10] != ' ') return Long.MIN_VALUE
            hasSeconds = false
        }
        else -> return Long.MIN_VALUE
    }
    if (s[4] != '-' || s[7] != '-' || s[13] != ':') return Long.MIN_VALUE
    if (hasSeconds && s[16] != ':') return Long.MIN_VALUE

    val year = parse4Digits(s, 0)
    val month = parse2Digits(s, 5)
    val day = parse2Digits(s, 8)
    val hour = parse2Digits(s, 11)
    val minute = parse2Digits(s, 14)
    val second = if (hasSeconds) parse2Digits(s, 17) else 0
    if (year < 0 || month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
        return Long.MIN_VALUE
    }
    val maxDay = when (month) {
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        else -> 31
    }
    if (day > maxDay) return Long.MIN_VALUE

    // Howard Hinnant civil-to-epoch-days algorithm (1970-01-01 == 0)
    val y = if (month <= 2) year - 1 else year
    val era = if (y >= 0) y / 400 else (y - 399) / 400
    val yoe = y - era * 400
    val doy = (153 * (month + if (month > 2) -3 else 9) + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    val epochDays = era.toLong() * 146_097L + doe.toLong() - 719_468L
    val secOfDay = hour * 3_600L + minute * 60L + second
    return epochDays * 86_400_000L + secOfDay * 1_000L
}
