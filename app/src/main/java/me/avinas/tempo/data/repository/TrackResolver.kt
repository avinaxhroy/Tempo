package me.avinas.tempo.data.repository

import me.avinas.tempo.data.local.dao.TrackAliasDao
import me.avinas.tempo.data.local.entities.Track
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Layer 3 + Layer 4 of the import reconciliation pipeline.
 *
 * Centralizes track identity resolution so every import source resolves an
 * incoming play to the same existing track row using one consistent, scored
 * strategy — which is what lets Layer 2 (cross-source temporal reconciliation)
 * actually connect a Spotify play and a Last.fm scrobble as the same play.
 *
 * Resolution order (highest confidence first):
 *  1. spotifyId
 *  2. musicbrainzId
 *  3. youtubeId
 *  4. exact title + artist (case-insensitive)
 *  5. the alias recorded for that title + artist — a name the user renamed away
 *     or merged into another row
 *  6. fuzzy title + artist
 * If nothing matches, a new track is created.
 *
 * Layer 4 (metadata merge): when an incoming query matches an existing track,
 * any authoritative IDs the existing track is missing are backfilled — a value
 * is only ever filled in, never overwritten. This gradually enriches tracks
 * created by a lower-fidelity source (e.g. Last.fm) when a higher-fidelity
 * source (e.g. Spotify) later identifies the same song.
 */
@Singleton
class TrackResolver @Inject constructor(
    private val trackRepository: TrackRepository,
    private val trackAliasDao: TrackAliasDao
) {

    /** What an import knows about a track it wants to attach a play to. */
    data class Query(
        val title: String,
        val artist: String,
        val album: String? = null,
        val albumArtUrl: String? = null,
        val duration: Long? = null,
        val spotifyId: String? = null,
        val musicbrainzId: String? = null,
        val youtubeId: String? = null
    )

    /** The outcome of resolving a [Query]. */
    data class Resolution(
        val trackId: Long,
        val isNewTrack: Boolean,
        val track: Track
    )

    /** Resolve [query] to an existing track, or create one if none matches. */
    suspend fun resolve(query: Query, contentType: String = "MUSIC"): Resolution {
        // Blank IDs must be skipped: Last.fm returns mbid="" (not null) for non-MusicBrainz
        // tracks, and a WHERE musicbrainz_id = '' lookup collides with the first track that
        // also has an empty mbid — clubbing every empty-mbid scrobble onto one track row.
        query.spotifyId?.takeIf { it.isNotBlank() }?.let { id ->
            trackRepository.findBySpotifyId(id)?.let { return merge(it, query) }
        }
        query.musicbrainzId?.takeIf { it.isNotBlank() }?.let { id ->
            trackRepository.findByMusicBrainzId(id)?.let { return merge(it, query) }
        }
        query.youtubeId?.takeIf { it.isNotBlank() }?.let { id ->
            trackRepository.findByYoutubeId(id)?.let { return merge(it, query) }
        }
        trackRepository.findByTitleAndArtist(query.title, query.artist)?.let { return merge(it, query) }

        // A name the user renamed away or merged into another row still means that song.
        // Without this, every later import of the old title re-created the duplicate the
        // user had just cleaned up — and because the play then lands on a fresh track_id,
        // neither the content fingerprint nor Layer 2's per-track reconciliation can
        // recognise it as a repeat, so the play counts split for real.
        // Exact title first, alias second: a row that literally carries this title is the
        // better answer, which also means duplicates created before this step existed are
        // left alone rather than silently absorbed.
        trackAliasDao.findAliasTargetTrack(query.title, query.artist)?.let { return merge(it, query) }

        trackRepository.findByTitleAndArtistFuzzy(query.title, query.artist)?.let { return merge(it, query) }

        val cleanAlbum = query.album?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAlbumArtUrl = query.albumArtUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cleanSpotifyId = query.spotifyId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanYoutubeId = query.youtubeId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanMusicbrainzId = query.musicbrainzId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDuration = query.duration?.takeIf { it > 0L }

        val track = Track(
            title = query.title,
            artist = query.artist,
            album = cleanAlbum,
            duration = cleanDuration,
            albumArtUrl = cleanAlbumArtUrl,
            spotifyId = cleanSpotifyId,
            youtubeId = cleanYoutubeId,
            musicbrainzId = cleanMusicbrainzId,
            primaryArtistId = null,
            contentType = contentType
        )
        val newId = trackRepository.insert(track)
        return Resolution(newId, isNewTrack = true, track = track.copy(id = newId))
    }

    /** Layer 4 for one track: gap-fill only, never overwrite. */
    private suspend fun merge(existing: Track, query: Query): Resolution {
        var updated = existing
        var dirty = false

        val cleanSpotifyId = query.spotifyId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanMusicbrainzId = query.musicbrainzId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanYoutubeId = query.youtubeId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAlbum = query.album?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDuration = query.duration?.takeIf { it > 0L }

        if (cleanSpotifyId != null && existing.spotifyId.isNullOrBlank()) {
            updated = updated.copy(spotifyId = cleanSpotifyId)
            dirty = true
        }
        if (cleanMusicbrainzId != null && existing.musicbrainzId.isNullOrBlank()) {
            updated = updated.copy(musicbrainzId = cleanMusicbrainzId)
            dirty = true
        }
        if (cleanYoutubeId != null && existing.youtubeId.isNullOrBlank()) {
            trackRepository.updateYoutubeIdIfMissing(existing.id, cleanYoutubeId)
            updated = updated.copy(youtubeId = cleanYoutubeId)
        }
        if (cleanAlbum != null && existing.album.isNullOrBlank()) {
            updated = updated.copy(album = cleanAlbum)
            dirty = true
        }
        val automaticArtworkCandidate = query.albumArtUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() && existing.albumArtUrl.isNullOrBlank() }

        if (cleanDuration != null && (existing.duration == null || existing.duration <= 0L)) {
            updated = updated.copy(duration = cleanDuration)
            dirty = true
        }
        if (dirty) {
            trackRepository.update(updated)
        }

        // Artwork has a separate guarded write path. Generic full-row updates
        // preserve the currently stored artwork, so routing automatic backfill through
        // update() would silently discard a newly discovered cover.
        if (automaticArtworkCandidate != null) {
            val persistedArtwork = trackRepository.updateAutomaticAlbumArtUrl(
                existing.id,
                automaticArtworkCandidate,
            )
            updated = updated.copy(albumArtUrl = persistedArtwork)
        }

        return Resolution(existing.id, isNewTrack = false, track = updated)
    }
}
