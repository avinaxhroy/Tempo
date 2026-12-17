package me.avinas.tempo.utils

import android.util.Log

/**
 * Parses multi-artist strings into primary and featured artists, and normalizes names for
 * comparison. Sources separate collaborators with comma, "&", "feat./ft.", "x", "/", "and",
 * Spanish lowercase "y", "with", "vs." and "+". Known atomic acts containing those
 * separators are preserved.
 */
object ArtistParser {

    /**
     * Result of parsing an artist string.
     */
    data class ParsedArtists(
        /** The primary/main artist(s) - before any featuring notation */
        val primaryArtists: List<String>,
        /** Featured artists (after feat., ft., etc.) */
        val featuredArtists: List<String>,
        val allArtists: List<String>,
        val original: String
    ) {
        val primaryArtist: String
            get() = primaryArtists.firstOrNull() ?: original

        fun formatAll(separator: String = ", "): String =
            allArtists.joinToString(separator)

        fun formatPrimary(separator: String = ", "): String =
            primaryArtists.joinToString(separator)

        val hasMultipleArtists: Boolean
            get() = allArtists.size > 1

        val hasFeaturedArtists: Boolean
            get() = featuredArtists.isNotEmpty()
    }

    // Regex patterns for different artist separators
    private val FEATURING_PATTERNS = listOf(
        Regex("\\s+feat\\.?\\s+", RegexOption.IGNORE_CASE),
        Regex("\\s+ft\\.?\\s+", RegexOption.IGNORE_CASE),
        Regex("\\s+featuring\\s+", RegexOption.IGNORE_CASE),
        Regex("\\s+with\\s+", RegexOption.IGNORE_CASE),
        Regex("\\(feat\\.?\\s*", RegexOption.IGNORE_CASE),
        Regex("\\(ft\\.?\\s*", RegexOption.IGNORE_CASE),
        Regex("\\(featuring\\s*", RegexOption.IGNORE_CASE),
        Regex("\\(with\\s*", RegexOption.IGNORE_CASE),
        Regex("\\[feat\\.?\\s*", RegexOption.IGNORE_CASE),
        Regex("\\[ft\\.?\\s*", RegexOption.IGNORE_CASE)
    )

    // Known bands that contain separators like &, and, +, etc.
    // This whitelist prevents them from being split into multiple artists.
    private val KNOWN_COMPLEX_BANDS = setOf(
        "bigflo et oli",
        "bigflo & oli",
        "dead & company",
        "derek & the dominos",
        "belle & sebastian",
        "iron & wine",
        "simon & garfunkel",
        "hall & oates",
        "brooks & dunn",
        "big & rich",
        "florida georgia line",  // Sometimes written as "Florida Georgia & Line"
        "the mamas & the papas",
        "peter paul & mary",
        "peter, paul & mary",
        "crosby stills nash & young",
        "crosby, stills, nash & young",
        "emerson lake & palmer",
        "emerson, lake & palmer",
        "blood sweat & tears",
        "blood, sweat & tears",
        "earth wind & fire",
        "bell biv devoe",
        "bell, biv devoe",
        "kool & the gang",
        "rob base & dj ez rock",
        "eric b & rakim",
        "eric b. & rakim",
        "salt n pepa",  // Sometimes written with &
        "outkast",  // Sometimes written as "Andre 3000 & Big Boi"
        "tears for fears",  // Context: Sometimes listed as "Curt Smith & Roland Orzabal"
        "tom petty & the heartbreakers",
        "bob seger & the silver bullet band",
        "bruce springsteen & the e street band",
        "hootie & the blowfish",
        "kid cudi & eminem",  // Collaboration duo that performs together
        "lil nas x & billy ray cyrus",  // Known collaboration
        
        // Prince variants
        "prince and the revolution",
        "prince & the revolution",
        "prince and the power generation",
        "prince & the power generation",
        "prince and the new power generation",
        "prince & the new power generation",
        
        // Classic Rock & Oldies
        "ac/dc",
        "sly & the family stone",
        "tommy james & the shondells",
        "sam & dave",
        "ike & tina turner",
        "sonny & cher",
        "ashford & simpson",
        "peaches & herb",
        "martha reeves & the vandellas",
        "diana ross & the supremes",
        "smokey robinson & the miracles",
        "gladys knight & the pips",
        "junior walker & the all stars",
        "kc & the sunshine band",
        "tony orlando & dawn",
        "huey lewis & the news",
        "echo & the bunnymen",
        "siouxsie & the banshees",
        "the jesus & mary chain",
        "captain & tennille",
        "gerry & the pacemakers",
        "peter & gordon",
        "chad & jeremy",
        "george thorogood & the destroyers",
        "elvis costello & the attractions",
        "bob marley & the wailers",

        // Indie & Modern Rock
        "mumford & sons",
        "mumford and sons",
        "florence & the machine",
        "florence and the machine",
        "florence + the machine",
        "of monsters & men",
        "king gizzard & the lizard wizard",
        "catfish and the bottlemen",
        "catfish & the bottlemen",
        "fitz & the tantrums",
        "marina & the diamonds",
        "years & years",
        "angus & julia stone",
        "tegan & sara",
        "matt & kim",
        "she & him",
        "edward sharpe & the magnetic zeros",
        "grace potter & the nocturnals",
        "judah & the lion",
        "aly & aj",

        // Country
        "maddie & tae",
        "dan & shay",
        "love & theft",

        // Electronic & Dance
        "chase & status",
        "above & beyond",
        "aly & fila",
        "w & w",
        "sunnery james & ryan marciano",
        "dimitri vegas & like mike",
        "axwell & ingrosso",

        // R&B & Soul
        "sly & the family stone",
        "kool & the gang",
        "earth, wind & fire",
        "sam & dave",
        "peaches & herb",
        "ashford & simpson",
        "ike & tina turner",
        "marvin gaye & tammi terrell",
        "roberta flack & donny hathaway",
        "boyz ii men", // Sometimes written as Boyz II Men
        "tony! toni! toné!", // Has special chars but good to cover
        "tlc", 
        "run the jewels",

        // Hip Hop & Rap
        "eric b. & rakim", // Often Eric B & Rakim
        "salt-n-pepa", // Often Salt N Pepa or Salt & Pepa
        "dj jazzy jeff & the fresh prince",
        "macklemore & ryan lewis",
        "outkast", 
        "run-dmc",
        "black star" ,
        "method man & redman",
        "mobb deep",
        "ugk",
        "8ball & mjg",
        "clipmap & waka flocka flame",
        "rae sremmurd",
        "kids see ghosts", // Kid Cudi & Kanye West
        "city girls",
        "earthgang",
        "tyler, the creator",

        // Jazz & Blues
        "sonny terry & brownie mcghee",
        "django reinhardt & stéphane grappelli",
        "ella fitzgerald & louis armstrong",
        
        // Folk & Americana
        "shovels & rope",
        "mandolin orange",
        "watchhouse",
        "the civil wars",
        "johnnyswim",
        "jamestown revival",
        "penny & sparrow",

        // Pop & Other
        "maroon 5",
        "hall & oates",
        "simon & garfunkel",
        "tears for fears",
        "soft cell",
        "wham!",
        "eurythmics", 
        "pet shop boys",
        "daft punk",
        "justice",
        "empire of the sun",
        "mgmt",
        "foster the people",
        "phoenix",
        "passion pit",
        "chromeo",
        "flight facilities",
        "duck sauce",
        "disclosure",
        "rudimental",
        "clean bandit",
        "chainsmokers",
        "marshmello",
        "galantis",

        // Spanish & Latin acts whose "y" is part of the atomic artist name
        "adexe y nau",
        "alaska y dinarama",
        "alaska y los pegamoides",
        "alexis & fido",
        "alexis y fido",
        "andy & lucas",
        "andy y lucas",
        "angel & khriz",
        "angel y khriz",
        "ángel & khriz",
        "ángel y khriz",
        "ariel camacho y los plebes del rancho",
        "ayax y prok",
        "azul y negro",
        "baby rasta & gringo",
        "baby rasta y gringo",
        "cali & el dandee",
        "cali y el dandee",
        "chino & nacho",
        "chino y nacho",
        "enrique y ana",
        "fito y fitipaldis",
        "gigolo y la exce",
        "héctor y tito",
        "hector y tito",
        "jesse & joy",
        "jesse y joy",
        "jowell & randy",
        "jowell y randy",
        "juan y junior",
        "kapla y miky",
        "lole y manuel",
        "loquillo y los trogloditas",
        "magnate y valentino",
        "mau & ricky",
        "mau y ricky",
        "natos y waor",
        "ñejo & dálmata",
        "ñejo y dálmata",
        "nejo y dalmata",
        "platero y tú",
        "platero y tu",
        "r.k.m. & ken-y",
        "r.k.m. y ken-y",
        "rakim & ken-y",
        "rakim y ken-y",
        "rayo y toby",
        "sandy y papo",
        "sergio y estíbaliz",
        "sergio y estibaliz",
        "sonia y selena",
        "wisin & yandel",
        "wisin y yandel",
        "yaga y mackie",
        "yahritza y su esencia",
        "zion & lennox",
        "zion y lennox"
    )

    // User-defined known bands loaded from database at startup.
    // These supplement the hardcoded KNOWN_COMPLEX_BANDS list above.
    // Thread-safe: reads/writes are atomic on the volatile reference.
    @Volatile
    private var userKnownBands: Set<String> = emptySet()

    /**
     * Load user-defined known band names from the database.
     * Called once at app startup to populate the user set.
     * The hardcoded KNOWN_COMPLEX_BANDS remains unchanged.
     */
    fun loadUserKnownBands(names: Set<String>) {
        userKnownBands = names.map { it.trim().lowercase() }.toSet()
        Log.d("ArtistParser", "Loaded ${userKnownBands.size} user-known bands")
    }

    /**
     * Add a single user-known band name at runtime.
     * Called when a user confirms a rename that creates a new known artist.
     */
    fun addUserKnownBand(name: String) {
        val lower = name.trim().lowercase()
        userKnownBands = userKnownBands + lower
        Log.d("ArtistParser", "Added user-known band: '$lower'")
    }
    
    // Patterns that indicate the ampersand is part of a band name (Option 1: Pattern-Based Whitelist)
    // These patterns help identify when & is part of the artist name, not a separator
    private val AMPERSAND_BAND_PATTERNS = listOf(
        Regex("\\s*&\\s*the\\s+", RegexOption.IGNORE_CASE),      // "& The ..." (e.g., Derek & The Dominos)
        Regex("\\s*&\\s*company\\b", RegexOption.IGNORE_CASE),   // "& Company" (e.g., Dead & Company)
        Regex("\\s*&\\s*friends\\b", RegexOption.IGNORE_CASE),   // "& Friends"
        Regex("\\s*&\\s*associates\\b", RegexOption.IGNORE_CASE) // "& Associates"
        // REMOVED: Short-form pattern was too aggressive and caught real collaborations
    )

    // Safe splitters that almost always indicate multiple artists
    private val SAFE_SPLIT_PATTERNS = listOf(
        Regex("\\s*,\\s*"),                           // Comma
        Regex("\\s*\\|\\s*"),                         // Pipe/Vertical bar
        Regex("\\s*/\\s*")                            // Slash
    )

    // Complex splitters that might be part of a band name (require checking against known bands)
    private val COMPLEX_SPLIT_PATTERNS = listOf(
        Regex("\\s+and\\s+", RegexOption.IGNORE_CASE), // "and"
        Regex("\\s+x\\s+", RegexOption.IGNORE_CASE),  // "x" collaboration
        Regex("\\s+vs\\.?\\s+", RegexOption.IGNORE_CASE), // "vs" or "vs."
        Regex("\\s*\\+\\s*")                          // Plus sign (flexible spaces)
    )
    
    // YouTube Music localized in Spanish joins the final collaborators with a lowercase
    // " y ". This intentionally stays case-sensitive: a standalone uppercase "Y" is often
    // a stylized initial in an artist name, while the localized conjunction is lowercase.
    private val SPANISH_Y_SPLIT_PATTERN = Regex("\\s+y\\s+")

    // Pre-compiled regex patterns for normalization - avoid repeated native memory allocation
    private val CLOSING_BRACKET_PATTERN = Regex("[)\\]]+.*$")
    private val WHITESPACE_PATTERN = Regex("\\s+")
    private val TRAILING_BRACKETS_PATTERN = Regex("[)\\]]+$")
    private val LEADING_BRACKETS_PATTERN = Regex("^[(&\\[]+")
    // \p{M} keeps combining marks of non-Latin scripts (Devanagari matras,
    // Thai vowels, Arabic harakat) — Latin diacritics are already folded by
    // UnicodeUtils.foldForMatching in normalizeForSearch.
    private val SPECIAL_CHARS_PATTERN = Regex("[^\\p{L}\\p{N}\\p{M}\\s]")
    private val EMBEDDED_FEAT_PATTERN = Regex("\\s*[\\[(]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\s+[^)\\]]+[)\\]]", RegexOption.IGNORE_CASE)
    private val TRAILING_FEAT_PATTERN = Regex("\\s+(?:feat\\.?|ft\\.?)\\s+.*$", RegexOption.IGNORE_CASE)
    private val VERSION_INFO_PATTERN = Regex("\\s*[\\[(]\\s*(?:Remaster(?:ed)?|Deluxe|Radio Edit|Single Version|Album Version)\\s*[)\\]]", RegexOption.IGNORE_CASE)
    private val AMPERSAND_SPLIT_PATTERN = Regex("\\s*&\\s*")

    /**
     * Split an artist string into its component parts; blank input yields "Unknown Artist".
     */
    fun parse(artistString: String): ParsedArtists {
        if (artistString.isBlank()) {
            return ParsedArtists(
                primaryArtists = listOf("Unknown Artist"),
                featuredArtists = emptyList(),
                allArtists = listOf("Unknown Artist"),
                original = artistString
            )
        }

        val cleaned = artistString.trim()

        // First, separate main artists from featured artists
        var mainPart = cleaned
        var featuredPart = ""

        for (pattern in FEATURING_PATTERNS) {
            val match = pattern.find(cleaned)
            if (match != null) {
                mainPart = cleaned.substring(0, match.range.first).trim()
                // Use the original cleaned string to extract featured part
                // The index is relative to the cleaned string, not the truncated mainPart
                val endIndex = match.range.last + 1
                if (endIndex < cleaned.length) {
                    featuredPart = cleaned.substring(endIndex)
                        .replace(CLOSING_BRACKET_PATTERN, "") // Remove closing brackets
                        .trim()
                }
                break
            }
        }

        // Split main part into individual artists
        val primaryArtists = splitArtists(mainPart)

        // Split featured part into individual artists
        val featuredArtists = if (featuredPart.isNotEmpty()) {
            splitArtists(featuredPart)
        } else {
            emptyList()
        }

        // Combine all artists
        val allArtists = (primaryArtists + featuredArtists).distinct()

        return ParsedArtists(
            primaryArtists = primaryArtists,
            featuredArtists = featuredArtists,
            allArtists = allArtists,
            original = artistString
        )
    }

    private data class ProtectedArtistCredit(
        val text: String,
        val replacements: Map<String, String>
    ) {
        fun restore(part: String): String {
            var restored = part
            for ((placeholder, original) in replacements) {
                restored = restored.replace(placeholder, original)
            }
            return restored
        }
    }

    private data class KnownBandOccurrence(
        val start: Int,
        val endExclusive: Int,
        val bandKey: String
    )

    /**
     * Masks known atomic acts inside Spanish lowercase-"y" credits with separator-free
     * placeholders (longest match first) so internal separators aren't split.
     */
    private fun protectKnownBandsForSpanishY(artistString: String): ProtectedArtistCredit {
        if (!SPANISH_Y_SPLIT_PATTERN.containsMatchIn(artistString)) {
            return ProtectedArtistCredit(artistString, emptyMap())
        }

        val candidates = (KNOWN_COMPLEX_BANDS + userKnownBands)
            .filter { it.length >= 3 && it.length <= artistString.length }
            .distinct()
            .sortedByDescending { it.length }
        val occupied = BooleanArray(artistString.length)
        val occurrences = mutableListOf<KnownBandOccurrence>()

        for (band in candidates) {
            var searchIndex = 0
            while (searchIndex <= artistString.length - band.length) {
                val start = indexOfIgnoreCase(artistString, band, searchIndex)
                if (start == -1) break
                val endExclusive = start + band.length
                val bounded = isCreditBoundary(artistString, start - 1) &&
                    isCreditBoundary(artistString, endExclusive)
                if (bounded && !isOccupied(occupied, start, endExclusive)) {
                    for (index in start until endExclusive) {
                        occupied[index] = true
                    }
                    occurrences += KnownBandOccurrence(start, endExclusive, band)
                }
                searchIndex = start + 1
            }
        }

        if (occurrences.isEmpty()) {
            return ProtectedArtistCredit(artistString, emptyMap())
        }

        val sortedOccurrences = occurrences.sortedBy { it.start }
        val placeholderByBand = linkedMapOf<String, String>()
        val replacements = linkedMapOf<String, String>()
        for (occurrence in sortedOccurrences) {
            val placeholder = placeholderByBand.getOrPut(occurrence.bandKey) {
                "TempoProtectedArtist${placeholderByBand.size}Z"
            }
            replacements.putIfAbsent(
                placeholder,
                artistString.substring(occurrence.start, occurrence.endExclusive)
            )
        }

        val masked = buildString {
            var cursor = 0
            for (occurrence in sortedOccurrences) {
                append(artistString.substring(cursor, occurrence.start))
                append(placeholderByBand.getValue(occurrence.bandKey))
                cursor = occurrence.endExclusive
            }
            append(artistString.substring(cursor))
        }
        return ProtectedArtistCredit(masked, replacements)
    }

    private fun indexOfIgnoreCase(
        haystack: String,
        needle: String,
        startIndex: Int
    ): Int {
        val lastStart = haystack.length - needle.length
        for (index in startIndex..lastStart) {
            if (haystack.regionMatches(index, needle, 0, needle.length, ignoreCase = true)) {
                return index
            }
        }
        return -1
    }

    private fun isCreditBoundary(text: String, index: Int): Boolean =
        index !in text.indices || !text[index].isLetterOrDigit()

    private fun isOccupied(occupied: BooleanArray, start: Int, endExclusive: Int): Boolean {
        for (index in start until endExclusive) {
            if (occupied[index]) return true
        }
        return false
    }

    /**
     * Split an artist string by collaboration patterns.
     * Uses smart detection to avoid splitting known band names.
     */
    private fun splitArtists(artistString: String): List<String> {
        // Output pieces are whitespace-normalized later anyway; doing it here lets
        // known-act protection recognize names copied with repeated or mixed spaces.
        val input = artistString.trim().replace(WHITESPACE_PATTERN, " ")

        // Optimization: If the whole string is a known band, don't try to split at all
        if (isKnownBand(input)) {
            Log.d("ArtistParser", "Preserved known band: '$input'")
            return listOf(input)
        }

        // Spanish "y" credits often contain an atomic act with its own separator
        // ("Wisin & Yandel y Daddy Yankee"). Protect those known spans before any
        // separator pass, or the ampersand pass would break the act before "y" is read.
        val protectedCredit = protectKnownBandsForSpanishY(input)
        var parts = listOf(protectedCredit.text)

        // 1. Handle SAFE separators (comma, pipe, slash) - always split
        for (pattern in SAFE_SPLIT_PATTERNS) {
            val beforeSize = parts.size
            parts = parts.flatMap { part ->
                part.split(pattern).map { it.trim() }
            }
            if (parts.size > beforeSize) {
                Log.d("ArtistParser", "Split by safe pattern: '$input' -> ${parts.size} parts")
            }
        }

        // 2. Handle COMPLEX separators (and, x, vs, +) - check for known bands
        for (pattern in COMPLEX_SPLIT_PATTERNS) {
            parts = parts.flatMap { part ->
                if (isKnownBand(part)) {
                    listOf(part) // Keep known band intact
                } else {
                    val split = part.split(pattern).map { it.trim() }
                    if (split.size > 1) {
                         Log.d("ArtistParser", "Split by complex pattern: '$part' -> ${split.size} parts")
                    }
                    split
                }
            }
        }

        // 3. Handle Ampersands smartly
        parts = parts.flatMap { part ->
            splitByAmpersandSmartly(part)
        }

        // 4. Handle Spanish "y" smartly. This is separate from COMPLEX_SPLIT_PATTERNS
        // so a known act such as "Mau y Ricky" can survive as one span inside a
        // longer collaboration instead of being mechanically broken at every "y".
        parts = parts.flatMap { part ->
            splitBySpanishYSmartly(part)
        }

        val result = parts
            .map { protectedCredit.restore(it) }
            .map { normalizeArtistName(it) }
            .filter { it.isNotEmpty() && it != "Unknown Artist" }
            .distinct()
            .ifEmpty { listOf(input) }
        
        // Only log splits of 3+ artists (unusual/interesting cases)
        if (result.size >= 3) {
            Log.d("ArtistParser", "Final split: '$input' -> [${result.joinToString(", ")}]")
        }
        
        return result
    }
    
    /**
     * Smart ampersand splitting that preserves band names.
     * Checks against known bands database and pattern-based whitelist.
     */
    private fun splitByAmpersandSmartly(artistString: String): List<String> {
        // If no ampersand, return as-is
        if (!artistString.contains("&")) {
            return listOf(artistString)
        }
        
        // Check against known bands database
        if (isKnownBand(artistString)) {
            Log.d("ArtistParser", "Preserving band name (known): '$artistString'")
            return listOf(artistString)
        }
        
        // Check against pattern-based whitelist
        if (AMPERSAND_BAND_PATTERNS.any { pattern ->
            pattern.containsMatchIn(artistString)
        }) {
            Log.d("ArtistParser", "Preserving band name (pattern match): '$artistString'")
            return listOf(artistString) // Keep as single artist
        }
        
        // If none of the above match, treat ampersand as a separator
        val split = artistString.split(AMPERSAND_SPLIT_PATTERN).map { it.trim() }
        Log.d("ArtistParser", "Splitting artists by &: '$artistString' -> ${split.joinToString(", ")}")
        return split
    }

    /**
     * Splits Spanish collaborator lists on lowercase " y " after [protectKnownBandsForSpanishY].
     * Unknown atomic acts containing lowercase "y" can be added to [userKnownBands] via rename/merge repair.
     */
    private fun splitBySpanishYSmartly(artistString: String): List<String> {
        if (!SPANISH_Y_SPLIT_PATTERN.containsMatchIn(artistString)) {
            return listOf(artistString)
        }

        if (isKnownBand(artistString)) {
            Log.d("ArtistParser", "Preserving band name (known Spanish act): '$artistString'")
            return listOf(artistString)
        }

        val split = artistString
            .split(SPANISH_Y_SPLIT_PATTERN)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (split.size < 2) {
            return listOf(artistString)
        }

        Log.d("ArtistParser", "Splitting artists by Spanish 'y': '$artistString' -> ${split.joinToString(", ")}")
        return split
    }

    /**
     * Check if the artist name found in the known complex bands list.
     * Uses case-insensitive comparison (but not full normalization to preserve &).
     *
     * Internal rather than private because it is also the cheap necessary condition for
     * "this comma-bearing string is one entity, not several credits" — callers doing bulk
     * import work use it to avoid running the full parser over every candidate span.
     */
    internal fun isKnownBand(artist: String): Boolean {
        val lower = artist.trim().lowercase()
        return lower in KNOWN_COMPLEX_BANDS || lower in userKnownBands
    }

    /**
     * Normalize an artist name by cleaning up common formatting issues.
     */
    fun normalizeArtistName(name: String): String {
        return name
            .trim()
            .replace(WHITESPACE_PATTERN, " ") // Normalize whitespace
            .replace(TRAILING_BRACKETS_PATTERN, "") // Remove trailing brackets
            .replace(LEADING_BRACKETS_PATTERN, "") // Remove leading brackets
            .trim()
    }

    /** The primary artist name, for single-artist lookups. */
    fun getPrimaryArtist(artistString: String): String {
        return parse(artistString).primaryArtist
    }

    /**
     * Get every primary/co-billed artist, excluding featured guests.
     */
    fun getPrimaryArtists(artistString: String): List<String> {
        return parse(artistString).primaryArtists
    }

    /** Every artist mentioned, primary and featured, for matching. */
    fun getAllArtists(artistString: String): List<String> {
        return parse(artistString).allArtists
    }

    /**
     * Normalize an artist string for comparison: lowercase, Latin diacritics folded, invisible
     * and special characters stripped, letters of every writing system preserved.
     */
    fun normalizeForSearch(artistString: String): String {
        return UnicodeUtils.foldForMatching(
                UnicodeUtils.stripInvisibleChars(artistString)
            )
            .lowercase()
            .replace("$", "s") // Handle stylized '$' as 's' (e.g. KR$ NA -> krsna, Ke$ha -> kesha)
            .replace(SPECIAL_CHARS_PATTERN, "")
            .replace(WHITESPACE_PATTERN, " ")
            .trim()
    }

    /**
     * Split a user-entered artist credit mechanically, intentionally ignoring
     * KNOWN_COMPLEX_BANDS. Rename-time fragment detection must see the raw
     * pieces even when the user is deliberately correcting the split into one
     * complex band name.
     */
    internal fun splitMechanicallyForRenameDetection(artistString: String): List<String> {
        val cleaned = artistString.trim()
        if (cleaned.isBlank()) return emptyList()

        val splitPatterns = FEATURING_PATTERNS + SAFE_SPLIT_PATTERNS +
            COMPLEX_SPLIT_PATTERNS + listOf(AMPERSAND_SPLIT_PATTERN, SPANISH_Y_SPLIT_PATTERN)

        var parts = listOf(cleaned)
        for (pattern in splitPatterns) {
            parts = parts.flatMap { it.split(pattern) }
        }

        return parts
            .map { normalizeArtistName(it) }
            .filter { it.isNotBlank() }
            .distinct()
    }

    /** Fuzzy match: true when two artist strings likely name the same artist. */
    fun isSameArtist(artist1: String, artist2: String): Boolean {
        val norm1 = normalizeForSearch(artist1)
        val norm2 = normalizeForSearch(artist2)

        // Guard: never treat blank normalized names as a match.
        // Two different names (e.g. symbol-only or unsupported scripts) must
        // never collapse into an empty-key equality.
        if (norm1.isBlank() || norm2.isBlank()) return false

        // Exact match after normalization
        if (norm1 == norm2) return true

        // Check if one contains the other (handles "Artist" vs "The Artist").
        // Guard: only allow the containment shortcut when the shorter name is
        // long enough. In CJK and other compact scripts a 1-2 character name
        // is a complete, distinct artist — "周杰" must NOT match "周杰伦".
        val shorter = if (norm1.length <= norm2.length) norm1 else norm2
        if (shorter.length >= 3 && (norm1.contains(norm2) || norm2.contains(norm1))) return true

        // Check if the parsed primary artists match
        val primary1 = normalizeForSearch(getPrimaryArtist(artist1))
        val primary2 = normalizeForSearch(getPrimaryArtist(artist2))
        if (primary1 == primary2) return true

        // Check word overlap (Jaccard similarity)
        val words1 = norm1.split(" ").toSet()
        val words2 = norm2.split(" ").toSet()
        val intersection = words1.intersect(words2).size
        val union = words1.union(words2).size
        val similarity = if (union > 0) intersection.toDouble() / union else 0.0

        return similarity >= 0.5
    }

    /**
     * Strict artist name comparison for API search result validation.
     * Only allows exact match after normalization, or "The X" vs "X" variation.
     * Does NOT use fuzzy/Jaccard matching — prevents matching wrong artists
     * when validating iTunes/Spotify search results.
     */
    fun isStrictSameArtist(artist1: String, artist2: String): Boolean {
        val norm1 = normalizeForSearch(artist1)
        val norm2 = normalizeForSearch(artist2)

        // Guard: blank normalized names are never a match (see isSameArtist)
        if (norm1.isBlank() || norm2.isBlank()) return false

        // Exact match after normalization
        if (norm1 == norm2) return true

        // Handle "The Artist" vs "Artist"
        if (norm1.removePrefix("the ") == norm2.removePrefix("the ")) return true

        return false
    }

    /**
     * True when any artist in `artists1` matches any in `artists2`; tracks whose artist lists are
     * formatted differently still match.
     */
    fun hasAnyMatchingArtist(artists1: String, artists2: String): Boolean {
        // Handle empty/unknown artists - they should match any artist for same title
        // This handles the case where metadata arrives in stages
        val isUnknown1 = isUnknownArtist(artists1)
        val isUnknown2 = isUnknownArtist(artists2)
        
        // If either is unknown/empty, consider it a potential match
        // (the track title matching will be the primary discriminator)
        if (isUnknown1 || isUnknown2) {
            return true
        }
        
        val list1 = getAllArtists(artists1)
        val list2 = getAllArtists(artists2)

        return list1.any { a1 ->
            list2.any { a2 ->
                isSameArtist(a1, a2)
            }
        }
    }
    
    /**
     * Check if an artist string represents an unknown/empty artist.
     */
    fun isUnknownArtist(artist: String): Boolean {
        val normalized = artist.trim().lowercase()
        return normalized.isEmpty() ||
               normalized == "unknown artist" ||
               normalized == "unknown" ||
               normalized == "<unknown>" ||
               normalized == "various artists"
    }

    /**
     * Check if an artist string is a structural *placeholder label* rather than
     * a real artist name.
     *
     * Google Takeout's YouTube watch-history entries describe their links with
     * generic labels — the album/release link is literally named "Release",
     * videos are "Video", playlists are "Playlist", and so on. When a parser
     * grabs one of those labels positionally it ends up storing the label as
     * the artist, pooling hundreds of unrelated songs under one bogus artist
     * (imports affected by the newer Takeout layout reported "Release" as a
     * top-3 artist with 500+ tracks).
     *
     * The list is tight — exact, case-insensitive matches of
     * clearly structural words — so a real artist name is never rejected.
     */
    fun isPlaceholderArtistName(artist: String): Boolean {
        val normalized = artist.trim().lowercase()
        if (normalized.isEmpty()) return true
        return normalized in PLACEHOLDER_ARTIST_NAMES
    }

    private val PLACEHOLDER_ARTIST_NAMES = setOf(
        "release", "releases", "song", "songs", "video", "videos",
        "album", "albums", "single", "ep", "lp", "mixtape", "playlist",
        "topic", "channel", "artist", "various artists", "unknown artist",
        "unknown", "official video", "official audio", "official music video",
        "music video"
    )

    private val UNSAFE_ARTIST_ALIAS_NAMES = setOf(
        "untitled", "untitled artist", "no artist", "none", "n/a", "na",
        "null", "undefined", "audio", "track", "music", "podcast",
        "local", "local file", "download", "downloads", "recording", "voice memo"
    )

    private val GENERIC_TRACK_TITLES = setOf(
        "untitled", "unknown", "unknown title", "unknown track", "unknown song",
        "<unknown>", "no title", "none", "n/a", "na", "null", "undefined",
        "audio", "audio track", "recording", "voice memo", "music", "song", "track"
    )

    private val GENERIC_TRACK_NUMBER_REGEX = Regex("^track\\s*#?\\d+$", RegexOption.IGNORE_CASE)

    private val EXPLICIT_FEATURING_SEPARATOR_REGEX = Regex(
        "\\s+(?:feat\\.?|ft\\.?|featuring)\\s+",
        RegexOption.IGNORE_CASE
    )

    /**
     * True when [name] is a generic/placeholder label (e.g. "Untitled", "Unknown",
     * "Unknown Artist", "Various Artists", "Release") that must never become an
     * artist alias, because aliasing it would hijack future unrelated songs.
     */
    fun isUnsafeArtistAliasName(name: String): Boolean {
        val normalized = name.trim().lowercase()
        return name.isBlank() ||
            isUnknownArtist(name) ||
            isPlaceholderArtistName(name) ||
            normalized in UNSAFE_ARTIST_ALIAS_NAMES
    }

    /**
     * True when [title] is a generic placeholder title (e.g. "Untitled", "Unknown",
     * "Track 1") shared by unrelated files/streams.
     */
    fun isGenericTrackTitle(title: String): Boolean {
        val normalized = title.trim().lowercase()
        return normalized.isEmpty() ||
            normalized in GENERIC_TRACK_TITLES ||
            GENERIC_TRACK_NUMBER_REGEX.matches(normalized)
    }

    /**
     * True when creating a `TrackAlias` for ([title], [artist]) would risk
     * hijacking unrelated future tracks.
     */
    fun isUnsafeTrackAlias(title: String, artist: String): Boolean {
        return isGenericTrackTitle(title) ||
            (isUnsafeArtistAliasName(artist) && title.trim().length <= 2)
    }

    /**
     * True when a renamed artist name should be stored in `user_known_artists`
     * so [parse] treats it as one atomic band rather than splitting it.
     */
    fun shouldPersistAsUserKnownBand(name: String): Boolean {
        return !isUnsafeArtistAliasName(name) &&
            !EXPLICIT_FEATURING_SEPARATOR_REGEX.containsMatchIn(name) &&
            splitMechanicallyForRenameDetection(name).size > 1
    }

    /** Removes embedded "feat. Artist" and version markers (Remaster, Deluxe, Radio Edit). */
    fun cleanTrackTitle(title: String): String {
        var cleaned = title

        // Remove (feat. ...) or [feat. ...] patterns
        cleaned = cleaned.replace(EMBEDDED_FEAT_PATTERN, "")

        // Remove trailing feat. patterns without brackets
        cleaned = cleaned.replace(TRAILING_FEAT_PATTERN, "")

        // Remove common remix/version indicators for cleaner matching
        cleaned = cleaned.replace(VERSION_INFO_PATTERN, "")

        return cleaned.trim()
    }

    /** Featured artists embedded in a track title, or empty when there are none. */
    fun extractArtistsFromTitle(title: String): List<String> {
        for (pattern in FEATURING_PATTERNS) {
            val match = pattern.find(title)
            if (match != null) {
                val afterMatch = title.substring(match.range.last + 1)
                    .replace(CLOSING_BRACKET_PATTERN, "") // Remove closing bracket and anything after
                    .trim()
                if (afterMatch.isNotEmpty()) {
                    return splitArtists(afterMatch)
                }
            }
        }
        return emptyList()
    }
}
