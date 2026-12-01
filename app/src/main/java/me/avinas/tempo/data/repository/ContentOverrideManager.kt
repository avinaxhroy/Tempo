package me.avinas.tempo.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import me.avinas.tempo.data.local.DatabaseTransactionRunner
import me.avinas.tempo.data.local.dao.ManualContentMarkDao
import me.avinas.tempo.data.local.entities.ManualContentMark
import me.avinas.tempo.data.local.entities.ManualContentRuleResolver
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.preferences.TrackingRulesPreferences.ContentOverrideType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContentOverrideManager @Inject constructor(
    private val manualContentMarkDao: ManualContentMarkDao,
    private val trackRepository: TrackRepository,
    private val listeningRepository: ListeningRepository,
    private val statsRepository: StatsRepository,
    private val transactionRunner: DatabaseTransactionRunner,
) {
    fun observeOverrides(): Flow<List<ManualContentMark>> =
        manualContentMarkDao.getAllMarks().map { marks ->
            marks.filter {
                it.contentType == CONTENT_TYPE_ALWAYS_MUSIC ||
                    it.contentType == CONTENT_TYPE_NON_MUSIC ||
                    it.contentType == CONTENT_TYPE_LEGACY_VIDEO
            }
        }

    suspend fun addOverride(
        title: String,
        artist: String,
        type: ContentOverrideType,
    ) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() && cleanArtist.isBlank()) return

        val patternType = when {
            cleanTitle.isNotBlank() && cleanArtist.isNotBlank() -> "TITLE_ARTIST"
            cleanTitle.isNotBlank() -> "TITLE"
            else -> "ARTIST"
        }
        val patternValue = if (cleanTitle.isNotBlank()) cleanTitle else cleanArtist
        val contentType = when (type) {
            ContentOverrideType.MUSIC -> CONTENT_TYPE_ALWAYS_MUSIC
            ContentOverrideType.VIDEO -> CONTENT_TYPE_NON_MUSIC
        }

        transactionRunner.run {
            manualContentMarkDao.insertMark(
                ManualContentMark(
                    targetTrackId = 0L,
                    patternType = patternType,
                    originalTitle = cleanTitle,
                    originalArtist = cleanArtist,
                    patternValue = patternValue,
                    contentType = contentType,
                    markedAt = System.currentTimeMillis(),
                ),
            )

            // Apply the correction to existing data as well as future plays. We resolve
            // the effective rule per track so a more-specific exception is never erased
            // by a broader artist/title rule.
            val marks = manualContentMarkDao.getAllSync()
            when (type) {
                ContentOverrideType.MUSIC -> normalizeExistingMatchesAsMusic(
                    cleanTitle,
                    cleanArtist,
                    marks,
                )
                ContentOverrideType.VIDEO -> removeExistingMatchesFromHistory(
                    cleanTitle,
                    cleanArtist,
                    marks,
                )
            }
        }
    }

    suspend fun removeOverride(mark: ManualContentMark) {
        var changed = false
        transactionRunner.run {
            manualContentMarkDao.deleteMark(mark)

            // Deleting a specific exception can reveal a broader rule underneath it.
            // Re-apply that effective rule to existing local data immediately so history/stats
            // and future tracking do not disagree until the next play.
            val remainingMarks = manualContentMarkDao.getAllSync()
            val affectedTracks = trackRepository.all().first().filter { track ->
                ManualContentRuleResolver.matches(mark, track.title, track.artist)
            }

            affectedTracks.forEach { track ->
                when (effectiveContentType(track.title, track.artist, remainingMarks)) {
                    CONTENT_TYPE_NON_MUSIC, CONTENT_TYPE_LEGACY_VIDEO -> {
                        listeningRepository.deleteByTrackId(track.id)
                        changed = true
                    }
                    CONTENT_TYPE_ALWAYS_MUSIC -> {
                        if (track.contentType != "MUSIC") {
                            trackRepository.update(track.copy(contentType = "MUSIC"))
                            changed = true
                        }
                    }
                }
            }
        }

        if (changed) statsRepository.invalidateCache()
    }

    private suspend fun matchingTracks(title: String, artist: String): List<Track> =
        trackRepository.all().first().filter { track ->
            when {
                title.isNotBlank() && artist.isNotBlank() ->
                    track.title.trim().equals(title.trim(), ignoreCase = true) &&
                        track.artist.trim().equals(artist.trim(), ignoreCase = true)
                title.isNotBlank() -> track.title.trim().equals(title.trim(), ignoreCase = true)
                else -> track.artist.trim().equals(artist.trim(), ignoreCase = true)
            }
        }

    private suspend fun normalizeExistingMatchesAsMusic(
        title: String,
        artist: String,
        marks: List<ManualContentMark>,
    ) {
        var changed = false
        matchingTracks(title, artist).forEach { track ->
            if (
                effectiveContentType(track.title, track.artist, marks) == CONTENT_TYPE_ALWAYS_MUSIC &&
                track.contentType != "MUSIC"
            ) {
                trackRepository.update(track.copy(contentType = "MUSIC"))
                changed = true
            }
        }

        if (changed) {
            statsRepository.invalidateCache()
        }
    }

    private suspend fun removeExistingMatchesFromHistory(
        title: String,
        artist: String,
        marks: List<ManualContentMark>,
    ) {
        val matchingTrackIds = matchingTracks(title, artist)
            .asSequence()
            .filter { track ->
                effectiveContentType(track.title, track.artist, marks) in setOf(
                    CONTENT_TYPE_NON_MUSIC,
                    CONTENT_TYPE_LEGACY_VIDEO,
                )
            }
            .map { it.id }
            .distinct()
            .toList()

        matchingTrackIds.forEach { trackId ->
            listeningRepository.deleteByTrackId(trackId)
        }
        if (matchingTrackIds.isNotEmpty()) {
            statsRepository.invalidateCache()
        }
    }

    /**
     * Resolve the same manual-rule precedence used by the tracking service:
     * TITLE_ARTIST > TITLE > ARTIST, then newest rule for equal specificity.
     */
    private fun effectiveContentType(
        title: String,
        artist: String,
        marks: List<ManualContentMark>,
    ): String? = ManualContentRuleResolver.resolve(marks, title, artist)?.contentType?.uppercase()

    companion object {
        const val CONTENT_TYPE_ALWAYS_MUSIC = "ALWAYS_MUSIC"
        const val CONTENT_TYPE_NON_MUSIC = "NON_MUSIC"
        const val CONTENT_TYPE_LEGACY_VIDEO = "VIDEO"
    }
}
