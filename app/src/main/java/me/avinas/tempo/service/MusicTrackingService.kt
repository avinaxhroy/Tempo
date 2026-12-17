package me.avinas.tempo.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.avinas.tempo.MainActivity
import me.avinas.tempo.R
import me.avinas.tempo.data.AppTrackingPolicy
import me.avinas.tempo.data.DefaultMusicApps
import me.avinas.tempo.data.TrackingDecision
import me.avinas.tempo.data.analytics.AnalyticsDailyReporter
import me.avinas.tempo.data.local.dao.ManualContentMarkDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.ManualContentMark
import me.avinas.tempo.data.local.entities.ManualContentRuleResolver
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.data.preferences.TrackingRulesPreferences.ContentOverrideType
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.EnrichedMetadataRepository
import me.avinas.tempo.data.repository.ListeningRepository
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.RoomStatsRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackAliasRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.receiver.BatteryStateReceiver
import me.avinas.tempo.utils.AlbumNameResolver
import me.avinas.tempo.utils.BatteryUtils
import me.avinas.tempo.utils.ForegroundNotificationGuard
import me.avinas.tempo.utils.PermissionUtils
import me.avinas.tempo.utils.TrackCandidate
import me.avinas.tempo.utils.TrackMatcher
import me.avinas.tempo.widget.utils.onListeningEventPersisted
import me.avinas.tempo.worker.EnrichmentWorker
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Captures listening events from music apps: notification callbacks are the primary source and
 * MediaSessionManager playback state the fallback, with play, pause, skip and resume folded into
 * an accurate listening duration.
 *
 * Dependencies arrive through a manual Hilt EntryPoint because NotificationListenerService is
 * managed by the system lifecycle.
 */
class MusicTrackingService : NotificationListenerService() {
    /** Entry point for dependency injection outside Fragment/Activity lifecycle. */
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface MusicTrackingServiceEntryPoint {
        fun trackRepository(): TrackRepository

        fun listeningRepository(): ListeningRepository

        fun enrichedMetadataRepository(): EnrichedMetadataRepository

        fun statsRepository(): StatsRepository

        fun artistLinkingService(): ArtistLinkingService

        fun trackAliasRepository(): TrackAliasRepository

        fun userPreferencesDao(): UserPreferencesDao

        fun manualContentMarkDao(): ManualContentMarkDao

        fun appPreferenceDao(): me.avinas.tempo.data.local.dao.AppPreferenceDao

        fun detectedAppDao(): me.avinas.tempo.data.local.dao.DetectedAppDao

        fun refreshCoordinator(): RefreshCoordinator

        fun analyticsDailyReporter(): AnalyticsDailyReporter

        fun trackSegmentReplayDao(): me.avinas.tempo.data.local.dao.TrackSegmentReplayDao

        fun albumDao(): me.avinas.tempo.data.local.dao.AlbumDao
    }

    companion object {
        private const val TAG = "MusicTrackingService"
        private const val CHANNEL_ID = "tempo_tracking_channel"

        /**
         * Every channel a tracking notification can name: the active-tracking channel and the
         * silent channel used while idle or paused for battery.
         *
         * Both must exist before promoting to foreground, because the framework validates the
         * posted notification's channel asynchronously and kills the process if it is missing.
         */
        private val TRACKING_CHANNEL_IDS = listOf(CHANNEL_ID, CHANNEL_ID + "_silent")
        private const val NOTIFICATION_ID = 1001

        /** Sent by [BatteryStateReceiver] to trigger a re-scan of active media sessions. */
        const val ACTION_BATTERY_RECOVERED = "me.avinas.tempo.ACTION_BATTERY_RECOVERED"

        @Volatile
        private var liveInstance: java.lang.ref.WeakReference<MusicTrackingService>? = null

        /**
         * Probes the live service instance (if running in this process) to confirm its
         * NotificationListener token is still accepted by the system and MediaSessionManager is armed.
         */
        fun verifyLiveConnection(): Boolean = liveInstance?.get()?.verifyLiveConnectionInternal() == true

        /**
         * Retries foreground promotion on a running instance (e.g., when the app comes to the
         * foreground after an Android 12+ background start prevented initial promotion).
         */
        fun ensureForegroundIfRunning() {
            liveInstance?.get()?.retryForegroundPromotionIfNeeded()
        }

        /**
         * Self-heal the listener component on any process start.
         *
         * [me.avinas.tempo.worker.ServiceHealthWorker] restarts a dead listener by
         * toggling this component DISABLED → ENABLED. If the process dies in that
         * window (or the re-enable throws), the component is left DISABLED and
         * tracking stays dead until the user reinstalls — the exact failure users
         * report as "it stopped tracking and never came back".
         *
         * This runs on every app process start. Cheap (two PackageManager calls), no battery
         * impact, and it makes the kill window self-recovering instead of permanent.
         */
        fun ensureComponentEnabled(context: Context) {
            try {
                val componentName = ComponentName(context, MusicTrackingService::class.java)
                val state = context.packageManager.getComponentEnabledSetting(componentName)
                if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    Log.w(TAG, "Listener component found DISABLED — re-enabling (self-heal)")
                    context.packageManager.setComponentEnabledSetting(
                        componentName,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                    try {
                        requestRebind(componentName)
                    } catch (e: Exception) {
                        Log.w(TAG, "requestRebind after self-heal failed", e)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "ensureComponentEnabled failed", e)
            }
        }

        // App allow/block taxonomy lives in me.avinas.tempo.data.DefaultMusicApps and is applied
        // by AppTrackingPolicy. These sets used to be duplicated here; the copies drifted from the
        // seeded lists, which is how apps could be blocked by one and allowed by the other.

        // Typical music duration range (used for music detection)
        private const val MIN_MUSIC_DURATION_MS = 30_000L // 30 seconds
        private const val TYPICAL_SONG_MIN_MS = 60_000L // 1 minute
        private const val TYPICAL_SONG_MAX_MS = 10 * 60 * 1000L // 10 minutes

        // Notification extras keys for music metadata
        private const val EXTRA_TITLE = Notification.EXTRA_TITLE
        private const val EXTRA_TEXT = Notification.EXTRA_TEXT
        private const val EXTRA_SUB_TEXT = Notification.EXTRA_SUB_TEXT
        private const val EXTRA_INFO_TEXT = Notification.EXTRA_INFO_TEXT
        private const val EXTRA_BIG_TEXT = Notification.EXTRA_BIG_TEXT

        // Album art directory name
        private const val ALBUM_ART_DIR = "album_art"

        // Replay detection: maximum time between plays to consider it a replay (5 minutes)
        private const val REPLAY_THRESHOLD_MS = 5 * 60 * 1000L

        // Skip threshold: plays under 30% completion are considered skips
        private const val SKIP_COMPLETION_THRESHOLD = 30

        // Full play threshold: plays over 80% completion are considered full plays
        private const val FULL_PLAY_COMPLETION_THRESHOLD = 80

        // Session auto-save interval (1 minute; immediate saves happen on pause, destroy, task removal, and trim)
        private const val SESSION_AUTOSAVE_INTERVAL_MS = 60_000L

        // Minimum gap between catch-up passes (screen-on and unlock arrive together).
        private const val CATCH_UP_DEBOUNCE_MS = 10_000L

        // Minimum gap between inbox writes for the same unrecognized package. Bounds the write
        // rate when an unknown app keeps producing media, without hiding the app from the user.
        private const val DETECTION_RECORD_THROTTLE_MS = 10_000L

        // Maximum time to block in onDestroy while flushing pending listening events.
        // A normal Room batch write is well under 100ms, so 5s is generous headroom.
        // Bounded so we never hold the main thread long enough to risk an ANR, but
        // long enough to land the final batch of events in the database before the
        // process goes away. If it does time out, the sessions were already persisted
        // to SharedPreferences at the top of the flush, so recovery picks them up.
        private const val SHUTDOWN_FLUSH_TIMEOUT_MS = 5_000L

        // Track matching threshold for deduplication
        private const val TRACK_MATCH_THRESHOLD = 0.85

        // Position tracking constants
        private const val MAX_POSITION_JUMP_MS = 30_000L // 30 seconds - max seek to still count

        // Maximum reasonable position delta in one update (5 minutes worth of playback)
        // This catches cases where polling was delayed for a long time (device sleep, service suspension)
        private const val MAX_REASONABLE_DELTA_MS = 5 * 60 * 1000L // 5 minutes

        // Patterns for extracting artist from title (e.g., "Song - Artist", "Song (by Artist)")
        private val TITLE_ARTIST_PATTERNS =
            listOf(
                Regex("""^(.+?)\s*[-–—]\s*(.+)$"""), // "Title - Artist" or "Title – Artist"
                Regex("""^(.+?)\s*\|\s*(.+)$"""), // "Title | Artist"
                Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE), // "Title by Artist"
            )

        // Placeholder and album detection patterns - pre-compiled for performance
        private val NUMERIC_ONLY_PATTERN = Regex("^\\d+$")
        private val PLACEHOLDER_ARTISTS = setOf(
            "unknown", "unknown artist", "<unknown>", "various artists", "various",
            "n/a", "na", "none", "null", "", " ", "artist", "track", "music", "audio", "media",
        )
        private val YEAR_PATTERN = Regex(".*\\(\\d{4}\\).*") // Contains year like "(2023)"
        private val REMASTER_PATTERN = Regex(".*\\d{4}.*remaster.*") // Remaster with year
    }

    // Metadata extraction helpers

    private fun extractArtistFromMetadata(metadata: MediaMetadata): String {
        // Primary: METADATA_KEY_ARTIST
        metadata
            .getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let { return it.trim() }

        // Fallback 1: ALBUM_ARTIST
        metadata
            .getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let { return it.trim() }

        // Fallback 2: AUTHOR (some apps use this)
        metadata
            .getString(MediaMetadata.METADATA_KEY_AUTHOR)
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let { return it.trim() }

        // Fallback 3: DISPLAY_SUBTITLE (often contains artist, but can be video descriptions)
        // Additional validation to filter out video descriptions/subtitles
        metadata
            .getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) && isLikelyArtistName(it) }
            ?.let { return it.trim() }

        // Fallback 4: WRITER
        metadata
            .getString(MediaMetadata.METADATA_KEY_WRITER)
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let { return it.trim() }

        // Fallback 5: COMPOSER (rare but some classical music apps)
        metadata
            .getString(MediaMetadata.METADATA_KEY_COMPOSER)
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let { return it.trim() }

        // Fallback 6: Try to extract from title if it contains separator
        val title =
            metadata
                .getString(MediaMetadata.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: metadata
                    .getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
        if (title != null) {
            extractArtistFromTitle(title)?.let { return it }
        }

        // Debug log when falling back to Unknown Artist (debounced - only once per track)
        // Skip logging when title is empty - metadata hasn't fully arrived yet
        val logKey = title?.takeIf { it.isNotBlank() }
        if (logKey != null && loggedArtistExtractionFailures.put(logKey, true) == null) {
            Log.d(
                TAG,
                "Artist extraction failed for MediaMetadata. Available keys: " +
                    "ARTIST='${metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)}', " +
                    "ALBUM_ARTIST='${metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)}', " +
                    "DISPLAY_SUBTITLE='${metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)}', " +
                    "TITLE='$title'",
            )
        }

        return "Unknown Artist"
    }

    private fun extractArtistFromNotification(
        extras: android.os.Bundle,
        title: String,
    ): String {
        // Primary: EXTRA_TEXT (most common for artist in media notifications; may be "Artist • Album")
        extras
            .getCharSequence(EXTRA_TEXT)
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let { rawText ->
                val extractedArtist = TrackTitleArtistMatcher.splitArtistAndAlbumFromNotificationText(rawText).first
                if (extractedArtist.isNotBlank() && !isPlaceholderArtist(extractedArtist)) {
                    return extractedArtist
                }
            }

        // Fallback 1: EXTRA_SUB_TEXT (sometimes contains artist)
        extras
            .getCharSequence(EXTRA_SUB_TEXT)
            ?.toString()
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let {
                // SUB_TEXT might be album, check if it looks like an artist name
                // (doesn't contain common album indicators)
                if (!looksLikeAlbum(it)) return it.trim()
            }

        // Fallback 2: EXTRA_INFO_TEXT
        extras
            .getCharSequence(EXTRA_INFO_TEXT)
            ?.toString()
            ?.takeIf { it.isNotBlank() && !isPlaceholderArtist(it) }
            ?.let { return it.trim() }

        // Fallback 3: BIG_TEXT might contain artist info
        extras
            .getCharSequence(EXTRA_BIG_TEXT)
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let { bigText ->
                // Try to parse "Title\nArtist" format; if line 1 is a placeholder, fall through
                // so Fallback 4 can still extract an artist embedded in the title.
                val lines = bigText.split("\n").map { it.trim() }.filter { it.isNotBlank() }
                if (lines.size >= 2 &&
                    lines[0].equals(title, ignoreCase = true) &&
                    !isPlaceholderArtist(lines[1])
                ) {
                    return lines[1]
                }
            }

        // Fallback 4: Try to extract from title
        extractArtistFromTitle(title)?.let { return it }

        // Debug log when falling back to Unknown Artist (debounced - only once per track)
        if (loggedArtistExtractionFailures.put(title, true) == null) {
            Log.d(
                TAG,
                "Artist extraction failed for notification. Available: " +
                    "TEXT='${extras.getCharSequence(EXTRA_TEXT)}', " +
                    "SUB_TEXT='${extras.getCharSequence(EXTRA_SUB_TEXT)}', " +
                    "INFO_TEXT='${extras.getCharSequence(EXTRA_INFO_TEXT)}', " +
                    "TITLE='$title'",
            )
        }

        return "Unknown Artist"
    }

    /**
     * Try to extract artist from title string (e.g., "Song - Artist" format).
     */
    private fun extractArtistFromTitle(title: String): String? =
        TrackTitleArtistMatcher.splitTitleAndArtist(title, ::isPlaceholderArtist)?.second

    /**
     * Clean title by removing embedded artist if detected.
     */
    private fun cleanTitleIfNeeded(title: String): String =
        TrackTitleArtistMatcher.splitTitleAndArtist(title, ::isPlaceholderArtist)?.first ?: title

    /**
     * Check if artist string is a placeholder/unknown value.
     */
    private fun isPlaceholderArtist(artist: String): Boolean {
        val lower = artist.trim().lowercase()
        return lower in PLACEHOLDER_ARTISTS ||
            lower.startsWith("track ") || lower.matches(NUMERIC_ONLY_PATTERN)
    }

    /**
     * Check if string looks like an album name rather than artist.
     */
    private fun looksLikeAlbum(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("album") ||
            lower.contains("soundtrack") ||
            lower.contains("ost") ||
            lower.contains("compilation") ||
            lower.contains("collection") ||
            lower.contains("vol.") ||
            lower.contains("volume") ||
            lower.matches(YEAR_PATTERN) || // Contains year like "(2023)"
            lower.matches(REMASTER_PATTERN) // Remaster with year
    }

    /**
     * Whether a string looks like an artist name rather than a video description. YouTube Music
     * and other apps put video descriptions in DISPLAY_SUBTITLE, which used to be captured as
     * artist names.
     */
    private fun isLikelyArtistName(text: String): Boolean {
        // Too long for a typical artist name (descriptions are often longer)
        if (text.length > 60) return false

        val lowerText = text.lowercase()

        // Video/audio quality suffixes in parentheses - very specific patterns
        // These are clearly metadata, not artist names
        val qualityPatterns = listOf("1080p", "720p", "480p", "4k", "hd video", "full hd")
        if (qualityPatterns.any { lowerText.contains("($it") || lowerText.contains("[$it") }) {
            return false
        }

        // Clear video description patterns that indicate metadata, not artist
        val videoPatterns =
            listOf(
                "official video",
                "official audio",
                "official music video",
                "lyric video",
                "lyrics video",
                "music video",
                "full video",
                "visualizer",
                "full album",
                "audio only",
            )
        if (videoPatterns.any { lowerText.contains(it) }) {
            return false
        }

        // Specific parenthesized description patterns (more restrictive)
        // Only reject if it's clearly a description suffix like "(Official Video)"
        val descriptionSuffixes =
            listOf(
                "(official)",
                "(audio)",
                "(video)",
                "(lyrics)",
                "(visualizer)",
                "(official video)",
                "(official audio)",
                "(lyric video)",
                "(theme song)",
                "(full video)",
                "(music video)",
                "(trailer)",
            )
        if (descriptionSuffixes.any { lowerText.endsWith(it) }) {
            return false
        }

        // The original problematic case: "Kaisa Mera Desh (Anti Corruption anthem)"
        // Detect anthem/theme in parentheses specifically
        if (lowerText.contains("anthem)") || lowerText.contains("theme)")) {
            return false
        }

        // Very long text with separator + parentheses likely indicates description format
        if (text.length > 50 && lowerText.contains(" - ") && lowerText.contains("(")) {
            return false
        }

        return true
    }

    /**
     * Check if notification content is likely an advertisement.
     * Uses heuristics similar to LocalMediaMetadata.isLikelyAdvertisement().
     */
    private fun isLikelyAdvertisementFromNotification(
        title: String,
        artist: String,
        album: String?,
        packageName: String,
    ): Boolean =
        MediaAdDetector.isLikelyAdvertisement(
            title = title,
            artist = artist,
            album = album,
            packageName = packageName,
        )

    // Dependencies - initialized in onCreate via Hilt EntryPoint
    private lateinit var trackRepository: TrackRepository
    private lateinit var listeningRepository: ListeningRepository
    private lateinit var enrichedMetadataRepository: EnrichedMetadataRepository
    private lateinit var statsRepository: StatsRepository
    private lateinit var artistLinkingService: ArtistLinkingService
    private lateinit var userPreferencesDao: UserPreferencesDao
    private lateinit var trackAliasRepository: TrackAliasRepository
    private lateinit var manualContentMarkDao: ManualContentMarkDao
    private lateinit var appPreferenceDao: me.avinas.tempo.data.local.dao.AppPreferenceDao
    private lateinit var detectedAppDao: me.avinas.tempo.data.local.dao.DetectedAppDao
    private lateinit var refreshCoordinator: RefreshCoordinator
    private lateinit var analyticsDailyReporter: AnalyticsDailyReporter
    private lateinit var trackSegmentReplayDao: me.avinas.tempo.data.local.dao.TrackSegmentReplayDao
    private lateinit var albumDao: me.avinas.tempo.data.local.dao.AlbumDao
    private lateinit var trackingRules: TrackingRulesPreferences

    /** Set during component init, read by [recoverPersistedSessions] later in onCreate. */
    private var needsSessionRecovery = false

    /**
     * Room-backed manual content marks, kept live by [watchManualContentMarks] so the
     * synchronous MediaSession/notification paths never need a database read.
     */
    @Volatile
    private var cachedManualContentMarks: List<ManualContentMark> = emptyList()

    /**
     * Re-evaluates active sessions whenever a tracking rule changes in Settings.
     *
     * Covers duration rules and the "track unrecognized apps" escape hatch, which share this
     * preference file. Toggling the escape hatch must take effect immediately: turning it on has
     * to start tracking an app already playing, and turning it off has to stop one.
     */
    private val durationRulesListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            serviceScope.launch {
                // One combined pass, not two: the same change can both disallow a package (the
                // unrecognized-apps switch) and change what counts as music (duration rules).
                // reevaluateActiveContent already rescans sessions and notifications, which are
                // binder IPCs, so running a second sweep alongside it doubled that cost.
                dropDisallowedSessions()
                reevaluateActiveContent()
            }
        }

    // App filter caches populated from Room
    @Volatile
    private var cachedEnabledApps: Set<String> = emptySet()

    @Volatile
    private var cachedBlockedApps: Set<String> = emptySet()

    /** All packages in the DB, whether enabled or not. */
    @Volatile
    private var cachedAllKnownPackages: Set<String> = emptySet()

    /**
     * Known apps the user switched off (row present, isEnabled=0, not blocked).
     * Kept separate from [cachedBlockedApps] so the policy can tell "user said no" apart from
     * "user has no opinion" — the latter must fall through to the curated allowlist.
     */
    @Volatile
    private var cachedDisabledApps: Set<String> = emptySet()

    /**
     * Last time each package was written to the detected-apps inbox, for throttling.
     * Bounded by the number of distinct unknown packages seen in one service lifetime.
     */
    private val lastDetectionRecordedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Volatile
    private var isAppPreferenceCacheInitialized: Boolean = false
    @Volatile
    private var lastAppPreferenceFetch: Long = 0
    private val APP_PREFERENCE_CACHE_TTL_MS = 30_000L // Refresh every 30 seconds

    /**
     * Three layers, in order: whole apps (dedicated podcast/audiobook apps, but not Spotify),
     * metadata-based detection (critical for Spotify), then the user's manual marks.
     */
    private suspend fun shouldFilterContent(
        packageName: String,
        metadata: LocalMediaMetadata?,
        title: String,
        artist: String,
    ): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPreferencesFetch > PREFERENCES_CACHE_TTL_MS) {
            try {
                userPreferencesDao.getSync()?.let { applyUserPreferences(it) }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to refresh preferences in shouldFilterContent, using cached", e)
            }
        }

        val filterPodcasts = cachedFilterPodcasts
        val filterAudiobooks = cachedFilterAudiobooks

        if (cachedSpotifyApiOnlyMode && packageName == "com.spotify.music") {
            Log.d(TAG, "Filtering Spotify notification (Spotify-API-Only mode enabled)")
            return true
        }

        if (filterPodcasts && packageName in DefaultMusicApps.PODCAST_PACKAGES) {
            Log.d(TAG, "Filtering podcast app: $packageName")
            return true
        }
        if (filterAudiobooks && packageName in DefaultMusicApps.AUDIOBOOK_PACKAGES) {
            Log.d(TAG, "Filtering audiobook app: $packageName")
            return true
        }

        if (metadata != null) {
            if (filterPodcasts && metadata.isPodcast()) {
                Log.d(TAG, "Filtering podcast content: ${metadata.title} by ${metadata.artist}")
                return true
            }
            if (filterAudiobooks && metadata.isAudiobook()) {
                Log.d(TAG, "Filtering audiobook content: ${metadata.title} by ${metadata.artist}")
                return true
            }
        }

        // Resolved from the in-memory cache rather than through the DAO. This runs on the
        // synchronous MediaSession/notification path for every new track and every save attempt,
        // and the DAO's equivalent would re-read the whole manual_content_marks table each time —
        // which is exactly what the @Volatile cache above exists to avoid. Same resolver, same
        // inputs, so the result is identical.
        val manualMark = findManualContentMark(title, artist)
        if (manualMark != null) {
            val shouldFilter =
                when (manualMark.contentType) {
                    "PODCAST" -> filterPodcasts
                    "AUDIOBOOK" -> filterAudiobooks
                    else -> false
                }
            if (shouldFilter) {
                Log.d(
                    TAG,
                    "Filtering manually marked content: $title by $artist (type: ${manualMark.contentType}, pattern: ${manualMark.patternType})",
                )
                return true
            } else {
                Log.d(TAG, "Manual mark found for '$title' but filtering disabled for ${manualMark.contentType}")
            }
        }

        return false
    }

    // Enhanced tracking components
    private lateinit var trackingManager: MusicTrackingManager
    private lateinit var sessionPersistence: SessionPersistence
    private lateinit var durationEstimator: SmartDurationEstimator

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // MediaSession management
    private var mediaSessionManager: MediaSessionManager? = null

    // Map of package name to MediaController - ConcurrentHashMap for thread-safe iteration
    private val activeControllers = java.util.concurrent.ConcurrentHashMap<String, MediaController>()
    // We no longer use a single shared callback
    // private val sessionCallback = MediaSessionCallback()

    // Track current playback state per app - ConcurrentHashMap for thread-safe operations
    private val playbackStates = java.util.concurrent.ConcurrentHashMap<String, PlaybackSession>()

    // Mid-song stopped/closed sessions eligible for continuation when the player resumes where it left off
    private val interruptedSessions = java.util.concurrent.ConcurrentHashMap<String, InterruptedSessionState>()

    // Lock for complex session operations that span multiple map operations
    // Use this for operations that need to read, decide, and write atomically
    private val sessionOperationLock = Any()

    // Serializes track lookup/insertion so simultaneous notification and MediaSession callbacks
    // for the same new song resolve to a single Track row instead of inserting duplicates.
    private val trackResolutionMutex = Mutex()

    // Track listener connection state to prevent duplicate processing
    @Volatile
    private var isListenerConnected = false
    private val connectionLock = Any()

    @Volatile
    private var isForegroundPromoted = false

    @Volatile
    private var lastTokenRevocationRebindAt = 0L

    // Cached system services and static notification PendingIntent to avoid repeated lookups on hot paths
    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    }
    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }
    private val powerManager by lazy {
        getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
    }
    private val mainActivityPendingIntent: PendingIntent by lazy {
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private val mainHandler by lazy {
        android.os.Handler(android.os.Looper.getMainLooper())
    }

    // Session auto-save job
    private var autoSaveJob: Job? = null

    // Cheap liveness signal for ServiceHealthWorker. This avoids heavier polling
    // while still letting the app notice when OEM battery management kills the listener.
    private var heartbeatJob: Job? = null

    // Service uptime tracking
    private val serviceStartTime = AtomicLong(0)

    // Recent plays cache for replay detection (trackId -> lastPlayTimestamp)
    private val recentPlaysCache = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    // Estimated durations cache (title+artist hash -> duration) for when MediaSession doesn't provide duration.
    // LruCache is both thread-safe (read on the notification thread, written from IO
    // coroutines) and bounded, so a long-lived listener can't accumulate entries forever.
    private val durationEstimateCache = android.util.LruCache<String, Long>(512)

    // Smart Metadata: Cached user preference for matching strictness
    // This avoids database call on every track match (preferences rarely change)
    @Volatile
    private var cachedMergeAlternateVersions: Boolean = true

    // Default value
    @Volatile
    private var cachedFilterPodcasts: Boolean = true

    @Volatile
    private var cachedFilterAudiobooks: Boolean = true

    @Volatile
    private var cachedSpotifyApiOnlyMode: Boolean = false
    @Volatile
    private var lastPreferencesFetch: Long = 0
    private val PREFERENCES_CACHE_TTL_MS = 60_000L // Refresh every 60 seconds

    // Notification debouncing - prevents excessive notification updates
    private var lastNotificationUpdate = 0L
    private var lastNotificationContent = ""

    // Cache for local MediaSession metadata by trackId
    // Used as ultimate fallback for genre when external sources fail
    // Music players often send metadata in stages, so we keep updating this.
    // Bounded, thread-safe LRU: entries can hold album-art bitmaps, so an unbounded
    // map would retain one bitmap per unique track played for the service's lifetime
    // (the listener can stay alive for weeks).
    private val localMetadataCache = android.util.LruCache<Long, LocalMediaMetadata>(64)

    // Dedup sets to prevent log spam

    // Bounded set of track titles for which we've already logged artist extraction failures.
    //
    // `LruCache` rather than an access-ordered `LinkedHashMap`: these are read from the main
    // thread (notification/media callbacks) and cleared from `serviceScope` coroutines on
    // Dispatchers.IO, and an access-ordered LinkedHashMap relinks entries even on `get`, so
    // concurrent structural mutation could corrupt its buckets or spin. LruCache is internally
    // synchronized and bounded, which is exactly the semantics wanted here. `put` also returns
    // the previous value, making the "log only the first time" test atomic in one call.
    private val loggedArtistExtractionFailures = android.util.LruCache<String, Boolean>(100)

    // Bounded set of titles for which we've logged "Skipping likely advertisement"
    private val loggedAdvertisementSkips = android.util.LruCache<String, Boolean>(50)

    // Track restart log debouncing - only log once per track per 5 seconds
    private var lastTrackRestartLog: Pair<String, Long>? = null
    private val TRACK_RESTART_LOG_DEBOUNCE_MS = 5_000L

    // Session change log debouncing - avoid spam when session count unchanged
    private var lastSessionChangeLog: Pair<Int, Long>? = null
    private val SESSION_CHANGE_LOG_DEBOUNCE_MS = 2_000L

    /**
     * Represents an active playback session with POSITION-BASED tracking.
     *
     * KEY CHANGE: We now track actual playback position from MediaSession
     * instead of wall-clock time. This fixes the issue where:
     * - Play at 9:00 AM, pause after 1 minute
     * - Resume at 10:00 AM
     * - Old logic: would calculate 61 minutes played (wrong!)
     * - New logic: tracks actual position progress = 1 minute + continued progress (correct!)
     */
    data class PlaybackSession(
        val packageName: String,
        var title: String,
        @Volatile var artist: String,
        var album: String?,
        @Volatile var trackId: Long? = null,
        var startTimestamp: Long = System.currentTimeMillis(),
        // POSITION-BASED TRACKING: accumulated actual playback time from MediaSession positions
        var accumulatedPositionMs: Long = 0,
        // Last position we recorded (to calculate delta on next update)
        var lastRecordedPosition: Long = 0,
        // Timestamp when we last recorded position (to detect stale data)
        var lastPositionUpdateTime: Long = System.currentTimeMillis(),
        @Volatile var isPlaying: Boolean = false,
        @Volatile var estimatedDurationMs: Long? = null,
        // Enhanced tracking fields
        var pauseCount: Int = 0,
        var lastPauseTimestamp: Long? = null,
        // NEW: Track total pause duration for analytics
        var totalPauseDurationMs: Long = 0,
        // NEW: Track seek operations
        var seekCount: Int = 0,
        var lastSeekTimestamp: Long? = null,
        // NEW: Track position update count for validation
        var positionUpdatesCount: Int = 0,
        // Session tracking
        @Volatile var sessionId: String =
            java.util.UUID
                .randomUUID()
                .toString(),
        var playbackStartPosition: Long = 0, // Position when this session started
        var lastKnownPosition: Long = 0, // Last known playback position from MediaSession
        // Delayed metadata retry tracking
        var delayedMetadataRetryScheduled: Boolean = false,
        // Track if this session looks like music (for filtering)
        var isLikelyMusic: Boolean = true,
        // NEW: Flag for interrupted sessions (app kill, crash, etc.)
        var wasInterrupted: Boolean = false,
        // True when this session resumed a saved mid-song listening event and should update it in place
        @Volatile var isResumedContinuation: Boolean = false,
        @Volatile var originalWasReplay: Boolean = false,
        // FIX: Flag to track if we've received the first valid position update
        // This prevents the initial position from being counted as played time
        var hasReceivedInitialPosition: Boolean = false,
        // Notification key that created/updated this session (prevents unrelated promo dismissals from ending it)
        @Volatile var notificationKey: String? = null,
        // Wall-clock fallback for notification-only players that never report MediaSession positions
        var wallClockAccumulatedMs: Long = 0L,
        var wallClockLastResumeAt: Long? = if (isPlaying) startTimestamp else null,
        // Set when polling detects a wrap-around loop to start so MediaSession replay split fires reliably
        @Volatile var pendingReplayDetected: Boolean = false,
        // True once initial async track resolution has completed (prevents shutdown flush from sleeping needlessly)
        @Volatile var trackResolutionAttempted: Boolean = false,
    ) {
        /**
         * Ensures a session produces at most one listening event.
         * Claimed atomically in saveListeningEventSuspend before queueing.
         */
        val eventSaveClaimed =
            java.util.concurrent.atomic
                .AtomicBoolean(false)

        internal val segmentReplayTracker = SegmentReplayTracker()

        /** When a poll last confirmed the player's metadata; see [TrackIdentityCheckPolicy]. */
        @Volatile
        var lastIdentityCheckAt: Long = System.currentTimeMillis()

        /** Queue item id from the last poll, or null before the first one. */
        @Volatile
        var lastQueueItemId: Long? = null

        /** Speed reported with the last position sample; used to extrapolate unobserved play. */
        @Volatile
        var lastPlaybackSpeed: Float = 1.0f
            private set

        init {
            if (hasReceivedInitialPosition && lastRecordedPosition >= 0L) {
                segmentReplayTracker.initializeBaseline(lastRecordedPosition)
            }
        }

        @Synchronized
        fun getReplayedSegments(): List<ReplayedSegment> = segmentReplayTracker.getReplayedSegments()

        @Synchronized
        fun hasSegmentReplays(): Boolean = segmentReplayTracker.hasSegmentReplays()

        /** Position progress when MediaSession reports positions, or bounded wall-clock fallback otherwise. */
        @Synchronized
        fun calculateCurrentPlayDuration(now: Long = System.currentTimeMillis()): Long {
            if (hasReceivedInitialPosition || accumulatedPositionMs > 0L) {
                return accumulatedPositionMs
            }
            val activeWallMs =
                if (isPlaying) {
                    wallClockLastResumeAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L
                } else {
                    0L
                }
            val totalWallMs = (wallClockAccumulatedMs + activeWallMs).coerceAtLeast(0L)
            val maxAllowed = estimatedDurationMs?.takeIf { it > 0L }?.times(3)
            return if (maxAllowed != null) totalWallMs.coerceAtMost(maxAllowed) else totalWallMs
        }

        /** Applies a MediaSession position update; `newPosition` is in ms. */
        @Synchronized
        fun updatePosition(
            newPosition: Long,
            isCurrentlyPlaying: Boolean,
            now: Long = System.currentTimeMillis(),
            playbackSpeed: Float = 1.0f,
        ) {
            val wasPlaying = isPlaying

            // -1 (PLAYBACK_POSITION_UNKNOWN) is commonly sent during pause/stop or by streams;
            // still sync play/pause state so wall-clock fallback tracks pauses accurately.
            if (newPosition < 0L) {
                if (isCurrentlyPlaying && !wasPlaying) {
                    resume(now)
                } else if (!isCurrentlyPlaying && wasPlaying) {
                    pause(now)
                }
                return
            }

            positionUpdatesCount++

            // On the first position update, establish the baseline without counting a mid-track
            // start offset as played time, while preserving bounded wall-clock progress if the
            // session was already playing before MediaSession attached.
            if (!hasReceivedInitialPosition) {
                var carryOverMs = 0L
                if (wasPlaying) {
                    val activeWallMs = wallClockLastResumeAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L
                    val priorWallMs = (wallClockAccumulatedMs + activeWallMs).coerceAtLeast(0L)
                    carryOverMs = minOf(priorWallMs, newPosition)
                    if (carryOverMs > 0L) {
                        accumulatedPositionMs += carryOverMs
                    }
                }
                wallClockAccumulatedMs = 0L
                wallClockLastResumeAt = if (isCurrentlyPlaying) now else null
                playbackStartPosition = (newPosition - carryOverMs).coerceAtLeast(0L)
                lastRecordedPosition = newPosition
                lastKnownPosition = newPosition
                lastPositionUpdateTime = now
                hasReceivedInitialPosition = true
                segmentReplayTracker.initializeBaseline(newPosition)

                if (isCurrentlyPlaying && !wasPlaying) {
                    resume(now)
                } else if (!isCurrentlyPlaying && wasPlaying) {
                    pause(now)
                }
                Log.d("PlaybackSession", "Established initial position baseline: ${newPosition}ms for '$title'")
                return
            }

            val previousRecordedPosition = lastRecordedPosition
            val effectiveSpeed =
                if (playbackSpeed.isFinite() && playbackSpeed > 0f) {
                    playbackSpeed.coerceIn(0.25f, 4.0f)
                } else {
                    1.0f
                }
            lastPlaybackSpeed = effectiveSpeed

            // Accumulate whenever the session WAS playing before this update, so a final
            // update transitioning PLAYING -> PAUSED/STOPPED captures the last 3-8 seconds.
            if (wasPlaying && newPosition > previousRecordedPosition) {
                val delta = newPosition - previousRecordedPosition

                val timeElapsed = (now - lastPositionUpdateTime).coerceAtLeast(0L)
                val maxReasonableDelta = (timeElapsed * maxOf(1.0f, effectiveSpeed)).toLong() + 2000L

                if (delta <= maxReasonableDelta) {
                    val safeDelta = delta.coerceAtMost(MAX_REASONABLE_DELTA_MS)
                    if (delta > MAX_REASONABLE_DELTA_MS) {
                        Log.w("PlaybackSession", "ANOMALY: Large delta ${delta}ms capped to ${safeDelta}ms for '$title'")
                    }
                    accumulatedPositionMs += safeDelta
                    segmentReplayTracker.recordForwardPlayback(previousRecordedPosition, newPosition)

                    estimatedDurationMs?.let { estimated ->
                        val maxAccumulation = estimated * 3
                        if (accumulatedPositionMs > maxAccumulation && estimated > 60_000) {
                            Log.w(
                                "PlaybackSession",
                                "ANOMALY: Capping accumulated ${accumulatedPositionMs}ms to $maxAccumulation (3x duration) for '$title'",
                            )
                            accumulatedPositionMs = maxAccumulation
                        }
                    }
                } else if (delta < MAX_POSITION_JUMP_MS) {
                    seekCount++
                    lastSeekTimestamp = now
                    if (accumulatedPositionMs < InterruptedSessionPolicy.EARLY_RESTORE_WINDOW_MS &&
                        previousRecordedPosition < InterruptedSessionPolicy.EARLY_RESTORE_WINDOW_MS
                    ) {
                        playbackStartPosition = newPosition
                    }
                    segmentReplayTracker.recordForwardSeek(newPosition)
                    Log.d("PlaybackSession", "Forward seek detected: +${delta}ms for '$title'")
                } else {
                    if (accumulatedPositionMs < InterruptedSessionPolicy.EARLY_RESTORE_WINDOW_MS &&
                        previousRecordedPosition < InterruptedSessionPolicy.EARLY_RESTORE_WINDOW_MS
                    ) {
                        playbackStartPosition = newPosition
                    }
                    segmentReplayTracker.recordForwardSeek(newPosition)
                    Log.w(
                        "PlaybackSession",
                        "ANOMALY: Large position jump: $previousRecordedPosition -> $newPosition (delta: ${delta}ms, time: ${timeElapsed}ms)",
                    )
                }
            } else if (newPosition < previousRecordedPosition) {
                val isFullReplay =
                    wasPlaying &&
                        segmentReplayTracker.isFullSongReplay(
                            previousPosMs = previousRecordedPosition,
                            newPosMs = newPosition,
                            accumulatedPlayMs = accumulatedPositionMs,
                            estimatedDurationMs = estimatedDurationMs,
                        )

                if (isFullReplay) {
                    Log.v("PlaybackSession", "Full song replay detected for '$title' ($previousRecordedPosition -> $newPosition)")
                    pendingReplayDetected = true
                } else {
                    segmentReplayTracker.recordBackwardMove(previousRecordedPosition, newPosition)
                    val delta = previousRecordedPosition - newPosition
                    if (delta > 100L) {
                        seekCount++
                        lastSeekTimestamp = now
                        Log.d("PlaybackSession", "Backward seek detected: -${delta}ms for '$title'")
                    }
                }
            }

            lastRecordedPosition = newPosition
            lastKnownPosition = newPosition
            if (newPosition != previousRecordedPosition || wasPlaying != isCurrentlyPlaying) {
                lastPositionUpdateTime = now
            }

            if (isCurrentlyPlaying && !wasPlaying) {
                resume(now)
            } else if (!isCurrentlyPlaying && wasPlaying) {
                pause(now)
            }
        }

        /**
         * Adopts an earlier mid-song interruption into this session so resumed playback
         * continues accumulating against the original [sessionId] and [startTimestamp].
         */
        @Synchronized
        fun adoptContinuation(
            interrupted: InterruptedSessionState,
            currentPositionMs: Long,
            now: Long = System.currentTimeMillis(),
        ) {
            val validPos = currentPositionMs.coerceAtLeast(0L)
            val priorPlayFromThisSession =
                if (!hasReceivedInitialPosition) {
                    minOf(calculateCurrentPlayDuration(now), validPos)
                } else {
                    calculateCurrentPlayDuration(now)
                }
            sessionId = interrupted.sessionId
            startTimestamp = interrupted.startTimestamp
            if (trackId == null && interrupted.trackId != null) {
                trackId = interrupted.trackId
            }
            if (me.avinas.tempo.utils.ArtistParser.isUnknownArtist(artist) &&
                !me.avinas.tempo.utils.ArtistParser.isUnknownArtist(interrupted.artist)
            ) {
                artist = interrupted.artist
            }
            if (album.isNullOrBlank() && !interrupted.album.isNullOrBlank()) {
                album = interrupted.album
            }
            if (estimatedDurationMs == null && interrupted.estimatedDurationMs != null) {
                estimatedDurationMs = interrupted.estimatedDurationMs
            }
            accumulatedPositionMs = interrupted.accumulatedPlayMs + priorPlayFromThisSession
            wallClockAccumulatedMs = 0L
            wallClockLastResumeAt = if (isPlaying) now else null
            playbackStartPosition = minOf(interrupted.playbackStartPositionMs, validPos)
            lastRecordedPosition = validPos
            lastKnownPosition = validPos
            lastPositionUpdateTime = now
            hasReceivedInitialPosition = true
            pauseCount += interrupted.pauseCount + 1
            totalPauseDurationMs += interrupted.totalPauseDurationMs + (now - interrupted.endedAtTimestamp).coerceAtLeast(0L)
            seekCount += interrupted.seekCount
            positionUpdatesCount += interrupted.positionUpdatesCount
            isResumedContinuation = interrupted.wasSaved
            originalWasReplay = interrupted.wasReplay
            segmentReplayTracker.restorePlayedRange(interrupted.playbackStartPositionMs, interrupted.stopPositionMs)
            segmentReplayTracker.initializeBaseline(validPos)
        }

        /**
         * Pause playback and track pause count.
         */
        @Synchronized
        fun pause(now: Long = System.currentTimeMillis()) {
            if (isPlaying) {
                if (!hasReceivedInitialPosition) {
                    val activeWallMs = wallClockLastResumeAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L
                    wallClockAccumulatedMs += activeWallMs
                    wallClockLastResumeAt = null
                }
                isPlaying = false
                pauseCount++
                lastPauseTimestamp = now
                Log.d("PlaybackSession", "Paused '$title' (pause #$pauseCount)")
            }
        }

        /**
         * Closes the session at [now] without counting a listener pause (unlike [pause]).
         * Credits play since the last position sample via [UnobservedPlaybackRules.tailCreditMs],
         * bounded on track changes by [replacedByPositionMs] at [replacedBySpeed].
         * Undoes a pause within [UnobservedPlaybackRules.TRANSITION_PAUSE_GRACE_MS] on track change.
         *
         * @return position-time credited after the last sample
         */
        @Synchronized
        fun finish(
            now: Long = System.currentTimeMillis(),
            replacedByPositionMs: Long? = null,
            replacedBySpeed: Float = 1.0f,
        ): Long {
            val replacingPlayedWallMs =
                replacedByPositionMs
                    ?.takeIf { it > 0L }
                    ?.let { UnobservedPlaybackRules.wallMs(it, replacedBySpeed) }
                    ?: 0L
            val endedAt = now - replacingPlayedWallMs
            var credited = 0L

            if (isPlaying) {
                if (hasReceivedInitialPosition) {
                    credited =
                        UnobservedPlaybackRules.tailCreditMs(
                            elapsedSinceSampleMs = endedAt - lastPositionUpdateTime,
                            lastPositionMs = lastRecordedPosition,
                            durationMs = estimatedDurationMs,
                            playbackSpeed = lastPlaybackSpeed,
                        )
                    if (credited > 0L) {
                        val from = lastRecordedPosition.coerceAtLeast(0L)
                        accumulatedPositionMs += credited
                        segmentReplayTracker.recordForwardPlayback(from, from + credited)
                        lastRecordedPosition = from + credited
                        lastKnownPosition = from + credited
                        Log.d("PlaybackSession", "Credited ${credited}ms played after the last sample of '$title'")
                    }
                    lastPositionUpdateTime = maxOf(lastPositionUpdateTime, endedAt)
                } else {
                    val activeWallMs = wallClockLastResumeAt?.let { (endedAt - it).coerceAtLeast(0L) } ?: 0L
                    val boundedWallMs = estimatedDurationMs?.takeIf { it > 0L }?.let { minOf(activeWallMs, it) } ?: activeWallMs
                    wallClockAccumulatedMs += boundedWallMs
                    wallClockLastResumeAt = null
                }
                isPlaying = false
            } else if (replacedByPositionMs != null &&
                pauseCount > 0 &&
                lastPauseTimestamp?.let { now - it in 0..UnobservedPlaybackRules.TRANSITION_PAUSE_GRACE_MS } == true
            ) {
                pauseCount--
                lastPauseTimestamp = null
            }
            return credited
        }

        /**
         * Records that the session was observed at [now] without position progress (buffering),
         * so time spent buffering is never later extrapolated as play.
         */
        @Synchronized
        fun markObserved(now: Long = System.currentTimeMillis()) {
            if (hasReceivedInitialPosition && now > lastPositionUpdateTime) {
                lastPositionUpdateTime = now
            }
        }

        /**
         * Counts the first [playedMs] of the current position as played, for a track that started
         * while Tempo could not observe it. See [UnobservedPlaybackRules.headCreditMs].
         */
        @Synchronized
        fun creditUnobservedStart(
            playedMs: Long,
            now: Long = System.currentTimeMillis(),
        ) {
            if (playedMs <= 0L || !hasReceivedInitialPosition) return
            val from = (playbackStartPosition - playedMs).coerceAtLeast(0L)
            val credit = playbackStartPosition - from
            if (credit <= 0L) return
            accumulatedPositionMs += credit
            playbackStartPosition = from
            startTimestamp = minOf(startTimestamp, now - UnobservedPlaybackRules.wallMs(credit, lastPlaybackSpeed))
            segmentReplayTracker.restorePlayedRange(from, lastRecordedPosition)
            Log.d("PlaybackSession", "Credited ${credit}ms of '$title' that played before Tempo could see it")
        }

        /**
         * Resume playback - just update state, position tracking handles the rest.
         */
        @Synchronized
        fun resume(now: Long = System.currentTimeMillis()) {
            if (!isPlaying) {
                lastPauseTimestamp?.let { pauseStart ->
                    val pauseDuration = (now - pauseStart).coerceAtLeast(0L)
                    totalPauseDurationMs += pauseDuration
                    Log.d("PlaybackSession", "Resumed '$title' after ${pauseDuration}ms pause (total pause: ${totalPauseDurationMs}ms)")
                }

                isPlaying = true
                lastPositionUpdateTime = now
                lastPauseTimestamp = null
                if (!hasReceivedInitialPosition) {
                    wallClockLastResumeAt = now
                }
            }
        }

        /**
         * Check if this was a quick skip (< 30 seconds or < 30% completion).
         */
        @Synchronized
        fun wasSkipped(): Boolean {
            val duration = calculateCurrentPlayDuration()
            // Skip if less than 30 seconds played
            if (duration < 30_000) return true
            // Skip if less than 30% of estimated duration
            estimatedDurationMs?.let { estimated ->
                if (estimated > 0 && (duration.toFloat() / estimated) < 0.3f) {
                    return true
                }
            }
            return false
        }

        /**
         * Calculate completion percentage with fallback estimation.
         */
        @Synchronized
        fun calculateCompletionPercent(): Int {
            val duration = calculateCurrentPlayDuration()

            // If we have estimated duration, use it
            estimatedDurationMs?.let { estimated ->
                if (estimated > 0) {
                    return ((duration.toDouble() / estimated) * 100).toInt().coerceIn(0, 100)
                }
            }

            // Fallback: Estimate based on typical song duration (3.5 minutes average)
            // This gives a reasonable approximation when duration is unknown
            val typicalDurationMs = 210_000L // 3.5 minutes
            val estimatedCompletion = ((duration.toDouble() / typicalDurationMs) * 100).toInt()

            // Cap at 100% but use 75% as "likely full play" threshold for unknown duration
            return when {
                duration >= 240_000 -> 100

                // 4+ minutes = definitely full play
                duration >= 180_000 -> 90

                // 3+ minutes = likely full play
                duration >= 120_000 -> 70

                // 2+ minutes = partial play
                duration >= 60_000 -> 50

                // 1+ minute = half play
                else -> estimatedCompletion.coerceIn(0, 40)
            }
        }

        /**
         * Validate that play duration is reasonable.
         * Returns true if valid, false if suspicious.
         */
        @Synchronized
        fun validatePlayDuration(): Boolean {
            val duration = calculateCurrentPlayDuration()

            // Check if duration exceeds estimated duration by unreasonable amount
            estimatedDurationMs?.let { estimated ->
                if (estimated > 0 && duration > estimated * 3) {
                    Log.w("PlaybackSession", "Validation failed: duration ${duration}ms is 3x estimated ${estimated}ms for '$title'")
                    return false
                }
            }

            // Check for minimum duration (at least 1 second of playback)
            if (duration < 1000 && positionUpdatesCount > 5) {
                Log.w("PlaybackSession", "Validation warning: only ${duration}ms recorded despite $positionUpdatesCount updates")
                // Still return true - might be very short track or quick skip
            }

            return true
        }

        /**
         * Validate completion percentage is accurate.
         */
        fun validateCompletionPercentage(): Boolean {
            val percent = calculateCompletionPercent()

            // Completion should be 0-100
            if (percent < 0 || percent > 100) {
                Log.w("PlaybackSession", "Invalid completion percentage: $percent for '$title'")
                return false
            }

            return true
        }

        /**
         * Detect and report anomalies in the session data.
         * Returns a list of anomaly descriptions.
         */
        @Synchronized
        fun detectAnomalies(): List<String> {
            val anomalies = mutableListOf<String>()

            val duration = calculateCurrentPlayDuration()

            // Anomaly 1: Very high pause count relative to duration
            if (pauseCount > 0 && duration > 0) {
                val avgTimeBetweenPauses = duration / pauseCount
                if (avgTimeBetweenPauses < 5000) { // Pause every 5 seconds
                    anomalies.add("High pause frequency: $pauseCount pauses in ${duration}ms")
                }
            }

            // Anomaly 2: Pause duration exceeds play duration significantly
            if (totalPauseDurationMs > duration * 5) {
                anomalies.add("Pause time (${totalPauseDurationMs}ms) >> play time (${duration}ms)")
            }

            // Anomaly 3: Many seeks in short time
            if (seekCount > 10 && duration < 60000) {
                anomalies.add("Excessive seeking: $seekCount seeks in ${duration}ms")
            }

            // Anomaly 4: Very few position updates for long duration
            if (duration > 60000 && positionUpdatesCount < 10) {
                anomalies.add("Few position updates: $positionUpdatesCount updates for ${duration}ms")
            }

            // Anomaly 5: Duration far exceeds estimated
            estimatedDurationMs?.let { estimated ->
                if (estimated > 0 && duration > estimated * 2) {
                    anomalies.add("Duration ${duration}ms is 2x+ estimated ${estimated}ms")
                }
            }

            return anomalies
        }
    }

    /** Receiver unregistered on service teardown. */
    private var batteryStateReceiver: BatteryStateReceiver? = null
    private val batteryReceiverLock = Any()

    @Volatile
    private var isServiceDestroyed = false

    override fun onCreate() {
        super.onCreate()
        isServiceDestroyed = false
        Log.i(TAG, "MusicTrackingService created")
        liveInstance = java.lang.ref.WeakReference(this)
        serviceStartTime.set(System.currentTimeMillis())
        TrackingServiceHeartbeat.markServiceCreated(this)
        startHeartbeat()
        trackingRules = TrackingRulesPreferences(applicationContext)

        // Promote to foreground before blocking operations (like database migrations in
        // initializeDependencies) to satisfy the foreground service start window.
        createNotificationChannel()
        if (!startForegroundServiceWithNotification()) {
            // Nothing usable can be posted, so there is no legal way to hold foreground state.
            //
            // Keep initializing anyway. A `startForegroundService()` obligation cannot be retired
            // from here — only a `startForeground()` call reaching the system server clears
            // `ServiceRecord.fgRequired` — and this instance may have been bound by the system as a
            // notification listener (no obligation, no deadline) where tracking below is still the
            // whole point of running. onStartCommand retries the promotion with the same deadline
            // headroom the framework gave the start.
            Log.w(TAG, "Could not enter the foreground; continuing without a notification")
        }

        // @AndroidEntryPoint does not work for a system-managed NotificationListenerService,
        // so dependencies come in through the Hilt EntryPoint.
        initializeDependencies()

        initializeTrackingComponents()
        trackingRules.registerListener(durationRulesListener)

        // Recover any persisted sessions from previous runs
        recoverPersistedSessions()

        initializeMediaSessionManager()
        registerWakeReceiver()

        updateBatteryReceiverRegistration(cachedPauseOnLowBattery)

        // Initial check for service lifecycle
        updateServiceLifecycle()
    }

    private fun updateBatteryReceiverRegistration(shouldRegister: Boolean) {
        synchronized(batteryReceiverLock) {
            if (shouldRegister && !isServiceDestroyed) {
                if (batteryStateReceiver != null) return
                val receiver = BatteryStateReceiver(
                    onBatteryRecovered = { handleBatteryRecovered() },
                    onBatteryCritical = { handleBatteryCritical() },
                )
                // Subscribe ONLY to battery transition events (low/okay/power connected/disconnected)
                // instead of sticky ACTION_BATTERY_CHANGED, eliminating hundreds of unnecessary wakeups/day.
                val filter =
                    IntentFilter().apply {
                        addAction(Intent.ACTION_BATTERY_LOW)
                        addAction(Intent.ACTION_BATTERY_OKAY)
                        addAction(Intent.ACTION_POWER_CONNECTED)
                        addAction(Intent.ACTION_POWER_DISCONNECTED)
                    }
                // RECEIVER_NOT_EXPORTED is required on Android 14+ (API 34+) for dynamic receivers
                // that aren't exported; without it registerReceiver throws SecurityException, which
                // crashes onCreate before startForeground can run → BadForegroundServiceNotificationException.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    registerReceiver(receiver, filter)
                }
                batteryStateReceiver = receiver
                Log.d(TAG, "BatteryStateReceiver registered (transition-only)")
            } else {
                batteryStateReceiver?.let {
                    try {
                        unregisterReceiver(it)
                        Log.d(TAG, "BatteryStateReceiver unregistered")
                    } catch (e: Exception) {
                        Log.w(TAG, "Error unregistering BatteryStateReceiver", e)
                    }
                    batteryStateReceiver = null
                }
            }
        }
    }

    private fun initializeDependencies() {
        try {
            val entryPoint =
                EntryPointAccessors.fromApplication(
                    applicationContext,
                    MusicTrackingServiceEntryPoint::class.java,
                )
            trackRepository = entryPoint.trackRepository()
            listeningRepository = entryPoint.listeningRepository()
            enrichedMetadataRepository = entryPoint.enrichedMetadataRepository()
            statsRepository = entryPoint.statsRepository()
            artistLinkingService = entryPoint.artistLinkingService()
            userPreferencesDao = entryPoint.userPreferencesDao()
            trackAliasRepository = entryPoint.trackAliasRepository()
            manualContentMarkDao = entryPoint.manualContentMarkDao()
            appPreferenceDao = entryPoint.appPreferenceDao()
            detectedAppDao = entryPoint.detectedAppDao()
            refreshCoordinator = entryPoint.refreshCoordinator()
            analyticsDailyReporter = entryPoint.analyticsDailyReporter()
            trackSegmentReplayDao = entryPoint.trackSegmentReplayDao()
            albumDao = entryPoint.albumDao()

            // Preload small rule/preference tables once with a strict timeout so a slow cold-boot
            // DB migration can never push onCreate past the Android ANR window.
            try {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(1_500L) {
                        cachedManualContentMarks =
                            try {
                                manualContentMarkDao.getAllSync()
                            } catch (_: Exception) {
                                emptyList()
                            }
                        val initialApps = appPreferenceDao.getAllApps().first()
                        applyAppPreferenceCache(initialApps)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to preload startup caches; live Flows will populate", e)
            }

            // Load initial user preferences for caching (app preferences are kept live by watchAppPreferences)
            serviceScope.launch {
                try {
                    val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                    applyUserPreferences(prefs)
                    Log.d(TAG, "Loaded user preferences: mergeAlternateVersions=$cachedMergeAlternateVersions")

                    withContext(Dispatchers.Main) {
                        rescanActiveMediaSessions()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to load initial preferences, using defaults", e)
                }
            }

            Log.d(TAG, "Dependencies initialized successfully")

            // Start watching user preferences so all cached flags stay live
            watchUserPreferences()
            // Live tracking-rule sources: app enable/block rows and manual content exceptions.
            watchAppPreferences()
            watchManualContentMarks()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize dependencies", e)
            throw e
        }
        // watchUserPreferences is intentionally called INSIDE the try block above,
        // but is safe because it only launches a coroutine (no throws).
    }

    private fun startHeartbeat() {
        if (heartbeatJob?.isActive == true) return

        heartbeatJob =
            serviceScope.launch {
                while (isActive) {
                    TrackingServiceHeartbeat.markServiceAlive(applicationContext)
                    // Backstop for sessions whose app vanished without a removal callback. Runs on
                    // the timer that already exists so the sweep costs no extra wakeups; it is a
                    // no-op loop over an empty map the rest of the time.
                    if (playbackStates.isNotEmpty()) reapStrandedSessions()
                    mainHandler.post { catchUpWithPlayers("heartbeat", discoverSessions = true) }
                    val interval =
                        if (playbackStates.isNotEmpty()) {
                            TrackingServiceHeartbeat.HEARTBEAT_INTERVAL_MS
                        } else {
                            TrackingServiceHeartbeat.IDLE_HEARTBEAT_INTERVAL_MS
                        }
                    delay(interval)
                }
            }
    }

    /**
     * Refresh the cached enabled/blocked app sets from database.
     * Called on init and periodically when checking apps.
     */
    private suspend fun refreshAppPreferenceCache() {
        try {
            cachedEnabledApps = appPreferenceDao.getEnabledPackageNames().toSet()
            cachedBlockedApps = appPreferenceDao.getBlockedPackageNames().toSet()
            cachedDisabledApps = appPreferenceDao.getDisabledPackageNames().toSet()
            lastAppPreferenceFetch = System.currentTimeMillis()
            Log.d(
                TAG,
                "Refreshed app preferences: ${cachedEnabledApps.size} enabled, " +
                    "${cachedBlockedApps.size} blocked, ${cachedDisabledApps.size} disabled",
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to refresh app preferences, using cached values", e)
        }
    }

    private suspend fun ensureAppPreferenceCacheValid() {
        val now = System.currentTimeMillis()
        if (now - lastAppPreferenceFetch > APP_PREFERENCE_CACHE_TTL_MS) {
            refreshAppPreferenceCache()
        }
    }

    /**
     * The single gate for "may Tempo journal playback from this package?".
     *
     * Replaces the old enabled/blocked pair, which answered "is this app on a list?" and left
     * every caller to invent its own default. Those defaults were permissive, which is how
     * Viber voice notes ended up in the journal. See [AppTrackingPolicy] for the precedence
     * ladder; this method only supplies the cached state.
     *
     * Before the cache loads (race on service start) the user-specific sets are empty, so the
     * ladder still resolves curated apps through the static allowlist while an unknown app is
     * held back until the real preferences arrive — rescanActiveMediaSessions() re-runs then.
     */
    private fun decideTracking(packageName: String): TrackingDecision =
        AppTrackingPolicy.decide(
            packageName = packageName,
            userEnabledPackages = cachedEnabledApps,
            userBlockedPackages = cachedBlockedApps,
            userDisabledPackages = cachedDisabledApps,
            // Defensive: the notification callback can fire before dependency init completes.
            // Defaulting to false keeps the deny-by-default guarantee in that window.
            trackUnrecognizedApps =
                ::trackingRules.isInitialized && trackingRules.trackUnrecognizedApps,
        )

    /**
     * Records a rejected package in the detected-apps inbox so the user can allow it later.
     *
     * Throttled per package: an unrecognized app that keeps playing would otherwise write a row
     * per track change. The write is fire-and-forget on the service scope; losing one costs
     * nothing because the app stays detectable for as long as it keeps producing media.
     */
    private fun recordDetectedApp(
        packageName: String,
        title: String? = null,
        artist: String? = null,
    ) {
        // Before the preference cache loads, a user-added app looks unrecognized because its
        // enable row has not been read yet. Recording it would fill the inbox with apps the user
        // already allowed; the post-init rescan re-evaluates them anyway.
        if (!isAppPreferenceCacheInitialized) return

        val now = System.currentTimeMillis()
        val last = lastDetectionRecordedAt[packageName] ?: 0L
        if (now - last < DETECTION_RECORD_THROTTLE_MS) return
        lastDetectionRecordedAt[packageName] = now

        serviceScope.launch {
            try {
                detectedAppDao.record(packageName, title, artist)
                Log.i(TAG, "Recorded unrecognized app in inbox: $packageName ('$title')")
            } catch (e: Exception) {
                // A failed inbox write must never disturb tracking.
                Log.w(TAG, "Failed to record detected app $packageName", e)
            }
        }
    }

    /**
     * Clean up any active session for a package that was just disabled or blocked.
     * Saves any accumulated playtime and removes the session.
     * Called reactively when app preferences change in the database.
     */
    private fun cleanupSessionForPackage(packageName: String) {
        val session = playbackStates[packageName] ?: return

        Log.i(TAG, "Cleaning up session for disabled/blocked app: $packageName (${session.title})")

        // Save any accumulated play time before removing
        clearInterruptedSession(packageName)
        if (session.calculateCurrentPlayDuration() >= minimumPlayDurationMs()) {
            saveListeningEvent(session)
        }

        // Remove the session
        playbackStates.remove(packageName)

        // Unregister controller callback
        activeControllers[packageName]?.let { controller ->
            val callback = packageSpecificCallbacks[packageName] ?: sharedCallback
            try {
                controller.unregisterCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "Error unregistering callback for $packageName", e)
            }
        }
        activeControllers.remove(packageName)
        packageSpecificCallbacks.remove(packageName)

        // Update service lifecycle (may go idle if no more sessions)
        updateServiceLifecycle()
    }

    /** Configured minimum accumulated play time before an event is stored. */
    private fun minimumPlayDurationMs(): Long =
        if (::trackingRules.isInitialized) {
            trackingRules.minimumPlayDurationMs
        } else {
            TrackingRulesPreferences.DEFAULT_MIN_PLAY_DURATION_MS
        }

    private fun findManualContentMark(
        title: String,
        artist: String,
    ): ManualContentMark? = ManualContentRuleResolver.resolve(cachedManualContentMarks, title, artist)

    private fun manualContentOverride(
        title: String,
        artist: String,
    ): ContentOverrideType? =
        when (findManualContentMark(title, artist)?.contentType?.uppercase()) {
            "ALWAYS_MUSIC" -> ContentOverrideType.MUSIC
            "NON_MUSIC", "VIDEO" -> ContentOverrideType.VIDEO
            else -> null
        }

    /**
     * Applies the user's content exceptions and per-app/global maximum duration rules.
     * Unknown duration (0) is never rejected here — callers re-check once a reliable
     * duration is resolved from the track row or enrichment.
     */
    private fun shouldRejectByTrackingRules(
        packageName: String,
        title: String,
        artist: String,
        durationMs: Long,
    ): Boolean {
        when (manualContentOverride(title, artist)) {
            ContentOverrideType.VIDEO -> {
                Log.d(TAG, "Rejecting manual video/non-music override: '$title' by '$artist'")
                return true
            }

            ContentOverrideType.MUSIC -> {
                return false
            }

            null -> {
                Unit
            }
        }

        if (durationMs > 0L && ::trackingRules.isInitialized) {
            val maxDuration = trackingRules.getMaxMusicDurationMs(packageName)
            if (maxDuration != null && durationMs > maxDuration) {
                Log.d(
                    TAG,
                    "Rejecting content over configured music limit: '$title' by '$artist' " +
                        "(${durationMs / 1000}s > ${maxDuration / 1000}s) from $packageName",
                )
                return true
            }
        }
        return false
    }

    /**
     * Atomically drops the session for [packageName] when it matches the rejected media.
     * A different in-flight session is saved instead of discarded.
     */
    private fun removeRejectedSession(
        packageName: String,
        title: String,
        artist: String,
        expectedSession: PlaybackSession? = null,
    ) {
        val previous = expectedSession ?: playbackStates[packageName] ?: return
        if (!playbackStates.remove(packageName, previous)) return
        val sameRejectedMedia =
            previous.title.equals(title, ignoreCase = true) &&
                (
                    previous.artist.equals(artist, ignoreCase = true) ||
                        me.avinas.tempo.utils.ArtistParser
                            .isUnknownArtist(previous.artist) ||
                        me.avinas.tempo.utils.ArtistParser
                            .isUnknownArtist(artist)
                )
        previous.finish()
        clearInterruptedSession(packageName)
        if (!sameRejectedMedia) {
            saveListeningEvent(previous)
        }
    }

    private fun applyAppPreferenceCache(apps: List<me.avinas.tempo.data.local.entities.AppPreference>) {
        cachedEnabledApps = apps.filter { it.isEnabled && !it.isBlocked }.map { it.packageName }.toSet()
        cachedBlockedApps = apps.filter { it.isBlocked }.map { it.packageName }.toSet()
        cachedDisabledApps = apps.filter { !it.isEnabled && !it.isBlocked }.map { it.packageName }.toSet()
        cachedAllKnownPackages = apps.map { it.packageName }.toSet()
        isAppPreferenceCacheInitialized = true
        lastAppPreferenceFetch = System.currentTimeMillis()
    }

    /**
     * Keeps app enable/block state live. Switching an app off (or blocking it) stops its running
     * session immediately; switching one on rescans active media.
     *
     * The stop condition runs through [decideTracking] rather than comparing sets by hand, so a
     * package that is blocked purely by the built-in lists (never seeded as a row) is cleaned up
     * too. It also means unblocking YouTube now really does start tracking it — before, the
     * static set was checked first and the Unblock button silently did nothing.
     */
    private fun watchAppPreferences() {
        serviceScope.launch {
            appPreferenceDao.getAllApps().collect { apps ->
                applyAppPreferenceCache(apps)
                dropDisallowedSessions()
                reevaluateActiveContent()
            }
        }
    }

    /**
     * Drops sessions whose package the current policy no longer allows.
     *
     * Shared by the preference observer and the tracking-rules listener so both take effect
     * without a restart, and so the expensive half — rescanning MediaSessions and notifications,
     * which are binder IPCs — happens exactly once per change in [reevaluateActiveContent]
     * rather than in a second near-identical sweep.
     */
    private fun dropDisallowedSessions() {
        playbackStates.keys
            .filter { !decideTracking(it).shouldTrack }
            .forEach(::cleanupSessionForPackage)
    }

    /** Keeps manual content exceptions live and re-evaluates anything already playing. */
    private fun watchManualContentMarks() {
        serviceScope.launch {
            manualContentMarkDao.getAllMarks().collect { marks ->
                cachedManualContentMarks = marks
                reevaluateActiveContent()
            }
        }
    }

    /**
     * Re-applies content exceptions and duration rules to active sessions and active
     * sources, so corrections take effect without waiting for the next player event.
     */
    private suspend fun reevaluateActiveContent() {
        playbackStates.values.snapshotElements().forEach { session ->
            val rejectedByTrackingRule =
                shouldRejectByTrackingRules(
                    session.packageName,
                    session.title,
                    session.artist,
                    session.estimatedDurationMs ?: 0L,
                )
            val filteredByContent =
                if (rejectedByTrackingRule) {
                    false
                } else {
                    shouldFilterContent(
                        session.packageName,
                        session.trackId?.let { localMetadataCache.get(it) },
                        session.title,
                        session.artist,
                    )
                }
            if (rejectedByTrackingRule || filteredByContent) {
                removeRejectedSession(session.packageName, session.title, session.artist, session)
            }
        }

        withContext(Dispatchers.Main) {
            rescanActiveMediaSessions()
            activeControllers.values.snapshotElements().forEach { controller ->
                try {
                    processMediaControllerState(controller)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to re-evaluate MediaSession after rule change", e)
                }
            }
            try {
                activeNotifications?.forEach { sbn ->
                    if (isMusicNotification(sbn)) processNotificationPosted(sbn)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to re-evaluate notifications after rule change", e)
            }
            updateServiceLifecycle()
        }
    }

    private fun initializeTrackingComponents() {
        // Durable store for events that failed to reach the database — survives
        // OEM kills, crashes and reboots.
        val offlineStore =
            try {
                OfflineEventStore(applicationContext)
            } catch (e: Exception) {
                Log.w(TAG, "OfflineEventStore unavailable, events will not survive process death", e)
                null
            }

        val persistCallback: (Long) -> Unit = { ts ->
            (statsRepository as? RoomStatsRepository)?.onNewListeningEvent(ts)
            refreshCoordinator.notifyNewTrackRecorded()
            // Fires once the event is in the database (not when it is queued), so the
            // widget's query sees it.
            onListeningEventPersisted(applicationContext)
        }

        try {
            // Initialize tracking manager for batched event saving
            trackingManager = MusicTrackingManager(listeningRepository, serviceScope, offlineStore, persistCallback)

            // Initialize session persistence for recovery.
            // Capture the unclean-shutdown flag BEFORE marking the service active:
            // markServiceActive() sets the same timestamp wasUncleanShutdown() reads,
            // so reading it afterwards would always report true and re-recover the
            // previous run's autosaved sessions, duplicating listening events.
            sessionPersistence = SessionPersistence(applicationContext)
            needsSessionRecovery = sessionPersistence.wasUncleanShutdown()
            sessionPersistence.markServiceActive()
            interruptedSessions.clear()
            interruptedSessions.putAll(sessionPersistence.loadInterruptedSessions())

            // Initialize smart duration estimator
            durationEstimator = SmartDurationEstimator()

            Log.d(TAG, "Enhanced tracking components initialized")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize tracking components", e)
            // Create fallback instances
            trackingManager = MusicTrackingManager(listeningRepository, serviceScope, offlineStore, persistCallback)
            sessionPersistence = SessionPersistence(applicationContext)
            durationEstimator = SmartDurationEstimator()
            interruptedSessions.clear()
        }
    }

    private fun persistInterruptedSessionsAsync() {
        if (!::sessionPersistence.isInitialized) return
        serviceScope.launch {
            synchronized(sessionPersistence) {
                sessionPersistence.saveInterruptedSessions(interruptedSessions.snapshotEntries().toMap())
            }
        }
    }

    private fun recordInterruptedSessionIfEligible(
        session: PlaybackSession,
        now: Long = System.currentTimeMillis(),
        persistAsync: Boolean = true,
    ) {
        val playDuration = session.calculateCurrentPlayDuration(now)
        val stopPos = session.lastKnownPosition
        if (!InterruptedSessionPolicy.shouldRecord(
                stopPositionMs = stopPos,
                accumulatedPlayMs = playDuration,
                estimatedDurationMs = session.estimatedDurationMs,
                hasReceivedInitialPosition = session.hasReceivedInitialPosition,
            )
        ) {
            clearInterruptedSession(session.packageName, session.sessionId, persistAsync = persistAsync)
            return
        }

        val wasSaved = session.isResumedContinuation || playDuration >= minimumPlayDurationMs()
        val wasReplay =
            if (session.isResumedContinuation) {
                session.originalWasReplay
            } else {
                session.trackId?.let { tid ->
                    recentPlaysCache[tid]?.let { (now - it) < REPLAY_THRESHOLD_MS }
                } ?: false
            }

        interruptedSessions[session.packageName] =
            InterruptedSessionState(
                sessionId = session.sessionId,
                packageName = session.packageName,
                trackId = session.trackId,
                title = session.title,
                artist = session.artist,
                album = session.album,
                startTimestamp = session.startTimestamp,
                endedAtTimestamp = now,
                playbackStartPositionMs = session.playbackStartPosition,
                stopPositionMs = stopPos,
                accumulatedPlayMs = playDuration,
                estimatedDurationMs = session.estimatedDurationMs,
                pauseCount = session.pauseCount,
                totalPauseDurationMs = session.totalPauseDurationMs,
                seekCount = session.seekCount,
                positionUpdatesCount = session.positionUpdatesCount,
                wasSaved = wasSaved,
                wasReplay = wasReplay,
            )
        if (persistAsync) {
            persistInterruptedSessionsAsync()
        }
        Log.d(
            TAG,
            "Recorded mid-song interruption for '${session.title}' (${session.packageName}) " +
                "at ${stopPos}ms (played ${playDuration}ms, wasSaved=$wasSaved)",
        )
    }

    private fun clearInterruptedSession(
        packageName: String,
        expectedSessionId: String? = null,
        persistAsync: Boolean = true,
    ) {
        val removed =
            if (expectedSessionId != null) {
                val current = interruptedSessions[packageName]
                if (current != null && current.sessionId == expectedSessionId) {
                    interruptedSessions.remove(packageName, current)
                } else {
                    false
                }
            } else {
                interruptedSessions.remove(packageName) != null
            }
        if (removed && persistAsync) {
            persistInterruptedSessionsAsync()
        }
    }

    private fun endAndSaveSession(
        session: PlaybackSession,
        allowResumeContinuation: Boolean,
    ) {
        session.finish()
        if (allowResumeContinuation) {
            recordInterruptedSessionIfEligible(session)
        } else {
            clearInterruptedSession(session.packageName)
        }
        saveListeningEvent(session)
    }

    /**
     * Gives a session (and its stored track) the album a later update reports, when the session
     * started without a usable one. Sessions first seen through a notification often had no album,
     * and the track row kept that blank forever, which left album stats empty for local players.
     */
    private fun adoptAlbumIfMissing(
        session: PlaybackSession,
        candidate: String?,
    ) {
        if (candidate == null || session.album == candidate) return
        if (AlbumNameResolver.isValid(session.album, session.title, session.artist)) return
        val resolved = AlbumNameResolver.clean(candidate, session.title, session.artist) ?: return
        session.album = resolved
        val trackId = session.trackId ?: return
        serviceScope.launch {
            try {
                trackResolutionMutex.withLock {
                    val track = trackRepository.getById(trackId).first() ?: return@withLock
                    handleExistingTrack(track, track.artist, resolved)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to adopt album '$resolved' for track $trackId", e)
            }
        }
    }

    /**
     * Ends [replaced] when [replacement] takes over and saves it.
     * Credits [replaced]'s tail via [PlaybackSession.finish] and, after an unobserved gap,
     * credits [replacement]'s elapsed head via [UnobservedPlaybackRules.headCreditMs].
     */
    private fun closeReplacedSession(
        replaced: PlaybackSession,
        replacement: PlaybackSession,
        replacingPositionMs: Long,
        replacingSpeed: Float,
    ) {
        val now = System.currentTimeMillis()
        val lastSampleAt = replaced.lastPositionUpdateTime
        val wasPositionTracked = replaced.isPlaying && replaced.hasReceivedInitialPosition
        val knownReplacingPos = replacingPositionMs.takeIf { it >= 0L }
        val tailMs = replaced.finish(now, knownReplacingPos, replacingSpeed)

        // An adopted mid-song interruption already carries its own earlier play.
        val replacementIsFresh = !replacement.isResumedContinuation && replacement.accumulatedPositionMs == 0L
        if (wasPositionTracked && knownReplacingPos != null && replacementIsFresh) {
            val headMs =
                UnobservedPlaybackRules.headCreditMs(
                    gapMs = now - lastSampleAt,
                    previousTailWallMs = UnobservedPlaybackRules.wallMs(tailMs, replaced.lastPlaybackSpeed),
                    replacingPositionMs = knownReplacingPos,
                    playbackSpeed = replacingSpeed,
                )
            if (headMs > 0L) {
                Log.i(
                    TAG,
                    "No playback samples for ${(now - lastSampleAt) / 1000}s before '${replacement.title}' replaced " +
                        "'${replaced.title}'; crediting ${tailMs}ms tail and ${headMs}ms head",
                )
                replacement.creditUnobservedStart(headMs, now)
            }
        }

        clearInterruptedSession(replaced.packageName, replaced.sessionId)
        saveListeningEvent(replaced)
    }

    private fun tryAdoptInterruptedSession(
        session: PlaybackSession,
        currentPositionMs: Long,
        incomingDurationMs: Long?,
        candidatePositionMs: Long = currentPositionMs,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val interrupted = interruptedSessions[session.packageName] ?: return false
        if (!InterruptedSessionPolicy.canResume(
                interrupted = interrupted,
                title = session.title,
                artist = session.artist,
                incomingPositionMs = candidatePositionMs,
                incomingDurationMs = incomingDurationMs,
                now = now,
            )
        ) {
            return false
        }
        if (!interruptedSessions.remove(session.packageName, interrupted)) {
            return false
        }
        persistInterruptedSessionsAsync()
        session.adoptContinuation(interrupted, currentPositionMs, now)
        Log.i(
            TAG,
            "Adopted interrupted mid-song session ${interrupted.sessionId} for '${session.title}' " +
                "at ${currentPositionMs}ms (prior play: ${interrupted.accumulatedPlayMs}ms, wasSaved=${interrupted.wasSaved})",
        )
        return true
    }

    private fun recoverPersistedSessions() {
        serviceScope.launch {
            try {
                if (needsSessionRecovery) {
                    Log.i(TAG, "Detected unclean shutdown, attempting session recovery")
                    try {
                        userPreferencesDao.getSync()?.let { applyUserPreferences(it) }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to refresh preferences before session recovery", e)
                    }
                    val recoveredSessions = sessionPersistence.loadSessions()

                    if (recoveredSessions.isNotEmpty()) {
                        Log.i(TAG, "Recovered ${recoveredSessions.size} sessions from persistence")

                        // Process recovered sessions - they were interrupted
                        for (state in recoveredSessions) {
                            // Dedup guard: if an event with this sessionId and start timestamp already
                            // reached the database, do NOT re-queue it — that would double-count the play.
                            val alreadySaved =
                                try {
                                    listeningRepository
                                        .getEventsBySessionId(state.sessionId)
                                        .any {
                                            (state.trackId == null || it.track_id == state.trackId) &&
                                                it.timestamp == state.startTimestamp
                                        }
                                } catch (e: Exception) {
                                    false
                                }
                            if (alreadySaved) {
                                Log.i(TAG, "Skipping recovery of '${state.trackTitle}' — event already saved (session ${state.sessionId})")
                                continue
                            }

                            // FIX: Don't add time since last save - the session was interrupted
                            // and we can't know if playback actually continued after last save.
                            // Using only the persisted play time prevents inflation from device sleep.
                            val estimatedPlayTime = state.totalPlayedMs

                            // Recovered sessions keep their full accumulated play time; a
                            // fixed 1-hour cap would silently truncate legitimately long
                            // content (podcasts, mixes) that the user allows to be tracked.
                            val cappedPlayTime = estimatedPlayTime.coerceAtLeast(0L)

                            if (cappedPlayTime < minimumPlayDurationMs()) continue

                            // Sessions are persisted across process death. One written by an
                            // older build (before default-deny) can reference an app that is no
                            // longer tracked — a Viber voice note, say. Replaying it would put the
                            // very content this model excludes back into the journal.
                            if (!decideTracking(state.packageName).shouldTrack) {
                                Log.i(
                                    TAG,
                                    "Dropping recovered session from untracked app: ${state.packageName}",
                                )
                                continue
                            }

                            // Resolve the track. Sessions persisted before their
                            // trackId was assigned (track insert still in flight when
                            // we were killed) used to be dropped here — losing the play
                            // entirely. Resolve by title/artist instead.
                            val trackId =
                                state.trackId ?: try {
                                    getOrInsertTrack(state.trackTitle, state.trackArtist, state.trackAlbum).id
                                } catch (e: Exception) {
                                    Log.e(TAG, "Could not resolve track for recovered session '${state.trackTitle}'", e)
                                    null
                                }
                            if (trackId == null) {
                                Log.w(TAG, "Dropping unrecoverable session '${state.trackTitle}' (no trackId, resolution failed)")
                                continue
                            }

                            // Resolve a reliable duration and apply the same content/duration
                            // rules as the live save paths before replaying a recovered session.
                            val reliableDuration =
                                state.estimatedDurationMs?.takeIf { it > 0L } ?: try {
                                    trackRepository
                                        .getById(trackId)
                                        .first()
                                        ?.duration
                                        ?.takeIf { it > 0L }
                                        ?: getTrackDurationFromMetadata(trackId)
                                } catch (e: Exception) {
                                    null
                                }

                            if (shouldRejectByTrackingRules(
                                    state.packageName,
                                    state.trackTitle,
                                    state.trackArtist,
                                    reliableDuration ?: 0L,
                                )
                            ) {
                                continue
                            }

                            if (shouldFilterContent(
                                    state.packageName,
                                    localMetadataCache.get(trackId),
                                    state.trackTitle,
                                    state.trackArtist,
                                )
                            ) {
                                continue
                            }

                            // Also cap at 3x the reliable duration for sanity
                            val finalPlayTime =
                                if (reliableDuration != null && reliableDuration > 0) {
                                    cappedPlayTime.coerceAtMost(reliableDuration * 3)
                                } else {
                                    cappedPlayTime
                                }

                            if (finalPlayTime < minimumPlayDurationMs()) continue

                            val resolvedEndTimestamp =
                                maxOf(state.lastResumeTimestamp, state.startTimestamp + finalPlayTime)

                            // Create a listening event for the recovered session
                            val event =
                                ListeningEvent(
                                    track_id = trackId,
                                    timestamp = state.startTimestamp,
                                    playDuration = finalPlayTime,
                                    completionPercentage =
                                        durationEstimator.calculateCompletionPercent(
                                            finalPlayTime,
                                            reliableDuration,
                                            false,
                                        ),
                                    source = state.packageName,
                                    wasSkipped = false,
                                    isReplay = false,
                                    estimatedDurationMs = reliableDuration,
                                    pauseCount = state.pauseCount,
                                    sessionId = state.sessionId,
                                    endTimestamp = resolvedEndTimestamp,
                                    wasInterrupted = true, // Mark as recovered/interrupted session
                                )

                            trackingManager.queueEvent(
                                event,
                                state.sessionId,
                                isContinuationUpdate = state.isResumedContinuation,
                            )
                            if (!interruptedSessions.containsKey(state.packageName) &&
                                InterruptedSessionPolicy.shouldRecord(
                                    stopPositionMs = state.lastKnownPositionMs,
                                    accumulatedPlayMs = finalPlayTime,
                                    estimatedDurationMs = reliableDuration,
                                    hasReceivedInitialPosition = state.lastKnownPositionMs >= InterruptedSessionPolicy.MIN_MID_SONG_POSITION_MS,
                                )
                            ) {
                                interruptedSessions[state.packageName] =
                                    InterruptedSessionState(
                                        sessionId = state.sessionId,
                                        packageName = state.packageName,
                                        trackId = trackId,
                                        title = state.trackTitle,
                                        artist = state.trackArtist,
                                        album = state.trackAlbum,
                                        startTimestamp = state.startTimestamp,
                                        endedAtTimestamp = resolvedEndTimestamp,
                                        playbackStartPositionMs = state.playbackStartPositionMs,
                                        stopPositionMs = state.lastKnownPositionMs,
                                        accumulatedPlayMs = finalPlayTime,
                                        estimatedDurationMs = reliableDuration,
                                        pauseCount = state.pauseCount,
                                        totalPauseDurationMs = 0L,
                                        seekCount = 0,
                                        positionUpdatesCount = 0,
                                        wasSaved = true,
                                        wasReplay = false,
                                    )
                                persistInterruptedSessionsAsync()
                            }
                            Log.i(TAG, "Queued recovered event for '${state.trackTitle}': ${finalPlayTime}ms (was ${estimatedPlayTime}ms)")
                        }
                    }
                }

                // Clear persisted sessions after recovery
                sessionPersistence.clearSessions()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to recover persisted sessions", e)
            }
        }
    }

    private fun startSessionAutoSave() {
        if (autoSaveJob?.isActive == true) return

        Log.d(TAG, "Starting session auto-save")

        autoSaveJob =
            serviceScope.launch {
                while (isActive) {
                    delay(SESSION_AUTOSAVE_INTERVAL_MS)
                    if (!hasActivePlayback()) {
                        Log.d(TAG, "No active playback, stopping auto-save")
                        break
                    }
                    saveSessionsToPersistence()
                }
            }
    }

    /**
     * Check if there is any active music playback.
     * Used to optimize polling frequency and notification behavior.
     */
    private fun hasActivePlayback(): Boolean =
        playbackStates.values.any { session ->
            session.isPlaying && session.isLikelyMusic
        }

    // Position polling job for accurate duration tracking
    private var positionPollingJob: Job? = null

    /**
     * One-shot sweep armed when service activity settles, so a session whose source app
     * disappeared clears shortly after rather than waiting for the next heartbeat tick.
     * See [scheduleStrandedSessionReap].
     */
    private var strandedReapJob: Job? = null

    /**
     * Start polling MediaSession controllers for position updates.
     * Only runs when there is active playback.
     */
    private fun startPositionPolling() {
        // Only start if not already running
        if (positionPollingJob?.isActive == true) return

        Log.d(TAG, "Starting position polling (active playback detected)")

        positionPollingJob =
            serviceScope.launch {
                while (isActive) {
                    if (!hasActivePlayback()) {
                        Log.d(TAG, "No active playback, stopping position polling")
                        break
                    }

                    pollMediaSessionPositions()

                    // Use smart adaptive polling interval based on song phase
                    val interval = calculateSmartPollingInterval()
                    delay(interval)
                }
            }
    }

    /**
     * Polling interval by song phase: tightest at the start (skip detection) and the end
     * (completion detection), loosest in the middle, where the MediaSession callbacks already
     * catch state changes.
     *
     * ~50% fewer polls for a 3-4 minute song than a fixed interval, keeping the accuracy where it
     * matters most (skip/completion detection).
     */
    private fun calculateSmartPollingInterval(): Long {
        val activeSession = playbackStates.values.firstOrNull { it.isPlaying && it.isLikelyMusic }
        val isScreenInteractive = runCatching { powerManager.isInteractive }.getOrDefault(true)
        return PollingIntervalPolicy.computeIntervalMs(
            estimatedDurationMs = activeSession?.estimatedDurationMs,
            currentPositionMs = activeSession?.lastRecordedPosition ?: 0L,
            isScreenInteractive = isScreenInteractive,
        )
    }

    private fun updateServiceLifecycle() {
        val hasActive = hasActivePlayback()

        if (hasActive) {
            retryForegroundPromotionIfNeeded()
            startPositionPolling()
            startSessionAutoSave()
        } else {
            // Stop jobs if running
            if (positionPollingJob?.isActive == true) {
                Log.d(TAG, "Stopping position polling (no active playback)")
                positionPollingJob?.cancel()
                positionPollingJob = null
            }

            if (autoSaveJob?.isActive == true) {
                Log.d(TAG, "Stopping session auto-save (no active playback)")
                autoSaveJob?.cancel()
                autoSaveJob = null
            }

            refreshTrackingNotification()
        }

        // A session can outlive its source: the app is killed, its notification disappears, and
        // the removal callback never arrives (or arrives stripped of the metadata that made it
        // recognizable). Nothing above would notice, so the notification stays pinned to a
        // finished item indefinitely. The reaper is the backstop.
        scheduleStrandedSessionReap()
    }

    /**
     * Arms a single delayed sweep that evicts sessions whose source app is gone, so a finished
     * item cannot stay pinned to the foreground notification.
     *
     * Two independent conditions trigger eviction:
     *
     * 1. **Below the minimum play duration and paused.** Such a session can never be saved —
     *    `saveListeningEvent` discards it — so dropping it loses nothing. This is the voice-note
     *    case: too short to journal, but previously left in memory driving the notification.
     * 2. **No live MediaController and no posted notification for the package.** The app is gone
     *    (killed, or it retracted its notification) but Tempo still holds the session.
     *
     * A legitimately paused track survives both: its media notification is still posted, and once
     * it has played past the minimum it is no longer eligible under rule 1.
     *
     * One-shot and event-driven. The recurring backstop is the service heartbeat,
     * which already ticks every five minutes, so this adds no second long-lived timer: a session
     * is swept shortly after activity stops, and again on each heartbeat if anything survives.
     * Re-arming happens only from [updateServiceLifecycle], never from the sweep itself.
     */
    private fun scheduleStrandedSessionReap() {
        if (playbackStates.isEmpty()) return
        if (strandedReapJob?.isActive == true) return

        strandedReapJob =
            serviceScope.launch {
                delay(StrandedSessionRules.STRANDED_SESSION_GRACE_MS + 5_000L)
                reapStrandedSessions()
            }
    }

    /**
     * Drops every session that meets the eviction rules in [scheduleStrandedSessionReap].
     * Returns true when at least one session was removed.
     *
     * A session evicted because its app vanished is *saved* first — losing the removal callback
     * is exactly the case this sweeps up, and the play it was holding is usually legitimate. A
     * session evicted for being too short to count is discarded, because the save path would
     * reject it anyway.
     */
    private fun reapStrandedSessions(): Boolean =
        // Both callers are fire-and-forget coroutines on serviceScope, where an escaping
        // exception is fatal to the process instead of being contained. The sweep is only a
        // backstop, so a failed pass must leave the sessions alone and let the next tick retry.
        try {
            sweepStrandedSessions()
        } catch (e: Exception) {
            Log.w(TAG, "Stranded-session sweep failed; keeping sessions for the next heartbeat", e)
            false
        }

    private fun sweepStrandedSessions(): Boolean {
        if (playbackStates.isEmpty()) return false

        val now = System.currentTimeMillis()
        val minimumPlayDuration = minimumPlayDurationMs()

        // Fetched at most once per sweep, and only when a session actually needs it: reading
        // `activeNotifications` is a binder IPC that marshals the whole notification list, so
        // calling it per session would be the expensive part of this loop.
        var postedPackages: Set<String>? = null
        var reaped = false

        playbackStates.snapshotEntries().forEach { (packageName, session) ->
            val reason =
                StrandedSessionRules.reapReason(
                    snapshot =
                        StrandedSessionRules.Snapshot(
                            packageName = packageName,
                            isPlaying = session.isPlaying,
                            playDurationMs = session.calculateCurrentPlayDuration(),
                            lastUpdateAt = session.lastPositionUpdateTime,
                            hasLiveController = hasLiveController(packageName),
                        ),
                    minimumPlayDurationMs = minimumPlayDuration,
                    now = now,
                    // Rule 1 is decided by local state alone, so the IPC is deferred until a
                    // session gets past it.
                    postedNotificationPackages = {
                        if (postedPackages == null) postedPackages = postedNotificationPackages()
                        postedPackages
                    },
                ) ?: return@forEach

            if (playbackStates.remove(packageName, session)) {
                reaped = true
                Log.i(
                    TAG,
                    "Reaping stranded session for $packageName ('${session.title}'): ${reason.description}",
                )
                if (reason == StrandedSessionRules.Reason.SOURCE_GONE) {
                    // The app vanished at some point after the last sample; don't extrapolate
                    // play across the minute-plus this sweep waits before acting.
                    if (session.hasReceivedInitialPosition) session.finish(now = session.lastPositionUpdateTime)
                    endAndSaveSession(session, allowResumeContinuation = true)
                } else {
                    session.finish()
                }
            }
        }

        if (reaped) {
            refreshTrackingNotification()
            updateServiceLifecycle()
        }
        return reaped
    }

    /** True when a live MediaController is registered for the package. */
    private fun hasLiveController(packageName: String): Boolean =
        synchronized(activeControllers) { activeControllers.containsKey(packageName) }

    /**
     * Package names that currently have a posted notification.
     *
     * Returns null whenever the answer is unknown — the listener is disconnected, or the system
     * rejected the query — because assuming "gone" would evict every session at once during a
     * listener outage.
     */
    private fun postedNotificationPackages(): Set<String>? {
        if (!isListenerConnected) return null
        // Reading active notifications is a binder call into the notification manager, which
        // validates this listener's service token and throws SecurityException once that token
        // is no longer registered (Android 15+: ManagedServices.checkServiceTokenLocked).
        // onListenerDisconnected can arrive late, or never if the process was frozen, so a
        // connected flag alone does not make the query safe. The answer is then "unknown", not
        // "no notifications posted": returning null keeps every session instead of evicting a
        // live one, which is exactly what a rebind must not do.
        val posted =
            try {
                activeNotifications
            } catch (e: SecurityException) {
                Log.w(TAG, "Notification listener token rejected; posted notifications unknown", e)
                handleRevokedListenerToken("posted_notifications")
                null
            }
        return posted?.mapTo(mutableSetOf()) { it.packageName }
    }

    /**
     * Poll all active MediaSession controllers for position updates.
     * Updates the corresponding PlaybackSession with accurate position data.
     */
    private fun pollMediaSessionPositions() {
        if (shouldPauseForBattery()) {
            handleBatteryCritical()
            return
        }

        // ConcurrentHashMap provides weakly consistent iteration that won't throw
        // ConcurrentModificationException. Create a copy to avoid issues with
        // entries being removed during iteration.
        val controllerSnapshot: List<Pair<String, MediaController>> =
            activeControllers.snapshotEntries()

        controllerSnapshot.forEach { (packageName, controller) ->
            try {
                // Session first: a registered player with nothing tracked costs no binder call.
                val session = playbackStates[packageName] ?: return@forEach
                val playbackState = controller.playbackState ?: return@forEach
                if (PlaybackStateClassifier.isTransientState(playbackState.state)) {
                    session.markObserved()
                    return@forEach
                }

                val currentPosition = PlaybackPositionResolver.resolveCurrentPositionMs(playbackState, session.estimatedDurationMs)
                val isPlaying = playbackState.state == PlaybackState.STATE_PLAYING

                // Positions only mean something for the track the session is about. If the player
                // moved on and the metadata callback never came (or is still stuck in a frozen
                // process's queue), applying the new track's positions here would keep the old
                // track "playing" on borrowed time. Metadata is a costly read (it carries the
                // artwork), so confirm the track only when the state hints at a change.
                val pollNow = System.currentTimeMillis()
                val queueItemId = playbackState.activeQueueItemId
                val checkIdentity =
                    TrackIdentityCheckPolicy.shouldCheck(
                        positionMs = currentPosition,
                        lastRecordedPositionMs = session.lastRecordedPosition,
                        hasReceivedInitialPosition = session.hasReceivedInitialPosition,
                        durationMs = session.estimatedDurationMs,
                        elapsedSinceSampleMs = pollNow - session.lastPositionUpdateTime,
                        playbackSpeed = playbackState.playbackSpeed,
                        queueItemId = queueItemId,
                        lastQueueItemId = session.lastQueueItemId,
                        sinceLastCheckMs = pollNow - session.lastIdentityCheckAt,
                    )
                session.lastQueueItemId = queueItemId
                if (checkIdentity) {
                    session.lastIdentityCheckAt = pollNow
                    val liveIdentity = controller.metadata?.let(::metadataTrackIdentity)
                    if (liveIdentity != null &&
                        !TrackTitleArtistMatcher.isSameTrack(session.title, session.artist, liveIdentity.first, liveIdentity.second)
                    ) {
                        Log.i(TAG, "Poll: $packageName moved from '${session.title}' to '${liveIdentity.first}' without a callback; reconciling")
                        reconcileController(packageName)
                        return@forEach
                    }
                }

                var adoptedNow = false
                if (isPlaying && !session.isResumedContinuation) {
                    val now = System.currentTimeMillis()
                    val currentPlayMs = session.calculateCurrentPlayDuration(now)
                    val candidatePos =
                        InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
                            hasReceivedInitialPosition = session.hasReceivedInitialPosition,
                            currentPositionMs = currentPosition,
                            playbackStartPositionMs = session.playbackStartPosition,
                            lastRecordedPositionMs = session.lastRecordedPosition,
                            lastPositionUpdateTimeMs = session.lastPositionUpdateTime,
                            sessionStartTimestampMs = session.startTimestamp,
                            currentPlayDurationMs = currentPlayMs,
                            now = now,
                        )
                    if (candidatePos != null) {
                        adoptedNow =
                            tryAdoptInterruptedSession(
                                session = session,
                                currentPositionMs = currentPosition,
                                incomingDurationMs = session.estimatedDurationMs,
                                candidatePositionMs = candidatePos,
                                now = now,
                            )
                        if (adoptedNow && !session.isPlaying) {
                            session.resume(now)
                        }
                    } else if (currentPlayMs >= InterruptedSessionPolicy.MIN_MID_SONG_POSITION_MS) {
                        clearInterruptedSession(packageName)
                    }
                }

                // Update position tracking
                if (!adoptedNow) {
                    session.updatePosition(
                        newPosition = currentPosition,
                        isCurrentlyPlaying = isPlaying,
                        playbackSpeed = playbackState.playbackSpeed,
                    )
                }

                if (session.pendingReplayDetected) {
                    processMediaControllerState(controller)
                    return@forEach
                }

                // Log periodically for debugging (every ~30 seconds of accumulated play time)
                val accumulated = session.calculateCurrentPlayDuration()
                if (isPlaying && accumulated > 0 && accumulated % 30000 < 10000) {
                    Log.d(
                        TAG,
                        "Position poll: '${session.title}' - position: ${currentPosition}ms, accumulated: ${accumulated}ms",
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error polling position for $packageName", e)
            }
        }
    }

    private suspend fun saveSessionsToPersistence() {
        try {
            // Create a snapshot to avoid ConcurrentModificationException
            val statesSnapshot = playbackStates.snapshotEntries()
            // Persist sessions even before their trackId is resolved — title/artist
            // are enough to recover the play after a kill, and recovery resolves the
            // track lazily. Dropping these sessions used to lose plays entirely.
            val currentSessions =
                statesSnapshot
                    .map { (_, session) ->
                        SessionState(
                            sessionId = session.sessionId,
                            packageName = session.packageName,
                            trackId = session.trackId,
                            trackTitle = session.title,
                            trackArtist = session.artist,
                            trackAlbum = session.album,
                            startTimestamp = session.startTimestamp,
                            lastResumeTimestamp = session.lastPositionUpdateTime,
                            totalPlayedMs = session.calculateCurrentPlayDuration(),
                            isPlaying = session.isPlaying,
                            pauseCount = session.pauseCount,
                            estimatedDurationMs = session.estimatedDurationMs,
                            playbackStartPositionMs = session.playbackStartPosition,
                            lastKnownPositionMs = session.lastKnownPosition,
                            isResumedContinuation = session.isResumedContinuation,
                        )
                    }.associateBy { it.sessionId }

            if (currentSessions.isNotEmpty()) {
                sessionPersistence.saveSessions(currentSessions)
            } else {
                // No active sessions — clear any stale persisted sessions so a
                // later kill cannot resurrect (and double-count) finished plays.
                sessionPersistence.clearSessions()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to auto-save sessions", e)
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")

        // Always (re-)assert the foreground state here. If the system restarts the service
        // to deliver an intent (e.g. ACTION_BATTERY_RECOVERED via startForegroundService) and
        // onCreate's startForeground didn't land within the ANR/low-memory restart window,
        // the system throws BadForegroundServiceNotificationException. Asserting here makes
        // the foreground promotion idempotent and deadline-safe on Android 14+.
        if (!startForegroundServiceWithNotification()) {
            // onCreate may already have failed to promote; retrying here is still worthwhile so a
            // channel that has since been recreated is picked up.
            //
            // Do NOT stopSelf() here. If this instance was started with startForegroundService() and
            // startForeground() never reached the system server, ServiceRecord.fgRequired is still
            // set, and bringing the service down while it is set makes the system crash the process
            // (ActiveServices.bringDownServiceLocked → SERVICE_FOREGROUND_CRASH_MSG → a
            // RemoteServiceException thrown from ActivityThread$H.handleMessage). Staying alive keeps
            // the one non-crashing outcome — a later startForeground() — reachable.
            Log.e(TAG, "Could not enter the foreground yet; leaving the service running for a retry")
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_BATTERY_RECOVERED -> handleBatteryRecovered()
        }
        return START_STICKY // Restart if killed
    }

    private fun handleBatteryCritical() {
        if (!shouldPauseForBattery()) return
        Log.i(TAG, "Critical battery reached — pausing and saving active tracking sessions")
        playbackStates.snapshotEntries().forEach { (packageName, session) ->
            if (playbackStates.remove(packageName, session)) {
                endAndSaveSession(session, allowResumeContinuation = true)
            }
        }
        updateTrackingNotification(null, null)
        updateServiceLifecycle()
    }

    private fun handleBatteryRecovered() {
        Log.i(TAG, "Battery recovered — rescanning active notifications and media sessions")
        // Invalidate battery cache so shouldPauseForBattery() reads fresh level
        BatteryUtils.invalidateCache()
        // Re-scan any notifications and media sessions that were missed while paused
        serviceScope.launch {
            withContext(Dispatchers.Main) {
                try {
                    activeNotifications?.forEach { sbn ->
                        if (isMusicNotification(sbn)) {
                            processNotificationPosted(sbn)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error rescanning notifications after battery recovery", e)
                }
                rescanActiveMediaSessions()
                updateServiceLifecycle()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        Log.d(TAG, "onBind: ${intent?.action}")
        return super.onBind(intent)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()

        synchronized(connectionLock) {
            if (isListenerConnected) {
                Log.e(TAG, "onListenerConnected called on an already connected service! This can result in duplicate events.")
                return
            }
            isListenerConnected = true
        }
        TrackingServiceHeartbeat.markListenerConnected(this)
        retryForegroundPromotionIfNeeded()

        Log.i(TAG, "NotificationListener connected - scanning active notifications")

        // Scan existing notifications for music that's already playing
        // Delay briefly to allow system binder registration before querying notifications
        serviceScope.launch {
            delay(500) // Wait for system to fully register the listener
            withContext(Dispatchers.Main) {
                try {
                    activeNotifications?.forEach { sbn ->
                        if (isMusicNotification(sbn)) {
                            processNotificationPosted(sbn)
                        }
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "SecurityException scanning notifications - listener may have been rebound", e)
                } catch (e: Exception) {
                    Log.e(TAG, "Error scanning active notifications", e)
                }

                // Also initialize/rescan active MediaSessions in case initialization failed
                // earlier before the listener token was ready, or sessions were missed.
                if (!isMediaSessionManagerInitialized) {
                    initializeMediaSessionManager()
                }
                rescanActiveMediaSessions()

                // Update lifecycle after initial scan using the correct context
                updateServiceLifecycle()
            }
        }
    }

    override fun onListenerDisconnected() {
        synchronized(connectionLock) {
            isListenerConnected = false
        }
        TrackingServiceHeartbeat.markListenerDisconnected(this)
        teardownMediaSessionManager()

        super.onListenerDisconnected()
        Log.w(TAG, "NotificationListener disconnected - attempting reconnect")

        if (PermissionUtils.isNotificationListenerEnabled(this)) {
            runCatching {
                requestRebind(ComponentName(this, MusicTrackingService::class.java))
                TrackingServiceHeartbeat.markRebindRequested(applicationContext)
            }.onFailure {
                Log.w(TAG, "Failed to request rebind in onListenerDisconnected", it)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (!isMusicNotification(sbn)) return
        TrackingServiceHeartbeat.markNotificationCallback(this)

        Log.d(TAG, "Music notification posted: ${sbn.packageName}")
        processNotificationPosted(sbn)
        updateServiceLifecycle()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return

        // Do NOT gate this on isMusicNotification(sbn).
        //
        // A removed notification frequently arrives without the transport category and
        // EXTRA_MEDIA_SESSION that made it look like media when it was posted. Re-running that
        // check here therefore returned false, the removal was skipped, and the session stayed in
        // playbackStates forever. Because updateServiceLifecycle() Keeps showing the
        // last paused session, that stranded entry pinned the foreground notification to a
        // finished Viber voice note — surviving even a force-stop of the source app, which is
        // exactly what users reported.
        //
        // If we are holding a session for the package, the removal is ours to process.
        if (!playbackStates.containsKey(sbn.packageName)) return
        TrackingServiceHeartbeat.markNotificationCallback(this)

        Log.d(TAG, "Music notification removed: ${sbn.packageName}")
        processNotificationRemoved(sbn)
        updateServiceLifecycle()
    }

    /**
     * Decides whether a posted notification is a music-source notification.
     *
     * The allowlist is consulted first; only then does the notification shape matter:
     * - An allowed app (curated, user-added, or opted-in unknown) is a candidate source.
     * - A blocked or never-tracked app is rejected outright — and never offered in the inbox.
     * - An unrecognized app is rejected and recorded so the user can allow it in one tap.
     */
    private fun isMusicNotification(sbn: StatusBarNotification): Boolean {
        val packageName = sbn.packageName
        if (packageName == this.packageName) return false

        val decision = decideTracking(packageName)
        if (decision == TrackingDecision.BLOCKED || decision == TrackingDecision.NEVER_TRACKED) {
            return false
        }

        val notification = sbn.notification
        val category = notification.category
        if (NotificationMediaClassifier.isDefinitelyNonPlayback(category, notification.flags)) {
            return false
        }

        // Only unparcel notification.extras after package-policy and header fast-path checks pass.
        val extras = notification.extras
        val hasMediaToken = extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        val template = extras.getString(Notification.EXTRA_TEMPLATE)
        val hasProgressBar =
            extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 ||
                extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)

        return when (decision) {
            TrackingDecision.ALLOW ->
                NotificationMediaClassifier.isPlaybackNotification(
                    category = category,
                    flags = notification.flags,
                    hasMediaSessionExtra = hasMediaToken,
                    template = template,
                    hasProgressBar = hasProgressBar,
                )

            TrackingDecision.UNKNOWN -> {
                if (NotificationMediaClassifier.looksLikeUnrecognizedMedia(
                        category = category,
                        flags = notification.flags,
                        hasMediaSessionExtra = hasMediaToken,
                        template = template,
                    )
                ) {
                    Log.i(TAG, "Refusing media notification from unrecognized app: $packageName")
                    recordDetectedApp(
                        packageName = packageName,
                        title = extras.getCharSequence(EXTRA_TITLE)?.toString()?.trim(),
                    )
                }
                false
            }

            TrackingDecision.BLOCKED, TrackingDecision.NEVER_TRACKED -> false
        }
    }

    // Last processed media notification per package; see processNotificationPosted.
    private val lastNotificationFingerprints = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun processNotificationPosted(sbn: StatusBarNotification) {
        if (shouldPauseForBattery()) {
            Log.d(TAG, "Tracking paused (low battery) — ignoring notification from ${sbn.packageName}")
            // Save any in-progress session so no listening data is lost
            val session = playbackStates.remove(sbn.packageName)
            if (session != null) {
                endAndSaveSession(session, allowResumeContinuation = true)
            }
            // Reflect paused-for-battery state in foreground notification
            updateTrackingNotification(null, null)
            return
        }

        val packageName = sbn.packageName
        val notification = sbn.notification
        val extras = notification.extras

        // Players re-post their media notification for things Tempo doesn't read (artwork
        // loading, a like button, progress). An identical text and action set for a package Tempo
        // is already tracking changes nothing, so skip the controller reads below. Play/pause
        // swaps the action, so it still gets through.
        val fingerprint =
            buildString {
                append(sbn.key).append('|')
                append(extras.getCharSequence(EXTRA_TITLE)).append('|')
                append(extras.getCharSequence(EXTRA_TEXT)).append('|')
                append(extras.getCharSequence(EXTRA_SUB_TEXT)).append('|')
                append(extras.getCharSequence(EXTRA_INFO_TEXT))
                notification.actions?.forEach { append('|').append(it.title) }
            }
        val previousFingerprint = lastNotificationFingerprints.put(packageName, fingerprint)
        if (fingerprint == previousFingerprint && playbackStates.containsKey(packageName)) return

        val rawTitle = extras.getCharSequence(EXTRA_TITLE)?.toString()?.trim()
        // Skip notifications with empty titles - metadata hasn't fully arrived yet
        if (rawTitle.isNullOrBlank()) {
            Log.d(TAG, "Ignoring notification with empty title from $packageName")
            return
        }
        val artist = extractArtistFromNotification(extras, rawTitle)

        // Clean title using the exact split that extracted the artist (avoids mismatch/over-stripping)
        val titleSplit = TrackTitleArtistMatcher.splitTitleAndArtist(rawTitle, ::isPlaceholderArtist)
        val title =
            if (titleSplit != null && (artist == "Unknown Artist" || artist == titleSplit.second)) {
                titleSplit.first
            } else {
                rawTitle
            }

        val rawExtraText = extras.getCharSequence(EXTRA_TEXT)?.toString()?.trim()
        val notificationTextAlbum =
            rawExtraText?.let {
                TrackTitleArtistMatcher.splitArtistAndAlbumFromNotificationText(it).second
            }

        val notificationAlbum =
            AlbumNameResolver.clean(
                extras
                    .getCharSequence(EXTRA_SUB_TEXT)
                    ?.toString()
                    ?.trim()
                    ?.takeIf { !it.equals(artist, ignoreCase = true) } // Don't use SUB_TEXT if it's the artist
                    ?: notificationTextAlbum
                    ?: extras.getCharSequence(EXTRA_INFO_TEXT)?.toString()?.trim(),
                title,
                artist,
            )

        // Guard against stale notifications arriving right after a MediaController track change.
        val liveController = activeControllers[packageName]
        val liveMetadata = liveController?.metadata
        val liveIdentity = liveMetadata?.let(::metadataTrackIdentity)
        if (liveIdentity != null) {
            val (liveTitle, liveArtist) = liveIdentity
            if (!TrackTitleArtistMatcher.isSameTrack(liveTitle, liveArtist, title, artist)) {
                Log.d(TAG, "Ignoring stale notification '$title' for $packageName; live MediaController reports '$liveTitle'")
                return
            }
        }
        // The MediaSession describes the same track with real fields; the notification's text slots
        // only guess at the album and carry no duration. Without these, plays first seen through
        // the notification were stored with no album (empty album stats) and an unknown length
        // (completion falls back to a guess).
        val matchedLiveMetadata = liveMetadata?.takeIf { liveIdentity != null }
        val album =
            matchedLiveMetadata
                ?.let { AlbumNameResolver.clean(it.getString(MediaMetadata.METADATA_KEY_ALBUM), title, artist) }
                ?: notificationAlbum
        val liveDurationMs =
            matchedLiveMetadata
                ?.getLong(MediaMetadata.METADATA_KEY_DURATION)
                ?.takeIf { it > 0L }

        // Manual video/non-music override: never track this content, even from an
        // otherwise enabled music app (e.g. a podcast episode on a music app).
        if (manualContentOverride(title, artist) == ContentOverrideType.VIDEO) {
            removeRejectedSession(packageName, title, artist)
            refreshTrackingNotification()
            updateServiceLifecycle()
            return
        }

        val controllerState = liveController?.playbackState?.state
        val inferredIsPlaying: Boolean? =
            if (controllerState != null) {
                if (PlaybackStateClassifier.isTransientState(controllerState)) {
                    null
                } else {
                    controllerState == PlaybackState.STATE_PLAYING
                }
            } else {
                NotificationMediaClassifier.inferPlayingStateFromActions(
                    notification.actions?.map { it.title }.orEmpty(),
                )
            }

        // Check ad patterns before creating/replacing a session
        val isAd = isLikelyAdvertisementFromNotification(title, artist, album, packageName)
        val cachedDurationKey = generateHash("$title|$artist")
        val cachedDuration = liveDurationMs ?: durationEstimateCache.get(cachedDurationKey)
        val rejectedByCachedRules =
            cachedDuration != null &&
                shouldRejectByTrackingRules(packageName, title, artist, cachedDuration)
        val liveControllerPos =
            liveController?.playbackState?.let {
                PlaybackPositionResolver.resolveCurrentPositionMs(it, cachedDuration)
            } ?: -1L

        // Atomically check existing session and swap in the new session inside sessionOperationLock
        // so simultaneous notification & MediaSession callbacks cannot double-create or double-save.
        val (sessionAction, targetSession, detachedSession) =
            synchronized(sessionOperationLock) {
                val existing = playbackStates[packageName]

                val isSameTrackInfo =
                    existing != null &&
                        TrackTitleArtistMatcher.isSameTrack(existing.title, existing.artist, title, artist)

                // Detect replay based on accumulated play time exceeding estimated duration
                val isReplayDetected =
                    isSameTrackInfo &&
                        run {
                            val playedMs = existing!!.calculateCurrentPlayDuration()
                            val estimatedDuration = existing.estimatedDurationMs
                            val playedExceedsDuration =
                                PlaybackStateClassifier.shouldSplitOnExceededDuration(
                                    playedMs = playedMs,
                                    estimatedDurationMs = estimatedDuration,
                                    currentPositionMs = liveControllerPos,
                                    hasSegmentReplays = existing.hasSegmentReplays(),
                                )
                            if (playedExceedsDuration) {
                                Log.d(
                                    TAG,
                                    "Notification: Replay detected for '${existing.title}': " +
                                        "played ${playedMs}ms exceeds estimated duration ${estimatedDuration}ms",
                                )
                            }
                            playedExceedsDuration
                        }

                val isSameTrack = isSameTrackInfo && !isReplayDetected

                when {
                    isSameTrack -> Triple("UPDATE", existing, null)
                    isAd -> {
                        val detached =
                            if (existing != null && playbackStates.remove(packageName, existing)) {
                                existing
                            } else {
                                null
                            }
                        Triple("AD", null, detached)
                    }
                    rejectedByCachedRules -> Triple("REJECTED_RULES", null, null)
                    inferredIsPlaying == false -> {
                        // Another track, not playing: the previous one is over either way.
                        val detached = existing?.takeIf { playbackStates.remove(packageName, it) }
                        Triple(if (detached != null) "END_PREVIOUS" else "IGNORE", null, detached)
                    }
                    else -> {
                        val detached =
                            if (existing != null && playbackStates.remove(packageName, existing)) {
                                existing
                            } else {
                                null
                            }
                        val created =
                            PlaybackSession(
                                packageName = packageName,
                                title = title,
                                artist = artist,
                                album = album,
                                isPlaying = true,
                                estimatedDurationMs = cachedDuration,
                                accumulatedPositionMs = 0,
                                lastRecordedPosition = 0,
                                isLikelyMusic = true,
                                notificationKey = sbn.key,
                            )
                        val interrupted = interruptedSessions[packageName]
                        if (interrupted != null) {
                            if (!TrackTitleArtistMatcher.isSameTrack(interrupted.title, interrupted.artist, title, artist)) {
                                clearInterruptedSession(packageName)
                            } else if (liveControllerPos >= 0L) {
                                tryAdoptInterruptedSession(created, liveControllerPos, cachedDuration)
                            }
                        }
                        playbackStates[packageName] = created
                        Triple("NEW", created, detached)
                    }
                }
            }

        when (sessionAction) {
            "IGNORE" -> return

            "END_PREVIOUS" -> {
                if (detachedSession != null) {
                    endAndSaveSession(detachedSession, allowResumeContinuation = true)
                    refreshTrackingNotification()
                }
                return
            }

            "AD" -> {
                if (detachedSession != null) {
                    endAndSaveSession(detachedSession, allowResumeContinuation = true)
                    refreshTrackingNotification()
                }
                if (loggedAdvertisementSkips.put(title, true) == null) {
                    Log.d(TAG, "Skipping likely advertisement: '$title' from $packageName")
                }
                return
            }

            "REJECTED_RULES" -> {
                Log.d(TAG, "Rejecting content by tracking rules (cached duration): '$title' by '$artist'")
                removeRejectedSession(packageName, title, artist)
                refreshTrackingNotification()
                return
            }

            "UPDATE" -> {
                val session = targetSession!!
                session.notificationKey = sbn.key
                if (liveDurationMs != null && (session.estimatedDurationMs ?: 0L) <= 0L) {
                    session.estimatedDurationMs = liveDurationMs
                }
                adoptAlbumIfMissing(session, album)
                if (me.avinas.tempo.utils.ArtistParser
                        .isUnknownArtist(session.artist) &&
                    !me.avinas.tempo.utils.ArtistParser
                        .isUnknownArtist(artist)
                ) {
                    Log.d(TAG, "Notification: Updating session artist from '${session.artist}' to '$artist' for '$title'")
                    session.artist = artist

                    // Update the track in database if we have a trackId
                    session.trackId?.let { trackId ->
                        serviceScope.launch {
                            try {
                                trackResolutionMutex.withLock {
                                    val existingCanonical = trackRepository.findByTitleAndArtist(session.title, artist)
                                    if (existingCanonical != null && existingCanonical.id != trackId) {
                                        session.trackId = existingCanonical.id
                                        Log.i(TAG, "Re-pointed session to canonical track ${existingCanonical.id} for '${session.title}' by '$artist'")
                                        return@withLock
                                    }
                                    val track = trackRepository.getById(trackId).first()
                                    if (track != null &&
                                        me.avinas.tempo.utils.ArtistParser
                                            .isUnknownArtist(track.artist)
                                    ) {
                                        Log.i(TAG, "Updating track $trackId artist from '${track.artist}' to '$artist' (via notification)")
                                        val updatedTrack = track.copy(artist = artist)
                                        trackRepository.update(updatedTrack)

                                        // Re-link artists and schedule coalesced background enrichment
                                        artistLinkingService.linkArtistsForTrack(updatedTrack)
                                        EnrichmentWorker.enqueueBackgroundPending(applicationContext)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to update track artist from notification", e)
                            }
                        }
                    }

                    updateTrackingNotification(title, artist)
                }

                when (inferredIsPlaying) {
                    true -> if (!session.isPlaying) session.resume()
                    false -> if (session.isPlaying) session.pause()
                    null -> Unit
                }
                return
            }

            "NEW" -> {
                val newSession = targetSession!!
                if (detachedSession != null) {
                    closeReplacedSession(
                        replaced = detachedSession,
                        replacement = newSession,
                        replacingPositionMs = liveControllerPos,
                        replacingSpeed = liveController?.playbackState?.playbackSpeed ?: 1.0f,
                    )
                }

                // Clear log debounce caches for fresh logging on new track
                loggedArtistExtractionFailures.evictAll()
                loggedAdvertisementSkips.evictAll()

                updateTrackingNotification(title, artist)

                // Asynchronously resolve and insert track before persisting child records
                serviceScope.launch {
                    try {
                        // CONTENT FILTERING: same rules as the MediaSession path (podcast/
                        // audiobook apps, manual marks, Spotify-API-only mode). Without this,
                        // plays detected via notification are tracked and saved before the
                        // media path gets a chance to filter them out.
                        if (shouldFilterContent(packageName, null, newSession.title, newSession.artist)) {
                            Log.d(TAG, "Content filtered via notification: '${newSession.title}' by '${newSession.artist}' from $packageName")
                            removeRejectedSession(packageName, newSession.title, newSession.artist, newSession)
                            refreshTrackingNotification()
                            updateServiceLifecycle()
                            return@launch
                        }
                        val track =
                            newSession.trackId?.let { trackRepository.getById(it).first() }
                                ?: getOrInsertTrack(newSession.title, newSession.artist, newSession.album)
                        newSession.trackId = track.id

                        // Try to get duration from track or enriched metadata
                        val duration = track.duration?.takeIf { it > 0L } ?: getTrackDurationFromMetadata(track.id)
                        if (duration != null && duration > 0) {
                            // Duration only became known now — re-apply content/duration rules
                            // before this session can be saved.
                            if (shouldRejectByTrackingRules(packageName, title, artist, duration)) {
                                removeRejectedSession(packageName, title, artist, newSession)
                                refreshTrackingNotification()
                                updateServiceLifecycle()
                                return@launch
                            }
                            newSession.estimatedDurationMs = duration
                            // Also cache it for future use
                            durationEstimateCache.put(cachedDurationKey, duration)
                            durationEstimator.recordKnownDuration(title, artist, duration)
                        }

                        Log.d(
                            TAG,
                            "Track ID ${track.id} assigned for '$title' (duration: ${newSession.estimatedDurationMs?.let {
                                "${it / 1000}s"
                            } ?: "unknown"})",
                        )

                        // Extract + save the art off the notification callback (main) thread —
                        // unparcelling the bitmap, JPEG encoding and the file write were all a
                        // jank/ANR risk on rapid track skips.
                        val localArtUrl =
                            existingAlbumArtUri(title, artist)
                                ?: extractAlbumArtFromNotification(notification)
                                    ?.let { saveAlbumArtToStorage(it, title, artist) }
                        if (localArtUrl != null) {
                            Log.d(TAG, "Saved notification art for '$title' by '$artist'")
                        }

                        // If we have local album art, schedule a delayed update
                        // This gives enrichment time to complete first (MusicBrainz is preferred)
                        if (localArtUrl != null) {
                            // Wait for enrichment to complete (give it 10 seconds)
                            delay(10_000)
                            updateTrackAlbumArtIfNeeded(track.id, localArtUrl)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error inserting track", e)
                    } finally {
                        newSession.trackResolutionAttempted = true
                    }
                }
            }
        }
    }

    /**
     * Try to get track duration from enriched metadata.
     */
    private suspend fun getTrackDurationFromMetadata(trackId: Long): Long? =
        try {
            enrichedMetadataRepository.forTrackSync(trackId)?.trackDurationMs
        } catch (e: Exception) {
            Log.w(TAG, "Could not get duration from metadata for track $trackId", e)
            null
        }

    private fun processNotificationRemoved(sbn: StatusBarNotification) {
        val packageName = sbn.packageName
        lastNotificationFingerprints.remove(packageName)
        val existing = playbackStates[packageName] ?: return
        val hasLivePlayingController =
            activeControllers[packageName]?.playbackState?.state == PlaybackState.STATE_PLAYING

        if (NotificationMediaClassifier.shouldIgnoreNotificationRemoval(
                sessionNotificationKey = existing.notificationKey,
                removedNotificationKey = sbn.key,
                hasLivePlayingController = hasLivePlayingController,
            )
        ) {
            if (existing.notificationKey == sbn.key && hasLivePlayingController) {
                existing.notificationKey = null
            }
            Log.d(TAG, "Ignoring notification removal for $packageName (key mismatch or active controller playing)")
            return
        }

        if (!playbackStates.remove(packageName, existing)) return
        endAndSaveSession(existing, allowResumeContinuation = true)
        refreshTrackingNotification()
    }

    private suspend fun getOrInsertTrack(
        title: String,
        artist: String,
        album: String?,
        metadata: LocalMediaMetadata? = null,
    ): Track =
        trackResolutionMutex.withLock {
            val cleanTitle =
                me.avinas.tempo.utils.ArtistParser
                    .cleanTrackTitle(title)

            // Whatever arrived in the album slot is untrusted: notification sub-text/info-text often
            // carries the artist, the app name or a placeholder, and a track's album is written once.
            // Resolve it here so every branch below stores a real release name or nothing at all.
            val resolvedAlbum = AlbumNameResolver.clean(album, title, artist)

            val existing =
                findExistingTrack(title, cleanTitle, artist)
                    ?: artistLinkingService
                        .canonicalArtistString(artist)
                        .takeUnless { it.equals(artist, ignoreCase = true) }
                        ?.let { canonicalArtist ->
                            // Linking rewrites tracks.artist after insert (artist aliases from
                            // merges/renames, re-spelled names, normalised separators), so the row
                            // this play created last time carries the canonical string, not the
                            // one the player sends. Looking up only by the live string inserted a
                            // fresh duplicate on every single play.
                            findExistingTrack(title, cleanTitle, canonicalArtist)?.also {
                                Log.d(TAG, "Matched '$title' by '$artist' via canonical artist '$canonicalArtist'")
                            }
                        }
            if (existing != null) return@withLock handleExistingTrack(existing, artist, resolvedAlbum)

            insertNewTrack(title, artist, resolvedAlbum, metadata)
        }

    /**
     * The stored track for ([title], [artist]), or null. [artist] is whatever spelling the caller
     * wants matched; see [getOrInsertTrack] for why it may be called twice.
     */
    private suspend fun findExistingTrack(
        title: String,
        cleanTitle: String,
        artist: String,
    ): Track? {
        val exactMatch = trackRepository.findByTitleAndArtist(title, artist)

        if (exactMatch != null) {
            Log.d(TAG, "Found exact match for track ${exactMatch.id}: '$title' by '$artist'")
            return exactMatch
        }

        val alias = trackAliasRepository.findAlias(title, artist)
        if (alias != null) {
            val targetTrack = trackRepository.getById(alias.targetTrackId).first()
            if (targetTrack != null) {
                Log.i(TAG, "Smart Alias found: '$title' -> mapped to '${targetTrack.title}' (ID: ${targetTrack.id})")
                return targetTrack
            } else {
                Log.w(TAG, "Orphaned alias found for '$title', ignoring")
            }
        }

        val fuzzyArtistMatch = trackRepository.findByTitleAndArtistFuzzy(title, artist)
        if (fuzzyArtistMatch != null) {
            Log.d(TAG, "Found fuzzy artist match for track ${fuzzyArtistMatch.id}: '$title' by '$artist'")
            return fuzzyArtistMatch
        }

        val titleCandidates = trackRepository.findCandidatesByTitle(title)
        val cleanTitleMatch =
            titleCandidates.find { track ->
                track.title.equals(cleanTitle, ignoreCase = true) &&
                    me.avinas.tempo.utils.ArtistParser
                        .hasAnyMatchingArtist(track.artist, artist)
            }

        if (cleanTitleMatch != null) {
            Log.d(TAG, "Found clean title match for track ${cleanTitleMatch.id}: '$title' by '$artist'")
            return cleanTitleMatch
        }

        val now = System.currentTimeMillis()
        if (now - lastPreferencesFetch > PREFERENCES_CACHE_TTL_MS) {
            try {
                userPreferencesDao.getSync()?.let { applyUserPreferences(it) }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to refresh preferences, using cached value", e)
            }
        }

        val strictMatching = !cachedMergeAlternateVersions

        val candidates =
            trackRepository.findFuzzyCandidates(title, artist).map { track ->
                TrackCandidate(
                    id = track.id,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                )
            }

        val matchResult = TrackMatcher.findBestMatch(title, artist, candidates, strictMatching)

        if (matchResult != null && matchResult.second.overallScore >= TRACK_MATCH_THRESHOLD) {
            val (candidate, result) = matchResult
            val existingTrack = trackRepository.getById(candidate.id).first()

            if (existingTrack != null) {
                Log.d(
                    TAG,
                    "Found fuzzy match for track ${existingTrack.id}: '$title' by '$artist' " +
                        "(score: ${String.format(java.util.Locale.US, "%.2f", result.overallScore)}, type: ${result.matchType})",
                )
                return existingTrack
            }
        }

        return null
    }

    /** The user put this track in an album they made; players must not move it back out. */
    private suspend fun isInCustomAlbum(track: Track): Boolean {
        val album = track.album?.takeIf { it.isNotBlank() } ?: return false
        val artistId = track.primaryArtistId ?: return false
        return try {
            albumDao.isCustomAlbum(album, artistId)
        } catch (e: Exception) {
            Log.w(TAG, "Custom album check failed for track ${track.id}", e)
            false
        }
    }

    /**
     * Update metadata and link artists for an existing track record.
     */
    private suspend fun handleExistingTrack(
        existingTrack: Track,
        newArtist: String,
        newAlbum: String?,
    ): Track {
        // Update artist if the existing track has unknown artist but new one has real artist
        if (me.avinas.tempo.utils.ArtistParser
                .isUnknownArtist(existingTrack.artist) &&
            !me.avinas.tempo.utils.ArtistParser
                .isUnknownArtist(newArtist)
        ) {
            Log.i(TAG, "Updating track ${existingTrack.id} artist from '${existingTrack.artist}' to '$newArtist'")
            val updatedTrack = existingTrack.copy(artist = newArtist, album = newAlbum ?: existingTrack.album)
            trackRepository.update(updatedTrack)

            // Re-link artists now that we have the real artist name
            artistLinkingService.linkArtistsForTrack(updatedTrack)

            // Re-trigger coalesced background enrichment now that we have the real artist
            EnrichmentWorker.enqueueBackgroundPending(applicationContext)

            return updatedTrack
        }

        // Link artists for tracks imported prior to relational artist schema
        if (existingTrack.primaryArtistId == null &&
            !me.avinas.tempo.utils.ArtistParser
                .isUnknownArtist(existingTrack.artist)
        ) {
            serviceScope.launch {
                try {
                    artistLinkingService.linkArtistsForTrack(existingTrack)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to link artists for existing track ${existingTrack.id}", e)
                }
            }
        }

        // The album was previously write-once: whatever the first notification said stuck
        // forever, so a track first seen with a blank/garbage album stayed in the wrong album
        // even after the player exposed the real one. Adopt a better album now that we have
        // one, but never let a worse source overwrite a valid album.
        val resolvedAlbum =
            AlbumNameResolver.choose(
                existing = existingTrack.album,
                candidate = newAlbum,
                title = existingTrack.title,
                artist = existingTrack.artist,
            )
        if (resolvedAlbum != null && resolvedAlbum != existingTrack.album && !isInCustomAlbum(existingTrack)) {
            Log.i(TAG, "Updating album for track ${existingTrack.id}: '${existingTrack.album}' -> '$resolvedAlbum'")
            val updatedTrack = existingTrack.copy(album = resolvedAlbum)
            trackRepository.update(updatedTrack)
            return updatedTrack
        }

        return existingTrack
    }

    /**
     * Insert a new track into the database.
     */
    private suspend fun insertNewTrack(
        title: String,
        artist: String,
        album: String?,
        metadata: LocalMediaMetadata? = null,
    ): Track {
        Log.d(TAG, "Inserting new track: '$title' by '$artist'")

        // Determine content type from metadata if available, otherwise default to MUSIC
        val contentType = metadata?.getContentType()?.toString() ?: "MUSIC"

        val newTrack =
            Track(
                title = title,
                artist = artist,
                album = album,
                duration = null,
                albumArtUrl = null,
                spotifyId = null,
                musicbrainzId = null,
                contentType = contentType,
            )

        val id = trackRepository.insert(newTrack)
        Log.i(TAG, "Inserted new track with ID $id: '$title' by '$artist'")

        if (id <= 0) {
            Log.e(TAG, "Failed to insert track - got invalid ID: $id")
        }

        val insertedTrack = newTrack.copy(id = id)

        // Link artists for the new track (creates Artist records and TrackArtist links)
        if (!me.avinas.tempo.utils.ArtistParser
                .isUnknownArtist(artist)
        ) {
            try {
                val linkedTrack = artistLinkingService.linkArtistsForTrack(insertedTrack)

                // Create pending enrichment entry for new track
                enrichedMetadataRepository.createPendingIfNotExists(id)

                // Trigger coalesced background enrichment
                EnrichmentWorker.enqueueBackgroundPending(applicationContext)

                return linkedTrack
            } catch (e: Exception) {
                Log.e(TAG, "Failed to link artists for track $id", e)
            }
        } else {
            Log.d(TAG, "Deferring artist linking for track $id - artist is unknown, waiting for metadata to settle")

            // Create pending enrichment entry for new track
            enrichedMetadataRepository.createPendingIfNotExists(id)

            // DON'T trigger immediate enrichment for unknown artists - wait for metadata to settle
            // The artist often arrives shortly after via notification or MediaSession update
            // Enrichment will be triggered when the artist is discovered and the track is updated
            // This prevents wasted API calls searching for "Unknown Artist"

            return insertedTrack
        }

        // Fallback: this should only be reached if artistLinkingService.linkArtistsForTrack throws
        // Create pending enrichment entry for new track (enrichment will correct artist if needed)
        enrichedMetadataRepository.createPendingIfNotExists(id)

        return insertedTrack
    }

    /**
     * Save rich local metadata as a fallback for when external enrichment fails.
     * This is called after a delay to give MusicBrainz/Spotify a chance first.
     *
     * Key insight: Even if external enrichment succeeded, it might not have found genres.
     * In that case, we should still use local genre if available.
     */
    // Track IDs we've already logged as enriched (gates a log message only).
    // Bounded LRU + lock: written from IO coroutines on multiple threads, and an
    // unbounded set would grow for the lifetime of the listener service.
    private val loggedEnrichedTracks =
        object : LinkedHashMap<Long, Boolean>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Boolean>): Boolean = size > 256
        }

    private suspend fun saveLocalMetadataFallback(
        trackId: Long,
        localMetadata: LocalMediaMetadata,
    ) {
        try {
            // Always update the local metadata cache (music players send metadata in stages)
            val cachedMetadata = localMetadataCache.get(trackId)
            val updatedLocalMetadata =
                if (cachedMetadata != null) {
                    // Merge: prefer non-null values from latest metadata
                    cachedMetadata.copy(
                        genre = localMetadata.genre ?: cachedMetadata.genre,
                        album = localMetadata.album ?: cachedMetadata.album,
                        year = localMetadata.year ?: cachedMetadata.year,
                        durationMs = localMetadata.durationMs ?: cachedMetadata.durationMs,
                        albumArtBitmap = localMetadata.albumArtBitmap ?: cachedMetadata.albumArtBitmap,
                        albumArtUri = localMetadata.albumArtUri ?: cachedMetadata.albumArtUri,
                    )
                } else {
                    localMetadata
                }
            localMetadataCache.put(trackId, updatedLocalMetadata)

            // Cache local bitmap to storage as offline backup even if remote URL exists
            val alreadyLocalUri =
                updatedLocalMetadata.albumArtUri?.let { it.startsWith("file://") || it.startsWith("/") } == true
            val savedLocalArtUrl =
                if (alreadyLocalUri) {
                    null
                } else {
                    updatedLocalMetadata.albumArtBitmap?.let {
                        saveAlbumArtToStorage(it, updatedLocalMetadata.title, updatedLocalMetadata.artist)
                    }
                }
            if (updatedLocalMetadata.albumArtBitmap != null &&
                (savedLocalArtUrl != null || alreadyLocalUri)
            ) {
                localMetadataCache.put(
                    trackId,
                    updatedLocalMetadata.copy(
                        albumArtBitmap = null,
                        albumArtUri = savedLocalArtUrl ?: updatedLocalMetadata.albumArtUri,
                    ),
                )
            }

            // Check if track already has enriched metadata from external sources
            val existingMetadata = enrichedMetadataRepository.forTrackSync(trackId)

            // Check if enriched art URL exists and is a remote URL
            val enrichedArtUrl = existingMetadata?.albumArtUrl
            val enrichedArtIsRemoteUrl = enrichedArtUrl?.startsWith("http") == true

            // Strategy for album art:
            // - If we have enriched hotlink: Store enriched in EnrichedMetadata, local in Track (as backup)
            // - If no enriched hotlink: Store local in both
            // - UI will try enriched first, fall back to local if it fails, and delete local on success

            // Determine what we should fill in from local metadata
            val hasLocalArt = savedLocalArtUrl != null || updatedLocalMetadata.albumArtUri != null
            val needsAlbumArt = enrichedArtUrl.isNullOrBlank() && hasLocalArt
            val needsGenre = existingMetadata?.genres.isNullOrEmpty() && updatedLocalMetadata.genre != null
            val needsAlbum = existingMetadata?.albumTitle.isNullOrBlank() && updatedLocalMetadata.album != null
            val needsYear = existingMetadata?.releaseYear == null && updatedLocalMetadata.getReleaseYear() != null
            val needsDuration = existingMetadata?.trackDurationMs == null && updatedLocalMetadata.durationMs != null

            val shouldUpdate = existingMetadata == null || needsAlbumArt || needsGenre || needsAlbum || needsYear || needsDuration

            // Keep local art as fallback in Track table when enriched remote hotlink exists
            if (!shouldUpdate) {
                val track = trackRepository.getById(trackId).first()
                if (track != null && track.albumArtUrl.isNullOrBlank() && savedLocalArtUrl != null) {
                    // Store local art in Track table as immediate backup
                    Log.i(TAG, "Storing local art as backup in Track table while enriched hotlink exists")
                    trackRepository.updateAutomaticAlbumArtUrl(trackId, savedLocalArtUrl)
                } else if (track != null && enrichedArtIsRemoteUrl && savedLocalArtUrl != null) {
                    // We have both enriched hotlink and local backup
                    // Keep current setup but log for tracking
                    Log.d(
                        TAG,
                        "Track $trackId: Has enriched hotlink '${enrichedArtUrl?.take(30)}...' and local backup saved: $savedLocalArtUrl",
                    )
                }

                // Only log once per track to reduce spam
                val shouldLogEnriched =
                    synchronized(loggedEnrichedTracks) {
                        if (loggedEnrichedTracks.containsKey(trackId)) {
                            false
                        } else {
                            loggedEnrichedTracks[trackId] = true
                            true
                        }
                    }
                if (shouldLogEnriched) {
                    val hasGenres = !existingMetadata?.genres.isNullOrEmpty()
                    val localHasGenre = updatedLocalMetadata.genre != null
                    if (!hasGenres && !localHasGenre) {
                        Log.d(TAG, "Track $trackId: No genres from external sources or local metadata (local genre was null)")
                    } else {
                        Log.d(
                            TAG,
                            "Track $trackId: Already has enriched metadata. " +
                                "Enriched art: '${enrichedArtUrl?.take(20)}...', Local backup saved: $savedLocalArtUrl",
                        )
                    }
                }
                return
            }

            // Use already-saved local art URL, or get from URI
            val localArtUrl = savedLocalArtUrl ?: updatedLocalMetadata.getBestAlbumArtSource()

            // Update the enriched metadata with local data (only fill in missing fields)
            val updatedMetadata =
                (
                    existingMetadata ?: me.avinas.tempo.data.local.entities
                        .EnrichedMetadata(trackId = trackId)
                ).copy(
                    albumTitle = existingMetadata?.albumTitle ?: updatedLocalMetadata.album,
                    albumArtUrl = existingMetadata?.albumArtUrl ?: localArtUrl,
                    // Set source as LOCAL when using local album art - this allows API sources to replace it later
                    albumArtSource =
                        if (needsAlbumArt && localArtUrl != null) {
                            me.avinas.tempo.data.local.entities.AlbumArtSource.LOCAL
                        } else {
                            existingMetadata?.albumArtSource ?: me.avinas.tempo.data.local.entities.AlbumArtSource.NONE
                        },
                    releaseYear = existingMetadata?.releaseYear ?: updatedLocalMetadata.getReleaseYear(),
                    trackDurationMs = existingMetadata?.trackDurationMs ?: updatedLocalMetadata.durationMs,
                    genres =
                        if (existingMetadata?.genres.isNullOrEmpty() && updatedLocalMetadata.genre != null) {
                            listOf(updatedLocalMetadata.genre)
                        } else {
                            existingMetadata?.genres ?: emptyList()
                        },
                    // Mark as having local metadata if we filled in any fields
                    cacheTimestamp = System.currentTimeMillis(),
                )

            enrichedMetadataRepository.upsertFromAutomaticEnrichment(updatedMetadata)

            // Log what we filled in
            val filledFields = mutableListOf<String>()
            if (needsGenre) filledFields.add("genre='${updatedLocalMetadata.genre}'")
            if (needsAlbumArt && localArtUrl != null) filledFields.add("albumArt")
            if (needsAlbum) filledFields.add("album='${updatedLocalMetadata.album}'")
            if (needsYear) filledFields.add("year=${updatedLocalMetadata.getReleaseYear()}")

            if (filledFields.isNotEmpty()) {
                Log.i(TAG, "Local metadata fallback for track $trackId: ${filledFields.joinToString(", ")}")
            }

            // Also update the Track table with album art for display
            if (localArtUrl != null) {
                val track = trackRepository.getById(trackId).first()
                if (track != null && track.albumArtUrl.isNullOrBlank()) {
                    val updatedTrack =
                        track.copy(
                            album =
                                AlbumNameResolver.choose(
                                    existing = track.album,
                                    candidate = updatedLocalMetadata.album,
                                    title = track.title,
                                    artist = track.artist,
                                ),
                            duration = track.duration ?: updatedLocalMetadata.durationMs,
                        )
                    trackRepository.update(updatedTrack)
                    trackRepository.updateAutomaticAlbumArtUrl(trackId, localArtUrl)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saving local metadata fallback for track $trackId", e)
        }
    }

    /** Backfills Track.albumArtUrl from enriched metadata or local storage fallback. */
    private suspend fun checkAndBackfillTrackArt(
        trackId: Long,
        enrichedArtUrl: String?,
        localMetadata: LocalMediaMetadata,
        savedLocalArtUrl: String? = null,
    ) {
        try {
            val track = trackRepository.getById(trackId).first()
            if (track != null && track.albumArtUrl.isNullOrBlank()) {
                // If we have enriched art, use that first
                // Fix HTTP URLs to HTTPS for better reliability
                val fixedEnrichedUrl =
                    me.avinas.tempo.data.enrichment.MusicBrainzEnrichmentService
                        .fixHttpUrl(enrichedArtUrl)
                if (!fixedEnrichedUrl.isNullOrBlank()) {
                    Log.i(TAG, "Backfilling Track $trackId with enriched art: $fixedEnrichedUrl")
                    trackRepository.updateAutomaticAlbumArtUrl(trackId, fixedEnrichedUrl)
                }
                // Otherwise try pre-saved local art first (already on disk)
                else if (savedLocalArtUrl != null) {
                    Log.i(TAG, "Backfilling Track $trackId with pre-saved local art: $savedLocalArtUrl")
                    trackRepository.updateAutomaticAlbumArtUrl(trackId, savedLocalArtUrl)
                }
                // Finally try to save from bitmap or URI
                else {
                    val localArtUrl =
                        localMetadata.albumArtBitmap?.let {
                            saveAlbumArtToStorage(it, localMetadata.title, localMetadata.artist)
                        } ?: localMetadata.getBestAlbumArtSource()

                    if (localArtUrl != null) {
                        Log.i(TAG, "Backfilling Track $trackId with local art: $localArtUrl")
                        trackRepository.updateAutomaticAlbumArtUrl(trackId, localArtUrl)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error checking/backfilling track art", e)
        }
    }

    // Album art extraction from notifications

    /**
     * Extract album art bitmap from a notification.
     * Tries multiple sources: large icon, extras, etc.
     */
    private fun extractAlbumArtFromNotification(notification: Notification): Bitmap? {
        try {
            val extras = notification.extras

            // Try EXTRA_LARGE_ICON first (most common for media notifications)
            @Suppress("DEPRECATION")
            val largeIconBitmap = extras.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON)
            if (largeIconBitmap != null) {
                Log.d(TAG, "Extracted album art from EXTRA_LARGE_ICON")
                return largeIconBitmap
            }

            // Try getLargeIcon() for API 23+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                notification.getLargeIcon()?.let { icon ->
                    try {
                        val drawable = icon.loadDrawable(applicationContext)
                        drawable?.let {
                            Log.d(TAG, "Extracted album art from getLargeIcon()")
                            return it.toBitmap()
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to load large icon drawable", e)
                    }
                }
            }

            // Try notification.largeIcon (deprecated but still works)
            @Suppress("DEPRECATION")
            notification.largeIcon?.let {
                Log.d(TAG, "Extracted album art from largeIcon")
                return it
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting album art from notification", e)
        }
        return null
    }

    /**
     * Extract album art bitmap from MediaSession metadata.
     */
    private fun extractAlbumArtFromMetadata(metadata: MediaMetadata): Bitmap? {
        try {
            // Try METADATA_KEY_ART first (generic art)
            metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)?.let {
                Log.d(TAG, "Extracted album art from METADATA_KEY_ART")
                return it
            }

            // Try METADATA_KEY_ALBUM_ART
            metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)?.let {
                Log.d(TAG, "Extracted album art from METADATA_KEY_ALBUM_ART")
                return it
            }

            // Try METADATA_KEY_DISPLAY_ICON
            metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)?.let {
                Log.d(TAG, "Extracted album art from METADATA_KEY_DISPLAY_ICON")
                return it
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting album art from metadata", e)
        }
        return null
    }

    /**
     * Save album art bitmap to local storage and return the file URI.
     * Uses a hash of title+artist as filename for deduplication.
     */
    /** Where the art for (title, artist) is stored; the name is a hash of both. */
    private fun albumArtFile(
        title: String,
        artist: String,
    ): File = File(File(applicationContext.filesDir, ALBUM_ART_DIR), "art_${generateHash("$title|$artist")}.jpg")

    /**
     * The saved art for (title, artist), if any. Checked before touching a notification or
     * metadata bitmap, so a song heard before costs no bitmap unparcel, scale or JPEG encode.
     */
    private fun existingAlbumArtUri(
        title: String,
        artist: String,
    ): String? = albumArtFile(title, artist).takeIf { it.exists() }?.let { "file://${it.absolutePath}" }

    private fun saveAlbumArtToStorage(
        bitmap: Bitmap,
        title: String,
        artist: String,
    ): String? {
        try {
            val file = albumArtFile(title, artist)
            file.parentFile?.takeIf { !it.exists() }?.mkdirs()

            // If file already exists, just return the URI
            if (file.exists()) {
                Log.d(TAG, "Album art already saved: ${file.absolutePath}")
                return "file://${file.absolutePath}"
            }

            // Save bitmap to file (downsampled — huge cover art bitmaps previously
            // caused OOM/TransactionTooLarge-style failures when saved + reloaded)
            val toSave = downsampleBitmap(bitmap, 512)
            FileOutputStream(file).use { out ->
                toSave.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            if (toSave !== bitmap) toSave.recycle()

            Log.i(TAG, "Saved album art to: ${file.absolutePath}")
            return "file://${file.absolutePath}"
        } catch (e: Exception) {
            Log.e(TAG, "Error saving album art", e)
            return null
        }
    }

    private fun downsampleBitmap(
        bitmap: Bitmap,
        maxDimension: Int,
    ): Bitmap {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        if (w <= maxDimension && h <= maxDimension) return bitmap
        val ratio = (maxDimension / maxOf(w, h)).coerceAtMost(1f)
        return Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt(), (h * ratio).toInt(), true)
    }

    /**
     * Generate MD5 hash for filename.
     */
    private fun generateHash(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.lowercase().toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    /**
     * Update track with album art URL if it doesn't have one and enrichment didn't find one.
     * This is used as a fallback after enrichment completes.
     */
    private suspend fun updateTrackAlbumArtIfNeeded(
        trackId: Long,
        localArtUrl: String,
    ) {
        try {
            val track = trackRepository.getById(trackId).first() ?: return

            // Only update if track doesn't have album art URL
            if (track.albumArtUrl.isNullOrBlank()) {
                Log.i(TAG, "Updating track $trackId with local album art: $localArtUrl")
                trackRepository.updateAutomaticAlbumArtUrl(trackId, localArtUrl)
            } else {
                Log.d(TAG, "Track $trackId already has album art, skipping local art update")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error updating track album art", e)
        }
    }

    private fun saveListeningEvent(session: PlaybackSession) {
        serviceScope.launch { saveListeningEventSuspend(session) }
    }

    /**
     * Suspend variant that performs the save inline (no internal coroutine launch).
     *
     * The normal hot path calls it via [saveListeningEvent] on [serviceScope].
     * onDestroy calls it directly inside a bounded runBlocking so the final events
     * are guaranteed to reach the database before the service scope is cancelled.
     */
    private suspend fun saveListeningEventSuspend(
        session: PlaybackSession,
        waitForTrackId: Boolean = true,
    ) {
        val playDuration = session.calculateCurrentPlayDuration()

        // Don't save plays shorter than the configured minimum.
        if (playDuration < minimumPlayDurationMs()) {
            Log.d(TAG, "Skipping short play: ${playDuration}ms for '${session.title}'")
            return
        }

        // Apply any rule that can already be decided before resolving the track row.
        if (shouldRejectByTrackingRules(
                session.packageName,
                session.title,
                session.artist,
                session.estimatedDurationMs ?: 0L,
            )
        ) {
            clearInterruptedSession(session.packageName, session.sessionId)
            return
        }

        var trackId = session.trackId
        if (trackId == null) {
            if (waitForTrackId && !session.trackResolutionAttempted) {
                Log.w(TAG, "No trackId for session '${session.title}', deferring save for ${playDuration}ms play")
                var retries = 0
                val maxRetries = 5
                while (session.trackId == null && !session.trackResolutionAttempted && retries < maxRetries) {
                    delay(500) // Wait for track insertion
                    retries++
                }
                trackId = session.trackId
                if (trackId != null) {
                    Log.d(TAG, "TrackId resolved after ${retries * 500}ms, saving event for '${session.title}'")
                }
            }

            if (trackId == null) {
                // Try to find the track by title/artist as a last resort
                try {
                    val track = getOrInsertTrack(session.title, session.artist, session.album)
                    Log.d(TAG, "Found/created track ${track.id} for deferred save of '${session.title}'")
                    trackId = track.id
                    session.trackId = track.id
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to save deferred listening event for '${session.title}'", e)
                    return
                }
            }
        }

        // A notification-only session can start with an unknown duration. Resolve a reliable
        // DB/enrichment duration at save time and re-apply the maximum then; never reject an
        // unknown duration merely because it was unknown at session start.
        if (session.estimatedDurationMs == null || session.estimatedDurationMs!! <= 0L) {
            val reliableDuration =
                try {
                    trackRepository
                        .getById(trackId)
                        .first()
                        ?.duration
                        ?.takeIf { it > 0L }
                        ?: getTrackDurationFromMetadata(trackId)
                } catch (e: Exception) {
                    null
                }
            if (reliableDuration != null && reliableDuration > 0L) {
                session.estimatedDurationMs = reliableDuration
            }
        }

        if (shouldRejectByTrackingRules(
                session.packageName,
                session.title,
                session.artist,
                session.estimatedDurationMs ?: 0L,
            )
        ) {
            clearInterruptedSession(session.packageName, session.sessionId)
            return
        }

        if (shouldFilterContent(
                session.packageName,
                localMetadataCache.get(trackId),
                session.title,
                session.artist,
            )
        ) {
            clearInterruptedSession(session.packageName, session.sessionId)
            return
        }

        // Claim the session. If already claimed, skip saving to prevent duplicate listening events.
        if (!session.eventSaveClaimed.compareAndSet(false, true)) {
            Log.w(
                TAG,
                "Blocked duplicate save for session ${session.sessionId} " +
                    "('${session.title}' by '${session.artist}') — session was already saved",
            )
            return
        }

        // The play passed all gates and was claimed for persistence, so report daily presence once.
        serviceScope.launch { analyticsDailyReporter.reportPresenceIfDue() }

        insertListeningEvent(trackId, session)
    }

    private suspend fun insertListeningEvent(
        trackId: Long,
        session: PlaybackSession,
    ) {
        var playDuration = session.calculateCurrentPlayDuration()
        val currentTime = System.currentTimeMillis()

        // Final check for play duration
        if (playDuration < minimumPlayDurationMs()) {
            Log.d(TAG, "Skipping short play in insert: ${playDuration}ms for '${session.title}'")
            return
        }

        // Also cap at 3x estimated duration (if available) as sanity check
        session.estimatedDurationMs?.let { estimated ->
            if (estimated > 0) {
                val maxReasonable = estimated * 3
                if (playDuration > maxReasonable) {
                    Log.w(
                        TAG,
                        "ANOMALY: Duration ${playDuration}ms is >3x estimated ${estimated}ms, capping to ${maxReasonable}ms for '${session.title}'",
                    )
                    playDuration = maxReasonable
                }
            }
        }

        // Get duration from smart estimator if not available
        val estimatedDuration =
            session.estimatedDurationMs ?: run {
                val estimate = durationEstimator.estimateDuration(session.title, session.artist, session.album)
                estimate.durationMs
            }

        // Calculate completion percentage using smart estimator
        val completionPct =
            durationEstimator.calculateCompletionPercent(
                playDuration,
                estimatedDuration,
                isStillPlaying = false,
            )

        // Determine if this was a skip
        val wasSkipped = session.wasSkipped() || completionPct < SKIP_COMPLETION_THRESHOLD

        // Check if this is a replay (same track played within 5 minutes)
        val isReplay =
            if (session.isResumedContinuation) {
                session.originalWasReplay
            } else {
                recentPlaysCache[trackId]?.let { lastPlayTime ->
                    (currentTime - lastPlayTime) < REPLAY_THRESHOLD_MS
                } ?: false
            }

        // Update recent plays cache
        recentPlaysCache[trackId] = currentTime

        // Clean old entries from cache (older than replay threshold)
        val oldThreshold = currentTime - REPLAY_THRESHOLD_MS
        recentPlaysCache.entries.removeIf { it.value < oldThreshold }

        // Record duration with smart estimator for future learning (only full plays are reliable)
        // Record duration with smart estimator for future learning (only full plays are reliable)
        val isFullPlay = completionPct >= FULL_PLAY_COMPLETION_THRESHOLD
        val currentEstimatedDuration = session.estimatedDurationMs
        if (isFullPlay && currentEstimatedDuration != null && currentEstimatedDuration > 0) {
            durationEstimator.recordObservedDuration(
                title = session.title,
                artist = session.artist,
                durationMs = currentEstimatedDuration,
                wasFullPlay = true,
                album = session.album,
            )
        }

        // Legacy duration cache update for backward compatibility
        session.estimatedDurationMs?.let { duration ->
            if (duration > 0) {
                val key = generateHash("${session.title}|${session.artist}")
                durationEstimateCache.put(key, duration)
            }
        }

        val event =
            ListeningEvent(
                track_id = trackId,
                timestamp = session.startTimestamp,
                playDuration = playDuration,
                completionPercentage = completionPct,
                source = session.packageName,
                wasSkipped = wasSkipped,
                isReplay = isReplay,
                estimatedDurationMs = estimatedDuration,
                pauseCount = session.pauseCount,
                sessionId = session.sessionId,
                endTimestamp = currentTime,
                // NEW: Enhanced tracking fields
                totalPauseDurationMs = session.totalPauseDurationMs,
                seekCount = session.seekCount,
                positionUpdatesCount = session.positionUpdatesCount,
                wasInterrupted = session.wasInterrupted,
                volumeLevel = getCurrentMusicStreamVolume(),
            )

        // VALIDATION: Validate event before saving
        if (!session.validatePlayDuration()) {
            Log.w(TAG, "Validation failed for '${session.title}': invalid play duration, capping to max")
            // Still save but with capped duration
        }

        if (!session.validateCompletionPercentage()) {
            Log.w(TAG, "Validation failed for '${session.title}': invalid completion percentage")
        }

        // ANOMALY DETECTION: Log any anomalies for debugging (don't block save)
        val anomalies = session.detectAnomalies()
        if (anomalies.isNotEmpty()) {
            Log.i(TAG, "Anomalies detected for '${session.title}': ${anomalies.joinToString("; ")}")
        }

        try {
            // Use tracking manager for batched saving with retry logic
            val queued =
                trackingManager.queueEvent(
                    event,
                    session.sessionId,
                    isContinuationUpdate = session.isResumedContinuation,
                )

            if (queued) {
                val eventDetails =
                    buildString {
                        append("'${session.title}' played for ${playDuration / 1000}s")
                        append(" ($completionPct%)")
                        if (wasSkipped) append(" [SKIPPED]")
                        if (isReplay) append(" [REPLAY]")
                        if (session.pauseCount > 0) append(" [${session.pauseCount} pauses]")
                    }
                // Stats caches and screens refresh from the manager's persist callback, once the
                // row is actually in the database. Refreshing here, at queue time, made screens
                // reload before the play existed and then show it late.
                Log.i(TAG, "Queued listening event: $eventDetails")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to queue listening event, falling back to direct insert", e)
            // Fallback to direct insert — routed through the manager so the
            // session-identity dedup applies on this path as well.
            try {
                // saveEventImmediate fires the persist callback itself.
                trackingManager.saveEventImmediate(
                    event,
                    isContinuationUpdate = session.isResumedContinuation,
                )
            } catch (fallbackError: Exception) {
                Log.e(TAG, "Direct insert also failed", fallbackError)
            }
        }

        // Persist any replayed segments (e.g., rewound favorite chorus) separately in Room so
        // they never inflate full-song play/replay counts.
        val replayedSegments = session.getReplayedSegments()
        if (replayedSegments.isNotEmpty() && ::trackSegmentReplayDao.isInitialized) {
            try {
                trackSegmentReplayDao.recordSessionReplays(
                    trackId = trackId,
                    segments = replayedSegments,
                    replayedAt = currentTime,
                )
                Log.d(TAG, "Recorded ${replayedSegments.size} dynamic replayed segment(s) for track $trackId")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist segment replays for track $trackId", e)
            }
        }
    }

    // MediaSessionManager fallback

    @Volatile
    private var isMediaSessionManagerInitialized = false

    // Held so it can be unregistered in onDestroy; a locally created lambda cannot be.
    private var activeSessionsChangedListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private fun initializeMediaSessionManager() {
        if (isMediaSessionManagerInitialized) {
            Log.d(TAG, "MediaSessionManager already initialized, skipping")
            return
        }

        try {
            mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager

            val componentName = ComponentName(this, MusicTrackingService::class.java)
            val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
                onActiveSessionsChanged(controllers)
            }
            mediaSessionManager?.addOnActiveSessionsChangedListener(listener, componentName, mainHandler)
            activeSessionsChangedListener = listener
            isMediaSessionManagerInitialized = true

            // Process currently active sessions
            val activeSessions = mediaSessionManager?.getActiveSessions(componentName)
            onActiveSessionsChanged(activeSessions)

            Log.i(TAG, "MediaSessionManager initialized with ${activeSessions?.size ?: 0} active sessions")
        } catch (e: SecurityException) {
            activeSessionsChangedListener = null
            isMediaSessionManagerInitialized = false
            Log.w(TAG, "MediaSessionManager access denied - notification access may not be granted", e)
        } catch (e: Exception) {
            activeSessionsChangedListener = null
            isMediaSessionManagerInitialized = false
            Log.e(TAG, "Failed to initialize MediaSessionManager", e)
        }
    }

    private fun teardownMediaSessionManager() {
        activeSessionsChangedListener?.let { listener ->
            try {
                mediaSessionManager?.removeOnActiveSessionsChangedListener(listener)
            } catch (e: Exception) {
                Log.w(TAG, "Error removing active sessions listener", e)
            }
        }
        activeSessionsChangedListener = null
        isMediaSessionManagerInitialized = false
    }

    private fun verifyLiveConnectionInternal(): Boolean {
        if (!isListenerConnected) return false
        try {
            activeNotifications
        } catch (e: SecurityException) {
            Log.w(TAG, "Live probe failed: notification listener token rejected", e)
            handleRevokedListenerToken("health_probe")
            return false
        } catch (e: Exception) {
            Log.w(TAG, "Live probe threw while checking activeNotifications", e)
        }
        if (!isMediaSessionManagerInitialized) {
            initializeMediaSessionManager()
        }
        return isListenerConnected
    }

    private fun handleRevokedListenerToken(source: String) {
        synchronized(connectionLock) {
            isListenerConnected = false
        }
        TrackingServiceHeartbeat.markListenerDisconnected(applicationContext)
        teardownMediaSessionManager()

        if (!PermissionUtils.isNotificationListenerEnabled(this)) {
            Log.w(TAG, "Listener token revoked ($source): notification access disabled by user")
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastTokenRevocationRebindAt >= 60_000L) {
            lastTokenRevocationRebindAt = now
            Log.w(TAG, "Listener token rejected ($source) while permission granted — requesting rebind")
            try {
                requestRebind(ComponentName(this, MusicTrackingService::class.java))
                TrackingServiceHeartbeat.markRebindRequested(applicationContext, now)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to request rebind after token rejection ($source)", e)
            }
        }
    }

    private fun rescanActiveMediaSessions() {
        if (!isMediaSessionManagerInitialized) {
            initializeMediaSessionManager()
            if (!isMediaSessionManagerInitialized) {
                Log.d(TAG, "MediaSessionManager not initialized, skipping rescan")
                return
            }
        }
        try {
            val componentName = ComponentName(this, MusicTrackingService::class.java)
            val activeSessions = mediaSessionManager?.getActiveSessions(componentName)
            Log.i(TAG, "Rescanning active media sessions: ${activeSessions?.size ?: 0} sessions found")
            onActiveSessionsChanged(activeSessions)

            // Re-evaluate already-registered controllers whose state moved on without a callback
            // reaching us (battery recovery, preference reload, or the OS freezing Tempo while the
            // screen was off).
            activeControllers.snapshotEntries().forEach { (packageName, controller) ->
                if (controllerDisagreesWithSession(packageName, controller)) {
                    processMediaControllerState(controller)
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException rescanning active media sessions — token may be stale", e)
            teardownMediaSessionManager()
            handleRevokedListenerToken("rescan_media_sessions")
        } catch (e: Exception) {
            Log.w(TAG, "Error rescanning active media sessions", e)
        }
    }

    /**
     * True when the player's live state contradicts what Tempo holds for it: playing with no (or a
     * paused) session, stopped under a live session, or on a different track.
     */
    private fun controllerDisagreesWithSession(
        packageName: String,
        controller: MediaController,
    ): Boolean {
        val state = controller.playbackState?.state
        val session = playbackStates[packageName] ?: return state == PlaybackState.STATE_PLAYING
        if (PlaybackStateClassifier.isStoppedState(state)) return true
        // The metadata read copies artwork; skip it if a poll confirmed the track moments ago.
        val now = System.currentTimeMillis()
        if (now - session.lastIdentityCheckAt >= CATCH_UP_DEBOUNCE_MS) {
            session.lastIdentityCheckAt = now
            val live = controller.metadata?.let(::metadataTrackIdentity)
            if (live != null && !TrackTitleArtistMatcher.isSameTrack(session.title, session.artist, live.first, live.second)) {
                return true
            }
        }
        return state != null &&
            !PlaybackStateClassifier.isTransientState(state) &&
            (state == PlaybackState.STATE_PLAYING) != session.isPlaying
    }

    /**
     * Re-reads one player's live state on the main thread, where MediaSession callbacks run, so the
     * catch-up never races a callback for the same package.
     */
    private fun reconcileController(packageName: String) {
        mainHandler.post {
            if (isServiceDestroyed) return@post
            activeControllers[packageName]?.let { processMediaControllerState(it) }
            updateServiceLifecycle()
        }
    }

    /**
     * Reconciles active sessions against current player state. Runs on screen-on/unlock and
     * heartbeat ticks to catch track changes missed while frozen in the background.
     */
    private fun catchUpWithPlayers(
        reason: String,
        discoverSessions: Boolean = false,
    ) {
        if (isServiceDestroyed || !isListenerConnected) return
        // Nothing registered and nothing held: there is nothing to reconcile, so a screen-on costs
        // no IPC at all. Missed new players are left to the heartbeat's discovery pass.
        if (!discoverSessions && activeControllers.isEmpty() && playbackStates.isEmpty()) return
        // Unlocking sends SCREEN_ON and USER_PRESENT back to back; one pass is enough.
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (nowElapsed - lastCatchUpElapsed < CATCH_UP_DEBOUNCE_MS) return
        if (shouldPauseForBattery()) return
        lastCatchUpElapsed = nowElapsed

        if (discoverSessions) discoverMissedSessions()

        // Only players that contradict Tempo's state are reprocessed, so an in-sync phone doesn't
        // re-post the foreground notification or touch the session map on every unlock.
        var changed = false
        activeControllers.snapshotEntries().forEach { (packageName, controller) ->
            try {
                if (controllerDisagreesWithSession(packageName, controller)) {
                    Log.i(TAG, "Catch-up ($reason): $packageName changed without a callback")
                    processMediaControllerState(controller)
                    changed = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Catch-up failed for $packageName", e)
            }
        }
        if (changed) updateServiceLifecycle()
    }

    @Volatile
    private var lastCatchUpElapsed = Long.MIN_VALUE / 2

    /**
     * Registers players whose "active sessions changed" callback was lost. Calls
     * [onActiveSessionsChanged] (which refreshes the notification) only when the set of tracked
     * players actually differs from what is registered.
     */
    private fun discoverMissedSessions() {
        if (!isMediaSessionManagerInitialized) return
        try {
            val live =
                mediaSessionManager
                    ?.getActiveSessions(ComponentName(this, MusicTrackingService::class.java))
                    .orEmpty()
            val tracked = live.filter { decideTracking(it.packageName) == TrackingDecision.ALLOW }
            val trackedPackages = tracked.mapTo(HashSet()) { it.packageName }
            val registeredGone = activeControllers.keys.any { it !in trackedPackages }
            val unregistered =
                tracked.groupBy { it.packageName }.any { (packageName, controllers) ->
                    val registered = activeControllers[packageName]
                    registered == null || controllers.none { it.sessionToken == registered.sessionToken }
                }
            if (registeredGone || unregistered) {
                Log.i(TAG, "Catch-up: active media sessions changed without a callback; rescanning")
                onActiveSessionsChanged(live)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException during catch-up session discovery", e)
            handleRevokedListenerToken("catch_up")
        } catch (e: Exception) {
            Log.w(TAG, "Catch-up session discovery failed", e)
        }
    }

    private val wakeReceiver =
        object : android.content.BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                catchUpWithPlayers(intent?.action ?: "wake")
            }
        }

    @Volatile
    private var isWakeReceiverRegistered = false

    private fun registerWakeReceiver() {
        if (isWakeReceiverRegistered) return
        try {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(wakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(wakeReceiver, filter)
            }
            isWakeReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Could not register screen-on receiver", e)
        }
    }

    private fun unregisterWakeReceiver() {
        if (!isWakeReceiverRegistered) return
        isWakeReceiverRegistered = false
        try {
            unregisterReceiver(wakeReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Error unregistering screen-on receiver", e)
        }
    }

    private fun onActiveSessionsChanged(controllers: List<MediaController>?) {
        val rawControllers = controllers ?: emptyList()

        // Collapse multiple controllers for the same package, preferring an actively playing one.
        val preferredByPackage = LinkedHashMap<String, MediaController>(rawControllers.size)
        for (controller in rawControllers) {
            val existing = preferredByPackage[controller.packageName]
            if (existing == null ||
                (existing.playbackState?.state != PlaybackState.STATE_PLAYING &&
                    controller.playbackState?.state == PlaybackState.STATE_PLAYING)
            ) {
                preferredByPackage[controller.packageName] = controller
            }
        }

        // Debounce session change logs - avoid spam when count unchanged within 2 seconds
        val now = System.currentTimeMillis()
        val (lastCount, lastTime) = lastSessionChangeLog ?: (-1 to 0L)
        if (rawControllers.size != lastCount || (now - lastTime) > SESSION_CHANGE_LOG_DEBOUNCE_MS) {
            Log.d(TAG, "Active sessions changed: ${rawControllers.size} sessions")
            lastSessionChangeLog = rawControllers.size to now
        }

        // 1. Identify removed packages - synchronized to get consistent view of keys
        val newPackageNames = preferredByPackage.keys
        val removedControllers: List<Pair<String, MediaController>>
        synchronized(activeControllers) {
            val removedPackages = activeControllers.keys.toSet() - newPackageNames
            removedControllers =
                removedPackages.mapNotNull { pkg ->
                    val ctrl = activeControllers.remove(pkg)
                    val cb = packageSpecificCallbacks.remove(pkg) ?: sharedCallback
                    if (ctrl != null) {
                        try {
                            ctrl.unregisterCallback(cb)
                        } catch (e: Exception) {
                            Log.w(TAG, "Error unregistering callback for $pkg", e)
                        }
                        pkg to ctrl
                    } else {
                        null
                    }
                }
        }

        removedControllers.forEach { (packageName, _) ->
            val session = playbackStates.remove(packageName)
            if (session != null) {
                Log.d(TAG, "Session ended for '$packageName' (controller removed)")
                endAndSaveSession(session, allowResumeContinuation = true)
            }
        }

        // 2. Identify and process new or token-rotated controllers
        preferredByPackage.values.forEach { controller ->
            val packageName = controller.packageName

            val existingController = activeControllers[packageName]
            if (existingController != null && existingController.sessionToken == controller.sessionToken) {
                return@forEach
            }

            if (existingController != null) {
                synchronized(activeControllers) {
                    val current = activeControllers[packageName]
                    if (current != null && current.sessionToken != controller.sessionToken) {
                        val oldCb = packageSpecificCallbacks.remove(packageName) ?: sharedCallback
                        try {
                            current.unregisterCallback(oldCb)
                        } catch (e: Exception) {
                            Log.w(TAG, "Error unregistering rotated controller callback for $packageName", e)
                        }
                        activeControllers.remove(packageName)
                    }
                }
            }

            when (val decision = decideTracking(packageName)) {
                TrackingDecision.ALLOW -> {
                    val callback = PackageSpecificCallback(packageName)
                    var registered = false
                    synchronized(activeControllers) {
                        if (!activeControllers.containsKey(packageName)) {
                            controller.registerCallback(callback, mainHandler)
                            activeControllers[packageName] = controller
                            packageSpecificCallbacks[packageName] = callback
                            registered = true
                        }
                    }
                    if (registered) {
                        processMediaControllerState(controller)
                    }
                }

                TrackingDecision.UNKNOWN -> {
                    // Rejected, but worth offering: capture what it was playing so the inbox
                    // entry the user sees is concrete rather than a bare package name.
                    val metadata = controller.metadata
                    if (isMusicSession(controller)) {
                        Log.i(TAG, "Refusing media session from unrecognized app: $packageName")
                        recordDetectedApp(
                            packageName = packageName,
                            title = metadata
                                ?.getString(MediaMetadata.METADATA_KEY_TITLE)
                                ?.trim(),
                            artist = metadata
                                ?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                                ?.trim(),
                        )
                    }
                }

                TrackingDecision.BLOCKED, TrackingDecision.NEVER_TRACKED -> {
                    Log.d(TAG, "Skipping ${decision.label} app: $packageName")
                }
            }
        }

        // Update notification and lifecycle
        refreshTrackingNotification()
        updateServiceLifecycle()
    }

    // Storage for package-specific callbacks to prevent leaks
    private val packageSpecificCallbacks = java.util.concurrent.ConcurrentHashMap<String, MediaController.Callback>()

    // Fallback shared callback for legacy cleanup
    private val sharedCallback = PackageSpecificCallback("shared_fallback")

    /**
     * Classifies a MediaController session as playable music rather than video or UI noise.
     *
     * This is NOT the tracking decision any more — [decideTracking] owns that. It is now only
     * consulted for an unrecognized app, to decide whether the app is worth offering in the
     * detected-apps inbox (a video player that exposes a stray MediaSession is not) and to apply
     * the user's manual content exceptions and duration rules.
     *
     * The distinction matters: this function used to be the *last* line of defence against
     * non-music, and a voice note satisfies every signal it looks for — a title, a creator, a
     * duration, an active play state. That is why it could never be trusted as the gate.
     */
    private fun isMusicSession(controller: MediaController): Boolean {
        val packageName = controller.packageName

        // Manual content exceptions and duration rules apply even to apps the user enabled:
        // ALWAYS_MUSIC bypasses content heuristics, NON_MUSIC/VIDEO excludes the content,
        // and the configured maximum duration rejects long-form media.
        val earlyMetadata = controller.metadata
        val earlyTitle =
            earlyMetadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: earlyMetadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (!earlyTitle.isNullOrBlank()) {
            val earlyArtist =
                earlyMetadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: earlyMetadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: "Unknown Artist"
            when (manualContentOverride(earlyTitle, earlyArtist)) {
                ContentOverrideType.VIDEO -> {
                    Log.d(TAG, "Rejecting manual video/non-music override: '$earlyTitle' by '$earlyArtist'")
                    return false
                }

                ContentOverrideType.MUSIC -> {
                    return true
                }

                null -> {
                    Unit
                }
            }
            val earlyDuration = earlyMetadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (shouldRejectByTrackingRules(packageName, earlyTitle, earlyArtist, earlyDuration)) {
                return false
            }
        }

        val metadata = controller.metadata
        val playbackState = controller.playbackState

        // Must have title at minimum
        val title =
            metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (title == null) return false

        // Check duration - music typically 30s to 20 minutes
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0
        if (duration > 0) {
            // Very short (< 30s) = probably notification sound, ad, voice note, etc.
            if (duration < MIN_MUSIC_DURATION_MS) {
                Log.d(TAG, "Rejecting short content ($duration ms): '$title' from $packageName")
                return false
            }
            // Long content is no longer rejected unconditionally here: the configurable
            // maximum-duration rule (checked above, and again at save time once a reliable
            // duration is known) decides whether long-form media is tracked.
        }

        // Check if metadata looks like music (has artist/album)
        val artist =
            metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)

        // Having artist OR album is a strong indicator of music
        val hasMusicMetadata = !artist.isNullOrBlank() || !album.isNullOrBlank()

        // Package name heuristics: keep video players out of the inbox entirely.
        val lowerPkg = packageName.lowercase()
        val looksLikeVideoApp =
            lowerPkg.contains("video") || lowerPkg.contains("movie") ||
                lowerPkg.contains("tv") || lowerPkg.contains("stream") ||
                lowerPkg.contains("player") && !lowerPkg.contains("music")

        if (looksLikeVideoApp && !hasMusicMetadata) {
            Log.d(TAG, "Rejecting likely video app without music metadata: $packageName")
            return false
        }

        // Accept if playing and has music-like metadata
        val isPlaying = playbackState?.state == PlaybackState.STATE_PLAYING
        return isPlaying || hasMusicMetadata
    }

    /**
     * The (title, artist) a MediaSession reports, cleaned the same way for every caller so a
     * session, a notification and a poll agree on whether they describe the same track. Null while
     * the title has not arrived yet.
     */
    private fun metadataTrackIdentity(metadata: MediaMetadata): Pair<String, String>? {
        val rawTitle =
            metadata
                .getString(MediaMetadata.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: metadata
                    .getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                ?: return null
        val artist = extractArtistFromMetadata(metadata)
        // Clean title using the exact split that extracted the artist
        val titleSplit = TrackTitleArtistMatcher.splitTitleAndArtist(rawTitle, ::isPlaceholderArtist)
        val title =
            if (titleSplit != null && (artist == "Unknown Artist" || artist == titleSplit.second)) {
                titleSplit.first
            } else {
                rawTitle
            }
        return title to artist
    }

    /** True when [metadata] carries a genre, year, album or duration the cached copy for [trackId] lacks. */
    private fun hasMetadataTheCacheLacks(
        trackId: Long,
        metadata: MediaMetadata,
    ): Boolean {
        val cached = localMetadataCache.get(trackId) ?: return true
        return (cached.genre == null && !metadata.getString(MediaMetadata.METADATA_KEY_GENRE).isNullOrBlank()) ||
            (cached.year == null && metadata.getLong(MediaMetadata.METADATA_KEY_YEAR) > 0L) ||
            (cached.album == null && !metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).isNullOrBlank()) ||
            (cached.durationMs == null && metadata.getLong(MediaMetadata.METADATA_KEY_DURATION) > 0L)
    }

    private fun hasMetadataAlbumArt(metadata: MediaMetadata): Boolean =
        metadata.containsKey(MediaMetadata.METADATA_KEY_ALBUM_ART) ||
            metadata.containsKey(MediaMetadata.METADATA_KEY_ART) ||
            metadata.containsKey(MediaMetadata.METADATA_KEY_DISPLAY_ICON) ||
            !metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI).isNullOrBlank() ||
            !metadata.getString(MediaMetadata.METADATA_KEY_ART_URI).isNullOrBlank()

    private fun processMediaControllerState(controller: MediaController) {
        val packageName = controller.packageName

        if (shouldPauseForBattery()) {
            Log.d(TAG, "Tracking paused (low battery) — ignoring MediaController update from $packageName")
            val session = playbackStates.remove(packageName)
            if (session != null) {
                endAndSaveSession(session, allowResumeContinuation = true)
            }
            updateTrackingNotification(null, null)
            return
        }

        val metadata = controller.metadata
        val playbackState = controller.playbackState

        val state = playbackState?.state

        // Handle stopped/ended/error states - save the session and remove it
        if (PlaybackStateClassifier.isStoppedState(state)) {
            val session = playbackStates.remove(packageName)
            if (session != null) {
                if (playbackState != null) {
                    // Many players reset the position to 0 (or -1) when they stop. Feeding that
                    // in would count a backward seek and a pause; only a forward stop position
                    // is a real sample. finish() then closes the clock without a pause.
                    val stopPos = PlaybackPositionResolver.resolveCurrentPositionMs(playbackState, session.estimatedDurationMs)
                    if (stopPos >= 0L && stopPos >= session.lastRecordedPosition) {
                        session.updatePosition(stopPos, session.isPlaying, playbackSpeed = playbackState.playbackSpeed)
                    }
                }
                Log.d(TAG, "Playback stopped/ended for '$packageName', saving listening event for '${session.title}'")
                endAndSaveSession(session, allowResumeContinuation = true)
                refreshTrackingNotification()
            }
            return
        }

        // Need metadata to process further
        if (metadata == null) return

        // Skip metadata with empty titles - metadata hasn't fully arrived yet
        val (title, artist) =
            metadataTrackIdentity(metadata) ?: run {
                Log.d(TAG, "Ignoring MediaSession update with empty title from $packageName")
                return
            }

        val album = AlbumNameResolver.clean(metadata.getString(MediaMetadata.METADATA_KEY_ALBUM), title, artist)
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)

        if (shouldRejectByTrackingRules(packageName, title, artist, duration)) {
            removeRejectedSession(packageName, title, artist)
            refreshTrackingNotification()
            updateServiceLifecycle()
            return
        }

        // Extrapolate live position from PlaybackState when playing
        val existingEstimatedDuration = duration.takeIf { it > 0L } ?: playbackStates[packageName]?.estimatedDurationMs
        val currentPosition =
            playbackState?.let {
                PlaybackPositionResolver.resolveCurrentPositionMs(it, existingEstimatedDuration)
            } ?: -1L
        val playbackSpeed = playbackState?.playbackSpeed ?: 1.0f

        val isPlaying = state == PlaybackState.STATE_PLAYING
        val isTransient = PlaybackStateClassifier.isTransientState(state)

        // Check ad status directly from lightweight metadata strings without decoding bitmaps on Main thread
        val isAdForNew =
            MediaAdDetector.isLikelyAdvertisement(
                title = title,
                artist = artist,
                album = album,
                packageName = packageName,
                durationMs = duration.takeIf { it > 0L },
                hasAlbumArt = hasMetadataAlbumArt(metadata),
            )

        // CRITICAL: Use synchronized block to prevent race condition when
        // notification and MediaSession callbacks fire simultaneously for the same track.
        val (sessionAction, targetSession, detachedSession) =
            synchronized(sessionOperationLock) {
                val existing = playbackStates[packageName]

                val isSameTrackInfo =
                    existing != null &&
                        TrackTitleArtistMatcher.isSameTrack(existing.title, existing.artist, title, artist)

                // Detect replay: same track info and either full song replay or exceeded duration without segment replays
                val isReplayDetected =
                    isSameTrackInfo && isPlaying &&
                        run {
                            val lastPosition = existing!!.lastKnownPosition
                            val playedMs = existing.calculateCurrentPlayDuration()
                            val estimatedDuration = existing.estimatedDurationMs ?: duration.takeIf { it > 0 }

                            val fullSongReplay =
                                existing.segmentReplayTracker.isFullSongReplay(
                                    previousPosMs = lastPosition,
                                    newPosMs = currentPosition,
                                    accumulatedPlayMs = playedMs,
                                    estimatedDurationMs = estimatedDuration,
                                )

                            val playedExceedsDuration =
                                PlaybackStateClassifier.shouldSplitOnExceededDuration(
                                    playedMs = playedMs,
                                    estimatedDurationMs = estimatedDuration,
                                    currentPositionMs = currentPosition,
                                    hasSegmentReplays = existing.hasSegmentReplays(),
                                )

                            val isReplay =
                                existing.pendingReplayDetected ||
                                    fullSongReplay ||
                                    playedExceedsDuration

                            if (isReplay) {
                                val completionPercent =
                                    if (estimatedDuration != null && estimatedDuration > 0) {
                                        playedMs.toFloat() / estimatedDuration
                                    } else {
                                        0f
                                    }
                                Log.d(
                                    TAG,
                                    "Replay detected for '${existing.title}': " +
                                        "position reset from ${lastPosition}ms to ${currentPosition}ms, " +
                                        "played ${playedMs}ms (${(completionPercent * 100).toInt()}%), estimated duration ${estimatedDuration}ms",
                                )
                            }

                            isReplay
                        }

                val isSameTrackResult = isSameTrackInfo && !isReplayDetected

                when {
                    isSameTrackResult -> Triple("UPDATE", existing, null)
                    isPlaying && isAdForNew -> {
                        val detached =
                            if (existing != null && playbackStates.remove(packageName, existing)) {
                                existing
                            } else {
                                null
                            }
                        Triple("AD", null, detached)
                    }
                    isPlaying -> {
                        val detached =
                            if (existing != null && playbackStates.remove(packageName, existing)) {
                                existing
                            } else {
                                null
                            }
                        val validStartPos = currentPosition.coerceAtLeast(0L)
                        val created =
                            PlaybackSession(
                                packageName = packageName,
                                title = title,
                                artist = artist,
                                album = album,
                                isPlaying = true,
                                estimatedDurationMs = if (duration > 0) duration else null,
                                playbackStartPosition = validStartPos,
                                lastKnownPosition = validStartPos,
                                lastRecordedPosition = validStartPos,
                                accumulatedPositionMs = 0,
                                isLikelyMusic = true,
                                hasReceivedInitialPosition = (currentPosition >= 0L),
                            )
                        val interrupted = interruptedSessions[packageName]
                        if (interrupted != null) {
                            if (!TrackTitleArtistMatcher.isSameTrack(interrupted.title, interrupted.artist, title, artist)) {
                                clearInterruptedSession(packageName)
                            } else if (currentPosition >= 0L) {
                                tryAdoptInterruptedSession(created, currentPosition, duration.takeIf { it > 0L })
                            }
                        }
                        playbackStates[packageName] = created
                        Triple("NEW", created, detached)
                    }
                    existing != null && !isSameTrackInfo -> {
                        // The player moved to another track that is buffering, paused or stopped.
                        // End the previous track now: leaving it in place kept it "playing" (and
                        // pinned to the notification) until something else happened to replace it.
                        val detached =
                            if (playbackStates.remove(packageName, existing)) {
                                existing
                            } else {
                                null
                            }
                        Triple(if (isTransient) "END_PREVIOUS" else "END_PREVIOUS_RESUMABLE", null, detached)
                    }
                    else -> Triple("IGNORE", existing, null)
                }
            }

        when (sessionAction) {
            "END_PREVIOUS", "END_PREVIOUS_RESUMABLE" -> {
                if (detachedSession != null) {
                    endAndSaveSession(detachedSession, allowResumeContinuation = sessionAction == "END_PREVIOUS_RESUMABLE")
                    refreshTrackingNotification()
                }
                return
            }

            "AD" -> {
                if (detachedSession != null) {
                    endAndSaveSession(detachedSession, allowResumeContinuation = true)
                    refreshTrackingNotification()
                }
                if (loggedAdvertisementSkips.put(title, true) == null) {
                    Log.d(TAG, "Skipping likely advertisement: '$title' from $packageName")
                }
                return
            }

            "UPDATE" -> {
                val currentSession = targetSession!!

                val trackId = currentSession.trackId
                // Runs on every callback for the playing track (each play/pause, each position
                // republish). Building LocalMediaMetadata scales the artwork bitmap, so only do it
                // when the player reports a field the cache is still missing.
                if (trackId != null) {
                    if (hasMetadataTheCacheLacks(trackId, metadata)) serviceScope.launch {
                        try {
                            val localMetadata = LocalMediaMetadata.fromMediaMetadata(metadata, packageName)
                            if (localMetadata == null) return@launch

                            val cached = localMetadataCache.get(trackId)
                            val hasNewData =
                                cached == null ||
                                    (localMetadata.genre != null && cached.genre == null) ||
                                    (localMetadata.year != null && cached.year == null) ||
                                    (localMetadata.album != null && cached.album == null) ||
                                    (localMetadata.durationMs != null && cached.durationMs == null)

                            if (hasNewData) {
                                localMetadataCache.put(
                                    trackId,
                                    if (cached != null) {
                                        cached.copy(
                                            genre = localMetadata.genre ?: cached.genre,
                                            album = localMetadata.album ?: cached.album,
                                            year = localMetadata.year ?: cached.year,
                                            durationMs = localMetadata.durationMs ?: cached.durationMs,
                                            albumArtBitmap = localMetadata.albumArtBitmap ?: cached.albumArtBitmap,
                                            albumArtUri = localMetadata.albumArtUri ?: cached.albumArtUri,
                                        )
                                    } else {
                                        localMetadata
                                    },
                                )
                                Log.d(
                                    TAG,
                                    "Updated local metadata cache for track $trackId (genre: ${localMetadata.genre}, album: ${localMetadata.album})",
                                )
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Error updating local metadata cache", e)
                        }
                    }

                    if (!currentSession.delayedMetadataRetryScheduled) {
                        currentSession.delayedMetadataRetryScheduled = true
                        serviceScope.launch {
                            delay(60_000)
                            val stillSameSession =
                                playbackStates[packageName]?.let {
                                    it.trackId == trackId && it.sessionId == currentSession.sessionId
                                } ?: false

                            if (stillSameSession) {
                                Log.d(TAG, "Performing delayed metadata retry for track $trackId after 1 minute")
                                val latestCachedMetadata = localMetadataCache.get(trackId)
                                if (latestCachedMetadata != null) {
                                    saveLocalMetadataFallback(trackId, latestCachedMetadata)
                                }
                            }
                        }
                    }
                }

                // Update artist if we now have a better one
                if (me.avinas.tempo.utils.ArtistParser
                        .isUnknownArtist(currentSession.artist) &&
                    !me.avinas.tempo.utils.ArtistParser
                        .isUnknownArtist(artist)
                ) {
                    Log.d(TAG, "Updating session artist from '${currentSession.artist}' to '$artist' for '$title'")
                    currentSession.artist = artist

                    currentSession.trackId?.let { resolvedTrackId ->
                        serviceScope.launch {
                            try {
                                trackResolutionMutex.withLock {
                                    val existingCanonical = trackRepository.findByTitleAndArtist(currentSession.title, artist)
                                    if (existingCanonical != null && existingCanonical.id != resolvedTrackId) {
                                        currentSession.trackId = existingCanonical.id
                                        Log.i(TAG, "Re-pointed session to canonical track ${existingCanonical.id} for '${currentSession.title}' by '$artist'")
                                        return@withLock
                                    }
                                    val track = trackRepository.getById(resolvedTrackId).first()
                                    if (track != null &&
                                        me.avinas.tempo.utils.ArtistParser
                                            .isUnknownArtist(track.artist)
                                    ) {
                                        Log.i(TAG, "Updating track $resolvedTrackId artist from '${track.artist}' to '$artist'")
                                        val updatedTrack = track.copy(artist = artist)
                                        trackRepository.update(updatedTrack)

                                        artistLinkingService.linkArtistsForTrack(updatedTrack)
                                        EnrichmentWorker.enqueueBackgroundPending(applicationContext)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to update track artist", e)
                            }
                        }
                    }

                    updateTrackingNotification(title, artist)
                }

                adoptAlbumIfMissing(currentSession, album)

                // Skip play/pause transition during transient buffering/connecting states so pauseCount isn't inflated.
                if (!isTransient) {
                    val wasPlayingBefore = currentSession.isPlaying
                    var adoptedNow = false
                    if (isPlaying && !currentSession.isResumedContinuation) {
                        val now = System.currentTimeMillis()
                        val currentPlayMs = currentSession.calculateCurrentPlayDuration(now)
                        val candidatePos =
                            InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
                                hasReceivedInitialPosition = currentSession.hasReceivedInitialPosition,
                                currentPositionMs = currentPosition,
                                playbackStartPositionMs = currentSession.playbackStartPosition,
                                lastRecordedPositionMs = currentSession.lastRecordedPosition,
                                lastPositionUpdateTimeMs = currentSession.lastPositionUpdateTime,
                                sessionStartTimestampMs = currentSession.startTimestamp,
                                currentPlayDurationMs = currentPlayMs,
                                now = now,
                            )
                        if (candidatePos != null) {
                            adoptedNow =
                                tryAdoptInterruptedSession(
                                    session = currentSession,
                                    currentPositionMs = currentPosition,
                                    incomingDurationMs = duration.takeIf { it > 0L },
                                    candidatePositionMs = candidatePos,
                                    now = now,
                                )
                            if (adoptedNow && !wasPlayingBefore) {
                                currentSession.resume(now)
                            }
                        } else if (currentPlayMs >= InterruptedSessionPolicy.MIN_MID_SONG_POSITION_MS) {
                            clearInterruptedSession(packageName)
                        }
                    }
                    if (!adoptedNow) {
                        currentSession.updatePosition(currentPosition, isPlaying, playbackSpeed = playbackSpeed)
                    }
                    if (isPlaying && !wasPlayingBefore) {
                        Log.d(TAG, "Resumed: '$title' at position ${currentPosition}ms")
                    } else if (!isPlaying && wasPlayingBefore) {
                        Log.d(TAG, "Paused: '$title' at position ${currentPosition}ms, accumulated: ${currentSession.calculateCurrentPlayDuration()}ms")
                    }
                }

                if (duration > 0 && currentSession.estimatedDurationMs != duration) {
                    currentSession.estimatedDurationMs = duration
                    durationEstimateCache.put(generateHash("$title|$artist"), duration)
                    durationEstimator.recordKnownDuration(title, artist, duration)
                }
            }

            "NEW" -> {
                val newSession = targetSession!!
                if (detachedSession != null) {
                    closeReplacedSession(
                        replaced = detachedSession,
                        replacement = newSession,
                        replacingPositionMs = currentPosition,
                        replacingSpeed = playbackSpeed,
                    )
                }

                // Clear log debounce caches for fresh logging on new track
                loggedArtistExtractionFailures.evictAll()
                loggedAdvertisementSkips.evictAll()

                if (duration > 0) {
                    durationEstimateCache.put(generateHash("$title|$artist"), duration)
                    durationEstimator.recordKnownDuration(title, artist, duration)
                }

                updateTrackingNotification(title, artist)

                // Insert track and decode metadata/art asynchronously off the main thread
                serviceScope.launch {
                    try {
                        val existingArtUrl = existingAlbumArtUri(title, artist)
                        val localMetadata =
                            LocalMediaMetadata.fromMediaMetadata(metadata, packageName, includeArt = existingArtUrl == null)
                        val albumArtBitmap =
                            if (existingArtUrl != null) null else localMetadata?.albumArtBitmap ?: extractAlbumArtFromMetadata(metadata)

                        // Checked here because shouldFilterContent is suspend; title/artist are
                        // passed directly so manual marks work even without full metadata.
                        if (shouldFilterContent(packageName, localMetadata, newSession.title, newSession.artist)) {
                            val contentType = localMetadata?.getContentType()?.name ?: "MANUAL_MARK"
                            Log.d(TAG, "Content filtered ($contentType): '${newSession.title}' by '${newSession.artist}' from $packageName")
                            removeRejectedSession(packageName, newSession.title, newSession.artist, newSession)
                            refreshTrackingNotification()
                            updateServiceLifecycle()
                            return@launch
                        }

                        val track =
                            newSession.trackId?.let { trackRepository.getById(it).first() }
                                ?: getOrInsertTrack(newSession.title, newSession.artist, newSession.album, localMetadata)
                        newSession.trackId = track.id
                        Log.d(TAG, "Track ID ${track.id} assigned for '$title' (via MediaSession)")

                        // Save the extracted art off the MediaController callback (main) thread —
                        // JPEG encode + file write there was a jank/ANR risk on rapid track skips.
                        val localArtUrl = existingArtUrl ?: albumArtBitmap?.let { saveAlbumArtToStorage(it, title, artist) }

                        // Cache local art URI for downstream metadata fallback; drop the decoded Bitmap
                        // once persisted to disk so background service RAM stays bounded.
                        if (localArtUrl != null) {
                            val currentCache = localMetadataCache.get(track.id) ?: localMetadata
                            if (currentCache != null) {
                                localMetadataCache.put(
                                    track.id,
                                    currentCache.copy(albumArtBitmap = null, albumArtUri = localArtUrl),
                                )
                                Log.d(TAG, "Updated local metadata cache with art URI: $localArtUrl")
                            } else if (localMetadata == null) {
                                localMetadataCache.put(
                                    track.id,
                                    LocalMediaMetadata(
                                        title = title,
                                        artist = artist,
                                        album = album,
                                        albumArtUri = localArtUrl,
                                    ),
                                )
                            }
                        }

                        // Save local metadata as fallback (delayed to let external enrichment run first)
                        if (localMetadata != null && localMetadata.hasRichMetadata()) {
                            delay(30_000)
                            val latestMetadata = localMetadataCache.get(track.id) ?: localMetadata
                            saveLocalMetadataFallback(track.id, latestMetadata)
                        } else if (localArtUrl != null) {
                            delay(20_000)
                            updateTrackAlbumArtIfNeeded(track.id, localArtUrl)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error inserting track", e)
                    } finally {
                        newSession.trackResolutionAttempted = true
                    }
                }
            }

            "IGNORE" -> {
                // Not playing and not same track - nothing to do
            }
        }
    }

    inner class PackageSpecificCallback(
        private val packageName: String,
    ) : MediaController.Callback() {
        // Main-thread only (callbacks are registered on mainHandler).
        private var lastState: PlaybackStateSnapshot? = null

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (packageSpecificCallbacks[packageName] !== this) return
            TrackingServiceHeartbeat.markMediaSessionCallback(applicationContext)
            val snapshot = state?.let(PlaybackStateSnapshot::of)
            val previous = lastState
            lastState = snapshot
            if (previous != null && snapshot != null && snapshot.isRepublishOf(previous)) return
            // fast lookup - we know exactly which controller triggered this
            activeControllers[packageName]?.let { controller ->
                processMediaControllerState(controller)
                updateServiceLifecycle()
            }
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            if (packageSpecificCallbacks[packageName] !== this) return
            TrackingServiceHeartbeat.markMediaSessionCallback(applicationContext)
            activeControllers[packageName]?.let { controller ->
                processMediaControllerState(controller)
                updateServiceLifecycle()
            }
        }

        override fun onSessionDestroyed() {
            super.onSessionDestroyed()
            TrackingServiceHeartbeat.markMediaSessionCallback(applicationContext)
            val isCurrentCallback =
                synchronized(activeControllers) {
                    if (packageSpecificCallbacks[packageName] !== this) {
                        false
                    } else {
                        activeControllers.remove(packageName)
                        packageSpecificCallbacks.remove(packageName)
                        true
                    }
                }
            if (!isCurrentCallback) {
                Log.d(TAG, "Ignoring stale onSessionDestroyed for rotated controller: $packageName")
                return
            }

            Log.d(TAG, "Session destroyed for $packageName")
            val session = playbackStates.remove(packageName)
            if (session != null) {
                endAndSaveSession(session, allowResumeContinuation = true)
                refreshTrackingNotification()
            }
            updateServiceLifecycle()
        }
    }

    // Foreground service notification

    /**
     * Creates or refreshes both notification channels without throwing.
     */
    private fun createNotificationChannel() {
        try {
            // Main channel for when actively tracking music
            val trackingChannel =
                NotificationChannel(
                    CHANNEL_ID,
                    "Music Tracking",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows when Tempo is actively tracking your music"
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }

            // Silent channel for background monitoring (minimal visibility)
            val silentChannel =
                NotificationChannel(
                    CHANNEL_ID + "_silent",
                    "Background Monitoring",
                    NotificationManager.IMPORTANCE_MIN, // Minimal importance - won't show on status bar
                ).apply {
                    description = "Silent notification when waiting for music"
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                }

            notificationManager.createNotificationChannel(trackingChannel)
            notificationManager.createNotificationChannel(silentChannel)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create notification channels", e)
        }
    }

    /**
     * Checks that both notification channels exist, recreating them if wiped by the system.
     * Posting a foreground notification without a valid channel triggers BadForegroundServiceNotificationException.
     */
    private fun ensureNotificationChannelsExist(): Boolean =
        ForegroundNotificationGuard.ensureChannelsExist(this, TRACKING_CHANNEL_IDS, TAG)

    /**
     * Promotes the service to the foreground, returning whether it succeeded.
     *
     * A `false` result means no notification could be posted on any channel at all (neither the
     * tracking channels nor the guard's own fallback), or that `startForeground()` itself threw.
     *
     * A `false` result must never be turned into `stopSelf()`: `startForegroundService()` creates an
     * obligation that only a `startForeground()` call reaching the system server clears
     * (`ServiceRecord.fgRequired`, cleared in `ActiveServices.setServiceForegroundInnerLocked`). A
     * service brought down while that flag is still set crashes the process with
     * `android.app.RemoteServiceException` from `ActivityThread$H.handleMessage`
     * (`ActiveServices.bringDownServiceLocked` posts `SERVICE_FOREGROUND_CRASH_MSG` → the app-side
     * `ActivityThread.throwRemoteServiceException`). The framework's own start deadline does the same
     * thing, so the only non-crashing outcome is to satisfy the obligation.
     */
    private fun startForegroundServiceWithNotification(): Boolean {
        // The framework validates the notification asynchronously, on the ActivityManager handler
        // thread (ServiceRecord.postNotification), so a rejection cannot be caught around
        // startForeground() — it stops the service and kills the process. Verify here that the
        // notification names an existing channel and has a small icon, the two conditions the
        // framework kills for.
        //
        // The fallback channel is what keeps a failure here from becoming the crash described above:
        // a plain notification on a channel this app owns is always acceptable to the framework.
        val notification =
            ForegroundNotificationGuard.buildPromotableOrFallback(this, TRACKING_CHANNEL_IDS, TAG) {
                buildTrackingNotificationSafely(null, null)
            }
        if (notification == null) {
            isForegroundPromoted = false
            Log.e(TAG, "Skipping foreground promotion: no acceptable notification available")
            return false
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundPromoted = true
            true
        } catch (e: Exception) {
            // A transient failure (e.g. foreground-start window lapsed, or the system
            // forbids the type) must not crash the service. Stop cleanly instead.
            isForegroundPromoted = false
            Log.e(TAG, "Failed to enter foreground state", e)
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            false
        }
    }

    private fun retryForegroundPromotionIfNeeded() {
        if (!isForegroundPromoted) {
            startForegroundServiceWithNotification()
        }
    }

    /**
     * Builds the tracking notification, falling back to a minimal notification if state lookups fail.
     */
    private fun buildTrackingNotificationSafely(
        currentTrack: String?,
        currentArtist: String?,
    ): Notification =
        try {
            buildTrackingNotification(currentTrack, currentArtist)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to build tracking notification; using minimal fallback", e)
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setContentTitle("Tempo")
                .setContentText("Waiting for music...")
                .setSmallIcon(R.drawable.ic_notification)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }

    private fun buildTrackingNotification(
        currentTrack: String?,
        currentArtist: String?,
    ): Notification {
        val contentIntent = mainActivityPendingIntent

        // If we are paused specifically due to low battery, show a clear status.
        // This keeps users informed instead of silently showing "Waiting for music..."
        if (shouldPauseForBattery()) {
            val batteryLevel = BatteryUtils.getBatteryLevel(this)
            return NotificationCompat
                .Builder(this, CHANNEL_ID + "_silent")
                .setContentTitle("Tempo — Tracking paused")
                .setContentText("🪫 Battery at $batteryLevel%. Tracking resumes when charging or above ${BatteryUtils.CRITICAL_BATTERY_LEVEL}%.")
                .setSmallIcon(R.drawable.ic_notification)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setContentIntent(contentIntent)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSilent(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }

        // Count music sessions being actively tracked
        val activeMusicSessions = playbackStates.count { it.value.isLikelyMusic && it.value.isPlaying }
        val isActivelyTracking = currentTrack != null || activeMusicSessions > 0

        // Use silent channel when not actively tracking music
        val channelId = if (isActivelyTracking) CHANNEL_ID else CHANNEL_ID + "_silent"

        return if (isActivelyTracking) {
            // ACTIVE TRACKING: Show meaningful notification
            val contentText =
                if (currentTrack != null && currentArtist != null) {
                    val session = playbackStates.values.find { it.title == currentTrack && it.artist == currentArtist }
                    val timeInfo =
                        session?.let {
                            val secs = it.calculateCurrentPlayDuration() / 1000
                            if (secs > 0) " (${secs}s)" else ""
                        } ?: ""

                    // Anti-gaming warning: muted playback does not earn XP.
                    val volume = getCurrentMusicStreamVolume()
                    val mutedWarning = if (volume == 0) " [Muted playback detected - XP paused]" else ""

                    "🎵 $currentTrack - $currentArtist$timeInfo$mutedWarning"
                } else {
                    "🎵 Tracking $activeMusicSessions music session(s)"
                }

            NotificationCompat
                .Builder(this, channelId)
                .setContentTitle("Tempo is tracking music")
                .setContentText(contentText)
                .setSmallIcon(R.drawable.ic_notification)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(contentIntent)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Show on lock screen when tracking
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        } else {
            // NOT TRACKING: Minimal silent notification (required by Android for foreground service)
            NotificationCompat
                .Builder(this, channelId)
                .setContentTitle("Tempo")
                .setContentText("Waiting for music...")
                .setSmallIcon(R.drawable.ic_notification)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_MIN) // Minimum priority
                .setContentIntent(contentIntent)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET) // Hide from lock screen
                .setSilent(true) // No sound/vibration
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
    }

    private fun refreshTrackingNotification() {
        val next =
            playbackStates.values.firstOrNull {
                it.isPlaying && it.isLikelyMusic && decideTracking(it.packageName).shouldTrack
            } ?: playbackStates.values.firstOrNull {
                decideTracking(it.packageName).shouldTrack
            }
        updateTrackingNotification(next?.title, next?.artist)
    }

    private fun updateTrackingNotification(
        currentTrack: String?,
        currentArtist: String?,
    ) {
        val now = System.currentTimeMillis()
        val hasActive = hasActivePlayback()
        val isPausedForBattery = shouldPauseForBattery()
        val currentVolume =
            if (!isPausedForBattery && (hasActive || currentTrack != null)) {
                getCurrentMusicStreamVolume()
            } else {
                -1
            }

        // Create notification content identifier for comparison.
        // Include isPausedForBattery so the "🪫" notification always appears immediately
        // when battery drops and disappears immediately when it recovers — the debounce
        // must not suppress a battery-state transition.
        val contentId = "$currentTrack|$currentArtist|$hasActive|$currentVolume|$isPausedForBattery"

        // When idle and content hasn't changed, never re-post an identical notification.
        // When active, coalesce updates within 15s to cut SystemUI binder churn.
        val debounceMs = if (!hasActive && currentTrack == null) Long.MAX_VALUE else 15_000L
        if (contentId == lastNotificationContent && (now - lastNotificationUpdate) < debounceMs) {
            return
        }

        // Verify channels exist to prevent SecurityException on foreground service notifications.
        if (!ensureNotificationChannelsExist()) return

        val notification = buildTrackingNotificationSafely(currentTrack, currentArtist)

        // Re-notifying the foreground notification id re-runs the framework's async validation
        // (ServiceRecord.postNotification), so the same checks that gate promotion apply here.
        ForegroundNotificationGuard.rejectionReason(this, notification)?.let { reason ->
            Log.e(TAG, "Skipping notification update: $reason")
            return
        }

        try {
            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update tracking notification", e)
            return
        }

        // Track last update
        lastNotificationUpdate = now
        lastNotificationContent = contentId

        Log.v(TAG, "Notification updated: ${if (hasActive) "tracking" else "idle"}")
    }

    private fun getCurrentMusicStreamVolume(): Int =
        audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "App task removed from recents — persisting active sessions and keeping listener bound")
        if (::sessionPersistence.isInitialized && playbackStates.isNotEmpty()) {
            serviceScope.launch {
                saveSessionsToPersistence()
            }
        }
        if (PermissionUtils.isNotificationListenerEnabled(this)) {
            runCatching {
                requestRebind(ComponentName(this, MusicTrackingService::class.java))
            }.onFailure {
                Log.w(TAG, "requestRebind in onTaskRemoved failed", it)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            localMetadataCache.evictAll()
            durationEstimateCache.trimToSize(64)
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND &&
            ::sessionPersistence.isInitialized &&
            playbackStates.isNotEmpty()
        ) {
            serviceScope.launch {
                saveSessionsToPersistence()
            }
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "MusicTrackingService destroyed - saving active sessions")
        isServiceDestroyed = true
        if (liveInstance?.get() === this) {
            liveInstance = null
        }
        isForegroundPromoted = false

        if (::trackingRules.isInitialized) trackingRules.unregisterListener(durationRulesListener)
        unregisterWakeReceiver()

        // Cancel auto-save job and position polling so no further state changes arrive
        autoSaveJob?.cancel()
        positionPollingJob?.cancel()
        strandedReapJob?.cancel()

        // Unregister battery state receiver atomically
        updateBatteryReceiverRegistration(false)

        // Reset connection state
        synchronized(connectionLock) {
            isListenerConnected = false
        }
        isMediaSessionManagerInitialized = false

        // Cleanup MediaSession callbacks so no new position updates land mid-flush
        val controllerSnapshot: List<Pair<String, MediaController>> =
            activeControllers.snapshotEntries()
        controllerSnapshot.forEach { (packageName, controller) ->
            val callback = packageSpecificCallbacks[packageName] ?: sharedCallback
            try {
                controller.unregisterCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "Error unregistering callback for $packageName", e)
            }
        }
        activeControllers.clear()
        packageSpecificCallbacks.clear()

        // Flush everything synchronously BEFORE cancelling serviceScope.
        //
        // The previous implementation launched the final session saves and
        // trackingManager.flushAll() on serviceScope and then immediately called
        // serviceScope.cancel() — cancelling those very coroutines and silently
        // dropping the last batch of listening events on EVERY clean destroy
        // (reboot, app update, service restart). That directly under-counts plays.
        // We block here (bounded) so accrued listening time always reaches the DB.
        val playbackSnapshot = playbackStates.values.snapshotElements()
        val flushed =
            if (::trackingManager.isInitialized && ::sessionPersistence.isInitialized) {
                try {
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(SHUTDOWN_FLUSH_TIMEOUT_MS) {
                            // Persist the freshest session state first so an interrupted
                            // flush can still be recovered on the next start.
                            saveSessionsToPersistence()
                            playbackSnapshot.forEach { session ->
                                session.finish()
                                recordInterruptedSessionIfEligible(session, persistAsync = false)
                                saveListeningEventSuspend(session, waitForTrackId = false)
                            }
                            synchronized(sessionPersistence) {
                                sessionPersistence.saveInterruptedSessions(interruptedSessions.snapshotEntries().toMap())
                            }
                            trackingManager.flushAll()
                            true
                        } ?: false
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error during shutdown flush", e)
                    false
                }
            } else {
                false
            }
        playbackStates.clear()

        if (flushed && ::sessionPersistence.isInitialized) {
            // Events are safely in the DB — clear recovery sessions and record a
            // clean shutdown. Doing this only AFTER a successful flush means a
            // crash/timeout mid-flush still reports wasUncleanShutdown()==true, so
            // the next start recovers the sessions instead of dropping them.
            try {
                sessionPersistence.clearSessions()
                sessionPersistence.markServiceInactive()
                if (::trackingManager.isInitialized) {
                    Log.i(TAG, "Shutdown flush complete, metrics: ${trackingManager.getMetrics()}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error clearing persisted sessions on shutdown", e)
            }
        } else {
            Log.w(TAG, "Shutdown flush incomplete — persisted sessions left for recovery")
        }

        // Log service uptime
        val uptime = System.currentTimeMillis() - serviceStartTime.get()
        if (::durationEstimator.isInitialized) {
            Log.i(TAG, "Service uptime: ${uptime / 1000}s, Duration estimator stats: ${durationEstimator.getStats()}")
        }

        heartbeatJob?.cancel()
        heartbeatJob = null
        // Unregister before the scope dies — a listener left registered on the system service keeps
        // the destroyed instance reachable and keeps delivering callbacks into a cancelled scope.
        teardownMediaSessionManager()
        TrackingServiceHeartbeat.markServiceDestroyed(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Cached preference value — whether to pause tracking when battery is low.
     * Updated from the service's coroutine scope every time preferences change.
     * Defaults to true so the first check (before prefs load) is conservative.
     */
    @Volatile
    private var cachedPauseOnLowBattery: Boolean = true

    private fun applyUserPreferences(prefs: UserPreferences) {
        cachedPauseOnLowBattery = prefs.pauseTrackingOnLowBattery
        cachedFilterPodcasts = prefs.filterPodcasts
        cachedFilterAudiobooks = prefs.filterAudiobooks
        cachedSpotifyApiOnlyMode = prefs.spotifyApiOnlyMode
        cachedMergeAlternateVersions = prefs.mergeAlternateVersions
        lastPreferencesFetch = System.currentTimeMillis()
    }

    /**
     * Called from [initializeDependencies] to keep all cached user preferences in sync.
     */
    private fun watchUserPreferences() {
        serviceScope.launch {
            var initialized = false
            userPreferencesDao.preferences().collect { prefs ->
                val resolved = prefs ?: UserPreferences()
                val prevBattery = cachedPauseOnLowBattery
                val prevFilterPodcasts = cachedFilterPodcasts
                val prevFilterAudiobooks = cachedFilterAudiobooks
                val prevSpotifyApiOnly = cachedSpotifyApiOnlyMode
                applyUserPreferences(resolved)

                if (!initialized) {
                    initialized = true
                    updateBatteryReceiverRegistration(resolved.pauseTrackingOnLowBattery)
                    if (shouldPauseForBattery()) {
                        handleBatteryCritical()
                    }
                    return@collect
                }

                if (prevBattery != resolved.pauseTrackingOnLowBattery) {
                    updateBatteryReceiverRegistration(resolved.pauseTrackingOnLowBattery)
                    if (shouldPauseForBattery()) {
                        handleBatteryCritical()
                    } else if (!resolved.pauseTrackingOnLowBattery) {
                        handleBatteryRecovered()
                    }
                } else if (prevFilterPodcasts != resolved.filterPodcasts ||
                    prevFilterAudiobooks != resolved.filterAudiobooks ||
                    prevSpotifyApiOnly != resolved.spotifyApiOnlyMode
                ) {
                    reevaluateActiveContent()
                }
            }
        }
    }

    /**
     * Returns true if tracking should be paused because:
     *   1. The user has "Pause tracking on low battery" enabled (default: true).
     *   2. The device battery is at or below [BatteryUtils.CRITICAL_BATTERY_LEVEL] (20%).
     *
     * Uses [BatteryUtils]' shared cached implementation (refreshed every 2 minutes) so
     * there is no duplicate BatteryManager polling across the app.
     */
    private fun shouldPauseForBattery(): Boolean {
        if (!cachedPauseOnLowBattery) return false
        return BatteryUtils.isCriticalUnplugged(this)
    }

    /**
     * Get service health information for debugging.
     */
    fun getServiceHealth(): ServiceHealth =
        ServiceHealth(
            isListenerConnected = isListenerConnected,
            activeSessionCount = playbackStates.size,
            trackingMetrics = trackingManager.getMetrics(),
            durationEstimatorStats = durationEstimator.getStats(),
            uptimeMs = System.currentTimeMillis() - serviceStartTime.get(),
        )
}

/**
 * Service health information for debugging and monitoring.
 */
data class ServiceHealth(
    val isListenerConnected: Boolean,
    val activeSessionCount: Int,
    val trackingMetrics: TrackingMetrics,
    val durationEstimatorStats: EstimatorStats,
    val uptimeMs: Long,
)

/**
 * Eviction rules for sessions whose source app has gone. Extracted from the service so the
 * policy is unit-testable without an Android `Service` instance.
 *
 * A session can outlive its app: the app is killed or retracts its notification and the removal
 * callback either never arrives or arrives stripped of the metadata that made it recognizable as
 * media. Because a paused session is kept on screen (so pausing music does not blank
 * the notification), that stranded entry then pinned the permanent notification to a finished
 * item — for hours, and surviving a force-stop of the source app. These rules are the backstop.
 */
/**
 * Weakly consistent snapshot of a map's entries, safe to take while other threads mutate it.
 *
 * The stdlib cannot be used for this. `Map.toMap()` special-cases a one-element source by
 * reading it twice: `size`, then the only element through the iterator. A ConcurrentHashMap
 * that empties in between therefore throws `NoSuchElementException` from the second read
 * (`MapsKt.toSingletonMap`). That was a real crash — the stranded-session reaper hit it on the
 * heartbeat path — so snapshots here take a single iterator pass instead, which a
 * ConcurrentHashMap iterator tolerates by design.
 */
internal fun <K, V> Map<K, V>.snapshotEntries(): List<Pair<K, V>> {
    val snapshot = ArrayList<Pair<K, V>>(size)
    for (entry in entries) snapshot += entry.key to entry.value
    return snapshot
}

/**
 * Weakly consistent snapshot of a collection's elements, with the same guarantee as
 * [snapshotEntries]. `Collection.toList()` has the identical one-element double read, and a
 * ConcurrentHashMap's value and entry views are plain [Collection]s, so they are exposed to it.
 */
internal fun <T> Collection<T>.snapshotElements(): List<T> = ArrayList(this)

internal object StrandedSessionRules {

    /** Why a session was evicted. */
    internal enum class Reason(val description: String) {
        PAUSED_BELOW_MINIMUM("paused below the minimum play duration"),
        SOURCE_GONE("source app has no controller or notification"),
    }

    /**
     * Minimum idle time before a paused session that has not reached the minimum play duration
     * is dropped. Such a session can never be saved — `saveListeningEvent` discards it — so
     * evicting it loses nothing. This is the voice-note case: too short to journal, but
     * previously left in memory driving the notification.
     */
    const val BELOW_MINIMUM_PAUSE_TTL_MS = 2 * 60 * 1000L

    /**
     * Grace period before a session with no live MediaController and no posted notification is
     * treated as stranded. Long enough to survive a momentary gap while an app rebuilds its
     * notification (track change, process restart).
     */
    const val STRANDED_SESSION_GRACE_MS = 60_000L

    /**
     * The session facts the rules need. Keeps this object free of [MusicTrackingService] types
     * so it stays trivially constructible in tests.
     */
    internal data class Snapshot(
        val packageName: String,
        val isPlaying: Boolean,
        val playDurationMs: Long,
        val lastUpdateAt: Long,
        val hasLiveController: Boolean,
    )

    /**
     * Returns why [snapshot] should be evicted, or null when the session is still legitimate.
     *
     * A genuinely paused track survives both rules: its media notification is still posted, and
     * once it has played past the minimum it is no longer eligible under the first rule.
     *
     * @param postedNotificationPackages resolves the packages with a posted notification. It is
     *   a lambda on purpose: reading it costs a binder IPC that marshals the entire notification
     *   list, so the first rule — which is decided by local state alone — must return before it
     *   is ever invoked. Returning null means "unknown" (listener disconnected), which keeps the
     *   session rather than evicting on a guess.
     */
    fun reapReason(
        snapshot: Snapshot,
        minimumPlayDurationMs: Long,
        now: Long,
        postedNotificationPackages: () -> Set<String>?,
    ): Reason? {
        val idleForMs = now - snapshot.lastUpdateAt

        if (!snapshot.isPlaying &&
            snapshot.playDurationMs < minimumPlayDurationMs &&
            idleForMs >= BELOW_MINIMUM_PAUSE_TTL_MS
        ) {
            return Reason.PAUSED_BELOW_MINIMUM
        }

        val postedPackages = postedNotificationPackages() ?: return null

        if (!snapshot.hasLiveController &&
            snapshot.packageName !in postedPackages &&
            idleForMs >= STRANDED_SESSION_GRACE_MS
        ) {
            return Reason.SOURCE_GONE
        }

        return null
    }
}
