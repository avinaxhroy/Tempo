package me.avinas.tempo.data.remote.listenbrainz

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.util.Locale

@JsonClass(generateAdapter = true)
data class ListenBrainzListensResponse(
    val payload: ListenBrainzListensPayload? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzListensPayload(
    val count: Int? = null,
    @Json(name = "user_id") val userId: String? = null,
    @Json(name = "latest_listen_ts") val latestListenTs: Long? = null,
    @Json(name = "oldest_listen_ts") val oldestListenTs: Long? = null,
    val listens: List<ListenBrainzListen>? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzListen(
    @Json(name = "listened_at") val listenedAt: Long? = null,
    @Json(name = "inserted_at") val insertedAt: Long? = null,
    @Json(name = "recording_msid") val recordingMsid: String? = null,
    @Json(name = "track_metadata") val trackMetadata: ListenBrainzTrackMetadata? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzTrackMetadata(
    @Json(name = "artist_name") val artistName: String? = null,
    @Json(name = "track_name") val trackName: String? = null,
    @Json(name = "release_name") val releaseName: String? = null,
    @Json(name = "additional_info") val additionalInfo: ListenBrainzAdditionalInfo? = null,
    @Json(name = "mbid_mapping") val mbidMapping: ListenBrainzMbidMapping? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzAdditionalInfo(
    @Json(name = "duration_ms") val durationMs: Long? = null,
    val duration: Long? = null,
    @Json(name = "recording_mbid") val recordingMbid: String? = null,
    @Json(name = "release_mbid") val releaseMbid: String? = null,
    @Json(name = "artist_mbids") val artistMbids: List<String>? = null,
    @Json(name = "spotify_id") val spotifyId: String? = null,
    @Json(name = "media_player") val mediaPlayer: String? = null,
    @Json(name = "submission_client") val submissionClient: String? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzMappedArtist(
    @Json(name = "artist_mbid") val artistMbid: String? = null,
    @Json(name = "artist_credit_name") val artistCreditName: String? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzMbidMapping(
    @Json(name = "recording_mbid") val recordingMbid: String? = null,
    @Json(name = "release_mbid") val releaseMbid: String? = null,
    @Json(name = "caa_id") val caaId: Long? = null,
    @Json(name = "caa_release_mbid") val caaReleaseMbid: String? = null,
    @Json(name = "artist_mbids") val artistMbids: List<String>? = null,
    val artists: List<ListenBrainzMappedArtist>? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzListenCountResponse(
    val payload: ListenBrainzListenCountPayload? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzListenCountPayload(
    val count: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzValidateTokenResponse(
    val code: Int? = null,
    val message: String? = null,
    val valid: Boolean? = null,
    @Json(name = "user_name") val userName: String? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzTopRecordingsResponse(
    val payload: ListenBrainzTopRecordingsPayload? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzTopRecordingsPayload(
    val recordings: List<ListenBrainzTopRecording>? = null,
    @Json(name = "total_recording_count") val totalRecordingCount: Int? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzTopRecording(
    @Json(name = "artist_name") val artistName: String? = null,
    @Json(name = "track_name") val trackName: String? = null,
    @Json(name = "recording_mbid") val recordingMbid: String? = null,
    @Json(name = "listen_count") val listenCount: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzFeedbackResponse(
    val count: Int? = null,
    @Json(name = "total_count") val totalCount: Int? = null,
    val feedback: List<ListenBrainzFeedbackItem>? = null,
)

@JsonClass(generateAdapter = true)
data class ListenBrainzFeedbackItem(
    val score: Int? = null,
    @Json(name = "recording_mbid") val recordingMbid: String? = null,
    @Json(name = "recording_msid") val recordingMsid: String? = null,
    @Json(name = "track_metadata") val trackMetadata: ListenBrainzTrackMetadata? = null,
)

/**
 * Pure input and payload sanitizer for ListenBrainz API responses and export files.
 *
 * Defends against path/header injection, malformed MBIDs/URLs, hostile timestamps that would
 * corrupt delta-encoded archive blobs, and oversized strings from untrusted exports.
 */
object ListenBrainzSanitizer {
    /** 2000-01-01T00:00:00Z — avoids pre-digital junk and prevents 68-year Int delta overflow. */
    const val MIN_VALID_EPOCH_SEC = 946_684_800L

    /** 24-hour tolerance for client clock skew. */
    const val MAX_FUTURE_SLACK_SEC = 86_400L

    const val MIN_DURATION_MS = 1_000L
    const val MAX_DURATION_MS = 86_400_000L
    const val MAX_STRING_LENGTH = 500
    const val MAX_USERNAME_LENGTH = 64

    private val TOKEN_REGEX = Regex("^[A-Za-z0-9._-]{16,128}$")
    private val UUID_REGEX =
        Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val SPOTIFY_ID_REGEX = Regex("^[A-Za-z0-9]{22}$")
    private val SPOTIFY_URL_REGEX =
        Regex("^https?://open\\.spotify\\.com/track/([A-Za-z0-9]{22})(?:[/?#].*)?$")

    fun sanitizeUsername(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_USERNAME_LENGTH) return null
        if (trimmed.contains("..")) return null
        for (ch in trimmed) {
            if (ch.code < 0x20 || ch.code == 0x7F) return null
            if (ch == '/' || ch == '\\' || ch == '?' || ch == '#' || ch == '%' || ch == '@') {
                return null
            }
        }
        return trimmed
    }

    fun sanitizeToken(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        return if (TOKEN_REGEX.matches(trimmed)) trimmed else null
    }

    fun sanitizeUuid(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        return if (UUID_REGEX.matches(trimmed)) trimmed.lowercase(Locale.ROOT) else null
    }

    fun extractSpotifyTrackId(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        if (SPOTIFY_ID_REGEX.matches(trimmed)) return trimmed
        if (trimmed.startsWith("spotify:track:")) {
            val candidate = trimmed.removePrefix("spotify:track:")
            return if (SPOTIFY_ID_REGEX.matches(candidate)) candidate else null
        }
        val match = SPOTIFY_URL_REGEX.matchEntire(trimmed)
        return match?.groupValues?.getOrNull(1)
    }

    fun buildCoverArtUrl(
        caaReleaseMbid: String?,
        caaId: Long?,
    ): String? {
        if (caaId != null && caaId <= 0L) return null
        val validUuid = sanitizeUuid(caaReleaseMbid) ?: return null
        return "https://coverartarchive.org/release/$validUuid/front-500"
    }

    fun sanitizeText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val sb = StringBuilder(minOf(raw.length, MAX_STRING_LENGTH))
        for (ch in raw) {
            if (sb.length >= MAX_STRING_LENGTH) break
            if (ch.code < 0x20 || ch.code == 0x7F) {
                if (ch == '\t' || ch == '\n' || ch == '\r') sb.append(' ')
            } else {
                sb.append(ch)
            }
        }
        val cleaned = sb.toString().trim()
        return cleaned.ifEmpty { null }
    }

    fun sanitizeTimestampSec(
        epochSec: Long?,
        nowMs: Long = System.currentTimeMillis(),
    ): Long? {
        if (epochSec == null) return null
        val maxValidSec = (nowMs / 1000L) + MAX_FUTURE_SLACK_SEC
        return if (epochSec in MIN_VALID_EPOCH_SEC..maxValidSec) epochSec else null
    }

    fun sanitizeDurationMs(
        durationMs: Long?,
        durationSec: Long?,
    ): Long? {
        val resolvedMs =
            when {
                durationMs != null && durationMs > 0L -> durationMs
                durationSec != null && durationSec > 0L -> {
                    if (durationSec > MAX_DURATION_MS / 1000L) MAX_DURATION_MS else durationSec * 1000L
                }
                else -> return null
            }
        if (resolvedMs < MIN_DURATION_MS) return null
        return resolvedMs.coerceAtMost(MAX_DURATION_MS)
    }

    fun normalizedTrackKey(
        artist: String,
        title: String,
    ): String = "${artist.lowercase(Locale.ROOT).trim()}|${title.lowercase(Locale.ROOT).trim()}"
}
