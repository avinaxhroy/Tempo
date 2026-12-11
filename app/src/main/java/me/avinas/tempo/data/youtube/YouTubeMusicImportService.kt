package me.avinas.tempo.data.youtube

import android.content.Context
import android.net.Uri
import android.util.Log
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.local.DatabaseOptimization
import me.avinas.tempo.data.local.DatabaseTransactionRunner
import me.avinas.tempo.data.local.DeviceTimeZone
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.TrackAliasDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackAliasRepository
import me.avinas.tempo.data.repository.TrackResolver
import me.avinas.tempo.utils.ArtistParser
import me.avinas.tempo.worker.EnrichmentWorker
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

// Hoisted so per-entry HTML imports don't recompile patterns/formatters for every row.
private val HTML_TAG_REGEX = Regex("<[^>]+>")
private val HTML_YEAR_REGEX = Regex(".*\\b(?:19|20)\\d{2}\\b.*")
private val WHITESPACE_AND_UNICODE_SPACE_REGEX = Regex("[\\s\\u00A0\\u202F\\u2002\\u2003\\u2009]+")
private val HTML_OFFSET_TZ_REGEX = Regex("\\s+(?:(?:GMT|UTC)([+-]\\d{1,2}(?::?\\d{2})?)|(GMT|UTC|Z))$", RegexOption.IGNORE_CASE)
private val HTML_ABBREV_TZ_REGEX = Regex("\\s+([A-Z]{2,5})$")
private val HTML_HEADER_CELL_REGEX =
    Regex("<div\\s+class=\"[^\"]*header-cell[^\"]*\"[^>]*>(.*?)</div>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val HTML_CAPTION_CELL_REGEX =
    Regex("<div\\s+class=\"[^\"]*mdl-typography--caption[^\"]*\"[^>]*>(.*?)</div>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val HTML_ANCHOR_PATTERN: Pattern =
    Pattern.compile("<a\\s+[^>]*href\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
private val VIDEO_ID_PARAM_REGEX = Regex("[?&]v=([A-Za-z0-9_-]{11})(?:[&#]|$)")
private val YOUTU_BE_ID_REGEX = Regex("youtu\\.be/([A-Za-z0-9_-]{11})(?:[?&#/]|$)", RegexOption.IGNORE_CASE)
private val YOUTUBE_PATH_ID_REGEX = Regex("/(?:embed|shorts|live)/([A-Za-z0-9_-]{11})(?:[?&#/]|$)", RegexOption.IGNORE_CASE)
private val ADS_WORD_REGEX = Regex("\\bads\\b", RegexOption.IGNORE_CASE)
private val ALBUM_DESC_REGEX = Regex("from album[:\\s]+(.+)", RegexOption.IGNORE_CASE)
private val WATCH_TIME_REGEX =
    Regex(
        "Watch time:\\s*(?:(\\d+)\\s*(?:minutes?|mins?))?\\s*(?:(\\d+)\\s*(?:seconds?|secs?))?",
        RegexOption.IGNORE_CASE,
    )
private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
private val CONTROL_CHARS_REGEX = Regex("[\\p{Cntrl}]")

// Pre-compiled Moshi UTF-8 byte tries: matches JSON property names directly off Okio's
// buffer with zero String allocations per field (~4M fewer Strings on a 500k-entry export).
private val JSON_ENTRY_KEYS: JsonReader.Options =
    JsonReader.Options.of(
        "header",
        "title",
        "titleUrl",
        "time",
        "description",
        "products",
        "subtitles",
        "details",
        "contentDetails",
    )
private val JSON_PAIR_KEYS: JsonReader.Options = JsonReader.Options.of("name", "url")

private val NON_MUSIC_NAMES: Set<String> =
    setOf("youtube", "youtube music", "advertisement", "ad", "video unavailable")

private val HTML_TZ_ABBREVIATIONS: Map<String, ZoneId> =
    mapOf(
        "UTC" to ZoneOffset.UTC,
        "GMT" to ZoneOffset.UTC,
        "Z" to ZoneOffset.UTC,
        "EST" to ZoneOffset.ofHours(-5),
        "EDT" to ZoneOffset.ofHours(-4),
        "CST" to ZoneOffset.ofHours(-6),
        "CDT" to ZoneOffset.ofHours(-5),
        "MST" to ZoneOffset.ofHours(-7),
        "MDT" to ZoneOffset.ofHours(-6),
        "PST" to ZoneOffset.ofHours(-8),
        "PDT" to ZoneOffset.ofHours(-7),
        "AKST" to ZoneOffset.ofHours(-9),
        "AKDT" to ZoneOffset.ofHours(-8),
        "HST" to ZoneOffset.ofHours(-10),
        "AST" to ZoneOffset.ofHours(-4),
        "ADT" to ZoneOffset.ofHours(-3),
        "BRT" to ZoneOffset.ofHours(-3),
        "ART" to ZoneOffset.ofHours(-3),
        "WET" to ZoneOffset.UTC,
        "WEST" to ZoneOffset.ofHours(1),
        "BST" to ZoneOffset.ofHours(1),
        "CET" to ZoneOffset.ofHours(1),
        "CEST" to ZoneOffset.ofHours(2),
        "EET" to ZoneOffset.ofHours(2),
        "EEST" to ZoneOffset.ofHours(3),
        "MSK" to ZoneOffset.ofHours(3),
        "TRT" to ZoneOffset.ofHours(3),
        "GST" to ZoneOffset.ofHours(4),
        "PKT" to ZoneOffset.ofHours(5),
        "IST" to ZoneOffset.ofHoursMinutes(5, 30),
        "WIB" to ZoneOffset.ofHours(7),
        "SGT" to ZoneOffset.ofHours(8),
        "HKT" to ZoneOffset.ofHours(8),
        "AWST" to ZoneOffset.ofHours(8),
        "JST" to ZoneOffset.ofHours(9),
        "KST" to ZoneOffset.ofHours(9),
        "ACST" to ZoneOffset.ofHoursMinutes(9, 30),
        "ACDT" to ZoneOffset.ofHoursMinutes(10, 30),
        "AEST" to ZoneOffset.ofHours(10),
        "AEDT" to ZoneOffset.ofHours(11),
        "NZST" to ZoneOffset.ofHours(12),
        "NZDT" to ZoneOffset.ofHours(13),
    )

private val HTML_TIMESTAMP_FORMATS =
    listOf(
        DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy, H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm a", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy, H:mm", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d MMM yyyy, h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("d MMM yyyy, H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d MMM. yyyy, H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d MMM. yyyy, HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d. MMM yyyy, HH:mm:ss", Locale.GERMANY),
        DateTimeFormatter.ofPattern("d. MMM. yyyy, HH:mm:ss", Locale.GERMANY),
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale.FRANCE),
        DateTimeFormatter.ofPattern("d MMM. yyyy, HH:mm:ss", Locale.FRANCE),
        DateTimeFormatter.ofPattern("d 'de' MMM 'de' yyyy, HH:mm:ss", Locale.forLanguageTag("pt-BR")),
        DateTimeFormatter.ofPattern("d 'de' MMM. 'de' yyyy, HH:mm:ss", Locale.forLanguageTag("pt-BR")),
        DateTimeFormatter.ofPattern("d MMM yyyy, H:mm:ss", Locale.forLanguageTag("es")),
        DateTimeFormatter.ofPattern("yyyy年M月d日 H:mm:ss", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy年M月d日 ah:mm:ss", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy年M月d日 a h:mm:ss", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy年M月d日 H:mm", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy年M月d日 ah:mm", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy年M月d日 a h:mm", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy/M/d ah:mm:ss", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy/M/d a h:mm:ss", Locale.SIMPLIFIED_CHINESE),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/MM/dd H:mm:ss", Locale.US),
    )

@Singleton
class YouTubeMusicImportService
    @Inject
    constructor(
        private val trackResolver: TrackResolver,
        private val listeningEventDao: ListeningEventDao,
        private val artistLinkingService: ArtistLinkingService,
        private val enrichedMetadataDao: EnrichedMetadataDao,
        private val statsRepository: StatsRepository,
        private val trackDao: TrackDao,
        private val trackAliasRepository: TrackAliasRepository,
        private val trackAliasDao: TrackAliasDao,
        private val transactionRunner: DatabaseTransactionRunner,
        private val databaseOptimization: DatabaseOptimization,
    ) {
        companion object {
            private const val TAG = "YouTubeMusicImport"
            private const val DEFAULT_COMPLETION_PERCENTAGE = 80
            private const val MAX_STRING_LENGTH = 500
            private const val CANCELLATION_CHECK_INTERVAL = 100
            private const val PROGRESS_EMIT_INTERVAL_MS = 250L
            private const val ESTIMATED_DURATION_MS = 210_000L
            private const val YOUTUBE_LAUNCH_EPOCH = 1112620800000L
            private const val MAX_FUTURE_MS = 365L * 24 * 60 * 60 * 1000

            // ZIP hardening: seekable ZIPs read only the Central Directory and inflate
            // ONLY watch-history entries; the ZipInputStream fallback drains non-history
            // entries without loading them into RAM.
            private const val MAX_ZIP_ENTRIES = 100_000
            private const val MAX_STAGED_HISTORY_BYTES = 1024L * 1024 * 1024 // 1 GB safety cap per extracted history file
            private const val MAX_HTML_CHUNK_CHARS = 128 * 1024
            private const val SNIFF_BYTES = 64 * 1024

            /** DB flush window: bounds import memory to one window, not the export. */
            private const val IMPORT_FLUSH_BATCH = 1_000

            /**
             * Rows per batched `upsertAllFromAutomaticEnrichment` / requeue call.
             *
             * 500 matches what the Last.fm importer already flushes at, and it is the chunk size
             * the DAO's own documentation calls safe: that method pre-reads existing rows with a
             * single `IN (...)` over the batch's track ids, so the batch size is also a
             * bind-variable count.
             */
            private const val METADATA_UPSERT_BATCH = 500
            private const val MAX_EXISTING_TRACK_REQUEUE = 100_000
            private const val TRACK_INDEX_PAGE_SIZE = 2_000
            private const val MAX_INDEXED_TRACKS = 100_000
            private const val MIN_FREE_DISK_HEADROOM_BYTES = 64L * 1024 * 1024

            // Abuse guard: streaming keeps memory flat O(1), so legitimate 10+ year
            // heavy listening histories (400+ plays/day for 10 years) fit comfortably
            // while hostile/infinite streams still terminate.
            private const val MAX_PARSED_ENTRIES_PER_FILE = 1_500_000
            private const val MAX_PARSED_ENTRIES_TOTAL = 2_000_000

            /** Error list cap: per-entry failures must not grow the list unbounded
             * (memory + gigantic notifications + WorkManager's 10KB result limit). */
            private const val MAX_STORED_ERRORS = 50

            /** Zip-name sampling cap: entry names are attacker-controlled (up to
             * 64KB each); only samples are retained for the "not found" message. */
            private const val MAX_SAMPLED_ENTRY_NAMES = 50
            private const val MAX_ENTRY_NAME_CHARS = 200

            const val IMPORT_SOURCE = "com.google.android.apps.youtube.music.import.json"
            const val STAGED_IMPORT_DIR = "youtube_music_imports"
            private const val STAGED_MANIFEST_PREFIX = "ytm-manifest-"
            private const val STAGED_HISTORY_PREFIX = "ytm-history-"
            private const val STAGED_IMPORT_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

            // Google Takeout localizes the watch-history file/folder names to the
            // account's language (e.g. Portuguese "histórico de músicas ouvidas.json",
            // French "historique des vidéos regardées.json", German "Verlauf/Wiedergabeverlauf.json").
            // Matching is done on a diacritics-stripped, lowercased form so "histórico" matches "historico".
            private val HISTORY_ENTRY_KEYWORDS =
                listOf(
                    "watch-history",
                    "watch_history",
                    "watchhistory",
                    "myactivity",
                    "my-activity",
                    "history",
                    "historico",
                    "historique",
                    "historial",
                    "historia",
                    "historie",
                    "historiek",
                    "istoric",
                    "verlauf",
                    "wiedergabeverlauf",
                    "gecmis",
                    "izleme",
                    "elozmenyek",
                    "megtekintes",
                    "история",
                    "просмотр",
                    "履歴",
                    "历史",
                    "觀看記錄",
                    "观看记录",
                    "播放记录",
                    "기록",
                    "시청",
                )

            // Entries with these names are never treated as watch history, even
            // if they mention "YouTube Music": search-history.json lives in the
            // same "history/" folder and its name matches the "history" keyword,
            // but its entries are searches ("Searched for ...", /results? URLs),
            // never plays. Localized search keywords are blocked too.
            private val NON_HISTORY_ENTRY_KEYWORDS =
                listOf(
                    "search",
                    "pesquisa",
                    "recherche",
                    "busqueda",
                    "suchverlauf",
                    "suche",
                    "ricerca",
                    "zoek",
                    "wyszukiwan",
                    "поиск",
                    "検索",
                    "搜索",
                    "搜尋",
                    "검색",
                    "arama",
                    "kereses",
                    "playlist",
                    "subscription",
                    "comment",
                    "likes",
                    "favorite",
                    "message",
                    "chat",
                    "music-uploads",
                    "album",
                    "video-info",
                    "archive_browser",
                )

            // Localized equivalents of the "Watched " title prefix used by Takeout
            // exports. Ordered longest-first so multi-word prefixes ("você assistiu a")
            // strip cleanly before shorter stems ("assisti").
            private val LOCALIZED_WATCHED_PREFIXES =
                listOf(
                    "você assistiu a",
                    "voce assistiu a",
                    "vous avez regardé",
                    "vous avez regarde",
                    "você assistiu",
                    "voce assistiu",
                    "вы посмотрели",
                    "시청한 동영상",
                    "hai guardato",
                    "listened to",
                    "assistiu a",
                    "просмотрено",
                    "просмотрен",
                    "megtekintve",
                    "assisti a",
                    "angesehen",
                    "obejrzano",
                    "has visto",
                    "megnézve",
                    "megnezve",
                    "assistiu",
                    "visionné",
                    "visionne",
                    "guardato",
                    "watched",
                    "assisti",
                    "bekeken",
                    "regardé",
                    "regarde",
                    "izlendi",
                    "視聴しました",
                    "viste",
                    "已观看",
                    "已觀看",
                    "观看了",
                    "觀看了",
                    "收听了",
                    "收聽了",
                    "已收听",
                    "已收聽",
                    "听过",
                    "聽過",
                    "听了",
                    "聽了",
                    "視聴",
                    "ví",
                )

            // Localized suffixes appended to titles in SOV languages (Japanese, Korean, Turkish).
            private val LOCALIZED_WATCHED_SUFFIXES =
                listOf(
                    " adlı videoyu izlediniz",
                    "을(를) 시청했습니다",
                    "을 시청했습니다",
                    "를 시청했습니다",
                    "を視聴しました",
                    "を聴きました",
                    " izlediniz",
                )

            // Localized equivalents of YouTube's auto-generated " - Topic" artist channel suffix.
            private val LOCALIZED_TOPIC_SUFFIXES =
                listOf(
                    " - topic",
                    " - thema",
                    " - thème",
                    " - theme",
                    " - sujet",
                    " - tema",
                    " - argomento",
                    " - тема",
                    " - トピック",
                    " - 주제",
                    " - 主题",
                    " - 主題",
                    " - temat",
                    " - konu",
                    " - onderwerp",
                    " - téma",
                    " - aihe",
                    " - ämne",
                )

            private val REMOVED_VIDEO_TITLES =
                setOf(
                    "a video that has been removed",
                    "deleted video",
                    "private video",
                    "video unavailable",
                    "this video is unavailable",
                    "已删除的视频",
                    "已移除的影片",
                    "私享视频",
                    "私人影片",
                    "无法播放的视频",
                    "无法观看的视频",
                    "無法播放的影片",
                )

            /**
             * True if a ZIP entry name looks like a watch-history / activity file.
             * Accents are normalized so localized names (histórico, histórique) match.
             */
            internal fun isWatchHistoryEntryName(name: String): Boolean {
                val normalized = normalizeEntryName(name)
                return HISTORY_ENTRY_KEYWORDS.any { normalized.contains(it) }
            }

            internal fun normalizeEntryName(name: String): String {
                val lower = name.lowercase(Locale.ROOT)
                val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
                return Normalizer.normalize(
                    decomposed.replace(DIACRITICS_REGEX, ""),
                    Normalizer.Form.NFC,
                )
            }

            /**
             * Content sniff for a watch-history JSON file: Takeout watch-history files
             * are a JSON array of objects carrying "header" plus "time"/"titleUrl"/
             * "subtitles" keys. Works regardless of the export's language because the
             * JSON keys themselves are never localized.
             */
            internal fun looksLikeWatchHistoryJson(head: String): Boolean {
                val trimmed = stripUtf8Bom(head).trimStart()
                if (!trimmed.startsWith("[")) return false
                if (!trimmed.contains("\"header\"")) return false
                return trimmed.contains("\"time\"") ||
                    trimmed.contains("\"titleUrl\"") ||
                    trimmed.contains("\"subtitles\"")
            }

            /**
             * Content sniff for a watch-history HTML file: matches Takeout activity HTML
             * carrying video links (either with "YouTube Music" visible in the head OR
             * Takeout's `outer-cell` structure with YouTube watch links, since recent
             * regular-YouTube watches can push "YouTube Music" entries past the first 64KB).
             */
            internal fun looksLikeWatchHistoryHtml(head: String): Boolean {
                val hasWatchLink =
                    head.contains("watch?v=") ||
                        head.contains("youtu.be/") ||
                        head.contains("music.youtube.com")
                if (!hasWatchLink) return false
                return head.contains("YouTube Music", ignoreCase = true) ||
                    head.contains("outer-cell", ignoreCase = true)
            }

            internal fun isBlockedNonHistoryEntryName(name: String): Boolean {
                val normalized = normalizeEntryName(name)
                return NON_HISTORY_ENTRY_KEYWORDS.any { normalized.contains(it) }
            }

            internal fun stripUtf8Bom(text: String): String =
                if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text

            internal fun isGzipMagic(
                magic: ByteArray,
                bytesRead: Int,
            ): Boolean = bytesRead >= 2 && magic[0] == 0x1F.toByte() && magic[1] == 0x8B.toByte()

            internal fun isZipMagic(
                magic: ByteArray,
                bytesRead: Int,
            ): Boolean =
                bytesRead >= 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
        }

        private val importMutex = Mutex()

        private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
        val importState: StateFlow<ImportState> = _importState.asStateFlow()

        sealed class ImportState {
            object Idle : ImportState()

            data class Parsing(
                val fileName: String,
                val filesProcessed: Int,
                val totalFiles: Int,
                val progressFraction: Float? = null,
                val detail: String? = null,
            ) : ImportState()

            data class Importing(
                val current: Int,
                val total: Int,
                val tracksImported: Int,
                val eventsCreated: Int,
                val progressFraction: Float? = null,
            ) : ImportState()

            data class Completed(
                val result: ImportResult,
            ) : ImportState()

            data class Error(
                val message: String,
            ) : ImportState()
        }

        data class ImportResult(
            val tracksImported: Int,
            val eventsCreated: Int,
            val duplicatesSkipped: Int,
            val podcastsSkipped: Int,
            val nonMusicSkipped: Int,
            val filesProcessed: Int,
            val totalEntries: Int,
            val errors: List<String>,
            /** Existing tracks whose placeholder artist (e.g. "Release") was repaired. */
            val tracksRepaired: Int = 0,
        ) {
            val isSuccess: Boolean
                get() =
                    errors.isEmpty() ||
                        tracksImported > 0 ||
                        eventsCreated > 0 ||
                        tracksRepaired > 0 ||
                        duplicatesSkipped > 0
        }

        data class ParsedEntry(
            val trackName: String,
            val artistName: String,
            val albumName: String?,
            val youtubeVideoId: String?,
            /** Playback start timestamp (epoch millis) from Google Takeout. */
            val endTimeMillis: Long,
            val isPodcast: Boolean = false,
            val msPlayed: Long? = null,
        )

        /**
         * Persists the selected URI list into a small manifest file inside app-private storage so
         * WorkManager only receives one short path string (avoiding WorkManager's 10KB inputData
         * cap when users select dozens of split Takeout ZIP parts).
         */
        fun writeImportManifest(
            context: Context,
            uris: List<Uri>,
        ): File {
            val dir = ensureStagingDir(context)
            cleanupStaleStagedFiles(dir)
            val manifest = File(dir, "$STAGED_MANIFEST_PREFIX${UUID.randomUUID()}.txt")
            manifest.writeText(uris.joinToString("\n") { it.toString() }, Charsets.UTF_8)
            return manifest
        }

        fun cleanupImportManifest(
            context: Context,
            manifestPath: String?,
        ) {
            if (manifestPath.isNullOrBlank()) return
            val dir = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
            val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return
            val manifest = runCatching { File(manifestPath).canonicalFile }.getOrNull() ?: return
            if (manifest.parentFile != canonicalDir) return
            val runId = manifest.name.removePrefix(STAGED_MANIFEST_PREFIX).removeSuffix(".txt")
            runCatching { manifest.delete() }
            runCatching { File(canonicalDir, "$STAGED_HISTORY_PREFIX$runId").deleteRecursively() }
            runCatching { File(canonicalDir, "$STAGED_MANIFEST_PREFIX$runId.checkpoint").delete() }
        }

        private fun ensureStagingDir(context: Context): File {
            val dir = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("Could not create YouTube Music import staging directory")
            }
            return dir
        }

        private fun cleanupStaleStagedFiles(dir: File) {
            val cutoff = System.currentTimeMillis() - STAGED_IMPORT_MAX_AGE_MS
            dir.listFiles()?.forEach { child ->
                if (child.lastModified() < cutoff) {
                    runCatching { child.deleteRecursively() }
                }
            }
        }

        suspend fun importFromManifest(
            context: Context,
            manifestPath: String,
        ): ImportResult =
            withContext(Dispatchers.IO) {
                val manifestFile = File(manifestPath)
                if (!manifestFile.isFile || !manifestFile.canRead()) {
                    val msg = "Import file list is no longer available. Please select your files again."
                    _importState.value = ImportState.Error(msg)
                    return@withContext ImportResult(0, 0, 0, 0, 0, 0, 0, listOf(msg))
                }
                val uris =
                    manifestFile
                        .readLines(Charsets.UTF_8)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
                val runId = manifestFile.name.removePrefix(STAGED_MANIFEST_PREFIX).removeSuffix(".txt")
                try {
                    importInternal(context, uris, runId = runId)
                } finally {
                    // Keep staged files only when cancelled mid-run so a WorkManager retry can
                    // resume from the checkpoint; clean up on normal completion or terminal failure.
                    val state = _importState.value
                    if (state is ImportState.Completed || state is ImportState.Error) {
                        cleanupImportManifest(context, manifestPath)
                    }
                }
            }

        suspend fun importFromUris(
            context: Context,
            uris: List<Uri>,
        ): ImportResult =
            withContext(Dispatchers.IO) {
                val runId = UUID.randomUUID().toString()
                try {
                    importInternal(context, uris, runId = runId)
                } finally {
                    val dir = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
                    runCatching { File(dir, "$STAGED_HISTORY_PREFIX$runId").deleteRecursively() }
                    runCatching { File(dir, "$STAGED_MANIFEST_PREFIX$runId.checkpoint").delete() }
                }
            }

        private data class StagedHistorySource(
            val file: File,
            val label: String,
            val isHtml: Boolean,
        )

        private data class ImportCheckpoint(
            val fileIndex: Int,
            val entriesProcessedInFile: Int,
        )

        private suspend fun importInternal(
            context: Context,
            uris: List<Uri>,
            runId: String,
        ): ImportResult =
            importMutex.withLock {
                _importState.value = ImportState.Parsing("", 0, uris.size, progressFraction = 0f)

                val errors = mutableListOf<String>()
                val splitPartNotices = mutableListOf<String>()
                var filesProcessed = 0
                var totalEntriesAll = 0
                var podcastsSkippedTotal = 0
                var nonMusicSkippedTotal = 0
                var tracksImported = 0
                var eventsCreated = 0
                var duplicatesSkipped = 0
                var tracksRepaired = 0
                var suppressedErrorCount = 0

                fun addError(message: String) {
                    if (errors.size < MAX_STORED_ERRORS) {
                        errors.add(message)
                    } else {
                        suppressedErrorCount++
                    }
                }

                val stagingDir = ensureStagingDir(context)
                cleanupStaleStagedFiles(stagingDir)
                val runStagingDir = File(stagingDir, "$STAGED_HISTORY_PREFIX$runId").apply { mkdirs() }
                val checkpointFile = File(stagingDir, "$STAGED_MANIFEST_PREFIX$runId.checkpoint")

                // Phase 1: Discover and stage only the watch-history files (fast Central Directory
                // scan for seekable ZIPs — skips gigabytes of unrelated Takeout folders in ms).
                // On retry after process death, reuse already-staged files when present.
                val stagedSources = mutableListOf<StagedHistorySource>()
                val existingStagedManifest = File(runStagingDir, "staged_sources.txt")
                if (existingStagedManifest.isFile && existingStagedManifest.length() > 0L) {
                    existingStagedManifest.readLines(Charsets.UTF_8).forEach { line ->
                        val parts = line.split("\t")
                        if (parts.size == 3) {
                            val f = File(parts[0])
                            if (f.isFile && f.canRead()) {
                                stagedSources.add(StagedHistorySource(f, parts[1], parts[2] == "html"))
                            }
                        }
                    }
                }

                if (stagedSources.isEmpty()) {
                    var stagedCounter = 0
                    for ((index, uri) in uris.withIndex()) {
                        coroutineContext.ensureActive()
                        val fileName = getFileName(context, uri) ?: "file_${index + 1}"
                        val phaseFraction = index.toFloat() / uris.size.coerceAtLeast(1)
                        _importState.value =
                            ImportState.Parsing(
                                fileName = fileName,
                                filesProcessed = index,
                                totalFiles = uris.size,
                                progressFraction = phaseFraction * 0.25f,
                                detail = "Scanning $fileName...",
                            )

                        try {
                            val extracted =
                                stageHistorySourcesFromUri(
                                    context = context,
                                    uri = uri,
                                    fileName = fileName,
                                    outDir = runStagingDir,
                                    nextId = { ++stagedCounter },
                                    onError = ::addError,
                                    onEmptySplitZip = { splitPartNotices.add(it) },
                                )
                            stagedSources.addAll(extracted)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: OutOfMemoryError) {
                            Log.e(TAG, "Out of memory scanning $fileName", e)
                            addError("$fileName could not be scanned on this device due to low memory.")
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to read $fileName", e)
                            addError("Failed to read $fileName: ${e.message}")
                        }
                    }

                    if (stagedSources.isNotEmpty()) {
                        runCatching {
                            existingStagedManifest.writeText(
                                stagedSources.joinToString("\n") { "${it.file.absolutePath}\t${it.label}\t${if (it.isHtml) "html" else "json"}" },
                                Charsets.UTF_8,
                            )
                        }
                    }
                }

                if (stagedSources.isEmpty()) {
                    // Only surface "no watch-history found in ZIP" notices as errors when NONE of
                    // the selected files contained watch history.
                    splitPartNotices.forEach { addError(it) }
                    if (suppressedErrorCount > 0) {
                        errors.add("...and $suppressedErrorCount more errors omitted.")
                    }
                    val result =
                        ImportResult(
                            tracksImported = 0,
                            eventsCreated = 0,
                            duplicatesSkipped = 0,
                            podcastsSkipped = 0,
                            nonMusicSkipped = 0,
                            filesProcessed = 0,
                            totalEntries = 0,
                            errors = errors.ifEmpty { listOf("No YouTube Music entries found in files") },
                        )
                    _importState.value = ImportState.Completed(result)
                    return@withLock result
                }

                // Phase 2: Pre-load slim paginated track/alias index + artist cache for fast O(1)
                // resolution across multi-year exports (avoids 2x full-table tracks scans per song
                // and avoids 3x artist SELECT queries per newly created artist).
                val trackIndex = buildImportTrackIndex()
                val artistCache = artistLinkingService.preloadBulkArtistCache()
                val existingTrackIds = HashSet<Long>(4096)
                val pendingChunk = ArrayList<ParsedEntry>(IMPORT_FLUSH_BATCH)

                // Cache device timezone once per import; fixed-offset zones (e.g. IST, JST, UTC)
                // reuse a single constant Int offset instead of doing 500k zone-rule lookups.
                val deviceZone = ZoneId.systemDefault()
                val fixedTzOffsetMinutes: Int? =
                    if (deviceZone.rules.isFixedOffset) {
                        deviceZone.rules.getOffset(java.time.Instant.EPOCH).totalSeconds / 60
                    } else {
                        null
                    }

                val checkpoint = readCheckpoint(checkpointFile)
                val totalStagedBytes = stagedSources.sumOf { it.file.length().coerceAtLeast(1L) }.coerceAtLeast(1L)
                var completedFilesBytes = 0L
                var lastProgressEmitAt = 0L

                suspend fun flushChunk() {
                    if (pendingChunk.isEmpty()) return
                    val batch = ArrayList(pendingChunk)
                    pendingChunk.clear()
                    val chunkNow = System.currentTimeMillis()

                    try {
                        var chunkTracksCreated = 0
                        var chunkTracksRepaired = 0
                        var chunkEventsInserted = 0
                        var chunkEventsSkipped = 0

                        transactionRunner.run {
                            val chunkEvents = ArrayList<ListeningEvent>(batch.size)
                            val chunkMetadata = ArrayList<EnrichedMetadata>()
                            val chunkNewTrackIds = HashSet<Long>()

                            for (entry in batch) {
                                val resolved =
                                    resolveAndPrepareEntry(
                                        entry = entry,
                                        trackIndex = trackIndex,
                                        artistCache = artistCache,
                                        chunkMetadata = chunkMetadata,
                                        existingTrackIds = existingTrackIds,
                                        nowMs = chunkNow,
                                    )
                                when (resolved.outcome) {
                                    ProcessResult.NewTrack -> {
                                        chunkTracksCreated++
                                        chunkNewTrackIds.add(resolved.trackId)
                                    }
                                    ProcessResult.Repaired -> chunkTracksRepaired++
                                    ProcessResult.Duplicate -> {
                                        chunkEventsSkipped++
                                        continue
                                    }
                                    ProcessResult.ExistingTrack -> Unit
                                }
                                chunkEvents.add(
                                    createListeningEvent(
                                        trackId = resolved.trackId,
                                        entry = entry,
                                        deviceZone = deviceZone,
                                        fixedTzOffsetMinutes = fixedTzOffsetMinutes,
                                    ),
                                )
                            }

                            if (chunkEvents.isNotEmpty()) {
                                val insertResult =
                                    listeningEventDao.insertAllBatchedWithDedup(
                                        events = chunkEvents,
                                        knownEmptyTrackIds = chunkNewTrackIds,
                                    )
                                chunkEventsInserted += insertResult.inserted
                                chunkEventsSkipped += insertResult.skipped
                            }

                            if (chunkMetadata.isNotEmpty()) {
                                chunkMetadata
                                    .chunked(METADATA_UPSERT_BATCH)
                                    .forEach { enrichedMetadataDao.upsertAllFromAutomaticEnrichment(it) }
                            }
                        }

                        tracksImported += chunkTracksCreated
                        tracksRepaired += chunkTracksRepaired
                        eventsCreated += chunkEventsInserted
                        duplicatesSkipped += chunkEventsSkipped
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Chunk transaction failed (${batch.size} entries), falling back per-entry", e)
                        for (entry in batch) {
                            try {
                                val singleMetadata = ArrayList<EnrichedMetadata>(1)
                                val resolved =
                                    resolveAndPrepareEntry(
                                        entry = entry,
                                        trackIndex = trackIndex,
                                        artistCache = artistCache,
                                        chunkMetadata = singleMetadata,
                                        existingTrackIds = existingTrackIds,
                                        nowMs = chunkNow,
                                    )
                                when (resolved.outcome) {
                                    ProcessResult.NewTrack -> tracksImported++
                                    ProcessResult.Repaired -> tracksRepaired++
                                    ProcessResult.Duplicate -> {
                                        duplicatesSkipped++
                                        continue
                                    }
                                    ProcessResult.ExistingTrack -> Unit
                                }
                                val event =
                                    createListeningEvent(
                                        trackId = resolved.trackId,
                                        entry = entry,
                                        deviceZone = deviceZone,
                                        fixedTzOffsetMinutes = fixedTzOffsetMinutes,
                                    )
                                // Route single-entry fallback through insertAllBatchedWithDedup so
                                // Layer 1 fingerprints and Layer 2 reconciliation are never bypassed.
                                val singleResult = listeningEventDao.insertAllBatchedWithDedup(listOf(event))
                                eventsCreated += singleResult.inserted
                                duplicatesSkipped += singleResult.skipped
                                if (singleMetadata.isNotEmpty()) {
                                    runCatching { enrichedMetadataDao.upsertAllFromAutomaticEnrichment(singleMetadata) }
                                }
                            } catch (e2: CancellationException) {
                                throw e2
                            } catch (e2: Exception) {
                                Log.e(TAG, "Failed to import: ${entry.trackName}", e2)
                                addError("Failed: ${entry.trackName}")
                            }
                        }
                    }
                }

                try {
                    for ((sourceIdx, source) in stagedSources.withIndex()) {
                        coroutineContext.ensureActive()
                        val fileLen = source.file.length().coerceAtLeast(1L)
                        if (checkpoint != null && sourceIdx < checkpoint.fileIndex) {
                            completedFilesBytes += fileLen
                            filesProcessed++
                            continue
                        }
                        val skipCount = if (checkpoint != null && sourceIdx == checkpoint.fileIndex) checkpoint.entriesProcessedInFile else 0

                        var entriesSeenInFile = 0
                        var fileHadValidMusic = false
                        var hitGlobalCap = false

                        val countingStream = CountingInputStream(BufferedInputStream(FileInputStream(source.file), 16 * 1024))
                        try {
                            countingStream.use { input ->
                                val streamStats =
                                    streamHistoryFile(
                                        inputStream = input,
                                        fileName = source.label,
                                        isHtmlHint = source.isHtml,
                                        onEntry = { entry ->
                                            if (entriesSeenInFile % CANCELLATION_CHECK_INTERVAL == 0) {
                                                coroutineContext.ensureActive()
                                            }
                                            if (entry.isPodcast) {
                                                podcastsSkippedTotal++
                                                return@streamHistoryFile true
                                            }
                                            entriesSeenInFile++
                                            fileHadValidMusic = true
                                            if (entriesSeenInFile <= skipCount) {
                                                return@streamHistoryFile true
                                            }
                                            totalEntriesAll++
                                            pendingChunk.add(entry)
                                            if (pendingChunk.size >= IMPORT_FLUSH_BATCH) {
                                                flushChunk()
                                                writeCheckpoint(checkpointFile, sourceIdx, entriesSeenInFile)
                                            }
                                            val now = System.currentTimeMillis()
                                            if (now - lastProgressEmitAt >= PROGRESS_EMIT_INTERVAL_MS) {
                                                lastProgressEmitAt = now
                                                val bytesDone = (completedFilesBytes + countingStream.bytesRead).coerceAtMost(totalStagedBytes)
                                                val progressFraction = 0.25f + (bytesDone.toFloat() / totalStagedBytes) * 0.72f
                                                _importState.value =
                                                    ImportState.Importing(
                                                        current = totalEntriesAll,
                                                        total = maxOf(totalEntriesAll, 1),
                                                        tracksImported = tracksImported,
                                                        eventsCreated = eventsCreated,
                                                        progressFraction = progressFraction.coerceIn(0f, 0.99f),
                                                    )
                                            }
                                            if (totalEntriesAll >= MAX_PARSED_ENTRIES_TOTAL) {
                                                hitGlobalCap = true
                                                false
                                            } else {
                                                true
                                            }
                                        },
                                    )
                                nonMusicSkippedTotal += streamStats.nonMusicSkipped
                                streamStats.errors.forEach { addError(it) }
                            }

                            flushChunk()
                            writeCheckpoint(checkpointFile, sourceIdx + 1, 0)
                            if (fileHadValidMusic || skipCount > 0) {
                                filesProcessed++
                            } else if (stagedSources.size == 1) {
                                addError(
                                    "No valid YouTube Music entries in: ${source.label}. " +
                                        "If this is search-history.json, select watch-history.json " +
                                        "or the whole ZIP instead.",
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: StackOverflowError) {
                            Log.e(TAG, "Stack overflow parsing ${source.label} (malformed nesting?)", e)
                            addError("${source.label} is malformed and could not be parsed.")
                        } catch (e: OutOfMemoryError) {
                            Log.e(TAG, "Out of memory importing ${source.label}", e)
                            addError(
                                "${source.label} could not be finished on this device " +
                                    "($tracksImported tracks imported so far). " +
                                    "Re-export from Takeout choosing JSON format.",
                            )
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to parse ${source.label}", e)
                            addError("Failed to parse ${source.label}: ${e.message}")
                        }

                        completedFilesBytes += fileLen
                        if (hitGlobalCap) {
                            addError("Stopped after $MAX_PARSED_ENTRIES_TOTAL entries across files; exceeds maximum history size.")
                            break
                        }
                    }

                    flushChunk()

                    if (suppressedErrorCount > 0) {
                        errors.add("...and $suppressedErrorCount more errors omitted.")
                    }

                    if (totalEntriesAll == 0 && tracksImported == 0 && eventsCreated == 0 && duplicatesSkipped == 0) {
                        val result =
                            ImportResult(
                                tracksImported = 0,
                                eventsCreated = 0,
                                duplicatesSkipped = 0,
                                podcastsSkipped = podcastsSkippedTotal,
                                nonMusicSkipped = nonMusicSkippedTotal,
                                filesProcessed = filesProcessed,
                                totalEntries = 0,
                                errors = errors.ifEmpty { listOf("No YouTube Music entries found in files") },
                            )
                        _importState.value = ImportState.Completed(result)
                        return@withLock result
                    }

                    if (eventsCreated > 0 || tracksRepaired > 0) {
                        statsRepository.invalidateCache()
                    }

                    val requeuedCount = requeueExistingTracksForEnrichment(existingTrackIds)

                    // Update SQLite query planner stats and trim WAL after large bulk imports.
                    if (eventsCreated >= 5_000 || tracksImported >= 1_000) {
                        runCatching {
                            databaseOptimization.checkpointWal()
                            databaseOptimization.analyzeDatabase()
                        }
                    }

                    val result =
                        ImportResult(
                            tracksImported = tracksImported,
                            eventsCreated = eventsCreated,
                            duplicatesSkipped = duplicatesSkipped,
                            podcastsSkipped = podcastsSkippedTotal,
                            nonMusicSkipped = nonMusicSkippedTotal,
                            filesProcessed = filesProcessed,
                            totalEntries = totalEntriesAll,
                            errors = errors,
                            tracksRepaired = tracksRepaired,
                        )

                    _importState.value = ImportState.Completed(result)
                    Log.i(
                        TAG,
                        "Import complete: $tracksImported tracks, $eventsCreated events, $duplicatesSkipped duplicates, " +
                            "$tracksRepaired repaired, $podcastsSkippedTotal podcasts skipped, $nonMusicSkippedTotal non-music skipped",
                    )

                    if (tracksImported > 0 || tracksRepaired > 0 || requeuedCount > 0) {
                        try {
                            EnrichmentWorker.schedulePostImportEnrichment(
                                context,
                                (tracksImported + tracksRepaired + requeuedCount).toLong(),
                            )
                            Log.i(
                                TAG,
                                "Scheduled post-import enrichment for $tracksImported new + $tracksRepaired repaired + $requeuedCount re-queued tracks",
                            )
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to schedule post-import enrichment", e)
                        }
                    }

                    result
                } finally {
                    // Always release bulk lookup structures immediately so the singleton retains zero heap.
                    trackIndex.clear()
                    artistCache.clear()
                    existingTrackIds.clear()
                }
            }

        private suspend fun stageHistorySourcesFromUri(
            context: Context,
            uri: Uri,
            fileName: String,
            outDir: File,
            nextId: () -> Int,
            onError: (String) -> Unit,
            onEmptySplitZip: (String) -> Unit,
        ): List<StagedHistorySource> {
            // Fast path: try seekable ZIP Central Directory scan over FileChannel first.
            // Scans 50,000+ entries in multi-GB Takeout ZIPs in milliseconds without inflating
            // gigabytes of unrelated files.
            val seekableResult =
                tryStageFromSeekableZip(
                    context = context,
                    uri = uri,
                    fileName = fileName,
                    outDir = outDir,
                    nextId = nextId,
                    onError = onError,
                    onEmptySplitZip = onEmptySplitZip,
                )
            if (seekableResult != null) {
                return seekableResult
            }

            // Fallback: sequential stream (bare JSON/HTML files, non-seekable SAF providers, or
            // unusual ZIPs that SeekableZipReader declined).
            val rawStream = context.contentResolver.openInputStream(uri)
            if (rawStream == null) {
                onError("Could not open: $fileName")
                return emptyList()
            }

            return rawStream.use { stream ->
                val buffered = BufferedInputStream(stream, 16 * 1024)
                buffered.mark(16 * 1024)
                val magic = ByteArray(4)
                val bytesRead = buffered.read(magic)
                buffered.reset()

                if (isGzipMagic(magic, bytesRead) ||
                    fileName.endsWith(".tgz", ignoreCase = true) ||
                    fileName.endsWith(".tar.gz", ignoreCase = true)
                ) {
                    onError(
                        "$fileName is a .tgz archive, which is not supported directly. " +
                            "Re-export from Google Takeout choosing .zip format, or extract watch-history.json first.",
                    )
                    return@use emptyList()
                }

                val isZip = isZipMagic(magic, bytesRead) || fileName.endsWith(".zip", ignoreCase = true)
                if (isZip) {
                    stageFromSequentialZip(buffered, fileName, outDir, nextId, onError, onEmptySplitZip)
                } else {
                    val head = readHead(buffered)
                    val headStr = decodeHead(head)
                    val isHtml =
                        headStr.trimStart().startsWith("<!DOCTYPE", ignoreCase = true) ||
                            headStr.trimStart().startsWith("<html", ignoreCase = true) ||
                            fileName.endsWith(".html", ignoreCase = true) ||
                            fileName.endsWith(".htm", ignoreCase = true)

                    // Zero-copy fast path for local file:// URIs (already on durable local disk).
                    val localFile =
                        if (uri.scheme == "file") {
                            uri.path?.let { File(it) }?.takeIf { it.isFile && it.canRead() }
                        } else {
                            null
                        }
                    if (localFile != null) {
                        if (localFile.length() > MAX_STAGED_HISTORY_BYTES) {
                            onError("$fileName exceeds the ${MAX_STAGED_HISTORY_BYTES / (1024 * 1024)} MB safety limit.")
                            emptyList()
                        } else {
                            listOf(StagedHistorySource(localFile, fileName, isHtml = isHtml))
                        }
                    } else {
                        val ext = if (isHtml) ".html" else ".json"
                        val outFile = File(outDir, "src_${nextId()}$ext")
                        val combined =
                            java.io.SequenceInputStream(
                                java.io.ByteArrayInputStream(head),
                                buffered,
                            )
                        val copied = copyStreamCapped(combined, outFile, MAX_STAGED_HISTORY_BYTES)
                        if (!copied) {
                            runCatching { outFile.delete() }
                            onError("$fileName exceeds the ${MAX_STAGED_HISTORY_BYTES / (1024 * 1024)} MB safety limit or free storage is too low.")
                            emptyList()
                        } else {
                            listOf(StagedHistorySource(outFile, fileName, isHtml = isHtml))
                        }
                    }
                }
            }
        }

        private suspend fun tryStageFromSeekableZip(
            context: Context,
            uri: Uri,
            fileName: String,
            outDir: File,
            nextId: () -> Int,
            onError: (String) -> Unit,
            onEmptySplitZip: (String) -> Unit,
        ): List<StagedHistorySource>? {
            val pfd =
                try {
                    context.contentResolver.openFileDescriptor(uri, "r")
                } catch (_: Exception) {
                    null
                } ?: return null

            return pfd.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                    val magicBuf = java.nio.ByteBuffer.allocate(4)
                    val read =
                        try {
                            channel.read(magicBuf, 0L)
                        } catch (_: Exception) {
                            return@use null
                        }
                    val magic = magicBuf.array()
                    if (!isZipMagic(magic, read)) {
                        return@use null
                    }

                    val reader = SeekableZipReader.open(channel) ?: return@use null
                    val nonDirEntries = reader.entries.filter { !it.isDirectory }
                    val staged = mutableListOf<StagedHistorySource>()
                    val sampledNames = nonDirEntries.take(MAX_SAMPLED_ENTRY_NAMES).map { safeEntryName(it.name) }

                    // Pass 1: filename-matched watch-history JSON/HTML entries.
                    val nameMatched =
                        nonDirEntries.filter { entry ->
                            val lower = entry.name.lowercase(Locale.ROOT)
                            (lower.endsWith(".json") || lower.endsWith(".html") || lower.endsWith(".htm")) &&
                                isWatchHistoryEntryName(entry.name) &&
                                !isBlockedNonHistoryEntryName(entry.name)
                        }

                    for (entry in nameMatched) {
                        coroutineContext.ensureActive()
                        val isHtml = !entry.name.lowercase(Locale.ROOT).endsWith(".json")
                        val safeName = safeEntryName(entry.name)
                        val label = "$fileName!/$safeName"
                        val outFile = File(outDir, "src_${nextId()}${if (isHtml) ".html" else ".json"}")
                        try {
                            val ok =
                                reader.openEntry(entry).use { entryIn ->
                                    copyStreamCapped(entryIn, outFile, MAX_STAGED_HISTORY_BYTES)
                                }
                            if (ok) {
                                staged.add(StagedHistorySource(outFile, label, isHtml = isHtml))
                            } else {
                                runCatching { outFile.delete() }
                                onError("$safeName exceeds the ${MAX_STAGED_HISTORY_BYTES / (1024 * 1024)} MB safety limit, skipped.")
                            }
                        } catch (e: Exception) {
                            runCatching { outFile.delete() }
                            Log.w(TAG, "Failed extracting $safeName from $fileName", e)
                            onError("Failed to extract $safeName from $fileName: ${e.message}")
                        }
                    }

                    // Pass 2: if no filename matched (uncommon locale), sniff candidate JSON/HTML
                    // entries by inflating only their first 64KB.
                    if (staged.isEmpty()) {
                        val candidates =
                            nonDirEntries.filter { entry ->
                                val lower = entry.name.lowercase(Locale.ROOT)
                                (lower.endsWith(".json") || lower.endsWith(".html") || lower.endsWith(".htm")) &&
                                    !isBlockedNonHistoryEntryName(entry.name)
                            }
                        for (entry in candidates) {
                            coroutineContext.ensureActive()
                            val lower = entry.name.lowercase(Locale.ROOT)
                            val safeName = safeEntryName(entry.name)
                            val label = "$fileName!/$safeName"
                            try {
                                reader.openEntry(entry).use { entryIn ->
                                    val head = readHead(entryIn)
                                    val headStr = decodeHead(head)
                                    val matchedJson = lower.endsWith(".json") && looksLikeWatchHistoryJson(headStr)
                                    val matchedHtml =
                                        (lower.endsWith(".html") || lower.endsWith(".htm")) &&
                                            looksLikeWatchHistoryHtml(headStr)
                                    if (matchedJson || matchedHtml) {
                                        val outFile = File(outDir, "src_${nextId()}${if (matchedHtml) ".html" else ".json"}")
                                        val combined =
                                            java.io.SequenceInputStream(
                                                java.io.ByteArrayInputStream(head),
                                                entryIn,
                                            )
                                        val ok = copyStreamCapped(combined, outFile, MAX_STAGED_HISTORY_BYTES)
                                        if (ok) {
                                            staged.add(StagedHistorySource(outFile, label, isHtml = matchedHtml))
                                            Log.i(TAG, "Detected watch-history by content sniffing in seekable ZIP: $safeName")
                                        } else {
                                            runCatching { outFile.delete() }
                                            onError("$safeName exceeds the ${MAX_STAGED_HISTORY_BYTES / (1024 * 1024)} MB safety limit, skipped.")
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Skipping unreadable entry $safeName while sniffing $fileName", e)
                            }
                        }
                    }

                    if (staged.isEmpty()) {
                        onEmptySplitZip(formatNoHistoryInZipMessage(fileName, nonDirEntries.size, sampledNames))
                    }
                    staged
                }
            }
        }

        private suspend fun stageFromSequentialZip(
            inputStream: InputStream,
            fileName: String,
            outDir: File,
            nextId: () -> Int,
            onError: (String) -> Unit,
            onEmptySplitZip: (String) -> Unit,
        ): List<StagedHistorySource> {
            val staged = mutableListOf<StagedHistorySource>()
            val sampledNames = mutableListOf<String>()
            var zipEntryTotal = 0
            var entryCount = 0

            try {
                ZipInputStream(inputStream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (entryCount % 50 == 0) coroutineContext.ensureActive()
                        entryCount++
                        if (entryCount > MAX_ZIP_ENTRIES) {
                            onError("ZIP $fileName has too many files, stopped after $MAX_ZIP_ENTRIES.")
                            break
                        }
                        if (!entry.isDirectory) {
                            val rawName = entry.name
                            zipEntryTotal++
                            if (sampledNames.size < MAX_SAMPLED_ENTRY_NAMES) {
                                sampledNames.add(safeEntryName(rawName))
                            }
                            val entryName = rawName.lowercase(Locale.ROOT)
                            val safeName = safeEntryName(rawName)
                            val entryLabel = "$fileName!/$safeName"

                            val isWatchHistory =
                                isWatchHistoryEntryName(rawName) &&
                                    !isBlockedNonHistoryEntryName(rawName)
                            val isJson = entryName.endsWith(".json")
                            val isHtml = entryName.endsWith(".html") || entryName.endsWith(".htm")

                            if (isWatchHistory && (isJson || isHtml)) {
                                val outFile = File(outDir, "src_${nextId()}${if (isHtml) ".html" else ".json"}")
                                val ok = copyStreamCapped(NonClosingInputStream(zis), outFile, MAX_STAGED_HISTORY_BYTES)
                                if (ok) {
                                    staged.add(StagedHistorySource(outFile, entryLabel, isHtml = isHtml))
                                } else {
                                    runCatching { outFile.delete() }
                                    onError("$safeName exceeds the ${MAX_STAGED_HISTORY_BYTES / (1024 * 1024)} MB safety limit, skipped.")
                                }
                            } else if ((isJson || isHtml) && !isBlockedNonHistoryEntryName(rawName)) {
                                val head = readHead(zis)
                                val headStr = decodeHead(head)
                                val matchedJson = isJson && looksLikeWatchHistoryJson(headStr)
                                val matchedHtml = isHtml && looksLikeWatchHistoryHtml(headStr)
                                if (matchedJson || matchedHtml) {
                                    val outFile = File(outDir, "src_${nextId()}${if (matchedHtml) ".html" else ".json"}")
                                    val combined =
                                        java.io.SequenceInputStream(
                                            java.io.ByteArrayInputStream(head),
                                            NonClosingInputStream(zis),
                                        )
                                    val ok = copyStreamCapped(combined, outFile, MAX_STAGED_HISTORY_BYTES)
                                    if (ok) {
                                        staged.add(StagedHistorySource(outFile, entryLabel, isHtml = matchedHtml))
                                    } else {
                                        runCatching { outFile.delete() }
                                        onError("$safeName exceeds the ${MAX_STAGED_HISTORY_BYTES / (1024 * 1024)} MB safety limit, skipped.")
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read ZIP $fileName", e)
                onError("Failed to read ZIP $fileName: ${e.message}")
                return staged
            }

            if (staged.isEmpty()) {
                onEmptySplitZip(formatNoHistoryInZipMessage(fileName, zipEntryTotal, sampledNames))
            }
            return staged
        }

        private fun formatNoHistoryInZipMessage(
            fileName: String,
            zipEntryTotal: Int,
            sampledNames: List<String>,
        ): String =
            if (zipEntryTotal == 0) {
                "ZIP $fileName appears to be empty or is another part of a split archive. " +
                    "Select the ZIP that contains the 'history' folder (watch-history.json), or select all ZIP parts at once."
            } else {
                val sampleNames = sampledNames.take(15).joinToString(", ")
                val ellipsis = if (zipEntryTotal > 15) "..." else ""
                "No watch-history file found in ZIP $fileName. Found $zipEntryTotal files: $sampleNames$ellipsis " +
                    "If your export was split into multiple ZIPs, select the one containing the 'history' folder — or select all of them at once."
            }

        private fun copyStreamCapped(
            input: InputStream,
            dest: File,
            maxBytes: Long,
        ): Boolean {
            val usableSpace = dest.parentFile?.usableSpace ?: Long.MAX_VALUE
            val effectiveCap =
                if (usableSpace > MIN_FREE_DISK_HEADROOM_BYTES) {
                    minOf(maxBytes, usableSpace - MIN_FREE_DISK_HEADROOM_BYTES)
                } else {
                    return false
                }
            val buf = ByteArray(64 * 1024)
            var total = 0L
            FileOutputStream(dest).use { out ->
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    total += n
                    if (total > effectiveCap) return false
                    out.write(buf, 0, n)
                }
            }
            return true
        }

        private fun readCheckpoint(file: File): ImportCheckpoint? {
            if (!file.isFile) return null
            return runCatching {
                val parts = file.readText(Charsets.UTF_8).trim().split(":")
                if (parts.size == 2) {
                    ImportCheckpoint(parts[0].toInt(), parts[1].toInt())
                } else {
                    null
                }
            }.getOrNull()
        }

        private fun writeCheckpoint(
            file: File,
            fileIndex: Int,
            entriesProcessedInFile: Int,
        ) {
            runCatching {
                file.writeText("$fileIndex:$entriesProcessedInFile", Charsets.UTF_8)
            }
        }

        /** Decodes only the first bytes of a (potentially huge) entry for cheap sniffing. */
        private fun decodeHead(
            bytes: ByteArray,
            maxBytes: Int = SNIFF_BYTES,
        ): String {
            val limit = minOf(bytes.size, maxBytes)
            return String(bytes, 0, limit, Charsets.UTF_8)
        }

        /**
         * Display-safe form of a zip entry name. Names are attacker-controlled
         * (up to 64KB, arbitrary bytes): truncate for retention and strip control
         * characters so they can't inject log lines or break UI/notifications.
         * Matching always uses the raw name; only display goes through this.
         */
        private fun safeEntryName(name: String): String = name.take(MAX_ENTRY_NAME_CHARS).replace(CONTROL_CHARS_REGEX, "_")

        /** Reads at most SNIFF_BYTES from [input] for content sniffing. */
        private fun readHead(input: InputStream): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var remaining = SNIFF_BYTES
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size, remaining))
                if (n <= 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
            return out.toByteArray()
        }

        /** Wrapper that ignores close() so Okio sources can't close the shared ZipInputStream. */
        private class NonClosingInputStream(
            delegate: InputStream,
        ) : FilterInputStream(delegate) {
            override fun close() { /* shared ZipInputStream stays open across entries */ }
        }

        private class CountingInputStream(
            delegate: InputStream,
        ) : FilterInputStream(delegate) {
            @Volatile
            var bytesRead: Long = 0L
                private set

            override fun read(): Int {
                val b = super.read()
                if (b != -1) bytesRead++
                return b
            }

            override fun read(
                b: ByteArray,
                off: Int,
                len: Int,
            ): Int {
                val n = super.read(b, off, len)
                if (n > 0) bytesRead += n
                return n
            }
        }

        internal data class ParseResult(
            val parsed: List<ParsedEntry> = emptyList(),
            val errors: List<String> = emptyList(),
            val htmlDetected: Boolean = false,
            val nonMusicSkipped: Int = 0,
        )

        private data class StreamStats(
            val errors: List<String> = emptyList(),
            val nonMusicSkipped: Int = 0,
        )

        private suspend fun streamHistoryFile(
            inputStream: InputStream,
            fileName: String,
            isHtmlHint: Boolean,
            onEntry: suspend (ParsedEntry) -> Boolean,
        ): StreamStats {
            val source = inputStream.source().buffer()
            stripBomFromSource(source)
            val firstChars = readFirstNonWhitespaceChars(source.peek(), 24)
            val isHtml =
                firstChars.startsWith("<!DOCTYPE", ignoreCase = true) ||
                    firstChars.startsWith("<html", ignoreCase = true) ||
                    (isHtmlHint && !firstChars.startsWith("["))

            return if (isHtml) {
                streamHtmlFromSource(source.inputStream(), fileName, onEntry)
            } else {
                streamJsonFromSource(source, fileName, onEntry)
            }
        }

        internal fun parseZipStream(
            inputStream: InputStream,
            fileName: String,
        ): ParseResult {
            val allEntries = mutableListOf<ParsedEntry>()
            val allErrors = mutableListOf<String>()
            var nonMusicSkipped = 0
            var jsonFilesFound = 0
            var htmlFilesFound = 0
            val allZipEntryNames = mutableListOf<String>()
            var zipEntryTotal = 0
            var entryCount = 0

            try {
                ZipInputStream(inputStream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        entryCount++
                        if (entryCount > MAX_ZIP_ENTRIES) {
                            allErrors.add("ZIP $fileName has too many files, stopped after $MAX_ZIP_ENTRIES.")
                            break
                        }
                        if (!entry.isDirectory) {
                            val rawName = entry.name
                            zipEntryTotal++
                            if (allZipEntryNames.size < MAX_SAMPLED_ENTRY_NAMES) {
                                allZipEntryNames.add(safeEntryName(rawName))
                            }
                            val entryName = rawName.lowercase(Locale.ROOT)
                            val safeName = safeEntryName(rawName)
                            val entryLabel = "$fileName!/$safeName"

                            val isWatchHistory =
                                isWatchHistoryEntryName(rawName) &&
                                    !isBlockedNonHistoryEntryName(rawName)
                            val isHistoryJson = isWatchHistory && entryName.endsWith(".json")
                            val isHistoryHtml =
                                isWatchHistory && (entryName.endsWith(".html") || entryName.endsWith(".htm"))

                            try {
                                if (isHistoryJson) {
                                    jsonFilesFound++
                                    val source = NonClosingInputStream(zis).source().buffer()
                                    val result = parseSourceSync(source, entryLabel, isHtmlHint = false)
                                    allEntries.addAll(result.parsed)
                                    allErrors.addAll(result.errors)
                                    nonMusicSkipped += result.nonMusicSkipped
                                } else if (isHistoryHtml) {
                                    htmlFilesFound++
                                    val result = parseHtmlStreamSync(NonClosingInputStream(zis), entryLabel)
                                    allEntries.addAll(result.parsed)
                                    allErrors.addAll(result.errors)
                                    nonMusicSkipped += result.nonMusicSkipped
                                    Log.i(TAG, "Parsed ${result.parsed.size} entries from HTML file $safeName in ZIP")
                                } else if ((entryName.endsWith(".json") || entryName.endsWith(".html") || entryName.endsWith(".htm")) &&
                                    !isBlockedNonHistoryEntryName(rawName)
                                ) {
                                    val head = readHead(zis)
                                    val headStr = decodeHead(head)
                                    if (entryName.endsWith(".json") && looksLikeWatchHistoryJson(headStr)) {
                                        jsonFilesFound++
                                        val combined =
                                            java.io.SequenceInputStream(
                                                java.io.ByteArrayInputStream(head),
                                                NonClosingInputStream(zis),
                                            )
                                        val result = parseSourceSync(combined.source().buffer(), entryLabel, isHtmlHint = false)
                                        allEntries.addAll(result.parsed)
                                        allErrors.addAll(result.errors)
                                        nonMusicSkipped += result.nonMusicSkipped
                                        Log.i(TAG, "Detected watch-history JSON by content sniffing: $safeName in ZIP $fileName")
                                    } else if ((entryName.endsWith(".html") || entryName.endsWith(".htm")) &&
                                        looksLikeWatchHistoryHtml(headStr)
                                    ) {
                                        htmlFilesFound++
                                        val combined =
                                            java.io.SequenceInputStream(
                                                java.io.ByteArrayInputStream(head),
                                                NonClosingInputStream(zis),
                                            )
                                        val result = parseHtmlStreamSync(combined, entryLabel)
                                        allEntries.addAll(result.parsed)
                                        allErrors.addAll(result.errors)
                                        nonMusicSkipped += result.nonMusicSkipped
                                        Log.i(
                                            TAG,
                                            "Detected watch-history HTML by content sniffing: $safeName in ZIP $fileName (parsed ${result.parsed.size} entries)",
                                        )
                                    }
                                }
                            } catch (e: StackOverflowError) {
                                // Crafted files with extreme JSON nesting recurse in Moshi's skipValue;
                                // contain like OOM so entries parsed earlier survive.
                                Log.e(TAG, "Stack overflow parsing $safeName in ZIP $fileName (malformed nesting?)", e)
                                allErrors.add("$safeName is malformed and could not be parsed.")
                                break
                            } catch (e: OutOfMemoryError) {
                                Log.e(TAG, "Out of memory parsing $safeName in ZIP $fileName", e)
                                allErrors.add("Ran out of memory on $safeName; entries parsed so far are kept.")
                                break
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (e: StackOverflowError) {
                Log.e(TAG, "Stack overflow reading ZIP $fileName", e)
                return ParseResult(
                    parsed = allEntries,
                    errors = allErrors + "$fileName is malformed and could not be parsed.",
                    nonMusicSkipped = nonMusicSkipped,
                )
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "Out of memory reading ZIP $fileName", e)
                return ParseResult(
                    parsed = allEntries,
                    errors = allErrors + "Not enough memory to finish $fileName; try a smaller export.",
                    nonMusicSkipped = nonMusicSkipped,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read ZIP $fileName", e)
                return ParseResult(errors = listOf("Failed to read ZIP $fileName: ${e.message}"))
            }

            if (jsonFilesFound == 0 && htmlFilesFound == 0) {
                Log.i(TAG, "ZIP $fileName contains $zipEntryTotal entries: ${allZipEntryNames.joinToString(", ")}")
                return ParseResult(errors = listOf(formatNoHistoryInZipMessage(fileName, zipEntryTotal, allZipEntryNames)))
            }

            Log.i(
                TAG,
                "Found $jsonFilesFound JSON and $htmlFilesFound HTML watch-history file(s) in ZIP $fileName, parsed ${allEntries.size} entries",
            )
            return ParseResult(parsed = allEntries, errors = allErrors, nonMusicSkipped = nonMusicSkipped)
        }

        internal fun parseSourceSync(
            source: BufferedSource,
            fileName: String,
            isHtmlHint: Boolean = false,
        ): ParseResult {
            stripBomFromSource(source)
            val firstChars = readFirstNonWhitespaceChars(source.peek(), 24)
            val isHtml =
                firstChars.startsWith("<!DOCTYPE", ignoreCase = true) ||
                    firstChars.startsWith("<html", ignoreCase = true) ||
                    (isHtmlHint && !firstChars.startsWith("["))

            if (isHtml) {
                return parseHtmlStreamSync(source.inputStream(), fileName)
            }

            val entries = mutableListOf<ParsedEntry>()
            val errors = mutableListOf<String>()
            var nonMusicSkipped = 0
            val maxAllowedTs = System.currentTimeMillis() + MAX_FUTURE_MS
            try {
                val reader = JsonReader.of(source)
                reader.isLenient = true
                if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
                    return ParseResult(errors = listOf("Failed to parse $fileName: expected a JSON array"))
                }
                reader.beginArray()
                while (reader.hasNext()) {
                    if (entries.size >= MAX_PARSED_ENTRIES_PER_FILE) {
                        errors.add("Stopped after $MAX_PARSED_ENTRIES_PER_FILE entries in $fileName; file exceeds maximum history size.")
                        break
                    }
                    if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    val entry = readWatchHistoryEntry(reader, maxAllowedTs)
                    if (entry == null) {
                        nonMusicSkipped++
                    } else {
                        entries.add(entry)
                    }
                }
                if (reader.peek() == JsonReader.Token.END_ARRAY) {
                    reader.endArray()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse JSON array in $fileName", e)
                errors.add("Failed to parse $fileName: ${e.message}")
            }
            return ParseResult(parsed = entries, errors = errors, nonMusicSkipped = nonMusicSkipped)
        }

        private suspend fun streamJsonFromSource(
            source: BufferedSource,
            fileName: String,
            onEntry: suspend (ParsedEntry) -> Boolean,
        ): StreamStats {
            val errors = mutableListOf<String>()
            var nonMusicSkipped = 0
            var emitted = 0
            val maxAllowedTs = System.currentTimeMillis() + MAX_FUTURE_MS
            try {
                val reader = JsonReader.of(source)
                reader.isLenient = true
                if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
                    return StreamStats(errors = listOf("Failed to parse $fileName: expected a JSON array"))
                }
                reader.beginArray()
                while (reader.hasNext()) {
                    if (emitted >= MAX_PARSED_ENTRIES_PER_FILE) {
                        errors.add("Stopped after $MAX_PARSED_ENTRIES_PER_FILE entries in $fileName; file exceeds maximum history size.")
                        break
                    }
                    if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    val entry = readWatchHistoryEntry(reader, maxAllowedTs)
                    if (entry == null) {
                        nonMusicSkipped++
                    } else {
                        emitted++
                        if (!onEntry(entry)) break
                    }
                }
                if (reader.peek() == JsonReader.Token.END_ARRAY) {
                    reader.endArray()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse JSON array in $fileName", e)
                errors.add("Failed to parse $fileName: ${e.message}")
            }
            return StreamStats(errors = errors, nonMusicSkipped = nonMusicSkipped)
        }

        private fun stripBomFromSource(source: BufferedSource) {
            if (source.request(3)) {
                val peek = source.peek()
                if (peek.readByte() == 0xEF.toByte() &&
                    peek.readByte() == 0xBB.toByte() &&
                    peek.readByte() == 0xBF.toByte()
                ) {
                    source.skip(3)
                }
            }
        }

        private fun readFirstNonWhitespaceChars(
            source: BufferedSource,
            count: Int,
        ): String {
            val sb = StringBuilder()
            while (!source.exhausted() && sb.length < count) {
                val b = source.readByte().toInt() and 0xFF
                val c = b.toChar()
                if (!c.isWhitespace()) {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        /**
         * Reads one watch-history JSON object without ever throwing mid-object on unexpected
         * JSON types (null arrays, numeric/boolean fields, etc.) so malformed entries can never
         * desync the JsonReader stream. Uses Moshi's byte-trie [JsonReader.selectName] and lazy
         * list allocation to minimize GC pressure on 500k+ entry exports.
         */
        private fun readWatchHistoryEntry(
            reader: JsonReader,
            maxAllowedTimestamp: Long,
        ): ParsedEntry? {
            var header: String? = null
            var title: String? = null
            var titleUrl: String? = null
            var time: String? = null
            var description: String? = null
            var hasYtmProduct = false
            var subtitles: MutableList<Pair<String?, String?>>? = null
            var details: MutableList<Pair<String?, String?>>? = null
            var hasContentDetails = false

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.selectName(JSON_ENTRY_KEYS)) {
                    0 -> header = reader.nextStringLenient()
                    1 -> title = reader.nextStringLenient()
                    2 -> titleUrl = reader.nextStringLenient()
                    3 -> time = reader.nextStringLenient()
                    4 -> description = reader.nextStringLenient()
                    5 -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val prod = reader.nextStringLenient()
                                if (!hasYtmProduct && prod != null && prod.contains("YouTube Music", ignoreCase = true)) {
                                    hasYtmProduct = true
                                }
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }

                    6 -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                    var subName: String? = null
                                    var subUrl: String? = null
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.selectName(JSON_PAIR_KEYS)) {
                                            0 -> subName = reader.nextStringLenient()
                                            1 -> subUrl = reader.nextStringLenient()
                                            else -> {
                                                reader.skipName()
                                                reader.skipValue()
                                            }
                                        }
                                    }
                                    reader.endObject()
                                    val list = subtitles ?: ArrayList<Pair<String?, String?>>(2).also { subtitles = it }
                                    list.add(subName to subUrl)
                                } else {
                                    reader.skipValue()
                                }
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }

                    7 -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                    var detailName: String? = null
                                    var detailUrl: String? = null
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.selectName(JSON_PAIR_KEYS)) {
                                            0 -> detailName = reader.nextStringLenient()
                                            1 -> detailUrl = reader.nextStringLenient()
                                            else -> {
                                                reader.skipName()
                                                reader.skipValue()
                                            }
                                        }
                                    }
                                    reader.endObject()
                                    val list = details ?: ArrayList<Pair<String?, String?>>(2).also { details = it }
                                    list.add(detailName to detailUrl)
                                } else {
                                    reader.skipValue()
                                }
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }

                    8 -> {
                        hasContentDetails = true
                        reader.skipValue()
                    }

                    else -> {
                        reader.skipName()
                        reader.skipValue()
                    }
                }
            }
            reader.endObject()

            if (hasContentDetails && header == null && title == null) return null

            val isYTM =
                hasYtmProduct ||
                    header?.contains("YouTube Music", ignoreCase = true) == true ||
                    titleUrl?.contains("music.youtube.com", ignoreCase = true) == true

            if (!isYTM) return null
            if (title.isNullOrBlank()) return null

            val titleTrimmed = title.trim()
            if (titleTrimmed.equals("Viewed Ads On YouTube Homepage", ignoreCase = true)) return null
            if (titleTrimmed.startsWith("Visited ", ignoreCase = true)) return null
            if (titleTrimmed.startsWith("Used Shorts creation", ignoreCase = true)) return null
            if (isNonWatchUrl(titleUrl)) return null

            val rawTitle = stripWatchedPrefix(titleTrimmed)
            if (rawTitle.isBlank()) return null
            if (rawTitle.lowercase(Locale.ROOT) in REMOVED_VIDEO_TITLES) return null

            if (rawTitle.startsWith("http://", ignoreCase = true) ||
                rawTitle.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }

            val videoId = extractVideoId(titleUrl)

            val timestamp = parseTimestamp(time)
            if (timestamp == 0L) return null
            if (timestamp < YOUTUBE_LAUNCH_EPOCH) return null
            if (timestamp > maxAllowedTimestamp) return null

            val subtitleList = subtitles ?: emptyList()
            val detailList = details ?: emptyList()

            // Role-aware extraction: newer Takeout layouts no longer guarantee that
            // subtitles[0] is the artist and subtitles[1] is the album — the first
            // subtitle can be the release link literally named "Release", with the
            // artist moved to another subtitle or into `details`.
            val (artistFromMetadata, albumFromMetadata) = extractArtistAndAlbum(subtitleList, detailList)
            val (cleanTitle, artistFromTitle) =
                if (artistFromMetadata != null) {
                    rawTitle to null
                } else {
                    parseTitleAndArtist(rawTitle)
                }
            val artist = (artistFromMetadata ?: artistFromTitle)?.let { sanitizeString(it) }

            if (artist.isNullOrBlank()) return null

            val finalTitle = sanitizeString(cleanTitle)
            if (finalTitle.isBlank()) return null

            if (isAdOrNonMusic(finalTitle, artist)) return null
            if (detailList.isNotEmpty() && isAdFromDetails(detailList)) return null

            val album = albumFromMetadata ?: extractAlbumFromDescription(description)
            val isPodcast = isPodcast(description, subtitleList)

            return ParsedEntry(
                trackName = finalTitle,
                artistName = artist,
                albumName = album?.let { sanitizeString(it) },
                youtubeVideoId = videoId,
                endTimeMillis = timestamp,
                isPodcast = isPodcast,
            )
        }

        private fun isNonWatchUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            return url.contains("/results?", ignoreCase = true) ||
                url.contains("youtube.com/post/", ignoreCase = true) ||
                url.contains("/channel/", ignoreCase = true) ||
                url.contains("/playlist?", ignoreCase = true) ||
                url.contains("/browse/", ignoreCase = true) ||
                url.contains("/feed/", ignoreCase = true) ||
                url.contains("youtube.com/@", ignoreCase = true)
        }

        internal fun stripWatchedPrefix(title: String): String {
            var cleaned =
                if (title.indexOf('\u00A0') >= 0 || title.indexOf('\u202F') >= 0) {
                    title.replace('\u00A0', ' ').replace('\u202F', ' ').trim()
                } else {
                    title.trim()
                }

            // Dutch/German framing patterns: "Je hebt ... bekeken", "Du hast ... angesehen"
            if (cleaned.startsWith("je hebt ", ignoreCase = true) && cleaned.endsWith(" bekeken", ignoreCase = true)) {
                cleaned = cleaned.substring(8, cleaned.length - 8).trim()
            } else if (cleaned.startsWith("du hast ", ignoreCase = true) && cleaned.endsWith(" angesehen", ignoreCase = true)) {
                cleaned = cleaned.substring(8, cleaned.length - 10).trim()
            } else {
                var strippedPrefix = false
                for (prefix in LOCALIZED_WATCHED_PREFIXES) {
                    if (cleaned.startsWith(prefix, ignoreCase = true)) {
                        val rest = cleaned.substring(prefix.length)
                        val isCjkPrefix = prefix.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
                        if (rest.isNotEmpty() &&
                            (
                                isCjkPrefix ||
                                    rest[0].isWhitespace() ||
                                    rest[0] == ':' ||
                                    rest[0] == '：' ||
                                    rest[0] == '"' ||
                                    rest[0] == '“' ||
                                    rest[0] == '«' ||
                                    rest[0] == '「' ||
                                    rest[0] == '『' ||
                                    rest[0] == '《'
                            )
                        ) {
                            cleaned = rest.trimStart().removePrefix(":").removePrefix("：").trim()
                            strippedPrefix = true
                            break
                        }
                    }
                }
                if (!strippedPrefix) {
                    for (suffix in LOCALIZED_WATCHED_SUFFIXES) {
                        if (cleaned.endsWith(suffix, ignoreCase = true) && cleaned.length > suffix.length) {
                            cleaned = cleaned.substring(0, cleaned.length - suffix.length).trim()
                            break
                        }
                    }
                }
            }

            // Localized exports often wrap the video title in quotes, e.g. Portuguese
            // `Assisti "Song Name"` or Japanese `「Song Name」を視聴しました`.
            if (cleaned.length >= 2) {
                val first = cleaned.first()
                val last = cleaned.last()
                if ((first == '"' && last == '"') ||
                    (first == '“' && last == '”') ||
                    (first == '«' && last == '»') ||
                    (first == '「' && last == '」') ||
                    (first == '『' && last == '』') ||
                    (first == '《' && last == '》')
                ) {
                    cleaned = cleaned.substring(1, cleaned.length - 1).trim()
                }
            }
            return cleaned
        }

        private fun parseTitleAndArtist(title: String): Pair<String, String?> {
            val parts = title.split(" - ")
            return when {
                parts.size >= 2 -> parts.first() to parts.drop(1).joinToString(" - ")
                else -> title to null
            }
        }

        internal fun cleanArtistName(name: String): String {
            val trimmed = name.trim()
            val withoutTrailingDot = if (trimmed.endsWith('.')) trimmed.substring(0, trimmed.length - 1) else trimmed
            for (suffix in LOCALIZED_TOPIC_SUFFIXES) {
                if (withoutTrailingDot.length > suffix.length && withoutTrailingDot.endsWith(suffix, ignoreCase = true)) {
                    return withoutTrailingDot.substring(0, withoutTrailingDot.length - suffix.length).trim()
                }
            }
            return trimmed
        }

        private fun hasTopicSuffix(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            val trimmed = name.trim()
            val check = if (trimmed.endsWith('.')) trimmed.substring(0, trimmed.length - 1) else trimmed
            for (suffix in LOCALIZED_TOPIC_SUFFIXES) {
                if (check.length > suffix.length && check.endsWith(suffix, ignoreCase = true)) return true
            }
            return false
        }

        /**
         * Role-aware extraction of artist and album from a watch-history entry.
         *
         * Classic Takeout layout (pre-2024):
         *   subtitles[0] = artist channel ("Artist - Topic" -> /channel/UC...)
         *   subtitles[1] = album (playlist / release link)
         *
         * Newer Takeout layouts changed the roles: the first subtitle can be the
         * release link literally named "Release" (a structural label, not an
         * artist), while the artist channel moved further down the subtitle list
         * or into the `details` array.
         *
         * Zero intermediate list allocations: walks subtitles/details by index.
         */
        private fun extractArtistAndAlbum(
            subtitles: List<Pair<String?, String?>>,
            details: List<Pair<String?, String?>>,
        ): Pair<String?, String?> {
            fun isArtistChannelEntry(
                name: String?,
                url: String?,
            ): Boolean = (url != null && isChannelUrl(url)) || hasTopicSuffix(name)

            fun usableArtistName(name: String?): String? {
                if (name.isNullOrBlank()) return null
                val cleaned = cleanArtistName(name)
                if (cleaned.isBlank()) return null
                if (ArtistParser.isPlaceholderArtistName(cleaned)) return null
                if (ArtistParser.isUnknownArtist(cleaned)) return null
                return cleaned
            }

            // Artist — strongest signal first:
            // 1. Subtitle pointing at an artist channel (classic subtitles[0]).
            // 2. Subtitle that is neither a release link nor an artist channel.
            // 3. `details` entry pointing at an artist channel (newer layout).
            // 4. Any other `details` entry with a usable name.
            var artist: String? = null
            var artistSubtitleIdx = -1

            for (i in subtitles.indices) {
                val (name, url) = subtitles[i]
                if (!name.isNullOrBlank() && isArtistChannelEntry(name, url)) {
                    val cleaned = usableArtistName(name)
                    if (cleaned != null) {
                        artist = cleaned
                        artistSubtitleIdx = i
                        break
                    }
                }
            }
            if (artist == null) {
                for (i in subtitles.indices) {
                    val (name, url) = subtitles[i]
                    if (!name.isNullOrBlank() &&
                        !(url != null && isAlbumUrl(url)) &&
                        !isArtistChannelEntry(name, url)
                    ) {
                        val cleaned = usableArtistName(name)
                        if (cleaned != null) {
                            artist = cleaned
                            artistSubtitleIdx = i
                            break
                        }
                    }
                }
            }
            if (artist == null && details.isNotEmpty()) {
                for (i in details.indices) {
                    val (name, url) = details[i]
                    if (!name.isNullOrBlank() && isArtistChannelEntry(name, url)) {
                        val cleaned = usableArtistName(name)
                        if (cleaned != null) {
                            artist = cleaned
                            break
                        }
                    }
                }
            }
            if (artist == null && details.isNotEmpty()) {
                for (i in details.indices) {
                    val (name, url) = details[i]
                    if (!name.isNullOrBlank() && !(url != null && isAlbumUrl(url))) {
                        val cleaned = usableArtistName(name)
                        if (cleaned != null) {
                            artist = cleaned
                            break
                        }
                    }
                }
            }

            // Album — from remaining subtitles (never artist entry, never another artist channel,
            // never a placeholder label).
            var album: String? = null
            if (subtitles.size > 1 || (subtitles.size == 1 && artistSubtitleIdx != 0)) {
                var fallbackAlbum: String? = null
                for (i in subtitles.indices) {
                    if (i == artistSubtitleIdx) continue
                    val (name, url) = subtitles[i]
                    if (name.isNullOrBlank()) continue
                    if (isArtistChannelEntry(name, url)) continue
                    if (usableArtistName(name) == null) continue
                    val trimmed = name.trim()
                    if (url != null && isAlbumUrl(url)) {
                        album = trimmed
                        break
                    }
                    if (fallbackAlbum == null) {
                        fallbackAlbum = trimmed
                    }
                }
                if (album == null) album = fallbackAlbum
            }

            return artist to album
        }

        /** Artist channel links look like /channel/UC..., /@handle, /c/..., /user/... */
        private fun isChannelUrl(url: String): Boolean =
            url.contains("/channel/", ignoreCase = true) ||
                url.contains("youtube.com/@", ignoreCase = true) ||
                url.contains("/c/", ignoreCase = true) ||
                url.contains("/user/", ignoreCase = true)

        /**
         * Release/album links are playlists or browse pages:
         * https://www.youtube.com/playlist?list=...,
         * https://music.youtube.com/browse/..., https://music.youtube.com/album/...
         */
        private fun isAlbumUrl(url: String): Boolean =
            url.contains("playlist", ignoreCase = true) ||
                url.contains("/browse/", ignoreCase = true) ||
                url.contains("/album/", ignoreCase = true)

        private fun extractAlbumFromDescription(description: String?): String? {
            if (description == null) return null
            val albumMatch = ALBUM_DESC_REGEX.find(description)
            if (albumMatch != null) {
                return albumMatch.groupValues[1].trim()
            }
            return null
        }

        private fun isAdOrNonMusic(
            title: String,
            artist: String,
        ): Boolean {
            val titleLower = title.lowercase(Locale.ROOT).trim()
            val artistLower = artist.lowercase(Locale.ROOT).trim()

            if (titleLower in NON_MUSIC_NAMES) return true
            if (artistLower in NON_MUSIC_NAMES) return true
            if (artistLower.contains("youtube music")) return true
            // Structural placeholder labels ("Release", "Song", "Playlist", ...) must
            // never be stored as an artist — if the entry resolves to one, skip it
            // rather than pool it under a bogus artist.
            if (ArtistParser.isPlaceholderArtistName(artist)) return true

            return false
        }

        internal fun isAdFromDetails(details: List<Pair<String?, String?>>): Boolean =
            details.any { (name, _) ->
                if (name.isNullOrBlank()) {
                    false
                } else {
                    name.contains("google ads", ignoreCase = true) || ADS_WORD_REGEX.containsMatchIn(name)
                }
            }

        private fun isPodcast(
            description: String?,
            subtitles: List<Pair<String?, String?>>,
        ): Boolean {
            if (description != null && description.contains("podcast", ignoreCase = true)) return true
            for (i in subtitles.indices) {
                val name = subtitles[i].first
                if (name != null && name.contains("podcast", ignoreCase = true)) return true
            }
            return false
        }

        internal fun extractVideoId(url: String?): String? {
            if (url.isNullOrBlank()) return null
            VIDEO_ID_PARAM_REGEX.find(url)?.let { return it.groupValues[1] }
            YOUTU_BE_ID_REGEX.find(url)?.let { return it.groupValues[1] }
            YOUTUBE_PATH_ID_REGEX.find(url)?.let { return it.groupValues[1] }
            return null
        }

        private sealed class ProcessResult {
            object NewTrack : ProcessResult()

            object ExistingTrack : ProcessResult()

            object Duplicate : ProcessResult()

            /** An existing track with a placeholder artist (e.g. "Release") was repaired. */
            object Repaired : ProcessResult()
        }

        private data class CachedTrack(
            val id: Long,
            val title: String,
            val artist: String,
            val album: String?,
            val youtubeId: String?,
        )

        /**
         * Memory-compact in-memory track index for bulk imports:
         * - Eliminates `byTitleArtist` HashMap and concatenated `"title|artist"` strings by
         *   checking exact + fuzzy artist matches against the single `byTitle` bucket.
         * - Stores a single [CachedTrack] directly in [byTitle] (~95% of titles are unique),
         *   only allocating a [MutableList] when multiple tracks share the exact same title.
         * - Skips alias key string concatenation whenever [aliases] is empty.
         * - Bounded to [MAX_INDEXED_TRACKS]; if the DB exceeds the cap, [isComplete] is false
         *   and misses fall back safely to [TrackResolver].
         */
        private class ImportTrackIndex(
            var isComplete: Boolean = true,
        ) {
            val byId = HashMap<Long, CachedTrack>(2048)
            val byYoutubeId = HashMap<String, CachedTrack>(2048)
            // Value is either a single CachedTrack or a MutableList<CachedTrack> on title collisions.
            val byTitle = HashMap<String, Any>(2048)
            val aliases = HashMap<String, Long>(64)

            fun aliasKey(
                title: String,
                artist: String,
            ): String = "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}"

            fun titleKey(title: String): String = title.trim().lowercase(Locale.ROOT)

            fun put(track: CachedTrack) {
                if (byId.size >= MAX_INDEXED_TRACKS && !byId.containsKey(track.id)) {
                    isComplete = false
                    return
                }
                val previous = byId.put(track.id, track)
                if (previous != null) {
                    removeFromSecondaryMaps(previous)
                }
                track.youtubeId?.takeIf { it.isNotBlank() }?.let { byYoutubeId[it] = track }
                addToTitleBucket(track)
            }

            @Suppress("UNCHECKED_CAST")
            private fun addToTitleBucket(track: CachedTrack) {
                val tk = titleKey(track.title)
                when (val existing = byTitle[tk]) {
                    null -> byTitle[tk] = track
                    is CachedTrack -> {
                        if (existing.id == track.id) {
                            byTitle[tk] = track
                        } else {
                            byTitle[tk] = arrayListOf(existing, track)
                        }
                    }
                    is MutableList<*> -> {
                        val list = existing as MutableList<CachedTrack>
                        val idx = list.indexOfFirst { it.id == track.id }
                        if (idx >= 0) list[idx] = track else list.add(track)
                    }
                }
            }

            fun evict(
                trackId: Long,
                mergedInto: CachedTrack? = null,
            ) {
                val old = byId.remove(trackId)
                if (old != null) {
                    removeFromSecondaryMaps(old)
                    if (mergedInto != null) {
                        aliases[aliasKey(old.title, old.artist)] = mergedInto.id
                        old.youtubeId?.takeIf { it.isNotBlank() }?.let { ytId ->
                            if (mergedInto.youtubeId == null || mergedInto.youtubeId == ytId) {
                                byYoutubeId[ytId] = mergedInto
                            }
                        }
                    }
                }
            }

            @Suppress("UNCHECKED_CAST")
            private fun removeFromSecondaryMaps(track: CachedTrack) {
                track.youtubeId?.takeIf { it.isNotBlank() }?.let { ytId ->
                    if (byYoutubeId[ytId]?.id == track.id) byYoutubeId.remove(ytId)
                }
                val tk = titleKey(track.title)
                when (val bucket = byTitle[tk]) {
                    is CachedTrack -> {
                        if (bucket.id == track.id) byTitle.remove(tk)
                    }
                    is MutableList<*> -> {
                        val list = bucket as MutableList<CachedTrack>
                        list.removeAll { it.id == track.id }
                        if (list.isEmpty()) {
                            byTitle.remove(tk)
                        } else if (list.size == 1) {
                            byTitle[tk] = list[0]
                        }
                    }
                }
            }

            @Suppress("UNCHECKED_CAST")
            fun find(entry: ParsedEntry): CachedTrack? {
                entry.youtubeVideoId?.takeIf { it.isNotBlank() }?.let { ytId ->
                    byYoutubeId[ytId]?.let { return it }
                }

                val tk = titleKey(entry.trackName)
                val bucket = byTitle[tk]
                val incomingArtist = entry.artistName.trim()

                // 1. Exact case-insensitive (title, artist) match — zero String allocation.
                if (bucket is CachedTrack) {
                    if (bucket.artist.trim().equals(incomingArtist, ignoreCase = true)) {
                        return bucket
                    }
                } else if (bucket is MutableList<*>) {
                    val list = bucket as List<CachedTrack>
                    for (i in list.indices) {
                        val c = list[i]
                        if (c.artist.trim().equals(incomingArtist, ignoreCase = true)) {
                            return c
                        }
                    }
                }

                // 2. Alias match (only constructs alias key when aliases actually exist).
                if (aliases.isNotEmpty()) {
                    aliases[aliasKey(entry.trackName, entry.artistName)]?.let { targetId ->
                        byId[targetId]?.let { return it }
                    }
                }

                // 3. Fuzzy artist match within the same title bucket (zero .lowercase() copies).
                if (incomingArtist.isNotEmpty()) {
                    if (bucket is CachedTrack) {
                        val cand = bucket.artist.trim()
                        if (cand.isNotEmpty() &&
                            (cand.contains(incomingArtist, ignoreCase = true) || incomingArtist.contains(cand, ignoreCase = true))
                        ) {
                            return bucket
                        }
                    } else if (bucket is MutableList<*>) {
                        val list = bucket as List<CachedTrack>
                        for (i in list.indices) {
                            val c = list[i]
                            val cand = c.artist.trim()
                            if (cand.isNotEmpty() &&
                                (cand.contains(incomingArtist, ignoreCase = true) || incomingArtist.contains(cand, ignoreCase = true))
                            ) {
                                return c
                            }
                        }
                    }
                }
                return null
            }

            fun clear() {
                byId.clear()
                byYoutubeId.clear()
                byTitle.clear()
                aliases.clear()
            }
        }

        private suspend fun buildImportTrackIndex(): ImportTrackIndex {
            val index = ImportTrackIndex(isComplete = true)
            try {
                // Keyset-paginated slim projection avoids ORDER BY title sort, unused artwork
                // columns, and Android's CursorWindow overflow on 50k+ track libraries.
                var afterId = 0L
                var loaded = 0
                while (loaded < MAX_INDEXED_TRACKS) {
                    val page = trackDao.getImportTrackRowsAfter(afterId, TRACK_INDEX_PAGE_SIZE)
                    if (page.isEmpty()) break
                    for (t in page) {
                        index.put(CachedTrack(t.id, t.title, t.artist, t.album, t.youtubeId))
                        loaded++
                        if (loaded >= MAX_INDEXED_TRACKS) {
                            index.isComplete = false
                            break
                        }
                    }
                    afterId = page.last().id
                    if (page.size < TRACK_INDEX_PAGE_SIZE) break
                }

                val aliases = trackAliasDao.getAllSync()
                for (a in aliases) {
                    if (index.byId.containsKey(a.targetTrackId)) {
                        index.aliases[index.aliasKey(a.originalTitle, a.originalArtist)] = a.targetTrackId
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to preload track index; falling back to incremental lookups", e)
                index.isComplete = false
            }
            return index
        }

        private data class ResolvedEntryOutcome(
            val trackId: Long,
            val outcome: ProcessResult,
        )

        private suspend fun resolveAndPrepareEntry(
            entry: ParsedEntry,
            trackIndex: ImportTrackIndex,
            artistCache: ArtistLinkingService.BulkArtistCache,
            chunkMetadata: MutableList<EnrichedMetadata>,
            existingTrackIds: MutableSet<Long>,
            nowMs: Long,
        ): ResolvedEntryOutcome {
            if (entry.endTimeMillis == 0L) return ResolvedEntryOutcome(0L, ProcessResult.Duplicate)

            val hit = trackIndex.find(entry)
            if (hit != null) {
                var resolvedTrackId = hit.id
                var repaired = false

                if (isRepairableImportArtifact(hit.artist, hit.youtubeId, entry)) {
                    val fullTrack = trackDao.getTrackById(hit.id)
                    if (fullTrack != null) {
                        val repairedTrackId = repairImportedArtistArtifact(fullTrack, entry)
                        if (repairedTrackId != null) {
                            resolvedTrackId = repairedTrackId
                            repaired = true
                            val refreshed = trackDao.getTrackById(repairedTrackId)
                            if (refreshed != null) {
                                val cachedRefreshed =
                                    CachedTrack(refreshed.id, refreshed.title, refreshed.artist, refreshed.album, refreshed.youtubeId)
                                if (repairedTrackId != hit.id) {
                                    trackIndex.evict(hit.id, mergedInto = cachedRefreshed)
                                }
                                trackIndex.put(cachedRefreshed)
                            }
                        }
                    }
                } else {
                    val needsYoutubeBackfill = hit.youtubeId.isNullOrBlank() && !entry.youtubeVideoId.isNullOrBlank()
                    val needsAlbumBackfill = hit.album.isNullOrBlank() && !entry.albumName.isNullOrBlank()
                    if (needsYoutubeBackfill || needsAlbumBackfill) {
                        val resolution =
                            trackResolver.resolve(
                                TrackResolver.Query(
                                    title = entry.trackName,
                                    artist = entry.artistName,
                                    album = entry.albumName,
                                    youtubeId = entry.youtubeVideoId,
                                ),
                            )
                        resolvedTrackId = resolution.trackId
                        val t = resolution.track
                        trackIndex.put(CachedTrack(t.id, t.title, t.artist, t.album, t.youtubeId))
                    }
                }

                if (existingTrackIds.size < MAX_EXISTING_TRACK_REQUEUE) {
                    existingTrackIds.add(resolvedTrackId)
                }
                return ResolvedEntryOutcome(
                    trackId = resolvedTrackId,
                    outcome = if (repaired) ProcessResult.Repaired else ProcessResult.ExistingTrack,
                )
            }

            // When the in-memory index holds the complete tracks table, a miss is guaranteed to be
            // a brand-new track — insert directly without running 2x full-table tracks scans.
            if (trackIndex.isComplete) {
                val candidate =
                    Track(
                        title = entry.trackName,
                        artist = entry.artistName,
                        album = entry.albumName,
                        duration = null,
                        albumArtUrl = null,
                        spotifyId = null,
                        youtubeId = entry.youtubeVideoId,
                        musicbrainzId = null,
                        primaryArtistId = null,
                        contentType = "MUSIC",
                    )
                val insertedId = trackDao.insert(candidate)
                if (insertedId > 0L) {
                    val insertedTrack = candidate.copy(id = insertedId)
                    val linkedTrack =
                        try {
                            artistLinkingService.linkArtistsForNewTrackBulk(insertedTrack, artistCache)
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to link artists for track $insertedId", e)
                            insertedTrack
                        }
                    trackIndex.put(
                        CachedTrack(
                            id = linkedTrack.id,
                            title = linkedTrack.title,
                            artist = linkedTrack.artist,
                            album = linkedTrack.album,
                            youtubeId = linkedTrack.youtubeId,
                        ),
                    )
                    chunkMetadata.add(buildEnrichedMetadata(linkedTrack.id, entry.artistName, entry.albumName, nowMs))
                    return ResolvedEntryOutcome(linkedTrack.id, ProcessResult.NewTrack)
                }
            }

            // Fallback when index hit capacity or concurrent live-tracking race hit UNIQUE(youtube_id).
            val fallback =
                trackResolver.resolve(
                    TrackResolver.Query(
                        title = entry.trackName,
                        artist = entry.artistName,
                        album = entry.albumName,
                        youtubeId = entry.youtubeVideoId,
                    ),
                )
            val t = fallback.track
            trackIndex.put(CachedTrack(t.id, t.title, t.artist, t.album, t.youtubeId))
            if (fallback.isNewTrack) {
                try {
                    artistLinkingService.linkArtistsForNewTrackBulk(t, artistCache)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to link artists for track ${t.id}", e)
                }
                chunkMetadata.add(buildEnrichedMetadata(t.id, entry.artistName, entry.albumName, nowMs))
                return ResolvedEntryOutcome(t.id, ProcessResult.NewTrack)
            }
            if (existingTrackIds.size < MAX_EXISTING_TRACK_REQUEUE) {
                existingTrackIds.add(t.id)
            }
            return ResolvedEntryOutcome(t.id, ProcessResult.ExistingTrack)
        }

        private fun isRepairableImportArtifact(
            existingArtist: String,
            existingYoutubeId: String?,
            entry: ParsedEntry,
        ): Boolean {
            if (!ArtistParser.isPlaceholderArtistName(existingArtist)) return false
            if (ArtistParser.isPlaceholderArtistName(entry.artistName)) return false
            if (entry.artistName.equals(existingArtist, ignoreCase = true)) return false
            if (existingYoutubeId != null && entry.youtubeVideoId != null &&
                existingYoutubeId != entry.youtubeVideoId
            ) {
                return false
            }
            return true
        }

        private suspend fun repairImportedArtistArtifact(
            existing: Track,
            entry: ParsedEntry,
        ): Long? {
            val goodArtist = entry.artistName

            val twin = trackDao.findByTitleAndArtist(entry.trackName, goodArtist)
            if (twin != null && twin.id != existing.id) {
                val merged =
                    try {
                        trackAliasRepository.mergeTracks(existing.id, twin.id)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to merge artifact track ${existing.id} into ${twin.id}", e)
                        false
                    }
                if (merged) {
                    requeueRepairedTrackForEnrichment(twin.id, entry)
                    Log.i(
                        TAG,
                        "Repaired import artifact: merged '${entry.trackName}' (placeholder artist " +
                            "'${existing.artist}') into '$goodArtist' (track ${twin.id})",
                    )
                    return twin.id
                }
            }

            return try {
                trackDao.updateArtistString(existing.id, goodArtist)
                var updated = existing.copy(artist = goodArtist)
                if (existing.album.isNullOrBlank() && !entry.albumName.isNullOrBlank()) {
                    trackDao.setTrackAlbum(existing.id, entry.albumName)
                    updated = updated.copy(album = entry.albumName)
                }
                artistLinkingService.linkArtistsForTrack(updated)
                requeueRepairedTrackForEnrichment(existing.id, entry)
                Log.i(
                    TAG,
                    "Repaired import artifact: '${entry.trackName}' artist " +
                        "'${existing.artist}' -> '$goodArtist' (track ${existing.id})",
                )
                existing.id
            } catch (e: Exception) {
                Log.w(TAG, "Failed to repair artifact track ${existing.id} ('${entry.trackName}')", e)
                null
            }
        }

        private suspend fun requeueRepairedTrackForEnrichment(
            trackId: Long,
            entry: ParsedEntry,
        ) {
            try {
                val current = enrichedMetadataDao.forTrackSync(trackId)
                val repaired =
                    (current ?: EnrichedMetadata(trackId = trackId)).copy(
                        artistName = entry.artistName,
                        albumTitle =
                            entry.albumName
                                ?: current?.albumTitle?.takeIf { !ArtistParser.isPlaceholderArtistName(it) },
                        enrichmentStatus = EnrichmentStatus.PENDING,
                        retryCount = 0,
                        lastEnrichmentAttempt = null,
                        cacheTimestamp = System.currentTimeMillis(),
                    )
                enrichedMetadataDao.upsertFromAutomaticEnrichment(repaired)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to re-queue repaired track $trackId for enrichment", e)
            }
        }

        /**
         * Google Takeout's `time` records when playback started (matching live tracking's
         * `startTimestamp`). Storing `timestamp = entry.endTimeMillis` aligns Takeout plays with
         * live-tracked plays so Layer 2 cross-source reconciliation deduplicates overlapping plays.
         * `endTimestamp` stays null when duration is estimated so downstream midnight/session logic
         * does not treat an assumed 3.5m length as measured, and Layer 1 checks legacy shifted
         * fingerprints so re-importing over older DB rows remains a no-op.
         */
        internal fun createListeningEvent(
            trackId: Long,
            entry: ParsedEntry,
            deviceZone: ZoneId = ZoneId.systemDefault(),
            fixedTzOffsetMinutes: Int? = null,
        ): ListeningEvent {
            val measuredMs = entry.msPlayed?.takeIf { it > 0 }
            val estimatedDuration = measuredMs ?: ESTIMATED_DURATION_MS
            val startTimestamp = entry.endTimeMillis
            val tzOffset = fixedTzOffsetMinutes ?: DeviceTimeZone.offsetMinutesAt(startTimestamp, deviceZone)

            return ListeningEvent(
                track_id = trackId,
                timestamp = startTimestamp,
                playDuration = estimatedDuration,
                completionPercentage = DEFAULT_COMPLETION_PERCENTAGE,
                source = IMPORT_SOURCE,
                wasSkipped = false,
                isReplay = false,
                estimatedDurationMs = estimatedDuration,
                pauseCount = 0,
                sessionId = null,
                endTimestamp = measuredMs?.let { startTimestamp + it },
                tzOffsetMinutes = tzOffset,
            )
        }

        private fun buildEnrichedMetadata(
            trackId: Long,
            artistName: String,
            albumTitle: String?,
            nowMs: Long,
        ): EnrichedMetadata =
            EnrichedMetadata(
                trackId = trackId,
                spotifyId = null,
                artistName = artistName,
                albumTitle = albumTitle,
                enrichmentStatus = EnrichmentStatus.PENDING,
                cacheTimestamp = nowMs,
                lastEnrichmentAttempt = null,
            )

        private suspend fun requeueExistingTracksForEnrichment(existingTrackIds: Set<Long>): Int {
            if (existingTrackIds.isEmpty()) return 0

            var requeued = 0
            val nowMs = System.currentTimeMillis()
            existingTrackIds.chunked(METADATA_UPSERT_BATCH).forEach { batch ->
                try {
                    requeued += enrichedMetadataDao.requeueTracksForEnrichment(batch)

                    val missingIds = enrichedMetadataDao.findTrackIdsWithoutEnrichedMetadata(batch)
                    if (missingIds.isNotEmpty()) {
                        enrichedMetadataDao.upsertAllFromAutomaticEnrichment(
                            missingIds.map { trackId -> buildEnrichedMetadata(trackId, "", null, nowMs) },
                        )
                        requeued += missingIds.size
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to re-queue batch of ${batch.size} tracks for enrichment", e)
                }
            }

            if (requeued > 0) {
                Log.i(TAG, "Re-queued $requeued existing tracks for enrichment")
            }
            return requeued
        }

        private fun parseTimestamp(value: String?): Long = parseYouTubeTimestamp(value)

        private class HtmlParseContext(
            val defaultZone: ZoneId = ZoneId.systemDefault(),
            val maxAllowedTimestamp: Long = System.currentTimeMillis() + MAX_FUTURE_MS,
            var lastFormatIndex: Int = 0,
        )

        internal fun parseHtmlStreamSync(
            inputStream: InputStream,
            fileName: String,
        ): ParseResult {
            val entries = mutableListOf<ParsedEntry>()
            val errors = mutableListOf<String>()
            var nonMusicSkipped = 0
            val ctx = HtmlParseContext()
            try {
                readHtmlChunks(inputStream) { chunk ->
                    if (entries.size >= MAX_PARSED_ENTRIES_PER_FILE) {
                        errors.add("Stopped after $MAX_PARSED_ENTRIES_PER_FILE entries in $fileName; file exceeds maximum history size.")
                        return@readHtmlChunks false
                    }
                    when (val outcome = parseHtmlChunk(chunk, ctx)) {
                        is HtmlChunkOutcome.Entry -> entries.add(outcome.entry)
                        HtmlChunkOutcome.NonMusic -> nonMusicSkipped++
                        HtmlChunkOutcome.Ignore -> Unit
                    }
                    true
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse HTML $fileName", e)
                errors.add("Failed to parse HTML $fileName: ${e.message}")
            }
            return ParseResult(parsed = entries, errors = errors, nonMusicSkipped = nonMusicSkipped)
        }

        private suspend fun streamHtmlFromSource(
            inputStream: InputStream,
            fileName: String,
            onEntry: suspend (ParsedEntry) -> Boolean,
        ): StreamStats {
            val errors = mutableListOf<String>()
            var nonMusicSkipped = 0
            var emitted = 0
            val ctx = HtmlParseContext()
            try {
                readHtmlChunksSuspend(inputStream) { chunk ->
                    if (emitted >= MAX_PARSED_ENTRIES_PER_FILE) {
                        errors.add("Stopped after $MAX_PARSED_ENTRIES_PER_FILE entries in $fileName; file exceeds maximum history size.")
                        return@readHtmlChunksSuspend false
                    }
                    when (val outcome = parseHtmlChunk(chunk, ctx)) {
                        is HtmlChunkOutcome.Entry -> {
                            emitted++
                            onEntry(outcome.entry)
                        }
                        HtmlChunkOutcome.NonMusic -> {
                            nonMusicSkipped++
                            true
                        }
                        HtmlChunkOutcome.Ignore -> true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse HTML $fileName", e)
                errors.add("Failed to parse HTML $fileName: ${e.message}")
            }
            return StreamStats(errors = errors, nonMusicSkipped = nonMusicSkipped)
        }

        // Cursor-based sliding StringBuilder avoids O(N) System.arraycopy on every HTML card;
        // buffer is only compacted once cursor passes 32KB.
        private fun readHtmlChunks(
            inputStream: InputStream,
            onChunk: (String) -> Boolean,
        ) {
            val marker = "<div class=\"outer-cell"
            val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024)
            val buffer = StringBuilder(64 * 1024)
            val cbuf = CharArray(32 * 1024)
            var cursor = 0
            var foundFirst = false

            while (true) {
                val n = reader.read(cbuf)
                if (n == -1) break
                buffer.append(cbuf, 0, n)

                if (!foundFirst) {
                    val idx = buffer.indexOf(marker, startIndex = cursor, ignoreCase = true)
                    if (idx >= 0) {
                        cursor = idx
                        foundFirst = true
                    } else if (buffer.length - cursor > marker.length) {
                        cursor = buffer.length - marker.length
                    }
                }

                if (foundFirst) {
                    while (true) {
                        val nextIdx = buffer.indexOf(marker, startIndex = cursor + marker.length, ignoreCase = true)
                        if (nextIdx < 0) break
                        val chunk = buffer.substring(cursor, nextIdx)
                        cursor = nextIdx
                        if (!onChunk(chunk)) return
                    }
                    if (buffer.length - cursor > MAX_HTML_CHUNK_CHARS) {
                        cursor = buffer.length - marker.length
                        foundFirst = false
                    }
                }

                if (cursor >= 32 * 1024) {
                    buffer.delete(0, cursor)
                    cursor = 0
                }
            }

            if (foundFirst && cursor < buffer.length) {
                onChunk(buffer.substring(cursor))
            }
        }

        private suspend fun readHtmlChunksSuspend(
            inputStream: InputStream,
            onChunk: suspend (String) -> Boolean,
        ) {
            val marker = "<div class=\"outer-cell"
            val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024)
            val buffer = StringBuilder(64 * 1024)
            val cbuf = CharArray(32 * 1024)
            var cursor = 0
            var foundFirst = false

            while (true) {
                val n = reader.read(cbuf)
                if (n == -1) break
                buffer.append(cbuf, 0, n)

                if (!foundFirst) {
                    val idx = buffer.indexOf(marker, startIndex = cursor, ignoreCase = true)
                    if (idx >= 0) {
                        cursor = idx
                        foundFirst = true
                    } else if (buffer.length - cursor > marker.length) {
                        cursor = buffer.length - marker.length
                    }
                }

                if (foundFirst) {
                    while (true) {
                        val nextIdx = buffer.indexOf(marker, startIndex = cursor + marker.length, ignoreCase = true)
                        if (nextIdx < 0) break
                        val chunk = buffer.substring(cursor, nextIdx)
                        cursor = nextIdx
                        if (!onChunk(chunk)) return
                    }
                    if (buffer.length - cursor > MAX_HTML_CHUNK_CHARS) {
                        cursor = buffer.length - marker.length
                        foundFirst = false
                    }
                }

                if (cursor >= 32 * 1024) {
                    buffer.delete(0, cursor)
                    cursor = 0
                }
            }

            if (foundFirst && cursor < buffer.length) {
                onChunk(buffer.substring(cursor))
            }
        }

        private sealed class HtmlChunkOutcome {
            data class Entry(
                val entry: ParsedEntry,
            ) : HtmlChunkOutcome()

            object NonMusic : HtmlChunkOutcome()

            object Ignore : HtmlChunkOutcome()
        }

        private fun parseHtmlChunk(
            chunk: String,
            ctx: HtmlParseContext,
        ): HtmlChunkOutcome {
            if (chunk.isBlank()) return HtmlChunkOutcome.Ignore

            val headerMatch = HTML_HEADER_CELL_REGEX.find(chunk)
            val captionMatch = HTML_CAPTION_CELL_REGEX.find(chunk)
            val headerText = headerMatch?.groupValues?.get(1)?.replace(HTML_TAG_REGEX, " ")?.trim()
            val captionText = captionMatch?.groupValues?.get(1)?.replace(HTML_TAG_REGEX, " ")?.trim()

            // Skip Google Ads cards in HTML exports.
            if (captionText?.contains("Google Ads", ignoreCase = true) == true) {
                return HtmlChunkOutcome.NonMusic
            }

            // Slice body region by offsets instead of running full-string replace() twice.
            val bodyStart = headerMatch?.range?.last?.plus(1) ?: 0
            val bodyEnd = captionMatch?.range?.first ?: chunk.length
            val bodySection =
                if (bodyStart in 0..bodyEnd && bodyEnd <= chunk.length) {
                    chunk.substring(bodyStart, bodyEnd)
                } else {
                    chunk
                }

            // Collect all (href, decodedText) links from the body cell.
            val anchors = ArrayList<Pair<String, String>>(3)
            val anchorMatcher = HTML_ANCHOR_PATTERN.matcher(bodySection)
            while (anchorMatcher.find()) {
                val href = unescapeHtmlEntities(anchorMatcher.group(1)?.trim().orEmpty())
                val rawLinkText = anchorMatcher.group(2)?.replace(HTML_TAG_REGEX, "")?.trim().orEmpty()
                val text = unescapeHtmlEntities(rawLinkText)
                if (href.isNotEmpty()) {
                    anchors.add(href to text)
                }
            }

            val videoLinkIndex =
                anchors.indexOfFirst { (href, _) ->
                    !isNonWatchUrl(href) && extractVideoId(href) != null
                }
            if (videoLinkIndex < 0) {
                return if (anchors.any { (href, _) -> href.contains("/results?", ignoreCase = true) }) {
                    HtmlChunkOutcome.NonMusic
                } else {
                    HtmlChunkOutcome.Ignore
                }
            }

            val (videoUrl, rawVideoTitle) = anchors[videoLinkIndex]
            val isYTM =
                when {
                    !headerText.isNullOrBlank() ->
                        headerText.contains("YouTube Music", ignoreCase = true) ||
                            captionText?.contains("YouTube Music", ignoreCase = true) == true ||
                            videoUrl.contains("music.youtube.com", ignoreCase = true)

                    else ->
                        bodySection.contains("YouTube Music", ignoreCase = true) ||
                            captionText?.contains("YouTube Music", ignoreCase = true) == true ||
                            videoUrl.contains("music.youtube.com", ignoreCase = true)
                }

            if (!isYTM) return HtmlChunkOutcome.NonMusic

            val videoId = extractVideoId(videoUrl)
            val title = stripWatchedPrefix(rawVideoTitle)
            if (title.isBlank()) return HtmlChunkOutcome.Ignore
            if (title.lowercase(Locale.ROOT) in REMOVED_VIDEO_TITLES) return HtmlChunkOutcome.NonMusic
            if (title.startsWith("http://", ignoreCase = true) ||
                title.startsWith("https://", ignoreCase = true)
            ) {
                return HtmlChunkOutcome.NonMusic
            }

            // Role-aware artist/album extraction on the remaining body links (mirrors JSON logic).
            val subtitlePairs =
                if (anchors.size <= 1) {
                    emptyList()
                } else {
                    ArrayList<Pair<String?, String?>>(anchors.size - 1).apply {
                        for (i in anchors.indices) {
                            if (i != videoLinkIndex) {
                                val (href, text) = anchors[i]
                                add(text to href)
                            }
                        }
                    }
                }
            val (artistFromLinks, albumFromLinks) = extractArtistAndAlbum(subtitlePairs, emptyList())

            val (cleanTitle, artistFromTitle) =
                if (artistFromLinks != null) {
                    title to null
                } else {
                    parseTitleAndArtist(title)
                }

            val finalTitle = sanitizeString(cleanTitle)
            val finalArtist = (artistFromLinks ?: artistFromTitle)?.let { sanitizeString(it) }
            if (finalTitle.isBlank() || finalArtist.isNullOrBlank()) return HtmlChunkOutcome.NonMusic
            if (isAdOrNonMusic(finalTitle, finalArtist)) return HtmlChunkOutcome.NonMusic

            val timestamp = parseHtmlTimestamp(bodySection, ctx.defaultZone, ctx)
            if (timestamp == 0L) return HtmlChunkOutcome.NonMusic
            if (timestamp < YOUTUBE_LAUNCH_EPOCH) return HtmlChunkOutcome.NonMusic
            if (timestamp > ctx.maxAllowedTimestamp) return HtmlChunkOutcome.NonMusic

            val watchTime = parseWatchTime(chunk)
            val isPodcast = bodySection.contains("podcast", ignoreCase = true)

            return HtmlChunkOutcome.Entry(
                ParsedEntry(
                    trackName = finalTitle,
                    artistName = finalArtist,
                    albumName = albumFromLinks?.let { sanitizeString(it) },
                    youtubeVideoId = videoId,
                    endTimeMillis = timestamp,
                    isPodcast = isPodcast,
                    msPlayed = watchTime,
                ),
            )
        }

        internal fun parseHtmlTimestamp(
            text: String,
            defaultZone: ZoneId = ZoneId.systemDefault(),
        ): Long = parseHtmlTimestamp(text, defaultZone, null)

        private fun parseHtmlTimestamp(
            text: String,
            defaultZone: ZoneId,
            ctx: HtmlParseContext?,
        ): Long {
            val cleanText = unescapeHtmlEntities(text.replace(HTML_TAG_REGEX, "\n")).trim()
            val lines = cleanText.split("\n")

            // Walk from bottom up so we prefer the timestamp line after the links, trying each
            // line with a 4-digit year rather than giving up if a trailing footer happens to have one.
            for (i in lines.lastIndex downTo 0) {
                val candidate = lines[i].trim()
                if (candidate.isEmpty() || !candidate.matches(HTML_YEAR_REGEX)) continue
                val parsed = parseSingleHtmlTimestampLine(candidate, defaultZone, ctx)
                if (parsed > 0L) return parsed
            }
            return 0L
        }

        private fun parseSingleHtmlTimestampLine(
            line: String,
            defaultZone: ZoneId,
            ctx: HtmlParseContext?,
        ): Long {
            var cleanedTs = line.trim().replace(WHITESPACE_AND_UNICODE_SPACE_REGEX, " ")
            var zone: ZoneId = defaultZone

            // 1. Explicit numeric offset or UTC/GMT (e.g. "GMT+03:30", "UTC-05:00", "GMT+5", "UTC").
            val offsetMatch = HTML_OFFSET_TZ_REGEX.find(cleanedTs)
            if (offsetMatch != null) {
                val offsetSpec = offsetMatch.groupValues[1]
                zone =
                    if (offsetSpec.isNotEmpty()) {
                        parseNumericZoneOffset(offsetSpec) ?: defaultZone
                    } else {
                        ZoneOffset.UTC
                    }
                cleanedTs = cleanedTs.substring(0, offsetMatch.range.first).trim()
            } else {
                // 2. Trailing timezone abbreviation (e.g. "IST", "PST", "EST", "CEST", "BRT").
                val abbrevMatch = HTML_ABBREV_TZ_REGEX.find(cleanedTs)
                if (abbrevMatch != null) {
                    val abbrev = abbrevMatch.groupValues[1]
                    if (abbrev != "AM" && abbrev != "PM") {
                        HTML_TZ_ABBREVIATIONS[abbrev]?.let { zone = it }
                        cleanedTs = cleanedTs.substring(0, abbrevMatch.range.first).trim()
                    }
                }
            }

            // Try the last matched formatter first: Google Takeout uses one consistent date format
            // across an entire HTML file, avoiding 99.99% of DateTimeParseException allocations.
            val preferredIdx = ctx?.lastFormatIndex ?: 0
            if (preferredIdx in HTML_TIMESTAMP_FORMATS.indices) {
                try {
                    val ldt = LocalDateTime.parse(cleanedTs, HTML_TIMESTAMP_FORMATS[preferredIdx])
                    return ldt.atZone(zone).toInstant().toEpochMilli()
                } catch (_: DateTimeParseException) {
                }
            }

            for (i in HTML_TIMESTAMP_FORMATS.indices) {
                if (i == preferredIdx) continue
                try {
                    val ldt = LocalDateTime.parse(cleanedTs, HTML_TIMESTAMP_FORMATS[i])
                    if (ctx != null) ctx.lastFormatIndex = i
                    return ldt.atZone(zone).toInstant().toEpochMilli()
                } catch (_: DateTimeParseException) {
                }
            }
            return 0L
        }

        private fun parseNumericZoneOffset(spec: String): ZoneOffset? {
            val normalized =
                if (spec.contains(':')) {
                    val sign = spec[0]
                    val rest = spec.substring(1)
                    val parts = rest.split(':')
                    if (parts.size == 2) {
                        "$sign${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}"
                    } else {
                        spec
                    }
                } else {
                    val sign = spec[0]
                    val digits = spec.substring(1)
                    when (digits.length) {
                        1, 2 -> "$sign${digits.padStart(2, '0')}:00"
                        4 -> "$sign${digits.substring(0, 2)}:${digits.substring(2, 4)}"
                        else -> spec
                    }
                }
            return runCatching { ZoneOffset.of(normalized) }.getOrNull()
        }

        private fun parseWatchTime(text: String): Long? {
            val match = WATCH_TIME_REGEX.find(text) ?: return null
            val minutes = match.groupValues[1].toIntOrNull() ?: 0
            val seconds = match.groupValues[2].toIntOrNull() ?: 0
            if (minutes == 0 && seconds == 0) return null
            return (minutes * 60L + seconds) * 1000L
        }

        private fun sanitizeString(value: String): String = value.trim().take(MAX_STRING_LENGTH)

        private fun getFileName(
            context: Context,
            uri: Uri,
        ): String? =
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) cursor.getString(nameIndex) else null
                    } else {
                        null
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to get file name", e)
                null
            }

        fun reportError(message: String) {
            _importState.value = ImportState.Error(message)
        }

        fun resetState() {
            _importState.value = ImportState.Idle
        }
    }

private fun JsonReader.nextStringLenient(): String? =
    when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Unit>()
            null
        }
        JsonReader.Token.STRING, JsonReader.Token.NUMBER -> nextString()
        JsonReader.Token.BOOLEAN -> nextBoolean().toString()
        else -> {
            skipValue()
            null
        }
    }
