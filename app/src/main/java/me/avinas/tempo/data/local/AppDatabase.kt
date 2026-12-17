package me.avinas.tempo.data.local

import android.util.Log
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import me.avinas.tempo.data.local.dao.*
import me.avinas.tempo.data.local.dao.DesktopPairingDao
import me.avinas.tempo.data.local.entities.*
import me.avinas.tempo.data.local.entities.DesktopPairingSession

@Database(
    entities = [
        Track::class,
        ListeningEvent::class,
        Artist::class,
        Album::class,
        EnrichedMetadata::class,
        UserPreferences::class,
        TrackArtist::class, // Track-Artist junction table
        TrackAlias::class, // Smart metadata aliases for tracks
        ManualContentMark::class, // Content filtering marks
        ArtistAlias::class, // Artist merge aliases
        AppPreference::class, // User-controlled app tracking preferences
        LastFmImportMetadata::class, // Last.fm import session tracking
        ListenBrainzImportMetadata::class, // ListenBrainz import session tracking
        ScrobbleArchive::class, // Compressed archive for long-tail scrobbles
        UserLevel::class, // Gamification: user level & XP
        Badge::class, // Gamification: achievement badges
        UserKnownArtist::class, // User-defined known artist names (anti-split)
        DailyChallenge::class, // Gamification: daily challenges
        DesktopPairingSession::class, // Desktop Satellite pairing sessions
        DetectedApp::class, // Default-deny inbox: media apps rejected as unrecognized
        TrackSegmentReplay::class, // Per-track 5s bucket replay counts
    ],
    version = 61,
    exportSchema = true, // Schema exported to app/schemas/ — commit these files so migration gaps are caught at build time
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    abstract fun listeningEventDao(): ListeningEventDao

    abstract fun artistDao(): ArtistDao

    abstract fun albumDao(): AlbumDao

    abstract fun enrichedMetadataDao(): EnrichedMetadataDao

    abstract fun userPreferencesDao(): UserPreferencesDao

    abstract fun statsDao(): StatsDao

    abstract fun trackArtistDao(): TrackArtistDao

    abstract fun trackAliasDao(): TrackAliasDao

    abstract fun manualContentMarkDao(): ManualContentMarkDao // Content filtering DAO

    abstract fun artistAliasDao(): ArtistAliasDao // Artist merge DAO

    abstract fun appPreferenceDao(): AppPreferenceDao // User app preferences DAO

    abstract fun lastFmImportMetadataDao(): LastFmImportMetadataDao // Last.fm import tracking

    abstract fun listenBrainzImportMetadataDao(): ListenBrainzImportMetadataDao // ListenBrainz import tracking

    abstract fun scrobbleArchiveDao(): ScrobbleArchiveDao // Scrobble archive DAO

    abstract fun gamificationDao(): GamificationDao // Gamification: levels & badges

    abstract fun userKnownArtistDao(): UserKnownArtistDao // User-defined known artists

    abstract fun desktopPairingDao(): DesktopPairingDao // Desktop Satellite pairing sessions

    abstract fun detectedAppDao(): DetectedAppDao // Default-deny inbox for rejected apps

    abstract fun trackSegmentReplayDao(): TrackSegmentReplayDao // Replayed song-segment buckets

    companion object {
        private const val TAG = "AppDatabase"

        /** Current Room schema version — keep in sync with the @Database(version = ...) annotation. */
        const val VERSION = 61

        /**
         * Migration from version 6 to 7: Add enhanced tracking columns to listening_events.
         */
        val MIGRATION_6_7 =
            object : DriverCompatMigration(6, 7) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN was_skipped INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN is_replay INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN estimated_duration_ms INTEGER DEFAULT NULL")
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN pause_count INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN session_id TEXT DEFAULT NULL")
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN end_timestamp INTEGER DEFAULT NULL")

                    db.execSQL("CREATE INDEX IF NOT EXISTS index_listening_events_session_id ON listening_events(session_id)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_listening_events_was_skipped ON listening_events(was_skipped)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_listening_events_is_replay ON listening_events(is_replay)")
                }
            }

        /**
         * Migration from version 7 to 8: Add proper relational schema.
         *
         * 1. Add normalized_name, country, artist_type columns to artists table
         * 2. Add primary_artist_id foreign key to tracks table
         * 3. Create track_artists junction table for many-to-many relationship
         * 4. Migrate existing data to create artist records and link them
         */
        val MIGRATION_7_8 =
            object : DriverCompatMigration(7, 8) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 7 to 8")

                    db.execSQL("ALTER TABLE artists ADD COLUMN normalized_name TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE artists ADD COLUMN country TEXT DEFAULT NULL")
                    db.execSQL("ALTER TABLE artists ADD COLUMN artist_type TEXT DEFAULT NULL")

                    // Update normalized_name for existing artists
                    db.execSQL(
                        """
                    UPDATE artists SET normalized_name = LOWER(TRIM(name))
                    WHERE normalized_name = ''
                """,
                    )

                    // Create index on normalized_name (can't be unique during migration due to potential duplicates)
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_artists_normalized_name ON artists(normalized_name)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_artists_name ON artists(name)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_artists_spotify_id ON artists(spotify_id)")

                    db.execSQL(
                        "ALTER TABLE tracks ADD COLUMN primary_artist_id INTEGER DEFAULT NULL REFERENCES artists(id) ON DELETE SET NULL",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_primary_artist_id ON tracks(primary_artist_id)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_title_artist ON tracks(title, artist)")

                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS track_artists (
                        track_id INTEGER NOT NULL,
                        artist_id INTEGER NOT NULL,
                        role TEXT NOT NULL DEFAULT 'PRIMARY',
                        credit_order INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(track_id, artist_id),
                        FOREIGN KEY(track_id) REFERENCES tracks(id) ON DELETE CASCADE,
                        FOREIGN KEY(artist_id) REFERENCES artists(id) ON DELETE CASCADE
                    )
                """,
                    )

                    // Create indices on track_artists
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_track_artists_track_id ON track_artists(track_id)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_track_artists_artist_id ON track_artists(artist_id)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_track_artists_track_id_role ON track_artists(track_id, role)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_track_artists_artist_id_role ON track_artists(artist_id, role)")

                    // Step 4: Migrate existing data
                    // Create artists from unique artist names in tracks table
                    db.execSQL(
                        """
                    INSERT OR IGNORE INTO artists (name, normalized_name, image_url, musicbrainz_id, spotify_id)
                    SELECT DISTINCT 
                        artist, 
                        LOWER(TRIM(artist)),
                        NULL,
                        NULL,
                        NULL
                    FROM tracks
                    WHERE artist IS NOT NULL AND artist != ''
                    AND NOT EXISTS (
                        SELECT 1 FROM artists WHERE LOWER(TRIM(name)) = LOWER(TRIM(tracks.artist))
                    )
                """,
                    )

                    // Link tracks to their primary artists
                    db.execSQL(
                        """
                    UPDATE tracks 
                    SET primary_artist_id = (
                        SELECT id FROM artists 
                        WHERE LOWER(TRIM(artists.name)) = LOWER(TRIM(tracks.artist))
                        LIMIT 1
                    )
                    WHERE primary_artist_id IS NULL
                    AND artist IS NOT NULL AND artist != ''
                """,
                    )

                    // Create track_artists relationships for primary artists
                    db.execSQL(
                        """
                    INSERT OR IGNORE INTO track_artists (track_id, artist_id, role, credit_order)
                    SELECT 
                        tracks.id,
                        artists.id,
                        'PRIMARY',
                        0
                    FROM tracks
                    INNER JOIN artists ON tracks.primary_artist_id = artists.id
                    WHERE tracks.primary_artist_id IS NOT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 7 to 8 completed successfully")
                }
            }

        /**
         * Migration from version 8 to 9: composite indexes for time-range, top-tracks/artists
         * and stats queries.
         */
        val MIGRATION_8_9 =
            object : DriverCompatMigration(8, 9) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 8 to 9 - Adding performance indexes")

                    // Composite indexes for listening_events time-range queries
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_timestamp_track_id 
                    ON listening_events(timestamp, track_id)
                """,
                    )

                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_track_id_timestamp 
                    ON listening_events(track_id, timestamp DESC)
                """,
                    )

                    // Covering index for common stats queries
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_stats 
                    ON listening_events(timestamp, track_id, playDuration, completionPercentage)
                """,
                    )

                    // Index for enriched_metadata lookups
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_enriched_metadata_status_timestamp 
                    ON enriched_metadata(enrichment_status, last_enrichment_attempt)
                """,
                    )

                    Log.i(TAG, "Migration from version 8 to 9 completed successfully")
                }
            }

        /**
         * Migration from version 9 to 10: ReccoBeats audio features, as a free stand-in for
         * Spotify's deprecated endpoint: `reccobeats_id` plus `audio_features_source`.
         */
        val MIGRATION_9_10 =
            object : DriverCompatMigration(9, 10) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 9 to 10 - Adding ReccoBeats support")

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN reccobeats_id TEXT DEFAULT NULL
                """,
                    )

                    // Values: NONE, SPOTIFY, RECCOBEATS, RECCOBEATS_ANALYSIS, LOCAL_ANALYSIS
                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN audio_features_source TEXT NOT NULL DEFAULT 'NONE'
                """,
                    )

                    // Update existing records that have audio features from Spotify
                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET audio_features_source = 'SPOTIFY' 
                    WHERE audio_features_json IS NOT NULL 
                    AND spotify_id IS NOT NULL
                """,
                    )

                    // Create index for ReccoBeats ID lookups
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_enriched_metadata_reccobeats_id 
                    ON enriched_metadata(reccobeats_id)
                """,
                    )

                    Log.i(TAG, "Migration from version 9 to 10 completed successfully")
                }
            }

        /**
         * Migration from version 10 to 11.
         *
         * Adds spotify_preview_url column to store Spotify 30-second preview URL.
         * This is used for ReccoBeats audio analysis fallback when database lookup fails.
         */
        val MIGRATION_10_11 =
            object : DriverCompatMigration(10, 11) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 10 to 11 - Adding Spotify preview URL")

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN spotify_preview_url TEXT DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 10 to 11 completed successfully")
                }
            }

        /**
         * Migration from version 11 to 12: playback diagnostic columns on listening_events.
         */
        val MIGRATION_11_12 =
            object : DriverCompatMigration(11, 12) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 11 to 12 - Adding enhanced tracking fields")

                    db.execSQL(
                        """
                    ALTER TABLE listening_events 
                    ADD COLUMN total_pause_duration_ms INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE listening_events 
                    ADD COLUMN seek_count INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE listening_events 
                    ADD COLUMN position_updates_count INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE listening_events 
                    ADD COLUMN was_interrupted INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    Log.i(TAG, "Migration from version 11 to 12 completed successfully")
                }
            }

        /**
         * Migration from version 12 to 13: iTunes artist images as a fallback for Spotify/Last.fm,
         * Apple Music and Spotify track links, and a full ISO 8601 `release_date_full`.
         */
        val MIGRATION_12_13 =
            object : DriverCompatMigration(12, 13) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 12 to 13 - Adding iTunes and music links")

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN itunes_artist_image_url TEXT DEFAULT NULL
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN apple_music_url TEXT DEFAULT NULL
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN spotify_track_url TEXT DEFAULT NULL
                """,
                    )

                    // Add full release date (ISO 8601 format)
                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN release_date_full TEXT DEFAULT NULL
                """,
                    )

                    // Populate release_date_full from existing release_date where available
                    // release_date already contains partial ISO format in many cases
                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET release_date_full = release_date 
                    WHERE release_date IS NOT NULL 
                    AND LENGTH(release_date) >= 10
                """,
                    )

                    Log.i(TAG, "Migration from version 12 to 13 completed successfully")
                }
            }

        /**
         * Migration from version 13 to 14: `preview_url` on enriched_metadata, the direct audio
         * stream URL (usually .m4a from iTunes) behind 30-second previews.
         */
        val MIGRATION_13_14 =
            object : DriverCompatMigration(13, 14) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 13 to 14 - Adding preview_url")

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN preview_url TEXT DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 13 to 14 completed successfully")
                }
            }

        /**
         * Migration from version 14 to 15.
         *
         * Adds Deezer and Last.fm artist image URL columns to complete the
         * fallback chain: Spotify > iTunes > Last.fm > Deezer
         */
        val MIGRATION_14_15 =
            object : DriverCompatMigration(14, 15) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 14 to 15 - Adding Deezer/Last.fm artist images")

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN deezer_artist_image_url TEXT DEFAULT NULL
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN lastfm_artist_image_url TEXT DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 14 to 15 completed successfully")
                }
            }

        /**
         * Migration from version 15 to 16.
         *
         * Adds album_art_source column to track where album art came from.
         * This enables priority-based replacement where API sources can replace
         * local device-extracted art, but local art won't replace higher quality API art.
         *
         * Priority: SPOTIFY > MUSICBRAINZ > ITUNES > DEEZER > LOCAL > NONE
         */
        val MIGRATION_15_16 =
            object : DriverCompatMigration(15, 16) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 15 to 16 - Adding album art source tracking")

                    db.execSQL(
                        """
                    ALTER TABLE enriched_metadata 
                    ADD COLUMN album_art_source TEXT NOT NULL DEFAULT 'NONE'
                """,
                    )

                    // For existing records with album art, infer the source:
                    // - If has MusicBrainz release ID, assume MUSICBRAINZ
                    // - If URL starts with http(s) (API source), mark as ITUNES (safe default)
                    // - If URL starts with file:// (local), mark as LOCAL

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_source = 'MUSICBRAINZ' 
                    WHERE album_art_url IS NOT NULL 
                    AND musicbrainz_release_id IS NOT NULL
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_source = 'SPOTIFY' 
                    WHERE album_art_url IS NOT NULL 
                    AND spotify_id IS NOT NULL
                    AND album_art_source = 'NONE'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_source = 'LOCAL' 
                    WHERE album_art_url IS NOT NULL 
                    AND album_art_url LIKE 'file://%'
                    AND album_art_source = 'NONE'
                """,
                    )

                    // Mark remaining API art as ITUNES (safe default for http URLs)
                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_source = 'ITUNES' 
                    WHERE album_art_url IS NOT NULL 
                    AND (album_art_url LIKE 'http://%' OR album_art_url LIKE 'https://%')
                    AND album_art_source = 'NONE'
                """,
                    )

                    Log.i(TAG, "Migration from version 15 to 16 completed successfully")
                }
            }

        /**
         * Migration from version 16 to 17.
         *
         * Fix HTTP URLs to HTTPS for Cover Art Archive images.
         * Cover Art Archive returns HTTP URLs but HTTPS works better and avoids redirect issues.
         * This migration updates all existing album art URLs to use HTTPS.
         */
        val MIGRATION_16_17 =
            object : DriverCompatMigration(16, 17) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 16 to 17 - Fixing HTTP URLs to HTTPS")

                    // Fix Cover Art Archive URLs in enriched_metadata table
                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url = REPLACE(album_art_url, 'http://coverartarchive.org', 'https://coverartarchive.org')
                    WHERE album_art_url LIKE 'http://coverartarchive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url_small = REPLACE(album_art_url_small, 'http://coverartarchive.org', 'https://coverartarchive.org')
                    WHERE album_art_url_small LIKE 'http://coverartarchive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url_large = REPLACE(album_art_url_large, 'http://coverartarchive.org', 'https://coverartarchive.org')
                    WHERE album_art_url_large LIKE 'http://coverartarchive.org%'
                """,
                    )

                    // Fix Internet Archive URLs (used by Cover Art Archive)
                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url = REPLACE(album_art_url, 'http://archive.org', 'https://archive.org')
                    WHERE album_art_url LIKE 'http://archive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url_small = REPLACE(album_art_url_small, 'http://archive.org', 'https://archive.org')
                    WHERE album_art_url_small LIKE 'http://archive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url_large = REPLACE(album_art_url_large, 'http://archive.org', 'https://archive.org')
                    WHERE album_art_url_large LIKE 'http://archive.org%'
                """,
                    )

                    // Fix Internet Archive CDN URLs (ia*.us.archive.org)
                    // These use HTTP by default but support HTTPS
                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url = 'https' || SUBSTR(album_art_url, 5)
                    WHERE album_art_url LIKE 'http://ia%.us.archive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url_small = 'https' || SUBSTR(album_art_url_small, 5)
                    WHERE album_art_url_small LIKE 'http://ia%.us.archive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE enriched_metadata 
                    SET album_art_url_large = 'https' || SUBSTR(album_art_url_large, 5)
                    WHERE album_art_url_large LIKE 'http://ia%.us.archive.org%'
                """,
                    )

                    // Also fix URLs in the tracks table
                    db.execSQL(
                        """
                    UPDATE tracks 
                    SET album_art_url = REPLACE(album_art_url, 'http://coverartarchive.org', 'https://coverartarchive.org')
                    WHERE album_art_url LIKE 'http://coverartarchive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE tracks 
                    SET album_art_url = REPLACE(album_art_url, 'http://archive.org', 'https://archive.org')
                    WHERE album_art_url LIKE 'http://archive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE tracks 
                    SET album_art_url = 'https' || SUBSTR(album_art_url, 5)
                    WHERE album_art_url LIKE 'http://ia%.us.archive.org%'
                """,
                    )

                    // Also fix URLs in albums table if present
                    db.execSQL(
                        """
                    UPDATE albums 
                    SET artwork_url = REPLACE(artwork_url, 'http://coverartarchive.org', 'https://coverartarchive.org')
                    WHERE artwork_url LIKE 'http://coverartarchive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE albums 
                    SET artwork_url = REPLACE(artwork_url, 'http://archive.org', 'https://archive.org')
                    WHERE artwork_url LIKE 'http://archive.org%'
                """,
                    )

                    db.execSQL(
                        """
                    UPDATE albums 
                    SET artwork_url = 'https' || SUBSTR(artwork_url, 5)
                    WHERE artwork_url LIKE 'http://ia%.us.archive.org%'
                """,
                    )

                    Log.i(TAG, "Migration from version 16 to 17 completed successfully")
                }
            }

        /**
         * Migration from version 17 to 18: `track_aliases`, which remembers manual duplicate-track
         * merges for future plays.
         */
        val MIGRATION_17_18 =
            object : DriverCompatMigration(17, 18) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 17 to 18 - Adding track_aliases table")

                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS track_aliases (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        target_track_id INTEGER NOT NULL,
                        original_title TEXT NOT NULL,
                        original_artist TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        FOREIGN KEY(target_track_id) REFERENCES tracks(id) ON DELETE CASCADE
                    )
                """,
                    )

                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS index_track_aliases_original_title_original_artist ON track_aliases(original_title, original_artist)",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_track_aliases_target_track_id ON track_aliases(target_track_id)")

                    // Default to 1 (true) for cleaner library experience
                    db.execSQL("ALTER TABLE user_preferences ADD COLUMN mergeAlternateVersions INTEGER NOT NULL DEFAULT 1")

                    Log.i(TAG, "Migration from version 17 to 18 completed successfully")
                }
            }

        /**
         * Migration from version 18 to 19: content filtering. `content_type` on tracks (MUSIC,
         * PODCAST, AUDIOBOOK), the two filter flags on user_preferences, and
         * `manual_content_marks` for user-defined patterns.
         */
        val MIGRATION_18_19 =
            object : DriverCompatMigration(18, 19) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 18 to 19 - Adding content filtering")

                    db.execSQL(
                        """
                    ALTER TABLE tracks 
                    ADD COLUMN content_type TEXT NOT NULL DEFAULT 'MUSIC'
                """,
                    )

                    // Create index for content type filtering
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_tracks_content_type 
                    ON tracks(content_type)
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN filterPodcasts INTEGER NOT NULL DEFAULT 1
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN filterAudiobooks INTEGER NOT NULL DEFAULT 1
                """,
                    )

                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS manual_content_marks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        target_track_id INTEGER NOT NULL,
                        pattern_type TEXT NOT NULL,
                        original_title TEXT NOT NULL,
                        original_artist TEXT NOT NULL,
                        pattern_value TEXT NOT NULL,
                        content_type TEXT NOT NULL,
                        marked_at INTEGER NOT NULL,
                        FOREIGN KEY(target_track_id) REFERENCES tracks(id) ON DELETE CASCADE
                    )
                """,
                    )

                    // Create indices for efficient pattern matching
                    db.execSQL(
                        """
                    CREATE UNIQUE INDEX IF NOT EXISTS index_manual_content_marks_original_title_original_artist 
                    ON manual_content_marks(original_title, original_artist)
                """,
                    )

                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_manual_content_marks_target_track_id 
                    ON manual_content_marks(target_track_id)
                """,
                    )

                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_manual_content_marks_content_type 
                    ON manual_content_marks(content_type)
                """,
                    )

                    Log.i(TAG, "Migration from version 18 to 19 completed successfully")
                }
            }

        /**
         * Migration from version 19 to 20.
         *
         * Adds 'hasSeenHistoryCoachMark' to user_preferences to track
         * if the user has been shown the history long-press tutorial.
         */
        val MIGRATION_19_20 =
            object : DriverCompatMigration(19, 20) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 19 to 20")

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN hasSeenHistoryCoachMark INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    Log.i(TAG, "Migration from version 19 to 20 completed successfully")
                }
            }

        /**
         * Migration from version 20 to 21.
         *
         * Removes foreign key from manual_content_marks table.
         * Artist-level marks should persist even after the original track is deleted,
         * as they are meant to filter FUTURE content from that artist.
         * With CASCADE delete, deleting an orphaned track would also delete
         * the artist block, defeating the purpose.
         */
        val MIGRATION_20_21 =
            object : DriverCompatMigration(20, 21) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 20 to 21")

                    // Check if the old table exists (it should from migration 18->19)
                    val cursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='manual_content_marks'")
                    val tableExists = cursor.moveToFirst()
                    cursor.close()

                    if (!tableExists) {
                        // Table doesn't exist - create it fresh without foreign key
                        Log.i(TAG, "manual_content_marks table not found, creating fresh")
                        db.execSQL(
                            """
                        CREATE TABLE IF NOT EXISTS manual_content_marks (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            target_track_id INTEGER NOT NULL,
                            pattern_type TEXT NOT NULL,
                            original_title TEXT NOT NULL,
                            original_artist TEXT NOT NULL,
                            pattern_value TEXT NOT NULL,
                            content_type TEXT NOT NULL,
                            marked_at INTEGER NOT NULL DEFAULT 0
                        )
                    """,
                        )
                    } else {
                        // Table exists - migrate it to remove foreign key
                        // SQLite doesn't support dropping foreign keys directly.
                        // We need to recreate the table without the foreign key.

                        Log.i(TAG, "Migrating manual_content_marks to remove foreign key")

                        // 1. Create new table without foreign key
                        db.execSQL(
                            """
                        CREATE TABLE manual_content_marks_new (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            target_track_id INTEGER NOT NULL,
                            pattern_type TEXT NOT NULL,
                            original_title TEXT NOT NULL,
                            original_artist TEXT NOT NULL,
                            pattern_value TEXT NOT NULL,
                            content_type TEXT NOT NULL,
                            marked_at INTEGER NOT NULL DEFAULT 0
                        )
                    """,
                        )

                        // 2. Copy data from old table (preserving all user marks!)
                        db.execSQL(
                            """
                        INSERT INTO manual_content_marks_new 
                        SELECT id, target_track_id, pattern_type, original_title, 
                               original_artist, pattern_value, content_type, marked_at
                        FROM manual_content_marks
                    """,
                        )

                        // 3. Drop old table
                        db.execSQL("DROP TABLE manual_content_marks")

                        // 4. Rename new table
                        db.execSQL("ALTER TABLE manual_content_marks_new RENAME TO manual_content_marks")
                    }

                    // 5. Recreate indices (safe with IF NOT EXISTS)
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS index_manual_content_marks_original_title_original_artist ON manual_content_marks(original_title, original_artist)",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_manual_content_marks_target_track_id ON manual_content_marks(target_track_id)",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_manual_content_marks_content_type ON manual_content_marks(content_type)")
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_manual_content_marks_pattern_type_original_artist ON manual_content_marks(pattern_type, original_artist)",
                    )

                    Log.i(TAG, "Migration from version 20 to 21 completed successfully")
                }
            }

        /**
         * Migration from version 21 to 22.
         *
         * Adds boolean flags for the new "Passive Game" Walkthrough system:
         * - hasSeenSpotlightTutorial
         * - hasSeenStatsSortTutorial
         * - hasSeenStatsItemClickTutorial
         */
        val MIGRATION_21_22 =
            object : DriverCompatMigration(21, 22) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 21 to 22")

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN hasSeenSpotlightTutorial INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN hasSeenStatsSortTutorial INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN hasSeenStatsItemClickTutorial INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    Log.i(TAG, "Migration from version 21 to 22 completed successfully")
                }
            }

        /**
         * Migration from version 22 to 23: `artist_aliases`, which remembers artist merges so that
         * plays of "Billie Eilish - Topic" resolve to "Billie Eilish" from then on.
         */
        val MIGRATION_22_23 =
            object : DriverCompatMigration(22, 23) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 22 to 23 - Adding artist_aliases table")

                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS artist_aliases (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        target_artist_id INTEGER NOT NULL,
                        original_name TEXT NOT NULL,
                        original_name_normalized TEXT NOT NULL,
                        created_at INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(target_artist_id) REFERENCES artists(id) ON DELETE CASCADE
                    )
                """,
                    )

                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS index_artist_aliases_original_name_normalized ON artist_aliases(original_name_normalized)",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_artist_aliases_target_artist_id ON artist_aliases(target_artist_id)")

                    Log.i(TAG, "Migration from version 22 to 23 completed successfully")
                }
            }

        /**
         * Migration from version 23 to 24: Spotlight Story reminder dates on user_preferences,
         * stored as YYYY-MM-DD.
         */
        val MIGRATION_23_24 =
            object : DriverCompatMigration(23, 24) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 23 to 24 - Adding Spotlight reminder tracking")

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastMonthlyReminderShown TEXT DEFAULT NULL
                """,
                    )

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastYearlyReminderShown TEXT DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 23 to 24 completed successfully")
                }
            }

        /**
         * Migration from version 24 to 25.
         *
         * Adds app_preferences table for user-controlled app selection.
         * Seeds app_preferences with compile-time defaults to preserve active apps for existing users.
         *
         * Only creates a new table: nothing existing (tracks, listening_events) is modified or
         * deleted.
         */
        val MIGRATION_24_25 =
            object : DriverCompatMigration(24, 25) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 24 to 25 - Adding app_preferences table")

                    // NOTE: Do NOT use DEFAULT clauses or create indices here - the entity
                    // class doesn't declare @ColumnInfo(defaultValue=...) or @Index annotations,
                    // so Room's schema validation will fail if these are present in the table.
                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS app_preferences (
                        packageName TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        isUserAdded INTEGER NOT NULL,
                        isBlocked INTEGER NOT NULL,
                        category TEXT NOT NULL,
                        addedAt INTEGER NOT NULL
                    )
                """,
                    )

                    val currentTime = System.currentTimeMillis()

                    // MUSIC APPS - ALL apps from the original MUSIC_APPS set (enabled)
                    // Seed table with existing default apps
                    val musicApps =
                        listOf(
                            // Major Streaming Services
                            Pair("com.spotify.music", "Spotify"),
                            Pair("com.google.android.apps.youtube.music", "YouTube Music"),
                            Pair("com.apple.android.music", "Apple Music"),
                            Pair("com.amazon.mp3", "Amazon Music"),
                            Pair("com.soundcloud.android", "SoundCloud"),
                            Pair("deezer.android.app", "Deezer"),
                            Pair("com.pandora.android", "Pandora"),
                            Pair("com.aspiro.tidal", "Tidal"),
                            Pair("com.tidal.android", "Tidal (Old)"),
                            Pair("com.qobuz.music", "Qobuz"),
                            Pair("ru.yandex.music", "Yandex Music"),
                            // Indian Music Services
                            Pair("com.jio.media.jiobeats", "JioSaavn"),
                            Pair("com.gaana", "Gaana"),
                            Pair("com.bsbportal.music", "Wynk Music"),
                            Pair("com.hungama.myplay.activity", "Hungama Music"),
                            Pair("in.startv.hotstar.music", "Hotstar Music"),
                            Pair("com.moonvideo.android.resso", "Resso"),
                            // Device Manufacturers
                            Pair("com.samsung.android.app.music", "Samsung Music"),
                            Pair("com.sec.android.app.music", "Samsung Music (Old)"),
                            Pair("com.miui.player", "Mi Music"),
                            // Revanced/Vanced Variants
                            Pair("app.revanced.android.youtube.music", "YouTube Music ReVanced"),
                            Pair("app.revanced.android.apps.youtube.music", "YouTube Music ReVanced"),
                            Pair("com.vanced.android.youtube.music", "YouTube Music Vanced"),
                            // Other Streaming
                            Pair("com.audiomack", "Audiomack"),
                            Pair("com.mmm.trebelmusic", "Trebel"),
                            Pair("nugs.net", "Nugs.net"),
                            Pair("net.nugs.multiband", "Nugs.net (Multiband)"),
                            // Open Source / FOSS Music Clients
                            Pair("com.dd3boh.outertune", "OuterTune"),
                            Pair("com.zionhuang.music", "InnerTune"),
                            Pair("it.vfsfitvnm.vimusic", "ViMusic"),
                            Pair("oss.krtirtho.spotube", "Spotube"),
                            Pair("com.shadow.blackhole", "BlackHole"),
                            Pair("com.anandnet.harmonymusic", "Harmony Music"),
                            Pair("it.fast4x.rimusic", "RiMusic"),
                            Pair("com.msob7y.namida", "Namida"),
                            Pair("com.metrolist.music", "Metrolist"),
                            Pair("com.gokadzev.musify", "Musify"),
                            Pair("com.gokadzev.musify.fdroid", "Musify (F-Droid)"),
                            Pair("ls.bloomee.musicplayer", "BloomeeTunes"),
                            Pair("com.maxrave.simpmusic", "SimpMusic"),
                            Pair("it.ncaferra.pixelplayerfree", "Pixel Player"),
                            Pair("com.theveloper.pixelplay", "PixelPlay"),
                            Pair("com.singularity.gramophone", "Gramophone"),
                            Pair("player.phonograph.plus", "Phonograph Plus"),
                            Pair("org.oxycblt.auxio", "Auxio"),
                            Pair("com.maloy.muzza", "Muzza"),
                            Pair("uk.co.projectneon.echo", "Echo"),
                            Pair("com.shabinder.spotiflyer", "SpotiFlyer"),
                            Pair("com.kapp.youtube.final", "YMusic"),
                            Pair("org.schabi.newpipe", "NewPipe"),
                            Pair("org.polymorphicshade.newpipe", "NewPipe (Fork)"),
                            // Popular Offline Players
                            Pair("com.maxmpz.audioplayer", "Poweramp"),
                            Pair("in.krosbits.musicolet", "Musicolet"),
                            Pair("com.kodarkooperativet.blackplayerfree", "BlackPlayer Free"),
                            Pair("com.kodarkooperativet.blackplayerex", "BlackPlayer EX"),
                            Pair("com.rhmsoft.pulsar", "Pulsar"),
                            Pair("com.neutroncode.mp", "Neutron Player"),
                            Pair("gonemad.gmmp", "GoneMad"),
                            Pair("code.name.monkey.retromusic", "Retro Music Player"),
                            Pair("com.piyush.music", "Oto Music"),
                            Pair("com.simplecity.amp_pro", "Shuttle+"),
                            Pair("ru.stellio.player", "Stellio"),
                            Pair("io.stellio.music", "Stellio (Alt)"),
                            Pair("com.frolo.musp", "Frolomuse"),
                            Pair("com.rhmsoft.omnia", "Omnia"),
                        )

                    musicApps.forEach { (pkg, name) ->
                        db.execSQL(
                            """
                        INSERT OR IGNORE INTO app_preferences 
                        (packageName, displayName, isEnabled, isUserAdded, isBlocked, category, addedAt)
                        VALUES ('$pkg', '$name', 1, 0, 0, 'MUSIC', $currentTime)
                    """,
                        )
                    }

                    // PODCAST APPS - Seed as enabled (user can disable if they don't want)
                    val podcastApps =
                        listOf(
                            Pair("com.google.android.apps.podcasts", "Google Podcasts"),
                            Pair("fm.player", "Player FM"),
                            Pair("au.com.shiftyjelly.pocketcasts", "Pocket Casts"),
                            Pair("com.bambuna.podcastaddict", "Podcast Addict"),
                            Pair("com.clearchannel.iheartradio.controller", "iHeartRadio"),
                            Pair("app.tunein.player", "TuneIn Radio"),
                            Pair("com.stitcher.app", "Stitcher"),
                            Pair("com.castbox.player", "Castbox"),
                            Pair("com.apple.android.podcasts", "Apple Podcasts"),
                            Pair("fm.castbox.audiobook.radio.podcast", "Castbox Variant"),
                        )

                    podcastApps.forEach { (pkg, name) ->
                        db.execSQL(
                            """
                        INSERT OR IGNORE INTO app_preferences 
                        (packageName, displayName, isEnabled, isUserAdded, isBlocked, category, addedAt)
                        VALUES ('$pkg', '$name', 1, 0, 0, 'PODCAST', $currentTime)
                    """,
                        )
                    }

                    // AUDIOBOOK APPS - Seed as enabled
                    val audiobookApps =
                        listOf(
                            Pair("com.audible.application", "Audible"),
                            Pair("com.google.android.apps.books", "Google Play Books"),
                            Pair("com.audiobooks.android.audiobooks", "Audiobooks.com"),
                            Pair("com.scribd.app.reader0", "Scribd"),
                            Pair("com.storytel", "Storytel"),
                            Pair("fm.libro", "Libro.fm"),
                            Pair("com.kobo.books.ereader", "Kobo Books"),
                        )

                    audiobookApps.forEach { (pkg, name) ->
                        db.execSQL(
                            """
                        INSERT OR IGNORE INTO app_preferences 
                        (packageName, displayName, isEnabled, isUserAdded, isBlocked, category, addedAt)
                        VALUES ('$pkg', '$name', 1, 0, 0, 'AUDIOBOOK', $currentTime)
                    """,
                        )
                    }

                    // BLOCKED APPS - Video apps, social media, browsers (blocked by default)
                    // These were always blocked and should remain blocked
                    val blockedApps =
                        listOf(
                            // Video Streaming
                            Triple("com.google.android.youtube", "YouTube", "VIDEO"),
                            Triple("com.google.android.apps.youtube", "YouTube", "VIDEO"),
                            Triple("app.revanced.android.youtube", "YouTube ReVanced", "VIDEO"),
                            Triple("com.netflix.mediaclient", "Netflix", "VIDEO"),
                            Triple("com.amazon.avod.thirdpartyclient", "Prime Video", "VIDEO"),
                            Triple("com.disney.disneyplus", "Disney+", "VIDEO"),
                            Triple("in.startv.hotstar", "Hotstar", "VIDEO"),
                            Triple("com.hotstar.android", "Hotstar", "VIDEO"),
                            Triple("tv.twitch.android.app", "Twitch", "VIDEO"),
                            // Social Media
                            Triple("com.zhiliaoapp.musically", "TikTok", "VIDEO"),
                            Triple("com.ss.android.ugc.trill", "TikTok", "VIDEO"),
                            Triple("com.instagram.android", "Instagram", "VIDEO"),
                            Triple("com.facebook.katana", "Facebook", "VIDEO"),
                            Triple("com.snapchat.android", "Snapchat", "VIDEO"),
                            // Video Players
                            Triple("com.vimeo.android.videoapp", "Vimeo", "VIDEO"),
                            Triple("com.mxtech.videoplayer.ad", "MX Player", "VIDEO"),
                            Triple("com.mxtech.videoplayer.pro", "MX Player Pro", "VIDEO"),
                            Triple("org.videolan.vlc", "VLC", "VIDEO"),
                            Triple("com.google.android.apps.photos", "Google Photos", "VIDEO"),
                            Triple("com.whatsapp", "WhatsApp", "VIDEO"),
                            Triple("org.telegram.messenger", "Telegram", "VIDEO"),
                            Triple("com.google.android.gm", "Gmail", "OTHER"),
                            // Browsers
                            Triple("com.android.chrome", "Chrome", "OTHER"),
                            Triple("com.chrome.beta", "Chrome Beta", "OTHER"),
                            Triple("com.chrome.dev", "Chrome Dev", "OTHER"),
                            Triple("org.mozilla.firefox", "Firefox", "OTHER"),
                            Triple("org.mozilla.firefox_beta", "Firefox Beta", "OTHER"),
                            Triple("com.opera.browser", "Opera", "OTHER"),
                            Triple("com.brave.browser", "Brave", "OTHER"),
                            Triple("com.microsoft.edge", "Microsoft Edge", "OTHER"),
                            Triple("com.sec.android.app.sbrowser", "Samsung Browser", "OTHER"),
                            // Device Gallery/Video Apps
                            Triple("com.samsung.android.video", "Samsung Video", "VIDEO"),
                            Triple("com.miui.videoplayer", "Mi Video", "VIDEO"),
                            Triple("com.miui.gallery", "Mi Gallery", "VIDEO"),
                            Triple("com.google.android.videos", "Google Play Movies", "VIDEO"),
                            Triple("com.google.android.apps.youtube.kids", "YouTube Kids", "VIDEO"),
                        )

                    blockedApps.forEach { (pkg, name, category) ->
                        db.execSQL(
                            """
                        INSERT OR IGNORE INTO app_preferences 
                        (packageName, displayName, isEnabled, isUserAdded, isBlocked, category, addedAt)
                        VALUES ('$pkg', '$name', 0, 0, 1, '$category', $currentTime)
                    """,
                        )
                    }

                    Log.i(
                        TAG,
                        "Migration from version 24 to 25 completed successfully - seeded ${musicApps.size} music, ${podcastApps.size} podcast, ${audiobookApps.size} audiobook, ${blockedApps.size} blocked apps",
                    )
                }
            }

        /**
         * Migration from version 25 to 26: Spotify Import support on user_preferences.
         */
        val MIGRATION_25_26 =
            object : DriverCompatMigration(25, 26) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 25 to 26 - Adding Spotify Import fields")

                    // Add Spotify-API-Only mode flag
                    // Default 0 (false) = use notification tracking for all apps including Spotify
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN spotifyApiOnlyMode INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    // Add cursor for incremental polling
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN spotifyImportCursor TEXT DEFAULT NULL
                """,
                    )

                    // Add last import timestamp
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastSpotifyImportTimestamp INTEGER DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 25 to 26 completed successfully")
                }
            }

        /**
         * Migration from version 26 to 27: tracks when the 6-month All-Time Story notification was
         * shown, so it is not sent twice. Stored as YYYY-MM-DD.
         */
        val MIGRATION_26_27 =
            object : DriverCompatMigration(26, 27) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 26 to 27 - Adding All-Time story reminder tracking")

                    // Add All-Time story reminder tracking column
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastAllTimeReminderShown TEXT DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 26 to 27 completed successfully")
                }
            }

        /**
         * Migration from version 27 to 28: Last.fm import support (`lastfm_import_metadata`,
         * `scrobbles_archive`, Last.fm settings on user_preferences).
         *
         * The two-tier architecture (active + archive) allows importing massive
         * Last.fm histories (200K+ scrobbles) without impacting query performance.
         */
        val MIGRATION_27_28 =
            object : DriverCompatMigration(27, 28) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 27 to 28 - Adding Last.fm import support")

                    // NOTE: Do NOT use DEFAULT clauses - the entity class doesn't declare
                    // @ColumnInfo(defaultValue=...) so Room expects no defaults in schema
                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS lastfm_import_metadata (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        lastfm_username TEXT NOT NULL,
                        import_tier TEXT NOT NULL,
                        active_track_threshold INTEGER NOT NULL,
                        recent_months_included INTEGER NOT NULL,
                        total_scrobbles_found INTEGER NOT NULL,
                        earliest_scrobble INTEGER,
                        latest_scrobble INTEGER,
                        status TEXT NOT NULL,
                        current_page INTEGER NOT NULL,
                        total_pages INTEGER NOT NULL,
                        scrobbles_processed INTEGER NOT NULL,
                        events_imported INTEGER NOT NULL,
                        tracks_created INTEGER NOT NULL,
                        artists_created INTEGER NOT NULL,
                        scrobbles_archived INTEGER NOT NULL,
                        duplicates_skipped INTEGER NOT NULL,
                        last_sync_cursor INTEGER,
                        last_sync_timestamp INTEGER,
                        import_started_at INTEGER NOT NULL,
                        import_completed_at INTEGER,
                        error_message TEXT
                    )
                """,
                    )

                    // NOTE: Do NOT create indices here - the entity class doesn't declare
                    // @Index annotations, so Room expects no indices in schema validation

                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS scrobbles_archive (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        track_hash TEXT NOT NULL,
                        track_title TEXT NOT NULL,
                        artist_name TEXT NOT NULL,
                        artist_name_normalized TEXT NOT NULL,
                        album_name TEXT,
                        musicbrainz_id TEXT,
                        timestamps_blob BLOB NOT NULL,
                        play_count INTEGER NOT NULL,
                        first_scrobble INTEGER NOT NULL,
                        last_scrobble INTEGER NOT NULL,
                        album_art_url TEXT,
                        was_loved INTEGER NOT NULL,
                        import_id INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    )
                """,
                    )

                    // Create indices for scrobbles_archive (matching @Index annotations in entity)
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_scrobbles_archive_track_hash ON scrobbles_archive(track_hash)")
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_scrobbles_archive_artist_name_normalized ON scrobbles_archive(artist_name_normalized)",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_scrobbles_archive_first_scrobble ON scrobbles_archive(first_scrobble)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_scrobbles_archive_last_scrobble ON scrobbles_archive(last_scrobble)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_scrobbles_archive_play_count ON scrobbles_archive(play_count)")

                    // NOTE: These use DEFAULT because the entity has default values in Kotlin
                    // and Room handles this differently for ALTER TABLE vs CREATE TABLE

                    // Last.fm username for syncing
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastfmUsername TEXT
                """,
                    )

                    // Whether Last.fm is connected
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastfmConnected INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    // Auto-sync frequency: NONE, DAILY, WEEKLY
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN lastfmSyncFrequency TEXT NOT NULL DEFAULT 'NONE'
                """,
                    )

                    Log.i(TAG, "Migration from version 27 to 28 completed successfully")
                }
            }

        /**
         * Migration from version 28 to 29: Add source index for Last.fm query performance.
         *
         * The new History screen filters by source to separate:
         * - Recent Activity (source != 'fm.last.import')
         * - Last.fm History (source = 'fm.last.import')
         *
         * Without an index on source, these queries cause full table scans which
         * severely impacts performance on large listening_events tables.
         */
        val MIGRATION_28_29 =
            object : DriverCompatMigration(28, 29) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 28 to 29 - Adding listening_events indices")

                    // Index for filtering by source (Last.fm vs live tracking)
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_source 
                    ON listening_events(source)
                """,
                    )

                    // Composite index for source + timestamp queries (must be ASC,ASC to match entity)
                    // DROP first in case an older version created it with wrong order (ASC,DESC)
                    db.execSQL("DROP INDEX IF EXISTS index_listening_events_source_timestamp")
                    db.execSQL(
                        """
                    CREATE INDEX index_listening_events_source_timestamp 
                    ON listening_events(source ASC, timestamp ASC)
                """,
                    )

                    // Composite index for timestamp + track_id queries
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_timestamp_track_id 
                    ON listening_events(timestamp ASC, track_id ASC)
                """,
                    )

                    // Composite index for track_id + timestamp queries
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_track_id_timestamp 
                    ON listening_events(track_id ASC, timestamp ASC)
                """,
                    )

                    // Composite index for stats queries
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_stats 
                    ON listening_events(timestamp ASC, track_id ASC, playDuration ASC, completionPercentage ASC)
                """,
                    )

                    Log.i(TAG, "Migration from version 28 to 29 completed successfully")
                }
            }

        /**
         * Migration 29 -> 30: Repair indices for existing users.
         *
         * This migration fixes users who ran the broken 28->29 migration that created
         * the source_timestamp index with wrong order (ASC,DESC instead of ASC,ASC)
         * and was missing several required indices.
         *
         * This is a repair migration - it drops and recreates all affected indices
         * to restore schema consistency without data loss.
         */
        val MIGRATION_29_30 =
            object : DriverCompatMigration(29, 30) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 29 to 30 - Repairing listening_events indices")

                    // Drop potentially broken source_timestamp index and recreate with correct order
                    db.execSQL("DROP INDEX IF EXISTS index_listening_events_source_timestamp")
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_source_timestamp 
                    ON listening_events(source ASC, timestamp ASC)
                """,
                    )

                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_source 
                    ON listening_events(source)
                """,
                    )

                    // Add any missing composite indices (these were missing in broken 28->29)
                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_timestamp_track_id 
                    ON listening_events(timestamp ASC, track_id ASC)
                """,
                    )

                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_track_id_timestamp 
                    ON listening_events(track_id ASC, timestamp ASC)
                """,
                    )

                    db.execSQL(
                        """
                    CREATE INDEX IF NOT EXISTS index_listening_events_stats 
                    ON listening_events(timestamp ASC, track_id ASC, playDuration ASC, completionPercentage ASC)
                """,
                    )

                    Log.i(TAG, "Migration from version 29 to 30 completed successfully - Indices repaired")
                }
            }

        /**
         * Migration from version 30 to 31: gamification tables. `user_level` is a single row of XP
         * and level state; `badges` tracks achievement progress.
         */
        val MIGRATION_30_31 =
            object : DriverCompatMigration(30, 31) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 30 to 31 - Adding gamification")

                    // Create user_level table
                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS user_level (
                        id INTEGER NOT NULL PRIMARY KEY,
                        total_xp INTEGER NOT NULL DEFAULT 0,
                        current_level INTEGER NOT NULL DEFAULT 0,
                        xp_for_current_level INTEGER NOT NULL DEFAULT 0,
                        xp_for_next_level INTEGER NOT NULL DEFAULT 100,
                        last_xp_awarded_at INTEGER NOT NULL DEFAULT 0,
                        current_streak INTEGER NOT NULL DEFAULT 0,
                        longest_streak INTEGER NOT NULL DEFAULT 0,
                        last_streak_date TEXT NOT NULL DEFAULT ''
                    )
                """,
                    )

                    // Create badges table
                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS badges (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        badge_id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        icon_name TEXT NOT NULL,
                        category TEXT NOT NULL,
                        earned_at INTEGER NOT NULL DEFAULT 0,
                        progress INTEGER NOT NULL DEFAULT 0,
                        max_progress INTEGER NOT NULL DEFAULT 1,
                        is_earned INTEGER NOT NULL DEFAULT 0
                    )
                """,
                    )

                    // Create indices for badges
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_badges_badge_id ON badges(badge_id)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_badges_category ON badges(category)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_badges_is_earned ON badges(is_earned)")

                    Log.i(TAG, "Migration from version 30 to 31 completed successfully")
                }
            }

        /**
         * Migration from version 31 to 32.
         *
         * Adds star tiers to badges:
         * - stars: 0 = locked, 1-5 = earned star count
         * Each badge has 5 star tiers at 1x, 2x, 3x, 5x, 10x the base threshold.
         */
        val MIGRATION_31_32 =
            object : DriverCompatMigration(31, 32) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 31 to 32 - Badge star tiers")
                    db.execSQL("ALTER TABLE badges ADD COLUMN stars INTEGER NOT NULL DEFAULT 0")
                    // Migrate existing earned badges to 1 star
                    db.execSQL("UPDATE badges SET stars = 1 WHERE is_earned = 1")
                    Log.i(TAG, "Migration from version 31 to 32 completed successfully")
                }
            }

        /**
         * Migration from version 32 to 33.
         *
         * Adds user_known_artists table for user-defined artist/band names
         * that should not be split by the ArtistParser.
         * This is additive-only — no existing data is modified or deleted.
         */
        val MIGRATION_32_33 =
            object : DriverCompatMigration(32, 33) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 32 to 33 - User known artists")

                    // Create user_known_artists table
                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS user_known_artists (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        normalized_name TEXT NOT NULL,
                        created_at INTEGER NOT NULL DEFAULT 0
                    )
                """,
                    )

                    // Create unique index on normalized_name for deduplication & fast lookup
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS index_user_known_artists_normalized_name ON user_known_artists(normalized_name)",
                    )

                    Log.i(TAG, "Migration from version 32 to 33 completed successfully")
                }
            }

        /**
         * Migration from version 33 to 34.
         *
         * Adds daily_challenges table for the gamification challenges feature.
         */
        val MIGRATION_33_34 =
            object : DriverCompatMigration(33, 34) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 33 to 34 - Daily Challenges")

                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS daily_challenges (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        challenge_id TEXT NOT NULL,
                        date TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        xp_reward INTEGER NOT NULL,
                        target_value INTEGER NOT NULL,
                        current_progress INTEGER NOT NULL,
                        is_completed INTEGER NOT NULL,
                        completed_at INTEGER NOT NULL,
                        category TEXT NOT NULL,
                        difficulty TEXT NOT NULL,
                        target_metadata TEXT
                    )
                """,
                    )

                    db.execSQL("CREATE INDEX IF NOT EXISTS index_daily_challenges_date ON daily_challenges(date)")
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_daily_challenges_date_is_completed ON daily_challenges(date, is_completed)",
                    )

                    Log.i(TAG, "Migration from version 33 to 34 completed successfully")
                }
            }

        /**
         * Migration from version 34 to 35: anti-gaming volume tracking. Nullable `volume_level`
         * on listening_events: NULL is a legacy record (treated as audible, included in XP),
         * 0 means the music stream was muted and is excluded from XP.
         */
        val MIGRATION_34_35 =
            object : DriverCompatMigration(34, 35) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 34 to 35 - Anti-gaming volume tracking")

                    db.execSQL(
                        """
                    ALTER TABLE listening_events 
                    ADD COLUMN volume_level INTEGER DEFAULT NULL
                """,
                    )

                    Log.i(TAG, "Migration from version 34 to 35 completed successfully")
                }
            }

        /**
         * Migration from version 35 to 36.
         *
         * Adds is_acknowledged column to badges table to track whether the user
         * has seen the congratulation for a newly earned star tier.
         */
        val MIGRATION_35_36 =
            object : DriverCompatMigration(35, 36) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 35 to 36 - Adding is_acknowledged to badges")

                    db.execSQL(
                        """
                    ALTER TABLE badges 
                    ADD COLUMN is_acknowledged INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    // Existing earned badges should be marked as acknowledged so
                    // users aren't flooded with old notifications
                    db.execSQL(
                        """
                    UPDATE badges 
                    SET is_acknowledged = 1 
                    WHERE is_earned = 1
                """,
                    )

                    Log.i(TAG, "Migration from version 35 to 36 completed successfully")
                }
            }

        /**
         * Migration from version 36 to 37. `genre_source` had been added to the EnrichedMetadata
         * entity without a migration, which would crash existing users on update, so this adds it
         * with a default of 'NONE' for existing rows.
         */
        val MIGRATION_36_37 =
            object : DriverCompatMigration(36, 37) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 36 to 37 - Adding genre_source to enriched_metadata")

                    // Inspect the current state of the genre_source column (if any).
                    var genreSourceExists = false
                    var genreSourceHasCorrectDefault = false
                    db.query("PRAGMA table_info(enriched_metadata)").use { cursor ->
                        val nameIndex = cursor.getColumnIndex("name")
                        val dfltValueIndex = cursor.getColumnIndex("dflt_value")
                        while (cursor.moveToNext()) {
                            if (cursor.getString(nameIndex) == "genre_source") {
                                genreSourceExists = true
                                genreSourceHasCorrectDefault = cursor.getString(dfltValueIndex) == "'NONE'"
                                break
                            }
                        }
                    }

                    when {
                        !genreSourceExists -> {
                            // Happy path: column missing, add it with the correct default.
                            db.execSQL(
                                """
                            ALTER TABLE enriched_metadata
                            ADD COLUMN genre_source TEXT NOT NULL DEFAULT 'NONE'
                        """,
                            )
                        }

                        !genreSourceHasCorrectDefault -> {
                            // Column exists but was added without DEFAULT 'NONE'.
                            // SQLite cannot change a column's default in-place, so recreate the table.
                            db.execSQL("PRAGMA foreign_keys = OFF")

                            db.execSQL(
                                """
                            CREATE TABLE `enriched_metadata_new` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `track_id` INTEGER NOT NULL,
                                `musicbrainz_recording_id` TEXT,
                                `musicbrainz_artist_id` TEXT,
                                `musicbrainz_release_id` TEXT,
                                `musicbrainz_release_group_id` TEXT,
                                `album_title` TEXT,
                                `release_date` TEXT,
                                `release_year` INTEGER,
                                `release_type` TEXT,
                                `album_art_url` TEXT,
                                `album_art_url_small` TEXT,
                                `album_art_url_large` TEXT,
                                `artist_name` TEXT,
                                `artist_country` TEXT,
                                `artist_type` TEXT,
                                `track_duration_ms` INTEGER,
                                `isrc` TEXT,
                                `tags` TEXT NOT NULL,
                                `genres` TEXT NOT NULL,
                                `genre_source` TEXT NOT NULL DEFAULT 'NONE',
                                `record_label` TEXT,
                                `audio_features_json` TEXT,
                                `spotify_id` TEXT,
                                `spotify_artist_id` TEXT,
                                `spotify_artist_ids` TEXT,
                                `spotify_verified_artist` TEXT,
                                `spotify_artist_image_url` TEXT,
                                `spotify_preview_url` TEXT,
                                `reccobeats_id` TEXT,
                                `audio_features_source` TEXT NOT NULL,
                                `spotify_enrichment_status` TEXT NOT NULL,
                                `spotify_enrichment_error` TEXT,
                                `spotify_last_attempt` INTEGER,
                                `enrichment_status` TEXT NOT NULL,
                                `enrichment_error` TEXT,
                                `retry_count` INTEGER NOT NULL,
                                `last_enrichment_attempt` INTEGER,
                                `itunes_artist_image_url` TEXT,
                                `apple_music_url` TEXT,
                                `release_date_full` TEXT,
                                `deezer_artist_image_url` TEXT,
                                `lastfm_artist_image_url` TEXT,
                                `spotify_track_url` TEXT,
                                `preview_url` TEXT,
                                `album_art_source` TEXT NOT NULL DEFAULT 'NONE',
                                `cache_timestamp` INTEGER NOT NULL,
                                `cache_version` INTEGER NOT NULL,
                                FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """,
                            )

                            db.execSQL(
                                """
                            INSERT INTO `enriched_metadata_new` (
                                `id`, `track_id`, `musicbrainz_recording_id`, `musicbrainz_artist_id`,
                                `musicbrainz_release_id`, `musicbrainz_release_group_id`, `album_title`,
                                `release_date`, `release_year`, `release_type`, `album_art_url`,
                                `album_art_url_small`, `album_art_url_large`, `artist_name`, `artist_country`,
                                `artist_type`, `track_duration_ms`, `isrc`, `tags`, `genres`, `genre_source`,
                                `record_label`, `audio_features_json`, `spotify_id`, `spotify_artist_id`,
                                `spotify_artist_ids`, `spotify_verified_artist`, `spotify_artist_image_url`,
                                `spotify_preview_url`, `reccobeats_id`, `audio_features_source`,
                                `spotify_enrichment_status`, `spotify_enrichment_error`, `spotify_last_attempt`,
                                `enrichment_status`, `enrichment_error`, `retry_count`, `last_enrichment_attempt`,
                                `itunes_artist_image_url`, `apple_music_url`, `release_date_full`,
                                `deezer_artist_image_url`, `lastfm_artist_image_url`, `spotify_track_url`,
                                `preview_url`, `album_art_source`, `cache_timestamp`, `cache_version`
                            )
                            SELECT
                                `id`, `track_id`, `musicbrainz_recording_id`, `musicbrainz_artist_id`,
                                `musicbrainz_release_id`, `musicbrainz_release_group_id`, `album_title`,
                                `release_date`, `release_year`, `release_type`, `album_art_url`,
                                `album_art_url_small`, `album_art_url_large`, `artist_name`, `artist_country`,
                                `artist_type`, `track_duration_ms`, `isrc`, `tags`, `genres`, `genre_source`,
                                `record_label`, `audio_features_json`, `spotify_id`, `spotify_artist_id`,
                                `spotify_artist_ids`, `spotify_verified_artist`, `spotify_artist_image_url`,
                                `spotify_preview_url`, `reccobeats_id`, `audio_features_source`,
                                `spotify_enrichment_status`, `spotify_enrichment_error`, `spotify_last_attempt`,
                                `enrichment_status`, `enrichment_error`, `retry_count`, `last_enrichment_attempt`,
                                `itunes_artist_image_url`, `apple_music_url`, `release_date_full`,
                                `deezer_artist_image_url`, `lastfm_artist_image_url`, `spotify_track_url`,
                                `preview_url`, `album_art_source`, `cache_timestamp`, `cache_version`
                            FROM `enriched_metadata`
                        """,
                            )

                            db.execSQL("DROP TABLE `enriched_metadata`")
                            db.execSQL("ALTER TABLE `enriched_metadata_new` RENAME TO `enriched_metadata`")

                            db.execSQL("CREATE UNIQUE INDEX `index_enriched_metadata_track_id` ON `enriched_metadata` (`track_id`)")
                            db.execSQL(
                                "CREATE INDEX `index_enriched_metadata_musicbrainz_recording_id` ON `enriched_metadata` (`musicbrainz_recording_id`)",
                            )
                            db.execSQL(
                                "CREATE INDEX `index_enriched_metadata_enrichment_status` ON `enriched_metadata` (`enrichment_status`)",
                            )

                            db.execSQL("PRAGMA foreign_keys = ON")
                        }
                        // else: column exists with correct default — nothing to do
                    }

                    Log.i(TAG, "Migration from version 36 to 37 completed successfully")
                }
            }

        /**
         * Migration from version 37 to 38: Add Desktop Satellite pairing sessions table.
         *
         * Introduces the [DesktopPairingSession] entity that stores the auth token and
         * metadata for the phone's built-in NanoHTTPD pairing server.
         */
        val MIGRATION_37_38 =
            object : DriverCompatMigration(37, 38) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 37 to 38 - Adding desktop_pairing_sessions")
                    db.execSQL(
                        """
                    CREATE TABLE IF NOT EXISTS `desktop_pairing_sessions` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `auth_token` TEXT NOT NULL,
                        `device_name` TEXT NOT NULL DEFAULT '',
                        `paired_at_ms` INTEGER NOT NULL,
                        `last_seen_ms` INTEGER DEFAULT NULL,
                        `is_active` INTEGER NOT NULL DEFAULT 1
                    )
                """,
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_desktop_pairing_sessions_auth_token` ON `desktop_pairing_sessions` (`auth_token`)",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_desktop_pairing_sessions_is_active` ON `desktop_pairing_sessions` (`is_active`)",
                    )
                    Log.i(TAG, "Migration from version 37 to 38 completed successfully")
                }
            }

        /**
         * Migration from version 38 to 39: Add desktop coordinates to desktop_pairing_sessions.
         *
         * The pairing direction has been corrected: the desktop app now shows the QR code
         * and the phone scans it. The phone stores the desktop's IP and port so the
         * connection details can be displayed to the user.
         */
        val MIGRATION_38_39 =
            object : DriverCompatMigration(38, 39) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE desktop_pairing_sessions ADD COLUMN desktop_ip TEXT DEFAULT NULL")
                    db.execSQL("ALTER TABLE desktop_pairing_sessions ADD COLUMN desktop_port INTEGER DEFAULT NULL")
                    Log.i(TAG, "Migration from version 38 to 39 completed successfully")
                }
            }

        /**
         * Migration from version 39 to 40: Add smart challenge notification columns to user_preferences.
         *
         * These two columns were added to the UserPreferences entity alongside the daily-challenges
         * feature but a matching ALTER TABLE migration was never written, causing a schema mismatch
         * for users upgrading from any version below 40.
         */
        val MIGRATION_39_40 =
            object : DriverCompatMigration(39, 40) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 39 to 40 - Adding smart challenge notification columns to user_preferences")
                    db.execSQL("ALTER TABLE user_preferences ADD COLUMN smartChallengeNotifHour INTEGER DEFAULT NULL")
                    db.execSQL("ALTER TABLE user_preferences ADD COLUMN smartChallengeNotifCalcTime INTEGER DEFAULT NULL")
                    Log.i(TAG, "Migration from version 39 to 40 completed successfully")
                }
            }

        /**
         * Migration from version 40 to 41: Fix three long-standing schema mismatches.
         *
         * 1. artists.normalized_name index was created non-UNIQUE in 7→8 ("can't be unique due to
         *    potential duplicates") but the entity declares unique=true. Fix: deduplicate then
         *    recreate as UNIQUE INDEX.
         *
         * 2. albums.musicbrainz_id index was created non-UNIQUE in DatabaseModule 3→4 but the
         *    entity declares unique=true. Fix: recreate as UNIQUE INDEX.
         *
         * 3. enriched_metadata.tags and .genres were created as nullable TEXT in migration 1→2
         *    but the entity fields are non-nullable (List<String>). Fix: full table rebuild
         *    with COALESCE safe-copy so no data is lost.
         */
        val MIGRATION_40_41 =
            object : DriverCompatMigration(40, 41) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 40 to 41 - Fixing schema mismatches")

                    // Fix 1: artists.normalized_name → UNIQUE index
                    // Before recreating the unique index, collapse any duplicate normalized names
                    // by keeping the artist with the lowest id and deleting the rest.
                    db.execSQL(
                        """
                    DELETE FROM artists
                    WHERE id NOT IN (
                        SELECT MIN(id) FROM artists GROUP BY normalized_name
                    )
                """,
                    )
                    db.execSQL("DROP INDEX IF EXISTS index_artists_normalized_name")
                    db.execSQL("CREATE UNIQUE INDEX index_artists_normalized_name ON artists(normalized_name)")

                    // Fix 2: albums.musicbrainz_id → UNIQUE index
                    // Keep the album with the lowest id for each musicbrainz_id duplicate.
                    db.execSQL(
                        """
                    DELETE FROM albums
                    WHERE musicbrainz_id IS NOT NULL
                      AND id NOT IN (
                        SELECT MIN(id) FROM albums
                        WHERE musicbrainz_id IS NOT NULL
                        GROUP BY musicbrainz_id
                    )
                """,
                    )
                    db.execSQL("DROP INDEX IF EXISTS index_albums_musicbrainz_id")
                    db.execSQL("CREATE UNIQUE INDEX index_albums_musicbrainz_id ON albums(musicbrainz_id)")

                    // Fix 3: enriched_metadata.tags / .genres → NOT NULL via table rebuild
                    db.execSQL("PRAGMA foreign_keys = OFF")
                    db.execSQL(
                        """
                    CREATE TABLE enriched_metadata_v41 (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `track_id` INTEGER NOT NULL,
                        `musicbrainz_recording_id` TEXT,
                        `musicbrainz_artist_id` TEXT,
                        `musicbrainz_release_id` TEXT,
                        `musicbrainz_release_group_id` TEXT,
                        `album_title` TEXT,
                        `release_date` TEXT,
                        `release_year` INTEGER,
                        `release_type` TEXT,
                        `album_art_url` TEXT,
                        `album_art_url_small` TEXT,
                        `album_art_url_large` TEXT,
                        `artist_name` TEXT,
                        `artist_country` TEXT,
                        `artist_type` TEXT,
                        `track_duration_ms` INTEGER,
                        `isrc` TEXT,
                        `tags` TEXT NOT NULL,
                        `genres` TEXT NOT NULL,
                        `genre_source` TEXT NOT NULL DEFAULT 'NONE',
                        `record_label` TEXT,
                        `audio_features_json` TEXT,
                        `spotify_id` TEXT,
                        `spotify_artist_id` TEXT,
                        `spotify_artist_ids` TEXT,
                        `spotify_verified_artist` TEXT,
                        `spotify_artist_image_url` TEXT,
                        `spotify_preview_url` TEXT,
                        `reccobeats_id` TEXT,
                        `audio_features_source` TEXT NOT NULL DEFAULT 'NONE',
                        `spotify_enrichment_status` TEXT NOT NULL DEFAULT 'NOT_ATTEMPTED',
                        `spotify_enrichment_error` TEXT,
                        `spotify_last_attempt` INTEGER,
                        `enrichment_status` TEXT NOT NULL DEFAULT 'PENDING',
                        `enrichment_error` TEXT,
                        `retry_count` INTEGER NOT NULL DEFAULT 0,
                        `last_enrichment_attempt` INTEGER,
                        `itunes_artist_image_url` TEXT,
                        `apple_music_url` TEXT,
                        `release_date_full` TEXT,
                        `deezer_artist_image_url` TEXT,
                        `lastfm_artist_image_url` TEXT,
                        `spotify_track_url` TEXT,
                        `preview_url` TEXT,
                        `album_art_source` TEXT NOT NULL DEFAULT 'NONE',
                        `cache_timestamp` INTEGER NOT NULL,
                        `cache_version` INTEGER NOT NULL DEFAULT 1,
                        FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """,
                    )
                    db.execSQL(
                        """
                    INSERT INTO enriched_metadata_v41
                    SELECT
                        id, track_id, musicbrainz_recording_id, musicbrainz_artist_id,
                        musicbrainz_release_id, musicbrainz_release_group_id, album_title,
                        release_date, release_year, release_type, album_art_url,
                        album_art_url_small, album_art_url_large, artist_name, artist_country,
                        artist_type, track_duration_ms, isrc,
                        COALESCE(tags, '[]'),
                        COALESCE(genres, '[]'),
                        genre_source, record_label, audio_features_json, spotify_id,
                        spotify_artist_id, spotify_artist_ids, spotify_verified_artist,
                        spotify_artist_image_url, spotify_preview_url, reccobeats_id,
                        audio_features_source, spotify_enrichment_status, spotify_enrichment_error,
                        spotify_last_attempt, enrichment_status, enrichment_error, retry_count,
                        last_enrichment_attempt, itunes_artist_image_url, apple_music_url,
                        release_date_full, deezer_artist_image_url, lastfm_artist_image_url,
                        spotify_track_url, preview_url, album_art_source, cache_timestamp, cache_version
                    FROM enriched_metadata
                """,
                    )
                    db.execSQL("DROP TABLE enriched_metadata")
                    db.execSQL("ALTER TABLE enriched_metadata_v41 RENAME TO enriched_metadata")
                    db.execSQL("CREATE UNIQUE INDEX `index_enriched_metadata_track_id` ON `enriched_metadata` (`track_id`)")
                    db.execSQL(
                        "CREATE INDEX `index_enriched_metadata_musicbrainz_recording_id` ON `enriched_metadata` (`musicbrainz_recording_id`)",
                    )
                    db.execSQL("CREATE INDEX `index_enriched_metadata_enrichment_status` ON `enriched_metadata` (`enrichment_status`)")
                    db.execSQL("PRAGMA foreign_keys = ON")

                    Log.i(TAG, "Migration from version 40 to 41 completed successfully")
                }
            }

        /**
         * Migration from version 41 to 42.
         *
         * Adds isGamificationEnabled to user_preferences.
         */
        val MIGRATION_41_42 =
            object : DriverCompatMigration(41, 42) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 41 to 42 - Adding isGamificationEnabled")

                    db.execSQL(
                        """
                    ALTER TABLE user_preferences 
                    ADD COLUMN isGamificationEnabled INTEGER NOT NULL DEFAULT 1
                """,
                    )

                    Log.i(TAG, "Migration from version 41 to 42 completed successfully")
                }
            }

        /**
         * Migration from version 42 to 43.
         *
         * Backfills newly-added music apps into app_preferences for existing users.
         * Uses INSERT OR IGNORE so any app the user has already customised
         * (enabled, disabled, blocked) is left completely untouched.
         *
         * Additive-only: no existing rows are modified or deleted.
         *
         * Apps added in this migration:
         * - com.vivi.vivimusic  (Vivi Music — open-source YouTube Music client)
         */
        val MIGRATION_42_43 =
            object : DriverCompatMigration(42, 43) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 42 to 43 - Backfilling new music apps")
                    val currentTime = System.currentTimeMillis()

                    val newApps =
                        listOf(
                            Triple("com.vivi.vivimusic", "Vivi Music", "MUSIC"),
                            // Add future new apps here in subsequent migrations
                        )

                    newApps.forEach { (pkg, name, cat) ->
                        db.execSQL(
                            """
                        INSERT OR IGNORE INTO app_preferences
                        (packageName, displayName, isEnabled, isUserAdded, isBlocked, category, addedAt)
                        VALUES ('$pkg', '$name', 1, 0, 0, '$cat', $currentTime)
                    """,
                        )
                    }

                    Log.i(
                        TAG,
                        "Migration from version 42 to 43 completed — inserted ${newApps.size} new app(s) (skipped if already present)",
                    )
                }
            }

        /**
         * Migration from version 43 to 44.
         *
         * Two additive-only changes, no existing data modified:
         *
         * 1. Adds [pauseTrackingOnLowBattery] to user_preferences.
         *    Default is 1 (true) to preserve existing behaviour for all upgrading users.
         *    Users can change this in Settings → Music Tracking.
         *
         * 2. Adds three ECDH pairing columns to desktop_pairing_sessions that were added
         *    to [DesktopPairingSession] entity but never migrated:
         *    - phone_public_key   : phone's P-256 public key (base64url SPKI)
         *    - desktop_public_key : desktop's P-256 public key received from QR
         *    - token_version      : rotation counter, starts at 0
         */
        val MIGRATION_43_44 =
            object : DriverCompatMigration(43, 44) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 43 to 44")

                    // 1. user_preferences: add pauseTrackingOnLowBattery
                    db.execSQL(
                        """
                    ALTER TABLE user_preferences
                    ADD COLUMN pauseTrackingOnLowBattery INTEGER NOT NULL DEFAULT 1
                """,
                    )

                    // 2. desktop_pairing_sessions: add ECDH key columns
                    db.execSQL(
                        """
                    ALTER TABLE desktop_pairing_sessions
                    ADD COLUMN phone_public_key TEXT DEFAULT NULL
                """,
                    )
                    db.execSQL(
                        """
                    ALTER TABLE desktop_pairing_sessions
                    ADD COLUMN desktop_public_key TEXT DEFAULT NULL
                """,
                    )
                    db.execSQL(
                        """
                    ALTER TABLE desktop_pairing_sessions
                    ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0
                """,
                    )

                    Log.i(TAG, "Migration from version 43 to 44 completed successfully")
                }
            }

        /**
         * Migration from version 44 to 45.
         *
         * Originally added ECDH key exchange fields (phone_public_key, desktop_public_key,
         * token_version) to desktop_pairing_sessions, but those columns were already
         * added in MIGRATION_43_44. This migration is now a safe no-op that checks
         * whether each column already exists before attempting to add it, preventing
         * "duplicate column name" crashes for users upgrading through 43→44→45.
         */
        val MIGRATION_44_45 =
            object : DriverCompatMigration(44, 45) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 44 to 45 - ECDH key exchange fields (idempotent)")

                    val existingColumns = mutableSetOf<String>()
                    db.query("PRAGMA table_info(desktop_pairing_sessions)").use { cursor ->
                        val nameIndex = cursor.getColumnIndex("name")
                        while (cursor.moveToNext()) {
                            existingColumns.add(cursor.getString(nameIndex))
                        }
                    }

                    if (!existingColumns.contains("phone_public_key")) {
                        db.execSQL("ALTER TABLE desktop_pairing_sessions ADD COLUMN phone_public_key TEXT DEFAULT NULL")
                    }
                    if (!existingColumns.contains("desktop_public_key")) {
                        db.execSQL("ALTER TABLE desktop_pairing_sessions ADD COLUMN desktop_public_key TEXT DEFAULT NULL")
                    }
                    if (!existingColumns.contains("token_version")) {
                        db.execSQL("ALTER TABLE desktop_pairing_sessions ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0")
                    }

                    Log.i(TAG, "Migration from version 44 to 45 completed successfully")
                }
            }

        /**
         * Migration from version 45 to 46.
         * Add indexes on enriched_metadata for spotify_id, spotify_artist_id,
         * and spotify_enrichment_status to speed up enrichment lookups.
         */
        val MIGRATION_45_46 =
            object : DriverCompatMigration(45, 46) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 45 to 46 - Add spotify indexes to enriched_metadata")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_enriched_metadata_spotify_id ON enriched_metadata(spotify_id)")
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_enriched_metadata_spotify_artist_id ON enriched_metadata(spotify_artist_id)",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_enriched_metadata_spotify_enrichment_status ON enriched_metadata(spotify_enrichment_status)",
                    )
                    Log.i(TAG, "Migration from version 45 to 46 completed successfully")
                }
            }

        val MIGRATION_46_47 =
            object : DriverCompatMigration(46, 47) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 46 to 47 - Remove redundant timestamp index")
                    db.execSQL("DROP INDEX IF EXISTS index_listening_events_timestamp")
                    Log.i(TAG, "Migration from version 46 to 47 completed successfully")
                }
            }

        val MIGRATION_47_48 =
            object : DriverCompatMigration(47, 48) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 47 to 48 - Add lastWeeklyReminderShown to user_preferences")
                    db.execSQL("ALTER TABLE user_preferences ADD COLUMN lastWeeklyReminderShown TEXT")
                    Log.i(TAG, "Migration from version 47 to 48 completed successfully")
                }
            }

        val MIGRATION_48_49 =
            object : DriverCompatMigration(48, 49) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 48 to 49 - Add youtube_id column to tracks")
                    db.execSQL("ALTER TABLE tracks ADD COLUMN youtube_id TEXT")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_tracks_youtube_id ON tracks(youtube_id)")
                    Log.i(TAG, "Migration from version 48 to 49 completed successfully")
                }
            }

        /**
         * Migration from version 49 to 50.
         *
         * Adds the content_fingerprint column to listening_events. This is the
         * foundation of the automatic import reconciliation pipeline (Layer 1):
         * a deterministic SHA-256 of (source|track_id|timestamp|playDuration|
         * endTimestamp) that makes re-importing the same data a complete no-op,
         * closing the play-count inflation loophole.
         *
         * Existing rows are left NULL — they keep working via the temporal
         * dedup fallback (Layer 2). New inserts compute the fingerprint
         * automatically inside the dedup insert path.
         */
        val MIGRATION_49_50 =
            object : DriverCompatMigration(49, 50) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 49 to 50 - Add content_fingerprint to listening_events")
                    db.execSQL("ALTER TABLE listening_events ADD COLUMN content_fingerprint TEXT DEFAULT NULL")
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS index_listening_events_content_fingerprint ON listening_events(content_fingerprint)",
                    )
                    Log.i(TAG, "Migration from version 49 to 50 completed successfully")
                }
            }

        /**
         * Migration from version 50 to 51: Add lastSpotlightStoryViewed to user_preferences.
         * Tracks which Spotlight story period the user has already viewed, so the
         * home-screen ring can switch from colored (new) to gray (viewed).
         */
        val MIGRATION_50_51 =
            object : DriverCompatMigration(50, 51) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 50 to 51 - Add lastSpotlightStoryViewed to user_preferences")
                    db.execSQL("ALTER TABLE user_preferences ADD COLUMN lastSpotlightStoryViewed TEXT DEFAULT NULL")
                    Log.i(TAG, "Migration from version 50 to 51 completed successfully")
                }
            }

        /**
         * Column list shared by every schema-51 variant of user_preferences.
         * Used by MIGRATION_51_52 to copy data across the table rebuild.
         */
        private val USER_PREFERENCES_SHARED_COLUMNS =
            listOf(
                "id",
                "theme",
                "notifications",
                "spotifyLinked",
                "extendedAudioAnalysis",
                "mergeAlternateVersions",
                "filterPodcasts",
                "filterAudiobooks",
                "hasSeenHistoryCoachMark",
                "hasSeenSpotlightTutorial",
                "hasSeenStatsSortTutorial",
                "hasSeenStatsItemClickTutorial",
                "lastWeeklyReminderShown",
                "lastMonthlyReminderShown",
                "lastYearlyReminderShown",
                "lastAllTimeReminderShown",
                "spotifyApiOnlyMode",
                "spotifyImportCursor",
                "lastSpotifyImportTimestamp",
                "lastfmUsername",
                "lastfmConnected",
                "lastfmSyncFrequency",
                "smartChallengeNotifHour",
                "smartChallengeNotifCalcTime",
                "isGamificationEnabled",
                "pauseTrackingOnLowBattery",
            )

        /**
         * Migration from version 51 to 52: Reconcile the two divergent schema-51 lineages.
         *
         * Two different schema-51 variants shipped: public 4.8.2 (identity hash 37ba3299…,
         * column `lastViewedSpotlightPeriod`) and internal (hash 0f666133…, column
         * `lastSpotlightStoryViewed`). Both are DB version 51, so without this migration
         * Room detects an identity-hash mismatch for cross-lineage upgraders and crashes
         * on first DB open.
         *
         * The migration probes the actual table shape with PRAGMA (never assumes):
         *  - public/unknown shape → full rebuild into the canonical 52 shape. The public
         *    story-viewed flag is intentionally dropped (incompatible key format, cosmetic
         *    only — no listening data lives in this table).
         *  - canonical shape → no-op.
         *
         * Rebuild = CREATE + INSERT…SELECT + DROP + RENAME because minSdk-26 SQLite has
         * no DROP COLUMN. Runs inside Room's migration transaction (crash = rollback).
         */
        val MIGRATION_51_52 =
            object : DriverCompatMigration(51, 52) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 51 to 52 - Reconcile schema-51 lineages (user_preferences)")

                    val columns = mutableListOf<String>()
                    db.query("PRAGMA table_info(user_preferences)").use { cursor ->
                        val nameIndex = cursor.getColumnIndex("name")
                        while (cursor.moveToNext()) {
                            columns.add(cursor.getString(nameIndex))
                        }
                    }

                    val hasPublicColumn = "lastViewedSpotlightPeriod" in columns
                    val hasCanonicalColumn = "lastSpotlightStoryViewed" in columns
                    Log.i(
                        TAG,
                        "Schema-51 shape probe: columns=${columns.size}, " +
                            "lastViewedSpotlightPeriod=$hasPublicColumn, " +
                            "lastSpotlightStoryViewed=$hasCanonicalColumn",
                    )

                    if (hasCanonicalColumn && !hasPublicColumn) {
                        // Internal lineage: already the canonical 52 shape — no-op.
                        Log.i(TAG, "Canonical shape detected; migration 51→52 is a no-op")
                    } else {
                        // Public 4.8.2 lineage or unknown shape: rebuild into canonical.
                        Log.i(TAG, "Rebuilding user_preferences into canonical schema-52 shape")
                        rebuildUserPreferencesToCanonical(db)
                    }
                    Log.i(TAG, "Migration from version 51 to 52 completed successfully")
                }
            }

        /**
         * Rebuilds user_preferences into the canonical schema-52 shape (CREATE statement
         * copied verbatim from Room's exported schema JSON — never hand-tuned), copying
         * all lineage-shared columns. The table has no indices, so only the table itself
         * is recreated. Safe on minSdk-26 SQLite.
         */
        private fun rebuildUserPreferencesToCanonical(db: SupportSQLiteDatabase) {
            val sharedColumns = USER_PREFERENCES_SHARED_COLUMNS.joinToString(", ")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `user_preferences_new` (`id` INTEGER NOT NULL, `theme` TEXT NOT NULL, `notifications` INTEGER NOT NULL, `spotifyLinked` INTEGER NOT NULL, `extendedAudioAnalysis` INTEGER NOT NULL, `mergeAlternateVersions` INTEGER NOT NULL, `filterPodcasts` INTEGER NOT NULL, `filterAudiobooks` INTEGER NOT NULL, `hasSeenHistoryCoachMark` INTEGER NOT NULL, `hasSeenSpotlightTutorial` INTEGER NOT NULL, `hasSeenStatsSortTutorial` INTEGER NOT NULL, `hasSeenStatsItemClickTutorial` INTEGER NOT NULL, `lastWeeklyReminderShown` TEXT, `lastMonthlyReminderShown` TEXT, `lastYearlyReminderShown` TEXT, `lastAllTimeReminderShown` TEXT, `spotifyApiOnlyMode` INTEGER NOT NULL, `spotifyImportCursor` TEXT, `lastSpotifyImportTimestamp` INTEGER, `lastfmUsername` TEXT, `lastfmConnected` INTEGER NOT NULL, `lastfmSyncFrequency` TEXT NOT NULL, `smartChallengeNotifHour` INTEGER, `smartChallengeNotifCalcTime` INTEGER, `isGamificationEnabled` INTEGER NOT NULL, `pauseTrackingOnLowBattery` INTEGER NOT NULL, `lastSpotlightStoryViewed` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL("INSERT INTO user_preferences_new ($sharedColumns) SELECT $sharedColumns FROM user_preferences")
            db.execSQL("DROP TABLE user_preferences")
            db.execSQL("ALTER TABLE user_preferences_new RENAME TO user_preferences")
        }

        /**
         * Migration from version 52 to 53: index tracks.musicbrainz_id.
         *
         * [me.avinas.tempo.data.repository.TrackResolver] looks tracks up by
         * musicbrainz_id before falling back to title/artist. Without this index
         * that lookup is a full scan of `tracks`, and it runs once per unique
         * track during a Last.fm import (tens of thousands of times for a large
         * history).
         *
         * Index-only change: no data is touched. `IF NOT EXISTS` keeps it
         * idempotent if a device already has the index from a partial upgrade.
         */
        val MIGRATION_52_53 =
            object : DriverCompatMigration(52, 53) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 52 to 53 - index tracks.musicbrainz_id")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_musicbrainz_id ON tracks(musicbrainz_id)")
                    Log.i(TAG, "Migration from version 52 to 53 completed successfully")
                }
            }

        /**
         * Migration from version 53 to 54: deduplicate daily challenges by (challenge_id, date)
         * and add banked_challenge_xp column.
         *
         * Keeps the highest-progress row (completed first, then progress, then highest id) before
         * creating the unique index to prevent duplicate XP accumulation.
         *
         * Avoids ROW_NUMBER() window functions because SQLite 3.25+ is required, but Android 8.0-9
         * (minSdk 26) ships SQLite 3.18-3.22. A correlated EXISTS is used instead for compatibility.
         * Steps are idempotent to survive interrupted migrations or replays.
         */
        val MIGRATION_53_54 =
            object : DriverCompatMigration(53, 54) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 53 to 54 - challenge dedupe + banked_challenge_xp")
                    db.execSQL(
                        """
                        DELETE FROM daily_challenges
                        WHERE EXISTS (
                            SELECT 1 FROM daily_challenges AS better
                            WHERE better.challenge_id = daily_challenges.challenge_id
                              AND better.date = daily_challenges.date
                              AND (
                                  better.is_completed > daily_challenges.is_completed
                                  OR (better.is_completed = daily_challenges.is_completed
                                      AND (
                                          better.current_progress > daily_challenges.current_progress
                                          OR (better.current_progress = daily_challenges.current_progress
                                              AND better.id > daily_challenges.id)
                                      )
                                  )
                              )
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS index_daily_challenges_challenge_id_date " +
                            "ON daily_challenges(challenge_id, date)",
                    )

                    // Check column existence first for migration idempotency.
                    val userLevelColumns = mutableSetOf<String>()
                    db.query("PRAGMA table_info(user_level)").use { cursor ->
                        val nameIndex = cursor.getColumnIndex("name")
                        while (cursor.moveToNext()) {
                            userLevelColumns.add(cursor.getString(nameIndex))
                        }
                    }
                    if (!userLevelColumns.contains("banked_challenge_xp")) {
                        db.execSQL(
                            "ALTER TABLE user_level ADD COLUMN banked_challenge_xp INTEGER NOT NULL DEFAULT 0",
                        )
                    } else {
                        Log.i(TAG, "user_level.banked_challenge_xp already present; skipping ALTER")
                    }
                    Log.i(TAG, "Migration from version 53 to 54 completed successfully")
                }
            }

        /**
         * Migration from version 54 to 55: deduplicates listening_events by (session_id, track_id, timestamp).
         * Retains the earliest row (MIN id) where play duration was accurately captured before any re-save.
         */
        val MIGRATION_54_55 =
            object : DriverCompatMigration(54, 55) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 54 to 55 - listening_events session dedupe")
                    db.execSQL(
                        """
                        DELETE FROM listening_events
                        WHERE session_id IS NOT NULL
                          AND id NOT IN (
                              SELECT MIN(id) FROM listening_events
                              WHERE session_id IS NOT NULL
                              GROUP BY session_id, track_id, timestamp
                          )
                        """.trimIndent(),
                    )
                    Log.i(TAG, "Migration from version 54 to 55 completed successfully")
                }
            }

        /**
         * Migration from version 55 to 58: every unreleased schema step, applied as one.
         *
         * Schema 55 is what v4.8.11 shipped and is still the newest schema any install can be
         * sitting on -- 56, 57 and 58 were only ever built locally. The three original steps
         * (55->56 detected_apps, 56->57 tz_offset_minutes, 57->58 hideStreaks) are therefore
         * folded into this single migration. Nothing that shipped is removed: every schema a
         * user can actually be at still has an unbroken path to the current one.
         *
         * The three bodies are kept verbatim and in their original order; only the control flow
         * differs. Each original could `return` early once its column existed, because each was
         * the last thing its version had to do. Concatenated they cannot: a `return` after the
         * tz_offset_minutes probe would skip the hideStreaks column entirely, and Room would
         * then refuse to open the database because the live table no longer matches the
         * TableInfo it expects. So each step is guarded on its own, and an upgrade interrupted
         * part way through can be re-entered and still finish.
         *
         * No table or column is dropped: existing rows are only ever added to, and both
         * backfills are re-runnable.
         */
        val MIGRATION_55_58 =
            object : DriverCompatMigration(55, 58) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 55 to 58")

                    // --- 55 -> 56: the default-deny detected-apps inbox ----------------------
                    //
                    // Tracking moved from "track everything unless blocklisted" to "track only
                    // allowlisted apps". Without a record of what got rejected, a user whose
                    // niche player silently stops tracking has no way to discover why. The table
                    // is seeded from the package names already present in listening history so
                    // apps people actually used reappear in the inbox with an Allow button
                    // instead of vanishing.
                    //
                    // Import markers ("...import...", "desktop:", Last.fm) share the `source`
                    // column but are not app packages, so they are excluded -- only dotted,
                    // non-import sources are seeded.
                    //
                    // Must match the Room-exported schema (58.json) character for character in
                    // structure: Room validates the live table against the expected TableInfo at
                    // open time and throws IllegalStateException on any drift.
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `detected_apps` (" +
                            "`packageName` TEXT NOT NULL, " +
                            "`lastTitle` TEXT DEFAULT NULL, " +
                            "`lastArtist` TEXT DEFAULT NULL, " +
                            "`detectionCount` INTEGER NOT NULL DEFAULT 1, " +
                            "`firstSeenAt` INTEGER NOT NULL DEFAULT 0, " +
                            "`lastSeenAt` INTEGER NOT NULL DEFAULT 0, " +
                            "PRIMARY KEY(`packageName`))",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_detected_apps_lastSeenAt` " +
                            "ON `detected_apps` (`lastSeenAt`)",
                    )

                    // Seed the inbox from real usage so an upgrade never silently drops a player.
                    // `INSERT OR IGNORE` against the packageName primary key keeps this
                    // re-runnable after an interrupted upgrade.
                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO detected_apps
                            (packageName, lastTitle, lastArtist, detectionCount, firstSeenAt, lastSeenAt)
                        SELECT
                            source,
                            NULL,
                            NULL,
                            COUNT(*),
                            MIN(timestamp),
                            MAX(timestamp)
                        FROM listening_events
                        WHERE source IS NOT NULL
                          AND source LIKE '%.%'
                          AND source NOT LIKE '%import%'
                          AND source NOT LIKE 'desktop:%'
                          AND source NOT LIKE '%lastfm%'
                          AND source NOT LIKE '%last.fm%'
                        GROUP BY source
                        """.trimIndent(),
                    )

                    // --- 56 -> 57: freeze the timezone each play happened in -----------------
                    //
                    // Every streak, timing badge and day/hour bucket was derived with SQLite's
                    // `'localtime'` modifier, which renders *all* history through the device's
                    // current offset. A trip therefore rewrote the past: UK evening plays became
                    // 00:00-05:00 Thailand time, listening days collapsed into each other, a
                    // 110-day streak read as 40, and night-owl badges were awarded on landing and
                    // taken away on the flight home. The offset a play actually happened in is
                    // now stored per row, so history renders the same wherever the phone is and
                    // only future plays can move the day boundary.
                    //
                    // `ADD COLUMN` has no `IF NOT EXISTS`, and a second `ALTER` would abort the
                    // whole upgrade, so the column is probed first.
                    if (!db.hasColumn("listening_events", "tz_offset_minutes")) {
                        db.execSQL(
                            "ALTER TABLE listening_events ADD COLUMN tz_offset_minutes INTEGER DEFAULT NULL",
                        )
                    }

                    // Backfilled whenever rows are still NULL, not only when the column was just
                    // added: a run killed between the ALTER and the UPDATE would otherwise leave
                    // every row NULL, and a NULL renders through the offset the phone is in
                    // *now* -- the exact bug this column exists to fix. Existing rows get exactly
                    // the offset `'localtime'` would have resolved for them, derived per row from
                    // the same OS zone rules, DST included, so nothing shifts at the upgrade:
                    // `strftime('%s', <local wall clock>)` re-reads that wall clock as if it were
                    // UTC, so the difference from the raw epoch is the offset. Scoped to NULL
                    // rows, so it is idempotent and a re-entry finishes what was missed.
                    db.execSQL(
                        """
                        UPDATE listening_events
                        SET tz_offset_minutes = (
                            strftime('%s', datetime(timestamp / 1000, 'unixepoch', 'localtime'))
                                - timestamp / 1000
                        ) / 60
                        WHERE tz_offset_minutes IS NULL
                        """.trimIndent(),
                    )

                    // --- 57 -> 58: hide-streaks display preference ---------------------------
                    //
                    // Defaults to 0, so nobody upgrading sees a streak disappear because of the
                    // update -- only someone who turns the setting on does. Probed so an
                    // interrupted upgrade can be re-entered.
                    if (!db.hasColumn("user_preferences", "hideStreaks")) {
                        db.execSQL(
                            "ALTER TABLE user_preferences ADD COLUMN hideStreaks INTEGER NOT NULL DEFAULT 0",
                        )
                    }

                    Log.i(TAG, "Migration from version 55 to 58 completed successfully")
                }
            }

        /**
         * 58 -> 59: remember where each artist portrait came from.
         *
         * Artists could previously only get a portrait from an automatic source, and every
         * enrichment pass was free to overwrite it. The new column records the provenance:
         * `USER_SELECTED` locks the row against those automatic writers, `USER_RESET` marks
         * the user handing control back so an in-flight enrichment cannot restore the old
         * manual portrait, and every other value keeps the usual priority ordering.
         *
         * Existing rows default to `NONE`, which preserves the previous behaviour exactly:
         * anything already stored stays eligible to be replaced by a better automatic source.
         *
         * The probe keeps this re-enterable after an interrupted upgrade -- `ALTER TABLE ...
         * ADD COLUMN` has no `IF NOT EXISTS` form.
         *
         * This step also drops `index_tracks_title_lower`, the NOCASE index on `tracks.title`
         * that earlier builds created in `MIGRATION_8_9`. `@Index` cannot express a collation, so
         * the Track entity never declared it, and Room compares the **whole index set** when it
         * validates `tracks` after an upgrade: the leftover index made that validation throw
         * "Migration didn't properly handle: tracks(...)" on open. The lookups it served now scan;
         * see docs/PERFORMANCE_AUDIT.md #1.
         */
        val MIGRATION_58_59 =
            object : DriverCompatMigration(58, 59) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 58 to 59")

                    if (!db.hasColumn("artists", "image_art_source")) {
                        db.execSQL(
                            "ALTER TABLE `artists` ADD COLUMN `image_art_source` TEXT NOT NULL DEFAULT 'NONE'",
                        )
                    }

                    // Undeclared index left behind by older 8 -> 9 upgrades; see the note above.
                    // IF EXISTS keeps this re-enterable and a no-op on fresh installs.
                    db.execSQL("DROP INDEX IF EXISTS `index_tracks_title_lower`")

                    Log.i(TAG, "Migration from version 58 to 59 completed successfully")
                }
            }

        /**
         * 59 -> 60: ListenBrainz import metadata table + ListenBrainz preferences on user_preferences.
         */
        val MIGRATION_59_60 =
            object : DriverCompatMigration(59, 60) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    Log.i(TAG, "Starting migration from version 59 to 60")

                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `listenbrainz_import_metadata` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `listenbrainz_username` TEXT NOT NULL,
                            `import_mode` TEXT NOT NULL,
                            `import_tier` TEXT NOT NULL,
                            `active_track_threshold` INTEGER NOT NULL,
                            `recent_months_included` INTEGER NOT NULL,
                            `total_listens_found` INTEGER NOT NULL,
                            `earliest_listen` INTEGER,
                            `latest_listen` INTEGER,
                            `status` TEXT NOT NULL,
                            `current_max_ts` INTEGER,
                            `pages_fetched` INTEGER NOT NULL,
                            `listens_processed` INTEGER NOT NULL,
                            `events_imported` INTEGER NOT NULL,
                            `tracks_created` INTEGER NOT NULL,
                            `artists_created` INTEGER NOT NULL,
                            `listens_archived` INTEGER NOT NULL,
                            `duplicates_skipped` INTEGER NOT NULL,
                            `last_sync_cursor` INTEGER,
                            `last_sync_timestamp` INTEGER,
                            `import_started_at` INTEGER NOT NULL,
                            `import_completed_at` INTEGER,
                            `error_message` TEXT
                        )
                        """.trimIndent(),
                    )

                    if (!db.hasColumn("user_preferences", "listenbrainzUsername")) {
                        db.execSQL(
                            "ALTER TABLE `user_preferences` ADD COLUMN `listenbrainzUsername` TEXT DEFAULT NULL",
                        )
                    }
                    if (!db.hasColumn("user_preferences", "listenbrainzConnected")) {
                        db.execSQL(
                            "ALTER TABLE `user_preferences` ADD COLUMN `listenbrainzConnected` INTEGER NOT NULL DEFAULT 0",
                        )
                    }
                    if (!db.hasColumn("user_preferences", "listenbrainzSyncFrequency")) {
                        db.execSQL(
                            "ALTER TABLE `user_preferences` ADD COLUMN `listenbrainzSyncFrequency` TEXT NOT NULL DEFAULT 'NONE'",
                        )
                    }

                    db.execSQL("DROP INDEX IF EXISTS `index_tracks_title_lower`")

                    Log.i(TAG, "Migration from version 59 to 60 completed successfully")
                }
            }

        /**
         * Migration from version 60 to 61: Add track_segment_replays table for segment-level
         * replay heatmaps (favorite chorus/section replays without inflating full-song plays).
         */
        val MIGRATION_60_61 =
            object : DriverCompatMigration(60, 61) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `track_segment_replays` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `track_id` INTEGER NOT NULL,
                            `start_ms` INTEGER NOT NULL,
                            `end_ms` INTEGER NOT NULL,
                            `replay_count` INTEGER NOT NULL DEFAULT 1,
                            `session_count` INTEGER NOT NULL DEFAULT 1,
                            `last_replayed_at` INTEGER NOT NULL DEFAULT 0,
                            FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_track_segment_replays_track_id` " +
                            "ON `track_segment_replays` (`track_id`)",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_track_segment_replays_track_id_replay_count` " +
                            "ON `track_segment_replays` (`track_id`, `replay_count`)",
                    )
                    db.execSQL("DROP INDEX IF EXISTS `index_tracks_title_lower`")
                    Log.i(TAG, "Migration from version 60 to 61 completed successfully")
                }
            }

        /**
         * All migrations in order.
         */
        val ALL_MIGRATIONS =
            arrayOf(
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
                MIGRATION_17_18,
                MIGRATION_18_19,
                MIGRATION_19_20,
                MIGRATION_20_21,
                MIGRATION_21_22,
                MIGRATION_22_23,
                MIGRATION_23_24,
                MIGRATION_24_25,
                MIGRATION_25_26,
                MIGRATION_26_27,
                MIGRATION_27_28,
                MIGRATION_28_29,
                MIGRATION_29_30,
                MIGRATION_30_31,
                MIGRATION_31_32,
                MIGRATION_32_33, // User known artists for smart rename
                MIGRATION_33_34, // Daily challenges gamification
                MIGRATION_34_35, // Anti-gaming: volume_level on listening_events
                MIGRATION_35_36, // Gamification: add is_acknowledged to badges
                MIGRATION_36_37, // Fix: add genre_source column to enriched_metadata
                MIGRATION_37_38, // Desktop Satellite: add desktop_pairing_sessions table
                MIGRATION_38_39, // Desktop Satellite v2: add desktop_ip / desktop_port
                MIGRATION_39_40, // Fix: add smartChallengeNotifHour / smartChallengeNotifCalcTime to user_preferences
                MIGRATION_40_41, // Fix: non-UNIQUE indices on artists/albums, nullable tags/genres in enriched_metadata
                MIGRATION_41_42, // Add isGamificationEnabled to user_preferences
                MIGRATION_42_43, // Backfill Vivi Music & new open-source apps into app_preferences
                MIGRATION_43_44, // Add pauseTrackingOnLowBattery to user_preferences
                MIGRATION_44_45, // ECDH key exchange: add phone_public_key, desktop_public_key, token_version
                MIGRATION_45_46, // Add spotify indexes on enriched_metadata
                MIGRATION_46_47, // Remove redundant timestamp index
                MIGRATION_47_48, // Add lastWeeklyReminderShown to user_preferences
                MIGRATION_48_49, // Add youtube_id column to tracks
                MIGRATION_49_50, // Add content_fingerprint to listening_events (import idempotency)
                MIGRATION_50_51, // Add lastSpotlightStoryViewed to user_preferences (spotlight ring viewed state)
                MIGRATION_51_52, // Reconcile divergent schema-51 lineages (public 4.8.2 vs internal)
                MIGRATION_52_53, // Index tracks.musicbrainz_id (Last.fm/mbid track resolution)
                MIGRATION_53_54, // Unique daily_challenges(challenge_id,date) + user_level.banked_challenge_xp
                MIGRATION_54_55, // Dedupe listening_events by (session_id, track_id, timestamp)
                // 56, 57 and 58 were never released, so the three steps that would have built
                // them ship as one migration out of 55 -- the last schema v4.8.11 actually
                // shipped. See MIGRATION_55_58.
                MIGRATION_55_58, // detected_apps inbox + per-play tz offset + hide-streaks pref
                MIGRATION_58_59, // Artist artwork source + drop the undeclared tracks title index
                MIGRATION_59_60, // ListenBrainz import metadata + preferences
                MIGRATION_60_61, // Per-track segment replay heatmap buckets
            )
    }
}

/**
 * True when [table] already carries [column].
 *
 * Used by migrations that need to add a column so they can be re-entered after an interrupted
 * upgrade, since `ALTER TABLE ... ADD COLUMN` has no `IF NOT EXISTS` form.
 */
private fun SupportSQLiteDatabase.hasColumn(
    table: String,
    column: String,
): Boolean =
    query("PRAGMA table_info(`$table`)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            if (nameIndex >= 0 && cursor.getString(nameIndex) == column) return true
        }
        false
    }
