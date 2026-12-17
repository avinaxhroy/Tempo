package me.avinas.tempo.service

import android.graphics.Bitmap
import android.media.MediaMetadata

/**
 * Data class holding all metadata extracted from local MediaSession.
 * 
 * This serves as the ultimate fallback when:
 * 1. MusicBrainz doesn't have the track
 * 2. User hasn't connected Spotify
 * 
 * Music players like YouTube Music, Spotify, Apple Music, local players
 * all provide this metadata through MediaSession API.
 */
data class LocalMediaMetadata(
    // Required fields
    val title: String,
    val artist: String,
    
    // Album info
    val album: String? = null,
    val albumArtist: String? = null,
    
    // Track info
    val durationMs: Long? = null,
    val trackNumber: Long? = null,
    val discNumber: Long? = null,
    val numTracks: Long? = null,
    
    // Date/Year
    val year: Long? = null,
    val releaseDate: String? = null,
    
    // Credits
    val composer: String? = null,
    val writer: String? = null,
    val author: String? = null,
    
    // Genre
    val genre: String? = null,
    
    // Album art (bitmap or URI)
    val albumArtBitmap: Bitmap? = null,
    val albumArtUri: String? = null,
    val artUri: String? = null,
    
    // Display metadata (may differ from actual metadata)
    val displayTitle: String? = null,
    val displaySubtitle: String? = null,
    val displayDescription: String? = null,
    
    // IDs
    val mediaId: String? = null,
    val mediaUri: String? = null,
    
    // Compilation flag
    val isCompilation: Boolean = false,
    
    // Source package
    val sourcePackage: String? = null
) {
    /**
     * Check if this metadata has meaningful content beyond just title/artist.
     */
    fun hasRichMetadata(): Boolean {
        return album != null || 
               durationMs != null ||
               year != null ||
               genre != null ||
               albumArtBitmap != null ||
               albumArtUri != null
    }
    
    /**
     * Check if this appears to be an advertisement rather than music.
     * 
     * Common patterns:
     * - Very short duration (< 10 seconds or > 90 seconds for typical ads)
     * - Title contains "ad", "advertisement", "sponsored"
     * - Artist is the app/brand name
     * - No album art (ads often don't have cover art)
     * - Title matches common ad patterns
     */
    fun isLikelyAdvertisement(): Boolean =
        MediaAdDetector.isLikelyAdvertisement(
            title = title,
            artist = artist,
            album = album,
            packageName = sourcePackage,
            durationMs = durationMs,
            hasAlbumArt = (albumArtBitmap != null || albumArtUri != null || artUri != null),
        )
    
    /**
     * Get the best available album art source.
     */
    fun getBestAlbumArtSource(): String? {
        return albumArtUri ?: artUri
    }
    
    /**
     * Get release year as Int if available.
     */
    fun getReleaseYear(): Int? {
        return year?.toInt() ?: releaseDate?.take(4)?.toIntOrNull()
    }
    
    /**
     * Detect if this content is likely a podcast based on metadata.
     * Uses CONSERVATIVE heuristics to avoid false positives.
     */
    fun isPodcast(): Boolean {
        val lowerGenre = genre?.lowercase()?.trim() ?: ""
        val lowerTitle = title.lowercase()
        
        // STRICT genre check - exact matches only
        if (lowerGenre == "podcast" || 
            lowerGenre == "podcasts" ||
            lowerGenre == "talk" ||
            lowerGenre == "speech" ||
            lowerGenre == "news" ||
            lowerGenre == "news & politics" ||
            lowerGenre == "talk radio") {
            return true
        }
        
        // Genre contains podcast/news but not music-related
        if ((lowerGenre.contains("podcast") || lowerGenre.contains("news")) && 
            !lowerGenre.contains("music") &&
            !lowerGenre.contains("rock") &&
            !lowerGenre.contains("pop")) {
            return true
        }
        
        // CONSERVATIVE title patterns - require "Episode" or "Ep." prefix/suffix
        // Avoid matching song titles that happen to contain "ep" or numbers
        if (lowerTitle.matches(PODCAST_EPISODE_PREFIX_PATTERN) ||
            lowerTitle.matches(PODCAST_EPISODE_SEPARATOR_PATTERN) ||
            lowerTitle.matches(PODCAST_EP_PREFIX_PATTERN) ||
            lowerTitle.matches(PODCAST_EP_SEPARATOR_PATTERN)) {
            return true
        }
        
        // VERY long duration + no album + no genre = likely podcast
        // 30+ minutes to avoid flagging long progressive/classical music
        if (durationMs != null && durationMs > 30 * 60 * 1000L && 
            album == null && 
            (genre == null || genre.isBlank())) {
            return true
        }
        
        return false
    }
    
    /**
     * Detect if this content is likely an audiobook.
     * Uses CONSERVATIVE heuristics to avoid false positives.
     */
    fun isAudiobook(): Boolean {
        val lowerGenre = genre?.lowercase()?.trim() ?: ""
        val lowerTitle = title.lowercase()
        
        // STRICT genre check
        if (lowerGenre == "audiobook" ||
            lowerGenre == "audiobooks" ||
            lowerGenre == "spoken word" ||
            lowerGenre == "book") {
            return true
        }
        
        // Genre contains audiobook but not music-related
        if (lowerGenre.contains("audiobook") && !lowerGenre.contains("music")) {
            return true
        }
        
        // CONSERVATIVE chapter patterns - require specific format
        // "Chapter 1", "Chapter 1: Title", etc.
        if (lowerTitle.matches(AUDIOBOOK_CHAPTER_PREFIX_PATTERN) ||
            lowerTitle.matches(AUDIOBOOK_CHAPTER_SEPARATOR_PATTERN) ||
            lowerTitle.matches(AUDIOBOOK_PART_PREFIX_PATTERN)) {
            return true
        }
        
        // Very long duration + chapter pattern + no genre
        // This is very specific to avoid false positives
        if (durationMs != null && durationMs > 40 * 60 * 1000L &&
            lowerTitle.matches(AUDIOBOOK_CHAPTER_PART_PATTERN) &&
            (genre == null || genre.isBlank())) {
            return true
        }
        
        return false
    }
    
    /**
     * Get content type for UI display and filtering.
     */
    fun getContentType(): ContentType {
        return when {
            isPodcast() -> ContentType.PODCAST
            isAudiobook() -> ContentType.AUDIOBOOK
            else -> ContentType.MUSIC
        }
    }
    
    companion object {
        // Patterns for extracting artist from title
        private val TITLE_ARTIST_PATTERNS = listOf(
            Regex("""^(.+?)\s*[-–—]\s*(.+)$"""),           // "Title - Artist"
            Regex("""^(.+?)\s*\|\s*(.+)$"""),              // "Title | Artist"
            Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE),  // "Title by Artist"
        )
        
        // Podcast detection patterns - pre-compiled for performance
        private val PODCAST_EPISODE_PREFIX_PATTERN = Regex("^episode\\s+\\d+.*")
        private val PODCAST_EPISODE_SEPARATOR_PATTERN = Regex(".*[:\\-]\\s*episode\\s+\\d+.*")
        private val PODCAST_EP_PREFIX_PATTERN = Regex("^ep\\.?\\s*\\d+.*")
        private val PODCAST_EP_SEPARATOR_PATTERN = Regex(".*[:\\-]\\s*ep\\.?\\s*\\d+.*")
        
        // Audiobook detection patterns - pre-compiled for performance
        private val AUDIOBOOK_CHAPTER_PREFIX_PATTERN = Regex("^chapter\\s+\\d+.*")
        private val AUDIOBOOK_CHAPTER_SEPARATOR_PATTERN = Regex(".*[:\\-]\\s*chapter\\s+\\d+.*")
        private val AUDIOBOOK_PART_PREFIX_PATTERN = Regex("^part\\s+\\d+\\s*:.*")
        private val AUDIOBOOK_CHAPTER_PART_PATTERN = Regex("^(chapter|part)\\s+\\d+.*")
        
        // Placeholder artist detection pattern - pre-compiled for performance
        private val NUMERIC_ONLY_PATTERN = Regex("^\\d+$")
        
        private val PLACEHOLDER_ARTISTS = setOf(
            "unknown", "unknown artist", "<unknown>", "various artists",
            "various", "n/a", "na", "none", "null", "", " ",
            "artist", "track", "music", "audio", "media"
        )
        
        private fun isPlaceholderArtist(artist: String): Boolean {
            val lower = artist.lowercase().trim()
            return lower in PLACEHOLDER_ARTISTS || 
                   lower.startsWith("track ") || 
                   lower.matches(NUMERIC_ONLY_PATTERN)
        }
        
        private fun extractArtistFromTitle(title: String): String? {
            for (pattern in TITLE_ARTIST_PATTERNS) {
                val match = pattern.find(title)
                if (match != null) {
                    val potentialArtist = match.groupValues[2].trim()
                    if (potentialArtist.length in 1..50 && 
                        !potentialArtist.all { it.isDigit() } &&
                        !isPlaceholderArtist(potentialArtist)) {
                        return potentialArtist
                    }
                }
            }
            return null
        }
        
        /**
         * Downsample a bitmap so cached metadata stays small. Matches the 512px cap
         * used when saving art to storage, so persisted output is unchanged.
         */
        private fun downsample(bitmap: Bitmap?, maxDimension: Int = 512): Bitmap? {
            if (bitmap == null) return null
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            if (w <= maxDimension && h <= maxDimension) return bitmap
            val ratio = (maxDimension / maxOf(w, h)).coerceAtMost(1f)
            return try {
                Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt(), (h * ratio).toInt(), true)
            } catch (e: Exception) {
                bitmap
            }
        }

        /**
         * Extract all available metadata from Android MediaMetadata.
         */
        /** @param includeArt false skips reading and scaling the artwork bitmap when it is already saved. */
        fun fromMediaMetadata(
            metadata: MediaMetadata,
            sourcePackage: String? = null,
            includeArt: Boolean = true,
        ): LocalMediaMetadata? {
            val rawTitle = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotBlank() }
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.trim()?.takeIf { it.isNotBlank() }
                ?: return null

            val titleSplit = TrackTitleArtistMatcher.splitTitleAndArtist(rawTitle, ::isPlaceholderArtist)

            val metadataArtist = sequenceOf(
                metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
                metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                metadata.getString(MediaMetadata.METADATA_KEY_AUTHOR),
                metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                metadata.getString(MediaMetadata.METADATA_KEY_WRITER),
                metadata.getString(MediaMetadata.METADATA_KEY_COMPOSER)
            )
                .filterNotNull()
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() && !isPlaceholderArtist(it) }

            val artist = metadataArtist ?: titleSplit?.second ?: "Unknown Artist"
            val title = if (metadataArtist == null && titleSplit != null) titleSplit.first else rawTitle
            
            return LocalMediaMetadata(
                title = title,
                artist = artist.trim(),
                
                // Album info
                album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() },
                albumArtist = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() },
                
                // Track info
                durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 },
                trackNumber = metadata.getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER).takeIf { it > 0 },
                discNumber = metadata.getLong(MediaMetadata.METADATA_KEY_DISC_NUMBER).takeIf { it > 0 },
                numTracks = metadata.getLong(MediaMetadata.METADATA_KEY_NUM_TRACKS).takeIf { it > 0 },
                
                // Date/Year
                year = metadata.getLong(MediaMetadata.METADATA_KEY_YEAR).takeIf { it > 0 },
                releaseDate = metadata.getString(MediaMetadata.METADATA_KEY_DATE)?.takeIf { it.isNotBlank() },
                
                // Credits
                composer = metadata.getString(MediaMetadata.METADATA_KEY_COMPOSER)?.takeIf { it.isNotBlank() },
                writer = metadata.getString(MediaMetadata.METADATA_KEY_WRITER)?.takeIf { it.isNotBlank() },
                author = metadata.getString(MediaMetadata.METADATA_KEY_AUTHOR)?.takeIf { it.isNotBlank() },
                
                // Genre
                genre = metadata.getString(MediaMetadata.METADATA_KEY_GENRE)?.takeIf { it.isNotBlank() },
                
                // Album art (downsampled: every consumer saves at <=512px anyway, and
                // these instances end up cached in-memory by the tracking service —
                // full-size bitmaps there would add up to megabytes over a listening session)
                albumArtBitmap = if (!includeArt) null else downsample(
                    metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                ),
                albumArtUri = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)?.takeIf { it.isNotBlank() },
                artUri = metadata.getString(MediaMetadata.METADATA_KEY_ART_URI)?.takeIf { it.isNotBlank() },
                
                // Display metadata
                displayTitle = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() },
                displaySubtitle = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf { it.isNotBlank() },
                displayDescription = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)?.takeIf { it.isNotBlank() },
                
                // IDs
                mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.takeIf { it.isNotBlank() },
                mediaUri = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)?.takeIf { it.isNotBlank() },
                
                // Compilation
                isCompilation = metadata.getString(MediaMetadata.METADATA_KEY_COMPILATION) == "1",
                
                // Source
                sourcePackage = sourcePackage
            )
        }
    }
}

/**
 * Content type classification for filtering.
 */
enum class ContentType {
    MUSIC,
    PODCAST,
    AUDIOBOOK;
    
    override fun toString(): String = name
}
