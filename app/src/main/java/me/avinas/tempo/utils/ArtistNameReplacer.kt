package me.avinas.tempo.utils

/**
 * Replaces one artist name inside a multi-artist string, segment by segment.
 *
 * The old SQL implementation (LIKE + CASE + SUBSTR) only understood the ", "
 * separator and treated '%' / '_' in artist names as wildcards, so names like
 * "100%" or "_test_" corrupted unrelated rows. This implementation splits the
 * string on every separator the app's parser understands, compares whole
 * segments case-insensitively, and rebuilds the string with the original
 * separators preserved.
 *
 * Supported separators: , & | / + and the words x, feat., ft., featuring, with
 * (including parenthesized "(feat. X)" / "[ft. X]" forms).
 *
 * Complex band names are atomic units here even though they contain separator
 * characters. Without that protection, replacing "The Bunnymen" with
 * "Echo & The Bunnymen" also replaces the fragment inside the just-written
 * target and recursively inflates the string.
 */
object ArtistNameReplacer {

    /**
     * Separator pattern. Alternatives are ordered longest-first so the
     * parenthesized featuring forms win over the bare word forms.
     * Punctuation separators consume surrounding whitespace; word separators
     * require whitespace on both sides so they never match inside a name.
     */
    private val SEPARATOR_REGEX = Regex(
        "\\s*[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\s+" +
            "|\\s+(?:feat\\.?|ft\\.?|featuring|with|x)\\s+" +
            "|\\s*(?:,|&|\\||/|\\+)\\s*",
        RegexOption.IGNORE_CASE
    )

    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * Replace every segment of [artistString] that equals [oldName]
     * (case-insensitive, ignoring surrounding brackets) with [newName].
     *
     * Exact duplicate credits are collapsed before and after replacement. This
     * both keeps the operation idempotent and repairs the repetitive strings
     * produced by the old non-atomic implementation. Returns the rebuilt
     * string, or null when nothing changed.
     */
    fun replaceSegment(artistString: String, oldName: String, newName: String): String? {
        if (oldName.isBlank() || newName.isBlank() || artistString.isBlank()) return null

        val protectedNames = listOf(oldName, newName)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }

        // Canonicalize raw fragments before protecting complex names. Protecting
        // first would treat one copy of a repeated complex target as opaque and
        // leave its duplicated constituent fragments behind.
        val initiallyDeduped = deduplicateSegments(splitPreservingSeparators(artistString), protectedNames)
        val parts = protectComplexSegments(initiallyDeduped, protectedNames)

        val replaced = parts.map { part ->
            if (part.isSeparator) {
                part
            } else {
                val replacement = replaceIfSegmentMatches(part.text, oldName, newName)
                if (replacement != null) part.copy(text = replacement) else part
            }
        }

        val rebuilt = deduplicateSegments(replaced, protectedNames).joinToString("") { it.text }
        return if (rebuilt != artistString) rebuilt else null
    }

    /**
     * Collapse exact duplicate artist credits while preserving all unrelated
     * text and separators. Used by the one-time data repair for corruption
     * created before replacement became atomic.
     */
    fun collapseDuplicateSegments(artistString: String): String {
        if (artistString.isBlank()) return artistString
        return deduplicateSegments(splitPreservingSeparators(artistString))
            .joinToString("") { it.text }
    }

    /**
     * Split [artistString] into alternating segment/separator parts,
     * preserving every character of the original string.
     */
    private fun splitPreservingSeparators(artistString: String): List<Part> {
        val parts = mutableListOf<Part>()
        var cursor = 0
        for (match in SEPARATOR_REGEX.findAll(artistString)) {
            if (match.range.first > cursor) {
                parts.add(Part(artistString.substring(cursor, match.range.first), isSeparator = false))
            }
            parts.add(Part(match.value, isSeparator = true))
            cursor = match.range.last + 1
        }
        if (cursor < artistString.length) {
            parts.add(Part(artistString.substring(cursor), isSeparator = false))
        }
        return parts
    }

    /**
     * Recombine token runs that are one atomic artist even though they contain
     * separator characters. A run is protected when it is either the explicit
     * old/new name participating in this replacement or a band the parser
     * already knows must not be split.
     */
    private fun protectComplexSegments(parts: List<Part>, protectedNames: List<String>): List<Part> {
        if (parts.isEmpty()) return parts

        val output = mutableListOf<Part>()
        var index = 0
        while (index < parts.size) {
            val part = parts[index]
            if (part.isSeparator) {
                output += part
                index++
                continue
            }

            val protectedEnd = findProtectedRunEnd(parts, index, protectedNames)
            if (protectedEnd == null) {
                output += part
                index++
            } else {
                val text = parts.subList(index, protectedEnd + 1).joinToString("") { it.text }
                output += Part(text, isSeparator = false)
                index = protectedEnd + 1
            }
        }
        return output
    }

    /** Find the longest protected token run beginning at [start], inclusive. */
    private fun findProtectedRunEnd(
        parts: List<Part>,
        start: Int,
        protectedNames: List<String>
    ): Int? {
        var bestEnd: Int? = null
        val candidate = StringBuilder()

        for (index in start until parts.size) {
            val part = parts[index]
            candidate.append(part.text)
            if (!part.isSeparator) {
                val phrase = phraseForMatch(candidate.toString())
                if (isProtectedPhrase(phrase, protectedNames)) {
                    bestEnd = index
                }
            }
        }

        return bestEnd
    }

    private fun isProtectedPhrase(phrase: String, protectedNames: List<String>): Boolean {
        if (phrase.isBlank()) return false
        if (protectedNames.any { phraseForMatch(it).equals(phrase, ignoreCase = true) }) return true
        return ArtistParser.isKnownBand(phrase)
    }

    /** Normalize a credit phrase for identity comparisons without mutating its display text. */
    private fun phraseForMatch(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""

        val openCount = trimmed.takeWhile { it == '(' || it == '[' }.length
        val closeCount = trimmed.takeLastWhile { it == ')' || it == ']' }.length
        val endExclusive = trimmed.length - closeCount
        val core = if (endExclusive > openCount) {
            trimmed.substring(openCount, endExclusive)
        } else {
            trimmed
        }
        return core.trim().replace(WHITESPACE_REGEX, " ")
    }

    /**
     * Remove redundant repetitions without flattening distinct collaboration
     * groups. The order matters:
     *
     * 1. Adjacent duplicates repair recursive comma-style corruption
     *    ("Tyler, Tyler, The Creator").
     * 2. Duplicates are removed within each contiguous &, +, x, / or | chain,
     *    which repairs "Echo & Echo & The Bunnymen" without treating a comma
     *    as part of that chain.
     * 3. Standalone credits are deduplicated globally ("A, B, A").
     * 4. Complex names are then protected as atomic units and the two passes
     *    are repeated so replacement-created copies of the same canonical band
     *    collapse even when an unrelated credit sits between them.
     *
     * This deliberately preserves a repeated artist across different
     * collaboration groups such as "A & B, A & C"; those are distinct musical
     * credits, not duplicate data.
     */
    private fun deduplicateSegments(
        parts: List<Part>,
        protectedNames: List<String> = emptyList()
    ): List<Part> {
        if (parts.size < 3) return parts

        var result = collapseAdjacentDuplicateSegments(parts)
        result = deduplicateSoftChains(result)
        result = deduplicateStandaloneSegments(result)
        result = protectComplexSegments(result, protectedNames)
        result = deduplicateSoftChains(result)
        result = deduplicateStandaloneSegments(result)
        return result
    }

    /** Collapse directly adjacent repetitions such as "A, A" or "A & A". */
    private fun collapseAdjacentDuplicateSegments(parts: List<Part>): List<Part> {
        val result = parts.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            val segmentIndices = result.indices.filter { !result[it].isSeparator }
            for (position in 1 until segmentIndices.size) {
                val previousIndex = segmentIndices[position - 1]
                val currentIndex = segmentIndices[position]
                val previousKey = dedupeKey(result[previousIndex].text)
                val currentKey = dedupeKey(result[currentIndex].text)
                if (previousKey != null && previousKey == currentKey &&
                    canCollapseAcross(result, previousIndex, currentIndex)
                ) {
                    removeSegmentAndSeparatorsBefore(result, currentIndex, previousIndex)
                    changed = true
                    break
                }
            }
        }
        return result
    }

    /**
     * Parenthesized featuring separators own part of their surrounding syntax
     * (the opening bracket is in the separator and the closing bracket is in
     * the segment). Do not collapse across those; removing one side could
     * leave unbalanced punctuation.
     */
    private fun canCollapseAcross(parts: List<Part>, previousIndex: Int, currentIndex: Int): Boolean {
        if (currentIndex <= previousIndex + 1) return false
        for (index in previousIndex + 1 until currentIndex) {
            val part = parts[index]
            if (!part.isSeparator) return false
            val separator = part.text.lowercase()
            if (separator.contains('(') || separator.contains('[') ||
                separator.contains("feat") || separator.contains("ft.") ||
                separator.contains("featuring") || separator.contains("with")
            ) {
                return false
            }
        }
        return true
    }

    /**
     * Deduplicate within one contiguous collaboration chain. Comma and
     * featuring separators terminate the chain, so the same artist can still
     * legitimately appear in different groups ("A & B, A & C").
     */
    private fun deduplicateSoftChains(parts: List<Part>): List<Part> {
        val result = parts.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            val seenInChain = mutableSetOf<String>()
            var duplicateIndex: Int? = null

            for (index in result.indices) {
                val part = result[index]
                if (part.isSeparator) {
                    if (!isSoftConnector(part.text)) seenInChain.clear()
                    continue
                }

                val leftSoft = hasSoftConnectorOnLeft(result, index)
                val rightSoft = hasSoftConnectorOnRight(result, index)
                if (!leftSoft) {
                    // A hard boundary, or the start of the string. The next
                    // soft-connected segment starts a fresh chain.
                    seenInChain.clear()
                }
                if (!leftSoft && !rightSoft) continue

                val key = dedupeKey(part.text) ?: continue
                if (!seenInChain.add(key)) {
                    duplicateIndex = index
                    break
                }
            }

            if (duplicateIndex != null) {
                removeSegmentWithPrecedingSeparator(result, duplicateIndex)
                changed = true
            }
        }
        return result
    }

    /**
     * Deduplicate credits that are not acting as components of a soft
     * collaboration chain. This handles ordinary lists ("A, B, A") and, after
     * protection, repeated copies of one atomic complex band.
     */
    private fun deduplicateStandaloneSegments(parts: List<Part>): List<Part> {
        val result = parts.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            val seen = mutableSetOf<String>()
            var duplicateIndex: Int? = null

            for (index in result.indices) {
                val part = result[index]
                if (part.isSeparator || isSoftConnected(result, index)) continue
                val key = dedupeKey(part.text) ?: continue
                if (!seen.add(key)) {
                    duplicateIndex = index
                    break
                }
            }

            if (duplicateIndex != null) {
                removeSegmentWithPrecedingSeparator(result, duplicateIndex)
                changed = true
            }
        }
        return result
    }

    private fun isSoftConnected(parts: List<Part>, index: Int): Boolean {
        return hasSoftConnectorOnLeft(parts, index) || hasSoftConnectorOnRight(parts, index)
    }

    private fun hasSoftConnectorOnLeft(parts: List<Part>, index: Int): Boolean {
        return index > 0 && parts[index - 1].isSeparator && isSoftConnector(parts[index - 1].text)
    }

    private fun hasSoftConnectorOnRight(parts: List<Part>, index: Int): Boolean {
        return index + 1 < parts.size && parts[index + 1].isSeparator && isSoftConnector(parts[index + 1].text)
    }

    private fun isSoftConnector(separator: String): Boolean {
        return when (separator.trim().lowercase()) {
            "&", "+", "x", "/", "|" -> true
            else -> false
        }
    }

    /**
     * Remove a repeated segment and the separator introducing it. Keeping the
     * separator after the repeated segment preserves the joiner to whatever
     * credit follows it.
     */
    private fun removeSegmentWithPrecedingSeparator(result: MutableList<Part>, index: Int) {
        val previousSegmentIndex = (index - 1 downTo 0).firstOrNull { !result[it].isSeparator } ?: -1
        removeSegmentAndSeparatorsBefore(result, index, previousSegmentIndex)
    }

    /** Remove the segment at [index] plus all separators between it and [previousSegmentIndex]. */
    private fun removeSegmentAndSeparatorsBefore(
        result: MutableList<Part>,
        index: Int,
        previousSegmentIndex: Int
    ) {
        result.removeAt(index)
        var separatorIndex = index - 1
        while (separatorIndex > previousSegmentIndex && separatorIndex >= 0 &&
            separatorIndex < result.size && result[separatorIndex].isSeparator
        ) {
            result.removeAt(separatorIndex)
            separatorIndex--
        }

        // If there is no following separator (meaning the repetition ended the
        // string or malformed input now has adjacent segments), the preceding
        // credit simply becomes the end. Otherwise the repeated segment's
        // original following separator remains and joins the neighbours.
    }

    private fun dedupeKey(text: String): String? {
        val phrase = phraseForMatch(text)
        if (phrase.isBlank()) return null
        val normalized = ArtistParser.normalizeForSearch(phrase)
        return normalized.ifBlank { phrase.lowercase() }.ifBlank { null }
    }

    /**
     * Return the replacement for one segment, or null when it does not match.
     * Leading/trailing whitespace and bracket decorations ("(X)", "[X]") are
     * preserved around the new name.
     */
    private fun replaceIfSegmentMatches(segmentText: String, oldName: String, newName: String): String? {
        val leading = segmentText.takeWhile { it.isWhitespace() }
        val trailing = segmentText.takeLastWhile { it.isWhitespace() }
        val core = segmentText.substring(leading.length, segmentText.length - trailing.length)
        if (core.isEmpty()) return null

        val open = core.takeWhile { it == '(' || it == '[' }
        val close = core.takeLastWhile { it == ')' || it == ']' }
        val inner = core.substring(open.length, core.length - close.length).trim()
        if (inner.isEmpty()) return null

        if (!inner.equals(oldName, ignoreCase = true)) return null

        return buildString {
            append(leading)
            append(open)
            append(newName)
            append(close)
            append(trailing)
        }
    }

    private data class Part(val text: String, val isSeparator: Boolean)
}
