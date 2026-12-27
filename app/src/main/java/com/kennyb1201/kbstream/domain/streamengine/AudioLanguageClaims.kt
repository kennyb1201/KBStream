package com.kennyb1201.kbstream.domain.streamengine

/**
 * Audio-language evidence read from a stream's listing and its filename.
 *
 * Release names put language tags in lists (`EN/UK`, `[uk]`, `[Hindi & English]`),
 * next to audio markers (`FR Multi Audio`), or as three-letter scene tags
 * (`RUS`, `UKR`). Bare two-letter prose is not a language tag: `uk` in a title
 * means the United Kingdom, not Ukrainian audio. A filename is higher-provenance
 * evidence than the add-on's listing text, so a filename that names only a
 * foreign language refutes an English claim in the listing.
 */
internal data class AudioLanguageClaim(
    val languages: List<String>,
    val foreign: List<String>,
    /** True when the preferred language was declared in the listing/filename. */
    val explicitEnglish: Boolean,
    val dualMarker: Boolean,
    val subtitleEnglish: Boolean,
    val fileForeignOnly: Boolean,
    val evidence: String,
    val languageClass: Int,
    /** Preferred language this claim was classified against (default en). */
    val preferredLanguage: String = ""
) {
    /** Explicit preferred audio (field name kept for source compatibility). */
    val explicitPreferred: Boolean
        get() = explicitEnglish

    val englishAssumed: Boolean
        get() = dualMarker && !explicitEnglish && foreign.isEmpty()

    val knownWrongAudio: Boolean
        get() = foreign.isNotEmpty() && !explicitEnglish
}

internal object AudioLanguageClaims {

    private val CODE2: Map<String, String> = mapOf(
        "en" to "en", "uk" to "uk", "fr" to "fr", "ru" to "ru", "de" to "de",
        "es" to "es", "it" to "it", "pt" to "pt", "ja" to "ja", "ko" to "ko",
        "zh" to "zh", "hi" to "hi", "pl" to "pl", "nl" to "nl", "tr" to "tr",
        "cs" to "cs", "sk" to "sk", "sv" to "sv", "da" to "da", "fi" to "fi",
        "el" to "el", "he" to "he", "ar" to "ar", "fa" to "fa", "ro" to "ro",
        "hu" to "hu", "bg" to "bg", "sr" to "sr", "hr" to "hr"
    )

    private val CODE3: Map<String, String> = mapOf(
        // The existing safe scene-tag set. Ambiguous three-letter words that
        // collide with film titles (chi, rum, dan, nor, fin, gre) stay out.
        "eng" to "en", "ukr" to "uk", "rus" to "ru", "fre" to "fr", "fra" to "fr",
        "ger" to "de", "deu" to "de", "spa" to "es", "esp" to "es", "ita" to "it",
        "por" to "pt", "jpn" to "ja", "kor" to "ko", "zho" to "zh",
        "hin" to "hi", "pol" to "pl", "nld" to "nl", "dut" to "nl", "tur" to "tr",
        "ces" to "cs", "cze" to "cs", "slo" to "sk", "svk" to "sk", "bul" to "bg",
        "srp" to "sr", "hrv" to "hr", "heb" to "he", "fas" to "fa"
    )

    private val FULL_NAMES: Map<String, String> = mapOf(
        "english" to "en", "ukrainian" to "uk", "french" to "fr", "german" to "de",
        "spanish" to "es", "italian" to "it", "portuguese" to "pt", "russian" to "ru",
        "polish" to "pl", "japanese" to "ja", "korean" to "ko", "chinese" to "zh",
        "hindi" to "hi", "tamil" to "ta", "telugu" to "te", "malayalam" to "ml",
        "kannada" to "kn", "punjabi" to "pa", "bengali" to "bn", "marathi" to "mr",
        "urdu" to "ur", "farsi" to "fa", "persian" to "fa", "arabic" to "ar",
        "turkish" to "tr", "dutch" to "nl", "czech" to "cs", "slovak" to "sk",
        "bulgarian" to "bg", "serbian" to "sr", "croatian" to "hr", "hebrew" to "he",
        "romanian" to "ro", "hungarian" to "hu", "greek" to "el", "swedish" to "sv",
        "norwegian" to "no", "danish" to "da", "finnish" to "fi",
        "español" to "es", "espanol" to "es", "castellano" to "es", "latino" to "es",
        "français" to "fr", "francais" to "fr", "deutsch" to "de", "italiano" to "it",
        "português" to "pt", "portugues" to "pt", "русский" to "ru", "日本語" to "ja",
        "한국어" to "ko", "中文" to "zh"
    )

    /** Full names that were already safe bare scene markers before this spec. */
    private val BARE_FOREIGN_NAMES: Set<String> = setOf(
        // The old bare regex only admitted the Indic names and Farsi. Keep that
        // set exact so film titles ("The Italian Job", "Russian Doll") never sink.
        "hindi", "tamil", "telugu", "malayalam", "kannada", "punjabi", "bengali",
        "marathi", "urdu", "farsi",
        // Own-language names of the supported preferred languages are safe
        // bare markers too (release names carry them with no separators).
        "español", "espanol", "français", "francais", "deutsch", "italiano",
        "português", "portugues", "русский", "日本語", "한국어", "中文"
    )

    private val GENERIC_DUB_MARKERS: Set<String> = setOf(
        "dub", "dubbed", "dubbing", "dubbin", "dublado", "lektor", "latino", "castellano",
        "vostfr", "truefrench", "rudub"
    )

    /**
     * SourcePicker Batch E3: a "dubbed" claim with no language named reads as
     * a preferred-language dub, not as a foreign row. Named-language tags
     * (DUBBED PL, [ENG-Dubbing PL]) still carry their own foreign claim.
     */
    private val NEUTRAL_DUB_MARKERS: Set<String> = setOf("dub", "dubbed", "dubbing", "dubbin")

    /** Every language spelling the parser knows, for subtitle-clause masking. */
    private val LANGUAGE_ALT: String =
        (FULL_NAMES.keys + CODE3.keys + CODE2.keys)
            .filter { it.isNotBlank() }
            .distinct()
            .sortedByDescending { it.length }
            .joinToString("|") { java.util.regex.Pattern.quote(it) }

    /** Subtitle vocabulary across the shipped locales, not English alone. */
    private val SUBTITLE_WORD =
        """(?:subtitles?|subtítulos|subtitulos|untertitel|字幕|sous[-\s]?titres|legendas|subs?|subbed|srt)"""

    private val SUBTITLE_AFTER = Regex(
        """(?<![\p{L}])($LANGUAGE_ALT)[\s._-]?$SUBTITLE_WORD(?![\p{L}])""",
        RegexOption.IGNORE_CASE
    )
    private val SUBTITLE_BEFORE = Regex(
        """(?<![\p{L}])$SUBTITLE_WORD\s*(?:[:=\-]|in|en|de|mit|with|para)?\s*($LANGUAGE_ALT)(?![\p{L}])""",
        RegexOption.IGNORE_CASE
    )

    private val DUAL_MARKER = Regex(
        """\b(dual|multi)(?:[.\s_-]?audio)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val AUDIO_MARKER = Regex(
        """\b(dual|multi|audio|dub|dubbed|dubbing|dubbin\w*|dublado|lektor|latin|latino|castellano|vostfr|truefrench|rudub)\b""",
        RegexOption.IGNORE_CASE
    )
    private val WORD = Regex("""[\p{L}]+""")
    private val BRACKET_SINGLETON = Regex("""\[\s*([A-Za-z]{2,12})\s*]""")

    /** Release markers that make a following filename token a release tag. */
    private val FILENAME_RELEASE_BEFORE = Regex(
        """(?:2160p|1440p|1080p|720p|480p|4k|uhd|web[.\s_-]?dl|webrip|blu[.\s_-]?ray|bdrip|brrip|remux|hdrip|hdtv|dvdrip|x264|x265|h264|h265|hevc|10bit|8bit|hdr|s\d{1,2}e\d{1,2}|\b(?:19|20)\d{2}\b)""",
        RegexOption.IGNORE_CASE
    )

    private data class Parse(
        val languages: List<String>,
        val foreign: List<String>,
        val explicitEnglish: Boolean,
        val dualMarker: Boolean,
        val subtitleEnglish: Boolean,
        val bracketForeign: String? = null,
        /** A neutral "dubbed" was the only language signal (Batch E3). */
        val genericDubOnly: Boolean = false
    )

    private fun languageOfToken(token: String): String? = when {
        token == "english" || token == "eng" || token == "en" -> "en"
        token == "pl" -> "pl"
        token == "rudub" -> "ru"
        token in CODE3 -> CODE3[token]
        token in BARE_FOREIGN_NAMES -> FULL_NAMES[token]
        token in FULL_NAMES -> FULL_NAMES[token]
        token in CODE2 -> CODE2[token]
        else -> null
    }

    fun normalizePreferredLanguage(preferredLanguage: String?): String =
        preferredLanguage
            ?.trim()
            ?.substringBefore('-')
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: "en"

    fun analyze(
        listingText: String,
        filenameText: String,
        preferredLanguage: String = ""
    ): AudioLanguageClaim {
        val preferred = normalizePreferredLanguage(preferredLanguage)
        val listing = parse(listingText, filenameContext = false, preferred = preferred)
        val file = parse(filenameText, filenameContext = true, preferred = preferred)

        var languages = listing.languages
        var foreign = listing.foreign
        var explicitEnglish = listing.explicitEnglish
        var dualMarker = listing.dualMarker
        var subtitleEnglish = listing.subtitleEnglish
        var fileForeignOnly = false

        val listingHasLanguageClaim =
            !listing.genericDubOnly &&
                (listing.languages.isNotEmpty() || listing.explicitEnglish ||
                    listing.foreign.isNotEmpty() || listing.bracketForeign != null)
        if (file.languages.isNotEmpty() && !listingHasLanguageClaim) {
            languages = file.languages
            foreign = file.foreign
            explicitEnglish = file.explicitEnglish
            dualMarker = file.dualMarker
            subtitleEnglish = file.subtitleEnglish || listing.subtitleEnglish
            if (file.foreign.isNotEmpty() && !file.explicitEnglish && file.languages.size == 1) {
                fileForeignOnly = true
            }
        } else if (listingHasLanguageClaim &&
            listing.bracketForeign != null &&
            (listing.explicitEnglish || listing.foreign.any { it != listing.bracketForeign })
        ) {
            // A singleton bracketed file tag such as `[uk]` next to a listing's
            // `EN/UK` claim refutes the listing (same provenance rule as the
            // filename): the file tag names only a foreign language.
            val only = listing.bracketForeign!!
            languages = listOf(only)
            foreign = listOf(only)
            explicitEnglish = false
            dualMarker = false
            fileForeignOnly = true
        }

        val assumed = dualMarker && !explicitEnglish && foreign.isEmpty()
        val languageClass = when {
            explicitEnglish && foreign.isNotEmpty() -> StreamRanker.LANG_DUB
            explicitEnglish -> StreamRanker.LANG_ENGLISH
            assumed -> StreamRanker.LANG_DUB
            foreign.isNotEmpty() -> StreamRanker.LANG_FOREIGN
            else -> StreamRanker.LANG_SILENT
        }
        val prefWord = if (preferred == "en") "eng" else preferred
        val evidence = when {
            fileForeignOnly -> "file-${foreign.first()}-only"
            explicitEnglish && foreign.isNotEmpty() -> "$prefWord+" + foreign.joinToString("+")
            explicitEnglish -> prefWord
            dualMarker && foreign.isNotEmpty() ->
                "dual+" + foreign.joinToString("+") + "-no-" +
                    (if (preferred == "en") "en" else preferred)
            subtitleEnglish -> if (preferred == "en") "eng-subs-only" else "$preferred-subs-only"
            foreign.isNotEmpty() ->
                if (foreign.size == 1) "${foreign.first()}-only" else foreign.joinToString("+") + "-only"
            dualMarker -> "dual-assumed"
            else -> "none"
        }
        val orderedLanguages = buildList {
            if (explicitEnglish) add(preferred)
            addAll(languages.filter { it != preferred })
        }
        return AudioLanguageClaim(
            languages = orderedLanguages,
            foreign = foreign,
            explicitEnglish = explicitEnglish,
            dualMarker = dualMarker,
            subtitleEnglish = subtitleEnglish,
            fileForeignOnly = fileForeignOnly,
            evidence = evidence,
            languageClass = languageClass,
            preferredLanguage = preferred
        )
    }

    private fun parse(raw: String, filenameContext: Boolean, preferred: String): Parse {
        if (raw.isBlank()) {
            return Parse(emptyList(), emptyList(), false, false, false)
        }
        val text = raw.lowercase()
        val subtitleMask = BooleanArray(raw.length)
        var subtitleEnglish = false
        fun maskMatch(m: MatchResult, hasEnglish: Boolean) {
            for (i in m.range) if (i in subtitleMask.indices) subtitleMask[i] = true
            if (hasEnglish) subtitleEnglish = true
        }
        SUBTITLE_AFTER.findAll(raw).forEach { m ->
            val g = m.groupValues[1].lowercase()
            maskMatch(m, languageOfToken(g) == preferred)
        }
        SUBTITLE_BEFORE.findAll(raw).forEach { m ->
            val g = m.groupValues[1].lowercase()
            maskMatch(m, languageOfToken(g) == preferred)
        }

        /**
         * SourcePicker Batch E3: filename language tokens only count when they
         * sit after a release marker or beside an audio marker - never because
         * a title word happens to touch a dot separator.
         */
        fun filenameReleaseContext(lower: String, start: Int): Boolean {
            val before = lower.substring((start - 28).coerceAtLeast(0), start)
            val after = lower.substring(start.coerceAtMost(lower.length))
            return AUDIO_MARKER.containsMatchIn(before) ||
                FILENAME_RELEASE_BEFORE.containsMatchIn(before) ||
                AUDIO_MARKER.find(after)?.range?.first?.let { it <= 16 } == true
        }

        val dualMarker = DUAL_MARKER.containsMatchIn(text)
        val bracketForeign = BRACKET_SINGLETON.findAll(raw)
            .mapNotNull { match -> languageOfToken(match.groupValues[1].lowercase()) }
            .firstOrNull { it != preferred }
        val languages = LinkedHashSet<String>()
        val foreign = LinkedHashSet<String>()
        var genericDubMarker = false
        var neutralDubMarker = false

        for (m in WORD.findAll(raw)) {
            val start = m.range.first
            val end = m.range.last + 1
            if (start < subtitleMask.size && subtitleMask[start]) continue
            if (start < subtitleMask.size && end - 1 < subtitleMask.size && subtitleMask[end - 1]) continue
            val rawToken = m.value
            val token = rawToken.lowercase()

            val canon: String?
            val bareAllowed: Boolean
            when {
                token == "english" -> {
                    canon = "en"
                    bareAllowed = true
                }
                token == "eng" -> {
                    canon = "en"
                    bareAllowed = true
                }
                token == "pl" -> {
                    canon = "pl"
                    bareAllowed = true
                }
                token == "rudub" -> {
                    canon = "ru"
                    bareAllowed = true
                }
                token in GENERIC_DUB_MARKERS -> {
                    canon = null
                    bareAllowed = false
                    genericDubMarker = true
                    if (token in NEUTRAL_DUB_MARKERS) neutralDubMarker = true
                }
                token.startsWith("dubbin") -> {
                    canon = null
                    bareAllowed = false
                    genericDubMarker = true
                    neutralDubMarker = true
                }
                token in CODE3 -> {
                    canon = CODE3[token]
                    bareAllowed = true
                }
                token in BARE_FOREIGN_NAMES -> {
                    canon = FULL_NAMES[token]
                    bareAllowed = true
                }
                token in CODE2 -> {
                    canon = CODE2[token]
                    bareAllowed = (token == "en" && rawToken == "EN") ||
                        (inLanguageContext(raw, text, start, end, filenameContext) &&
                            (!filenameContext || filenameReleaseContext(text, start)))
                }
                token in FULL_NAMES -> {
                    canon = FULL_NAMES[token]
                    // An ALL-CAPS full language name is a release tag
                    // (`Show.S01E01.1080p.WEB-DL.SPANISH`); mixed-case prose
                    // ("The Italian Job") still needs list/marker context.
                    // In a filename, a title word ("It.2017", "The.French.
                    // Connection") is not a release tag: it needs an explicit
                    // release/audio marker before it or ALL CAPS.
                    val contextual = inLanguageContext(raw, text, start, end, filenameContext) &&
                        (!filenameContext || filenameReleaseContext(text, start))
                    bareAllowed = contextual ||
                        (rawToken.length > 1 && rawToken == rawToken.uppercase())
                }
                else -> {
                    canon = null
                    bareAllowed = false
                }
            }
            val canonical = canon
            if (canonical == null || !bareAllowed) continue
            // A bare "en" in prose is a preposition, not a language tag.
            if (token == "en" && rawToken != "EN" &&
                !inLanguageContext(raw, text, start, end, filenameContext)
            ) continue
            languages += canonical
            if (canonical != preferred) foreign += canonical
        }
        var explicitEnglish = preferred in languages
        if (neutralDubMarker && foreign.isEmpty() && !explicitEnglish) {
            // Generic "dubbed" with no language named is the preferred-language
            // dub (E3), not a foreign-audio row.
            languages += preferred
            explicitEnglish = true
        } else if (genericDubMarker && foreign.isEmpty() && !explicitEnglish) {
            foreign += "dub"
        }
        return Parse(
            languages = languages.toList(),
            foreign = foreign.toList(),
            explicitEnglish = explicitEnglish,
            dualMarker = dualMarker,
            subtitleEnglish = subtitleEnglish,
            bracketForeign = bracketForeign,
            genericDubOnly = neutralDubMarker && foreign.isEmpty() && languages.size == 1
        )
    }

    private fun inLanguageContext(
        raw: String,
        lower: String,
        start: Int,
        end: Int,
        filenameContext: Boolean
    ): Boolean {
        if (insideBracket(lower, start)) return true

        var left = start - 1
        while (left >= 0 && raw[left].isWhitespace()) left--
        if (left >= 0 && isListSeparator(raw[left], filenameContext)) return true

        var right = end
        while (right < raw.length && raw[right].isWhitespace()) right++
        if (right < raw.length && isListSeparator(raw[right], filenameContext)) return true

        // Adjacent to an audio/dub marker, within a short release-tag window.
        val windowStart = (start - 24).coerceAtLeast(0)
        val windowEnd = (end + 24).coerceAtMost(lower.length)
        for (m in AUDIO_MARKER.findAll(lower.substring(windowStart, windowEnd))) {
            val markerStart = windowStart + m.range.first
            val markerEnd = windowStart + m.range.last + 1
            if (markerEnd <= start && start - markerEnd <= 16) return true
            if (markerStart >= end && markerStart - end <= 16) return true
        }
        return false
    }

    private fun isListSeparator(c: Char, filenameContext: Boolean): Boolean =
        c == '/' || c == '+' || c == '&' || c == ',' || c == '|' ||
            (filenameContext && (c == '.' || c == '_' || c == '-'))

    private fun insideBracket(text: String, pos: Int): Boolean {
        var square = 0
        var paren = 0
        for (i in 0 until pos.coerceAtMost(text.length)) {
            when (text[i]) {
                '[' -> square++
                ']' -> if (square > 0) square--
                '(' -> paren++
                ')' -> if (paren > 0) paren--
            }
        }
        return square > 0 || paren > 0
    }
}
