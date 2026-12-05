package me.avinas.tempo.data.enrichment

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.remote.lastfm.LastFmApi
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.utils.ArtistParser
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Enriches track metadata with Last.fm artist tags, genres, and artist image fallbacks.
 */
@Singleton
class LastFmEnrichmentService
    @Inject
    constructor(
        private val lastFmApi: LastFmApi,
        private val apiKeyStorage: LastFmApiKeyStorage,
        private val enrichedMetadataDao: EnrichedMetadataDao,
    ) {
        companion object {
            private const val TAG = "LastFmEnrichment"
            private const val RATE_LIMIT_DELAY_MS = 200L

            // Minimum tag count to consider a tag relevant
            private const val MIN_TAG_COUNT = 10

            // Maximum tags to store
            private const val MAX_TAGS = 10
        }

        /**
         * Result of Last.fm enrichment attempt.
         */
        sealed class LastFmResult {
            data class Success(
                val tags: List<String>,
                val genres: List<String>,
                val albumArtUrl: String? = null,
                val albumTitle: String? = null,
                val musicbrainzId: String? = null,
                val trackTitle: String? = null,
                val artistName: String? = null,
            ) : LastFmResult()

            object NotConfigured : LastFmResult()

            object TrackNotFound : LastFmResult()

            object AlreadyHasData : LastFmResult()

            data class Error(
                val message: String,
            ) : LastFmResult()
        }

        /** API key that was rejected with Pro Required / Suspended so we don't repeat doomed calls. */
        @Volatile
        private var blockedApiKey: String? = null

        /** True when a Last.fm API key is configured and not currently blocked. */
        fun isAvailable(): Boolean {
            val key = getApiKey()
            return key.isNotBlank() && key != blockedApiKey
        }

        private fun getApiKey(): String = apiKeyStorage.getApiKey().orEmpty()

        private fun checkBlockedResponse(
            apiKey: String,
            httpCode: Int,
            errorBody: String? = null,
            bodyErrorCode: Int? = null,
        ): Boolean {
            val blocked =
                bodyErrorCode == 33 ||
                    bodyErrorCode == 26 ||
                    bodyErrorCode == 10 ||
                    httpCode == 401 ||
                    (
                        httpCode == 403 &&
                            (
                                errorBody == null ||
                                    errorBody.contains("\"error\":33") ||
                                    errorBody.contains("\"error\": 33") ||
                                    errorBody.contains("\"error\":26") ||
                                    errorBody.contains("\"error\": 26") ||
                                    errorBody.contains("\"error\":10") ||
                                    errorBody.contains("\"error\": 10")
                            )
                    )
            if (blocked && blockedApiKey != apiKey) {
                blockedApiKey = apiKey
                Log.w(
                    TAG,
                    "Last.fm API key rejected (HTTP $httpCode, error=$bodyErrorCode); pausing Last.fm enrichment",
                )
            }
            return blocked
        }

        /**
         * Supplement existing metadata with Last.fm artist tags and genres.
         *
         * Artist-level only, deliberately: track-level genre data is unreliable on most music
         * APIs, artist genres are more consistent, and iTunes covers the track-level case.
         */
        suspend fun supplementMetadata(
            track: Track,
            existingMetadata: EnrichedMetadata,
        ): LastFmResult {
            if (!isAvailable()) {
                Log.d(TAG, "Last.fm API key not configured")
                return LastFmResult.NotConfigured
            }

            // Skip if we already have good genre/tag data
            if (existingMetadata.genres.isNotEmpty() && existingMetadata.tags.isNotEmpty()) {
                Log.d(TAG, "Track ${track.id} already has genre/tag data")
                return LastFmResult.AlreadyHasData
            }

            Log.d(TAG, "Fetching ARTIST-LEVEL genres for track ${track.id}: '${track.title}' by '${track.artist}'")

            // Skip if artist is unknown
            if (ArtistParser.isUnknownArtist(track.artist)) {
                Log.d(TAG, "Skipping Last.fm for track ${track.id}: artist is unknown")
                return LastFmResult.Error("Artist unknown")
            }

            val apiKey = getApiKey()

            try {
                // Directly fetch artist tags - skip track-level lookup
                // Track-level genre data is unreliable; use iTunes for that instead
                val artistResult = fetchArtistTags(track.artist, apiKey)

                if (artistResult is LastFmResult.Success) {
                    updateMetadataWithLastFm(track.id, existingMetadata, artistResult)
                    return artistResult
                }

                return LastFmResult.TrackNotFound
            } catch (e: CancellationException) {
                // Same rule as the import service: a broad catch must not turn a cancelled coroutine
                // into an ordinary error result, or the caller keeps working after cancellation.
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error fetching Last.fm artist data", e)
                return LastFmResult.Error(e.message ?: "Unknown error")
            }
        }

        /**
         * Look up track metadata directly from Last.fm for user-driven artwork selection.
         * Unlike [supplementMetadata], this does not write to the database or skip tracks
         * that already have genre/tag data.
         */
        suspend fun searchTrackInfo(title: String, artist: String): LastFmResult {
            if (!isAvailable()) return LastFmResult.NotConfigured
            if (ArtistParser.isUnknownArtist(artist)) {
                return LastFmResult.TrackNotFound
            }
            val apiKey = getApiKey()
            val initial = fetchTrackInfo(title, artist, apiKey)
            if (initial !is LastFmResult.TrackNotFound) return initial

            // When raw artist or title has featured guests or extra qualifiers,
            // retry with primary artist / cleaned title variants as fallback.
            // Strict cover identity matching still guards the result before display.
            val primaryArtist = ArtistParser.getPrimaryArtist(artist)
            val titleVariants = coverSearchTitleVariants(title)
            for (titleVariant in titleVariants) {
                if (!isAvailable()) break
                if (titleVariant == title && primaryArtist == artist) continue
                val fallback = fetchTrackInfo(titleVariant, primaryArtist, apiKey)
                if (fallback is LastFmResult.Success) return fallback
            }

            return LastFmResult.TrackNotFound
        }

        private suspend fun fetchTrackInfo(
            title: String,
            artist: String,
            apiKey: String,
        ): LastFmResult {
            try {
                val response =
                    lastFmApi.getTrackInfo(
                        track = title,
                        artist = artist,
                        apiKey = apiKey,
                        autocorrect = 0,
                    )

                if (!response.isSuccessful) {
                    val rawError =
                        if (response.code() == 403 || response.code() == 401) {
                            runCatching { response.errorBody()?.string() }.getOrNull()
                        } else {
                            null
                        }
                    checkBlockedResponse(apiKey, response.code(), rawError)
                    Log.e(TAG, "Last.fm track info failed: ${response.code()}")
                    return LastFmResult.Error("API error: ${response.code()}")
                }

                val trackResponse = response.body()

                // Check for error in response body
                if (trackResponse?.error != null) {
                    checkBlockedResponse(apiKey, response.code(), null, trackResponse.error)
                    Log.d(TAG, "Last.fm error: ${trackResponse.message}")
                    return LastFmResult.TrackNotFound
                }

                val trackInfo = trackResponse?.track
                if (trackInfo == null) {
                    Log.d(TAG, "No track info returned for '$title' by '$artist'")
                    return LastFmResult.TrackNotFound
                }

                // Extract tags and classify into genres vs general tags
                val allTags = trackInfo.getTagNames()
                val (genres, tags) = classifyTags(allTags)

                // Get album art if available
                val albumArtUrl = trackInfo.album?.getBestImageUrl()
                val albumTitle = trackInfo.album?.title

                Log.d(TAG, "Found Last.fm data for '$title': ${genres.size} genres, ${tags.size} tags")

                return LastFmResult.Success(
                    tags = tags.take(MAX_TAGS),
                    genres = genres.take(5),
                    albumArtUrl = albumArtUrl,
                    albumTitle = albumTitle,
                    musicbrainzId = trackInfo.mbid,
                    trackTitle = trackInfo.name,
                    artistName = trackInfo.artist?.name ?: trackInfo.album?.artist,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error fetching track info", e)
                return LastFmResult.Error(e.message ?: "Unknown error")
            }
        }

        /** Artist tags, trying each individual artist in the string until one returns tags. */
        private suspend fun fetchArtistTags(
            artistString: String,
            apiKey: String,
        ): LastFmResult {
            val allArtists = ArtistParser.getAllArtists(artistString)
            Log.d(TAG, "Fetching artist tags for artists: $allArtists")

            for (artist in allArtists) {
                if (apiKey == blockedApiKey) break
                val cleanArtist = ArtistParser.normalizeArtistName(artist)
                if (cleanArtist.isBlank()) continue

                try {
                    // Add rate limit delay between attempts
                    delay(RATE_LIMIT_DELAY_MS)

                    Log.d(TAG, "Trying artist tags for: '$cleanArtist'")

                    val response =
                        lastFmApi.getArtistTopTags(
                            artist = cleanArtist,
                            apiKey = apiKey,
                        )

                    if (!response.isSuccessful) {
                        val rawError =
                            if (response.code() == 403 || response.code() == 401) {
                                runCatching { response.errorBody()?.string() }.getOrNull()
                            } else {
                                null
                            }
                        Log.w(TAG, "Last.fm artist tags failed for '$cleanArtist': ${response.code()}")
                        if (checkBlockedResponse(apiKey, response.code(), rawError)) break
                        continue
                    }

                    val tagsResponse = response.body()

                    if (tagsResponse?.error != null) {
                        Log.d(TAG, "Last.fm artist error for '$cleanArtist': ${tagsResponse.message}")
                        if (checkBlockedResponse(apiKey, response.code(), null, tagsResponse.error)) break
                        continue
                    }

                    val tagList =
                        tagsResponse
                            ?.toptags
                            ?.tag
                            ?.filter { (it.count ?: 0) >= MIN_TAG_COUNT }
                            ?.mapNotNull { it.name }
                            ?: emptyList()

                    if (tagList.isNotEmpty()) {
                        val (genres, tags) = classifyTags(tagList)
                        Log.d(TAG, "Found Last.fm artist tags for '$cleanArtist': ${genres.size} genres, ${tags.size} tags")

                        return LastFmResult.Success(
                            tags = tags.take(MAX_TAGS),
                            genres = genres.take(5),
                            albumArtUrl = null,
                            albumTitle = null,
                            musicbrainzId = null,
                        )
                    }
                } catch (e: CancellationException) {
                    // Inside the per-artist loop: swallowing here would keep issuing requests
                    // after the coroutine was cancelled.
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error fetching artist tags for '$cleanArtist'", e)
                }
            }

            return LastFmResult.TrackNotFound
        }

        /**
         * Split Last.fm tags into genres and general tags. The tag list mixes proper genres
         * (rock, hip-hop) with descriptive tags (chill, female vocalist).
         */
        private fun classifyTags(tags: List<String>): Pair<List<String>, List<String>> {
            val genreKeywords =
                setOf(
                    // Main genres
                    "rock",
                    "pop",
                    "hip-hop",
                    "hip hop",
                    "rap",
                    "r&b",
                    "rnb",
                    "jazz",
                    "blues",
                    "country",
                    "folk",
                    "classical",
                    "electronic",
                    "edm",
                    "house",
                    "techno",
                    "metal",
                    "punk",
                    "indie",
                    "alternative",
                    "soul",
                    "funk",
                    "reggae",
                    "latin",
                    "world",
                    "ambient",
                    "new age",
                    "soundtrack",
                    "gospel",
                    // Sub-genres
                    "indie rock",
                    "indie pop",
                    "alt-rock",
                    "alternative rock",
                    "hard rock",
                    "classic rock",
                    "progressive rock",
                    "psychedelic rock",
                    "grunge",
                    "trap",
                    "lo-fi",
                    "lofi",
                    "drill",
                    "grime",
                    "boom bap",
                    "conscious hip-hop",
                    "deep house",
                    "progressive house",
                    "trance",
                    "dubstep",
                    "drum and bass",
                    "death metal",
                    "black metal",
                    "thrash metal",
                    "heavy metal",
                    "nu metal",
                    "post-punk",
                    "hardcore punk",
                    "pop punk",
                    "emo",
                    "neo-soul",
                    "contemporary r&b",
                    "quiet storm",
                    "bossa nova",
                    "samba",
                    "salsa",
                    "reggaeton",
                    "k-pop",
                    "j-pop",
                    "bollywood",
                    "indian",
                    "desi",
                    "indian hip-hop",
                    "desi hip-hop",
                    // Era/style
                    "80s",
                    "90s",
                    "2000s",
                    "00s",
                    "10s",
                    "oldies",
                    "retro",
                )

            val genres = mutableListOf<String>()
            val generalTags = mutableListOf<String>()

            for (tag in tags) {
                val normalizedTag = tag.lowercase().trim()
                if (genreKeywords.any { normalizedTag.contains(it) }) {
                    genres.add(tag)
                } else {
                    generalTags.add(tag)
                }
            }

            return Pair(genres, generalTags)
        }

        /**
         * Update metadata with Last.fm data, preserving existing data from other sources.
         */
        private suspend fun updateMetadataWithLastFm(
            trackId: Long,
            existingMetadata: EnrichedMetadata,
            lastFmResult: LastFmResult.Success,
        ) {
            val updatedMetadata =
                existingMetadata.copy(
                    // Only update genres if we don't have any
                    genres =
                        if (existingMetadata.genres.isEmpty()) {
                            lastFmResult.genres
                        } else {
                            existingMetadata.genres
                        },
                    // Only update tags if we don't have any
                    tags =
                        if (existingMetadata.tags.isEmpty()) {
                            lastFmResult.tags
                        } else {
                            existingMetadata.tags
                        },
                    // Only update album art if we don't have any
                    albumArtUrl = existingMetadata.albumArtUrl ?: lastFmResult.albumArtUrl,
                    // Only update album title if we don't have any
                    albumTitle = existingMetadata.albumTitle ?: lastFmResult.albumTitle,
                    // MusicBrainz ID from Last.fm (only if we don't have one)
                    musicbrainzRecordingId = existingMetadata.musicbrainzRecordingId ?: lastFmResult.musicbrainzId,
                    cacheTimestamp = System.currentTimeMillis(),
                )

            enrichedMetadataDao.upsertFromAutomaticEnrichment(updatedMetadata)

            // Only log as "Updated" if we actually added useful data
            if (lastFmResult.genres.isNotEmpty() || lastFmResult.tags.isNotEmpty()) {
                Log.i(
                    TAG,
                    "Updated track $trackId with Last.fm data: " +
                        "${lastFmResult.genres.size} genres, ${lastFmResult.tags.size} tags",
                )
            } else {
                Log.d(TAG, "Processed track $trackId via Last.fm (no new genres/tags)")
            }
        }

        /**
         * Artist image, used when Spotify has none. Tries each individual artist in [artistName]
         * until one has an image; returns the extralarge size, or null.
         */
        suspend fun fetchArtistImage(artistName: String): String? {
            if (!isAvailable()) {
                Log.d(TAG, "Last.fm API key not configured")
                return null
            }

            if (ArtistParser.isUnknownArtist(artistName)) {
                Log.d(TAG, "Skipping Last.fm artist image: artist is unknown")
                return null
            }

            val apiKey = getApiKey()
            val allArtists = ArtistParser.getAllArtists(artistName)

            Log.d(TAG, "Fetching artist image for artists: $allArtists")

            for (individualArtist in allArtists) {
                if (apiKey == blockedApiKey) break
                val cleanArtist = ArtistParser.normalizeArtistName(individualArtist)
                if (cleanArtist.isBlank()) continue

                Log.d(TAG, "Trying to fetch Last.fm image for: '$cleanArtist'")

                try {
                    delay(RATE_LIMIT_DELAY_MS)

                    val response =
                        lastFmApi.getArtistInfo(
                            artist = cleanArtist,
                            apiKey = apiKey,
                        )

                    if (!response.isSuccessful) {
                        val rawError =
                            if (response.code() == 403 || response.code() == 401) {
                                runCatching { response.errorBody()?.string() }.getOrNull()
                            } else {
                                null
                            }
                        Log.w(TAG, "Last.fm artist info failed for '$cleanArtist': ${response.code()}")
                        if (checkBlockedResponse(apiKey, response.code(), rawError)) break
                        continue
                    }

                    val artistResponse = response.body()

                    if (artistResponse?.error != null) {
                        Log.d(TAG, "Last.fm artist error for '$cleanArtist': ${artistResponse.message}")
                        if (checkBlockedResponse(apiKey, response.code(), null, artistResponse.error)) break
                        continue
                    }

                    val artistInfo = artistResponse?.artist
                    if (artistInfo == null) {
                        Log.d(TAG, "No artist info returned for '$cleanArtist'")
                        continue
                    }

                    // Get the best quality image
                    val imageUrl = artistInfo.getBestImageUrl()

                    if (imageUrl != null) {
                        Log.i(TAG, "Found Last.fm artist image for '$cleanArtist': $imageUrl")
                        return imageUrl
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error fetching artist image from Last.fm for '$cleanArtist'", e)
                }
            }

            Log.d(TAG, "No artist image available for any artist in '$artistName' on Last.fm")
            return null
        }

        /**
         * Result of MBID lookup from Last.fm.
         * Contains MusicBrainz IDs that can be used for faster/more accurate MusicBrainz lookups.
         */
        data class MbidLookupResult(
            val trackMbid: String? = null,
            val artistMbid: String? = null,
            val albumMbid: String? = null,
            val albumTitle: String? = null,
        ) {
            val hasAnyMbid: Boolean get() = trackMbid != null || artistMbid != null || albumMbid != null
        }

        /**
         * MusicBrainz IDs for a track, from Last.fm (present for popular tracks and linked
         * accounts). Called before MusicBrainz enrichment so it can fetch by ID instead of
         * searching: faster, more accurate, and it sidesteps fuzzy-match errors.
         */
        suspend fun fetchMbidsForTrack(
            title: String,
            artist: String,
        ): MbidLookupResult {
            if (!isAvailable()) {
                return MbidLookupResult()
            }

            val apiKey = getApiKey()
            val cleanArtist =
                ArtistParser.normalizeArtistName(
                    ArtistParser.getPrimaryArtist(artist),
                )

            if (cleanArtist.isBlank()) {
                return MbidLookupResult()
            }

            try {
                delay(RATE_LIMIT_DELAY_MS)

                val response =
                    lastFmApi.getTrackInfo(
                        track = title,
                        artist = cleanArtist,
                        apiKey = apiKey,
                    )

                if (!response.isSuccessful) {
                    val rawError =
                        if (response.code() == 403 || response.code() == 401) {
                            runCatching { response.errorBody()?.string() }.getOrNull()
                        } else {
                            null
                        }
                    checkBlockedResponse(apiKey, response.code(), rawError)
                    Log.d(TAG, "MBID lookup failed for '$title' by '$cleanArtist': ${response.code()}")
                    return MbidLookupResult()
                }

                val trackResponse = response.body()

                if (trackResponse?.error != null) {
                    checkBlockedResponse(apiKey, response.code(), null, trackResponse.error)
                    Log.d(TAG, "MBID lookup error: ${trackResponse.message}")
                    return MbidLookupResult()
                }

                val trackInfo = trackResponse?.track
                if (trackInfo == null) {
                    Log.d(TAG, "No track info for MBID lookup: '$title' by '$cleanArtist'")
                    return MbidLookupResult()
                }

                val result =
                    MbidLookupResult(
                        trackMbid = trackInfo.mbid?.takeIf { it.isNotBlank() },
                        artistMbid = trackInfo.artist?.mbid?.takeIf { it.isNotBlank() },
                        albumMbid = trackInfo.album?.mbid?.takeIf { it.isNotBlank() },
                        albumTitle = trackInfo.album?.title,
                    )

                if (result.hasAnyMbid) {
                    Log.d(
                        TAG,
                        "Found MBIDs from Last.fm for '$title': track=${result.trackMbid}, artist=${result.artistMbid}, album=${result.albumMbid}",
                    )
                }

                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching MBIDs from Last.fm", e)
                return MbidLookupResult()
            }
        }

        /**
         * Attach MBIDs from Last.fm to the metadata, so MusicBrainz can look them up by ID.
         * Null when Last.fm has no MBIDs for the track.
         */
        suspend fun preEnrichWithMbids(
            track: Track,
            existingMetadata: EnrichedMetadata,
        ): EnrichedMetadata? {
            // Skip if we already have MBIDs
            if (existingMetadata.musicbrainzRecordingId != null) {
                return null
            }

            val mbids = fetchMbidsForTrack(track.title, track.artist)

            if (!mbids.hasAnyMbid) {
                return null
            }

            // Update metadata with found MBIDs
            val updatedMetadata =
                existingMetadata.copy(
                    musicbrainzRecordingId = mbids.trackMbid ?: existingMetadata.musicbrainzRecordingId,
                    musicbrainzArtistId = mbids.artistMbid ?: existingMetadata.musicbrainzArtistId,
                    musicbrainzReleaseId = mbids.albumMbid ?: existingMetadata.musicbrainzReleaseId,
                    albumTitle = mbids.albumTitle ?: existingMetadata.albumTitle,
                )

            // Save the updated metadata
            enrichedMetadataDao.upsertFromAutomaticEnrichment(updatedMetadata)

            Log.i(TAG, "Pre-enriched track ${track.id} with Last.fm MBIDs")
            return updatedMetadata
        }
    }
