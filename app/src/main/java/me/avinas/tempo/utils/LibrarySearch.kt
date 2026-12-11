package me.avinas.tempo.utils

import java.text.Normalizer

/**
 * Forgiving name search for the library pickers (merge artist, move songs to an artist).
 *
 * The old picker ran `LIKE '%query%'` in SQLite and sorted alphabetically, then kept the first
 * 20 rows. That broke in the ways users reported as "the artist doesn't exist": accents and
 * punctuation had to be typed exactly (Beyonce vs Beyoncé, Pnk vs P!nk, ACDC vs AC/DC), `_`
 * acted as a wildcard, and a common query pushed the right artist past the cut. Here every name
 * is folded once (accents, case and punctuation removed) and matches are ranked by how well they
 * match, so the exact artist comes first no matter how many collaborations contain its name.
 */
object LibrarySearch {

    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    /**
     * Lowercase, strip Latin accents and punctuation, collapse whitespace.
     * Non-Latin scripts keep their letters: only combining marks on decomposed Latin letters go.
     */
    fun fold(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFKD)
        return decomposed
            .replace(COMBINING_MARKS, "")
            .lowercase()
            .replace(NON_WORD, " ")
            .trim()
    }

    /** One searchable name. An artist and its aliases share the same [id]. */
    data class Candidate(val id: Long, val name: String)

    /** Match tiers, best first. */
    enum class Tier { EXACT, PREFIX, WORD_PREFIX, CONTAINS }

    data class Match(val id: Long, val name: String, val tier: Tier)

    /**
     * Rank [candidates] against [query]. Several candidates may share an id (an artist and its
     * aliases); the best match per id wins. Ties keep shorter names first, so "Drake" beats
     * "Drake & Future" for the query "drake".
     */
    fun rank(query: String, candidates: List<Candidate>, excludeIds: Set<Long> = emptySet()): List<Match> {
        val folded = fold(query)
        if (folded.isEmpty()) return emptyList()
        val compactQuery = folded.replace(" ", "")
        val best = HashMap<Long, Match>()
        for (candidate in candidates) {
            if (candidate.id in excludeIds) continue
            val tier = tierFor(folded, compactQuery, fold(candidate.name)) ?: continue
            val current = best[candidate.id]
            if (current == null || tier < current.tier ||
                (tier == current.tier && candidate.name.length < current.name.length)
            ) {
                best[candidate.id] = Match(candidate.id, candidate.name, tier)
            }
        }
        return best.values.sortedWith(compareBy<Match> { it.tier }.thenBy { it.name.length }.thenBy { it.name.lowercase() })
    }

    internal fun tierFor(query: String, compactQuery: String, name: String): Tier? {
        if (name.isEmpty()) return null
        val compactName = name.replace(" ", "")
        return when {
            name == query || compactName == compactQuery -> Tier.EXACT
            name.startsWith(query) || compactName.startsWith(compactQuery) -> Tier.PREFIX
            name.split(' ').any { it.startsWith(query) } || name.contains(" $query") -> Tier.WORD_PREFIX
            name.contains(query) || compactName.contains(compactQuery) -> Tier.CONTAINS
            else -> null
        }
    }
}
