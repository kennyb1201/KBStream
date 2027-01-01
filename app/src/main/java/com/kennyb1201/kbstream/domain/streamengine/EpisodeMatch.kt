package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudRules
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.SchemeKind

/**
 * Whether a source is the episode that was asked for.
 *
 * Reported bug: "Paw Patrol is still playing the wrong episodes" — with a
 * diagnostics report that could not explain it, because the app is internally
 * consistent. Every session line agreed with the id its stream was resolved
 * for, so the identity plumbing was never the problem: the *file* the add-on
 * handed back for that id was another episode.
 *
 * That is what happens wherever a show's episode numbering disagrees with the
 * numbering its releases carry. Paw Patrol is the textbook case. TMDB — and so
 * this app, and so the add-on's own metadata, which is TMDB-derived too —
 * splits season three into single 12-minute segments, fifty of them, while
 * every release of that season is named for a broadcast half-hour; the file
 * that holds segment 30 is named "S03E15". An add-on asked for "S03E30" can
 * therefore match no release name at all, and whatever its search does return
 * is handed straight to auto-play, which takes the head of the list without
 * ever asking whether the file claims to be the episode.
 *
 * So this is the question auto-play and the picker now ask first: does the
 * source say it is this episode? The answer is read from the source's own text
 * — its title, description, name, filename hint, or the filename in its link —
 * and never guessed from the title of the show:
 *
 *  - [Verdict.MATCHES]: the text names the requested season and episode.
 *  - [Verdict.DIFFERENT]: the text names the requested season and *another*
 *    episode. This is the answer that must never play by itself in silence.
 *  - [Verdict.UNKNOWN]: the text says nothing about the episode, or names a
 *    numbering that cannot be compared with the request at all — a different
 *    season (releases that number a show's episodes absolutely, "S01E1100" for
 *    what the metadata calls S22E17, are the everyday case), or a bare "E15"
 *    with no season next to it. Deliberately conservative: only a plain
 *    contradiction counts as [Verdict.DIFFERENT], because a file that does not
 *    contradict the request may well *be* it, and treating unlabeled sources
 *    as wrong would break auto-play for every show whose releases are simply
 *    unnamed.
 */
object EpisodeMatch {

    /** What a source's own text says about the episode it holds. */
    enum class Verdict {
        /** The text names the requested season and episode. */
        MATCHES,

        /** The text names the requested season and a different episode. */
        DIFFERENT,

        /** The text names no episode, or one that cannot be compared. */
        UNKNOWN
    }

    /**
     * Everything the equivalence rules need beyond the request itself.
     *
     * [scheme] is the persisted [EpisodeScheme] for the show, or null when none
     * is stored. [seasonDeclarations] is every episode the same source list
     * declares in the requested season; the unlearned reverse rule uses it as
     * its corroborating signal (multiple sources naming numbers in the same
     * doubled range).
     */
    data class Context(
        val runtimeMinutes: Int? = null,
        val scheme: EpisodeScheme? = null,
        val seasonCount: Int? = null,
        val orderActive: Boolean = false,
        val seasonDeclarations: List<Int> = emptyList(),
        /** App language when explicit, otherwise en (Auto stays byte-identical). */
        val preferredLanguage: String = "",
        /** Requested show/movie title for the title-identity verdict. */
        val showTitle: String? = null,
        /** Requested release year, when the target carries one. */
        val showYear: Int? = null
    ) {
        /**
         * Adds the same-season declarations from [streams] when the caller did
         * not already supply a list-level set. A context built by a picker or
         * the background resolve already has it; direct domain callers can rely
         * on this enrichment so every surface reads the same signal.
         */
        fun withStreamDeclarations(streams: List<Stream>, season: Int?): Context {
            if (season == null || seasonDeclarations.isNotEmpty()) return this
            val declaredEpisodes = streams.flatMap { stream ->
                EpisodeMatch.declared(stream)
                    ?.takeIf { it.season == season }
                    ?.episodes
                    ?.toList()
                    ?: emptyList()
            }
            return if (declaredEpisodes.isEmpty()) this
            else copy(seasonDeclarations = declaredEpisodes)
        }
    }

    /**
     * A verified bundle equivalence for a requested episode, with the factor
     * that proves it and the TMDB episodes the declared file covers.
     */
    data class Equivalence(
        val kind: SchemeKind,
        val factor: Int,
        val coveredEpisodes: List<Int>
    )

    /**
     * The (season, episode) a source declares, or null when it declares none.
     *
     * [season] is null for a bare "E15", which names an episode without saying
     * which season it belongs to.
     */
    data class Declared(
        val season: Int?,
        val episode: Int,
        val episodes: Set<Int> = setOf(episode)
    ) {
        fun contains(value: Int): Boolean = value in episodes || value == episode

        val isMultiEpisode: Boolean get() = episodes.size > 1
    }

    /**
     * A1/A2: title identity beside the episode identity. The parse uses the
     * TorBox cloud release-title rules (same normalized-title comparison and
     * year agreement), and stays conservative: only a release title that
     * confidently names another show/movie is DIFFERENT. Alternate/foreign
     * titles, ambiguous token overlaps and opaque hoster paths are UNKNOWN, so
     * they keep today's picker-visible behaviour instead of blocking autoplay.
     */
    data class TitleCheck(
        val verdict: Verdict,
        val expectedTitle: String? = null,
        val declaredTitle: String? = null,
        val declaredYear: Int? = null,
        val declaredFrom: String? = null,
        val contradiction: Boolean = false,
        val contradictionReason: String? = null
    )

    fun titleVerdict(
        stream: Stream,
        showTitle: String?,
        year: Int? = null
    ): Verdict = titleCheck(stream, showTitle, year).verdict

    fun titleVerdict(stream: Stream, context: Context): Verdict =
        titleVerdict(stream, context.showTitle, context.showYear)

    /** The literal the app prints when a show has no name yet. */
    // Kept split so the placeholder literal has one home in HomeUpNext.kt.
    private const val UNKNOWN_SHOW_NAME = "Unknown " + "Show"

    /** Id prefixes that can only ever be an internal media lookup key. */
    private val RAW_ID_PREFIXES = setOf(
        "tmdb", "imdb", "simkl", "tvdb", "trakt", "kitsu", "mal", "anilist", "anidb"
    )

    /**
     * A1: whether [raw] is the placeholder or an internal raw id rather than a
     * title. Both are "no name", exactly like blank: a placeholder/id can never
     * become the expected title a release is judged against, or every real file
     * for the show would read as DIFFERENT and be refused.
     */
    fun isNoTitleShowName(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        if (trimmed.equals(UNKNOWN_SHOW_NAME, ignoreCase = true)) return true
        return looksLikeRawShowId(trimmed)
    }

    /** The raw-id shapes the app itself emits for a parent/stream id. */
    private fun looksLikeRawShowId(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        if (
            trimmed.startsWith("tt", ignoreCase = true) &&
            trimmed.length > 2 &&
            trimmed.substring(2).all { it.isDigit() }
        ) {
            return true
        }
        // Bare numeric ids are lookup keys too in this context. Titles that are
        // years ("1923") lose only the title fence, never their episode match.
        if (trimmed.all { it.isDigit() }) return true
        val segments = trimmed.split(':')
        if (segments.size >= 2 && segments.all(::numericIdSegment)) return true
        val prefix = segments.first().lowercase()
        return prefix in RAW_ID_PREFIXES && segments.drop(1).let { rest ->
            rest.isNotEmpty() && rest.all(::numericIdSegment)
        }
    }

    private fun numericIdSegment(segment: String): Boolean {
        if (segment.isEmpty()) return false
        if (segment.all { it.isDigit() }) return true
        return segment.startsWith("tt", ignoreCase = true) &&
            segment.length > 2 &&
            segment.substring(2).all { it.isDigit() }
    }

    /**
     * A2: the show title a matcher may use, or null when the producer only had
     * a placeholder/raw id. One helper for every producer, so the pending
     * handoff, picker and manual-mismatch paths cannot drift apart.
     */
    fun matchableShowTitle(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.equals(UNKNOWN_SHOW_NAME, ignoreCase = true)) return null
        if (looksLikeRawShowId(trimmed)) return null
        val heading = TorBoxCloudRules.showTitleOf(trimmed).trim()
        if (heading.isNotEmpty() && heading != trimmed) {
            if (heading.equals(UNKNOWN_SHOW_NAME, ignoreCase = true)) return null
            if (looksLikeRawShowId(heading)) return null
        }
        return trimmed
    }

    fun titleCheck(
        stream: Stream,
        showTitle: String?,
        year: Int? = null
    ): TitleCheck {
        val rawExpected = matchableShowTitle(showTitle) ?: return TitleCheck(Verdict.UNKNOWN)
        val expectedSource = TorBoxCloudRules.showTitleOf(rawExpected)
        if (isNoTitleShowName(expectedSource)) return TitleCheck(Verdict.UNKNOWN)
        val expectedParsed = TorBoxCloudRules.parseName(expectedSource)
        val expectedClean = expectedParsed?.title?.takeIf { it.isNotBlank() } ?: expectedSource
        if (isNoTitleShowName(expectedClean)) return TitleCheck(Verdict.UNKNOWN)
        val expectedNorm = TorBoxCloudRules.normalizedTitle(expectedClean)
        val expectedYear = year ?: expectedParsed?.year
        if (expectedNorm.isBlank()) return TitleCheck(Verdict.UNKNOWN, expectedTitle = expectedClean)

        val fields = rawTitleFields(stream).mapNotNull { field ->
            parseTitleField(field, expectedNorm, expectedYear)
        }
        if (fields.isEmpty()) return TitleCheck(Verdict.UNKNOWN, expectedTitle = expectedClean)

        val filenameFields = fields.filter { it.kind == "filename" || it.kind == "link" }
        val stampedFields = fields.filter { it.kind != "filename" && it.kind != "link" }
        val filenameDifferent = filenameFields.firstOrNull { it.relation == TitleRelation.DIFFERENT }
        val filenameMatch = filenameFields.firstOrNull { it.relation == TitleRelation.MATCH }
        val stampedDifferent = stampedFields.firstOrNull { it.relation == TitleRelation.DIFFERENT }
        val stampedMatch = stampedFields.firstOrNull { it.relation == TitleRelation.MATCH }
        val titleField = stampedFields.firstOrNull { it.kind == "title" }

        var verdict = Verdict.UNKNOWN
        var primary: ParsedTitleField? = null
        var contradiction = false
        var contradictionReason: String? = null
        when {
            filenameDifferent != null -> {
                verdict = Verdict.DIFFERENT
                primary = filenameDifferent
                if (stampedMatch != null) {
                    contradiction = true
                    contradictionReason = "filename-vs-stamped"
                } else if (stampedDifferent != null &&
                    TorBoxCloudRules.normalizedTitle(stampedDifferent.title) !=
                    filenameDifferent.normalized
                ) {
                    contradiction = true
                    contradictionReason = "filename-vs-stamped"
                }
            }
            filenameMatch != null -> {
                verdict = Verdict.MATCHES
                primary = filenameMatch
                if (stampedDifferent != null) {
                    contradiction = true
                    contradictionReason = "stamped-vs-filename"
                }
            }
            titleField?.relation == TitleRelation.DIFFERENT -> {
                verdict = Verdict.DIFFERENT
                primary = titleField
                if (stampedMatch != null && stampedMatch !== titleField) {
                    contradiction = true
                    contradictionReason = "title-vs-stamped"
                }
            }
            titleField?.relation == TitleRelation.MATCH -> {
                verdict = Verdict.MATCHES
                primary = titleField
            }
            stampedDifferent != null -> {
                primary = stampedDifferent
                verdict = if (stampedMatch != null) Verdict.UNKNOWN else Verdict.DIFFERENT
            }
            stampedMatch != null -> {
                verdict = Verdict.MATCHES
                primary = stampedMatch
            }
            else -> {
                primary = fields.firstOrNull()
                verdict = Verdict.UNKNOWN
            }
        }
        if (verdict == Verdict.UNKNOWN && primary == null) primary = fields.firstOrNull()
        if (!contradiction) {
            crossFieldContradiction(stream)?.let { reason ->
                contradiction = true
                contradictionReason = reason
            }
        }
        return TitleCheck(
            verdict = verdict,
            expectedTitle = expectedClean,
            declaredTitle = primary?.title,
            declaredYear = primary?.year,
            declaredFrom = primary?.kind,
            contradiction = contradiction,
            contradictionReason = contradictionReason
        )
    }

    /** The filename/link/title field a title verdict read first, for diagnostics. */
    fun sourceFilename(stream: Stream): String? =
        stream.behaviorHints?.filename?.takeIf { it.isNotBlank() }
            ?: linkFileName(stream)?.takeIf { it.isNotBlank() }

    /** Paste-safe title verdict/label for rank and session diagnostics. */
    fun titleDiagnosticLabel(stream: Stream, context: Context): String? {
        val expected = matchableShowTitle(context.showTitle) ?: return null
        val check = titleCheck(stream, expected, context.showYear)
        val declared = check.declaredTitle?.replace(Regex("\\s+"), "_")?.take(64) ?: "none"
        val from = check.declaredFrom ?: "none"
        return "title=$declared from=$from titleVerdict=${check.verdict.name}" +
            (if (check.contradiction) {
                " titleContradiction=${check.contradictionReason ?: "yes"}"
            } else {
                ""
            })
    }

    private enum class TitleRelation { MATCH, DIFFERENT, AMBIGUOUS }

    private data class ParsedTitleField(
        val raw: String,
        val kind: String,
        val title: String,
        val normalized: String,
        val year: Int?,
        val relation: TitleRelation,
        val ambiguous: Boolean
    )

    private data class RawTitleField(val raw: String, val kind: String)

    private val TITLE_RELEASE_SIGNAL = Regex(
        """(?i)\b(2160p|1080p|720p|480p|4k|uhd|web[.\s_-]?rip|web[.\s_-]?dl|blu[.\s_-]?ray|brrip|hdtv|x264|x265|hevc|h\.?264|h\.?265|remux|hdr|dv|atmos)\b"""
    )
    private val TITLE_ALTERNATE_MARKER = Regex(
        """(?i)\b(aka|a\.k\.a|also known as|alt(?:ernative)?[.\s_-]?title|international[.\s_-]?title|original[.\s_-]?title|local[.\s_-]?title)\b"""
    )
    private val TITLE_FOREIGN_MARKER = Regex(
        """(?i)\b(french|francais|german|deutsch|spanish|espanol|castellano|latino|italian|italiano|portuguese|portugues|russian|japanese|korean|chinese|hindi|tamil|telugu|turkish|polish|dutch|swedish|norwegian|danish|finnish|greek|arabic|hebrew|vietnamese|vostfr|truefrench|dubbed|dub|foreign|international|latin|multi)\b"""
    )
    private val TITLE_STOPWORDS = setOf(
        "the", "a", "an", "and", "or", "of", "in", "on", "to", "for", "with",
        "de", "la", "el", "le", "les", "der", "die", "das"
    )
    private val TITLE_SIZE_TOKEN = Regex("""(?i)\b\d+(?:\.\d+)?\s*(?:gb|mb)\b""")
    private val TITLE_ADDON_LABEL_TOKEN = Regex(
        """(?i)\b(4khdhub|sootio|aiostreams|comet|mediafusion|torrentio|prowlarr|jackett|stremio|hoster)\b"""
    )

    private fun rawTitleFields(stream: Stream): List<RawTitleField> = buildList {
        stream.title?.takeIf { it.isNotBlank() }?.let { add(RawTitleField(it, "title")) }
        stream.description?.takeIf { it.isNotBlank() }?.let { add(RawTitleField(it, "description")) }
        stream.name?.takeIf { it.isNotBlank() }?.let { add(RawTitleField(it, "name")) }
        stream.behaviorHints?.filename?.takeIf { it.isNotBlank() }
            ?.let { add(RawTitleField(it, "filename")) }
        linkFileName(stream)?.takeIf { it.isNotBlank() }
            ?.let { add(RawTitleField(it, "link")) }
    }

    private fun parseTitleField(
        field: RawTitleField,
        expectedNorm: String,
        expectedYear: Int?
    ): ParsedTitleField? {
        val raw = field.raw.replace('\n', ' ').replace('\r', ' ').trim()
        if (raw.isBlank()) return null
        val marker = declaredIn(raw) != null
        val releaseSignal = TITLE_RELEASE_SIGNAL.containsMatchIn(raw)
        val parsed = TorBoxCloudRules.parseName(raw) ?: return null
        val parsedTitle = parsed.title.trim()
        if (parsedTitle.isBlank()) return null
        val normalized = TorBoxCloudRules.normalizedTitle(parsedTitle)
        if (normalized.length < 2) return null
        val words = parsedTitle.split(Regex("\\s+")).filter { it.isNotBlank() }
        val isFilename = field.kind == "filename" || field.kind == "link"
        // A2: formatted add-on labels ("4KHDHub Sootio 7.83GB") without an S/E
        // marker, year or release token are not release identities.
        val labelOnly = !isFilename && !marker && !releaseSignal && parsed.year == null &&
            (TITLE_SIZE_TOKEN.containsMatchIn(raw) || TITLE_ADDON_LABEL_TOKEN.containsMatchIn(raw))
        // Opaque hoster paths (one token, no S/E marker/year/release token) are
        // UNKNOWN; they never become a false DIFFERENT title.
        val credible = !labelOnly &&
            (marker || releaseSignal || parsed.year != null || words.size >= 2)
        if (!credible) return null
        val ambiguous = TITLE_ALTERNATE_MARKER.containsMatchIn(raw) ||
            TITLE_FOREIGN_MARKER.containsMatchIn(raw) ||
            TITLE_ALTERNATE_MARKER.containsMatchIn(parsedTitle) ||
            TITLE_FOREIGN_MARKER.containsMatchIn(parsedTitle) ||
            parsedTitle.any { it.code > 127 }
        val titlesAgree = titleNamesAgree(expectedNorm, parsedTitle, normalized)
        val yearsConflict = expectedYear != null && parsed.year != null &&
            !TorBoxCloudRules.yearsAgree(parsed.year, expectedYear)
        val relation = when {
            titlesAgree && yearsConflict -> if (ambiguous) TitleRelation.AMBIGUOUS else TitleRelation.DIFFERENT
            titlesAgree -> TitleRelation.MATCH
            ambiguous -> TitleRelation.AMBIGUOUS
            titleTokensOverlap(expectedNorm, parsedTitle) -> TitleRelation.AMBIGUOUS
            else -> TitleRelation.DIFFERENT
        }
        return ParsedTitleField(
            raw = raw,
            kind = field.kind,
            title = parsedTitle,
            normalized = normalized,
            year = parsed.year,
            relation = relation,
            ambiguous = ambiguous
        )
    }

    private fun titleNamesAgree(expectedNorm: String, parsedTitle: String, parsedNorm: String): Boolean {
        if (expectedNorm.isBlank() || parsedNorm.isBlank()) return false
        if (expectedNorm == parsedNorm) return true
        if (expectedNorm.length >= 4 && parsedNorm.contains(expectedNorm)) return true
        if (parsedNorm.length >= 4 && expectedNorm.contains(parsedNorm)) return true
        return false
    }

    private fun titleTokensOverlap(expectedNorm: String, parsedTitle: String): Boolean {
        val expectedTokens = Regex("[a-z0-9]+").findAll(expectedNorm.lowercase())
            .map { it.value }.filter { it.length >= 3 && it !in TITLE_STOPWORDS }.toSet()
        val parsedTokens = Regex("[a-z0-9]+").findAll(parsedTitle.lowercase())
            .map { it.value }.filter { it.length >= 3 && it !in TITLE_STOPWORDS }.toSet()
        return expectedTokens.isNotEmpty() && parsedTokens.isNotEmpty() &&
            expectedTokens.any { it in parsedTokens }
    }

    /**
     * The separators release names use between the parts of an episode
     * marker — "S03E15", "S03.E15", "S03 E15", "S03 - E15", "S03_E15" —
     * collapsed to a single space before the patterns below are run. One
     * normalization instead of a separator class repeated in every pattern,
     * which is also what makes "S03 - E15" (whose marker spaces straddle the
     * dash) read the same as "S03-E15".
     */
    private val SEPARATORS = Regex("""[\s._-]+""")

    // "S03E15", "s3e15" and — after normalization — "S03 E15", "S03-E15" and
    // "S03 - E15", which all arrive as "s03e15" or "s03 e15". Lowercase,
    // because the search is run against lowercased text.
    private val SEASON_EPISODE =
        Regex("""(?<![0-9a-z])s(\d{1,2}) ?e(\d{1,3})(?![0-9])""")

    private val RAW_SEASON_EPISODE =
        Regex("""(?<![0-9a-z])s(\d{1,2})[\s._-]*e(\d{1,3})(?![0-9])""")

    private val RAW_RANGE =
        Regex("""^[\s._-]*-[\s._-]*e?(\d{1,3})(?![0-9a-z])""")

    private val RAW_NEXT_EPISODE =
        Regex("""^[\s._-]*e(\d{1,3})(?![0-9a-z])""")

    // "3x15". Bounded on both sides, so the "1920x1080" in a resolution label
    // is not read as season 20 of episode 108.
    private val SEASON_X_EPISODE =
        Regex("""(?<![0-9a-z])(\d{1,2})x(\d{1,3})(?![0-9])""")

    // "Season 3 Episode 15", "Season 3 Ep. 15".
    private val SEASON_WORD_EPISODE =
        Regex(
            """(?<![0-9a-z])season ?(\d{1,2}) ?(?:episode|ep\.?) ?(\d{1,3})(?![0-9])"""
        )

    /**
     * The highest rate worth entertaining for one episode, in Mbps: above the
     * UHD Blu-ray maximum, so nothing a consumer release of that length
     * carries reaches it.
     *
     * A size says nothing on its own — it has to be read against a length — and
     * this is the ceiling that turns the pair into a yes or no. Deliberately
     * generous: it exists to catch a whole season sitting where an episode
     * should be (a 12-minute episode cannot be 13 GB without 150 Mbps), never
     * to second-guess an unusual but honest release.
     */
    private const val MAX_EPISODE_MBPS = 100.0

    /**
     * A name that pins a season without ever naming an episode of it — "S03",
     * "Season 3", "S03 COMPLETE". Read only when [declared] found no episode,
     * since "S03E15" names the season too and is emphatically not a pack.
     */
    private val SEASON_MARKER =
        Regex("""(?<![0-9a-z])(?:s|season ?)(\d{1,2})(?![0-9])""")

    /** C4: a release that calls itself complete or a full season is a pack. */
    private val PACK_WORD =
        Regex("""(?<![0-9a-z])(?:complete|full season|whole season|series pack|season pack)(?![0-9a-z])""")

    // A bare "E15". Read, but it can never contradict a request: see [verdict].
    // The digit cap is what keeps an absolutely-numbered "E1100" out of this -
    // it is not an episode number this app's metadata will ever name, and
    // guessing a truncated 110 out of it would invent the mismatch this whole
    // object exists to catch.
    private val BARE_EPISODE =
        Regex("""(?<![0-9a-z])e(\d{1,3})(?![0-9])""")

    /**
     * The (season, episode) a play request's id names, or null when it names
     * none.
     *
     * A series video id is "<show id>:<season>:<episode>", where the show part
     * is whatever the add-on calls the show ("tt...", "kitsu:..." — anything),
     * so only the last two colon-separated segments are read, and only when
     * both of them are numbers. A movie id, a show-level id, or anything else
     * answers null — which callers must read as "the id does not say" rather
     * than "the id says nothing is there".
     */
    fun requestedFrom(streamId: String?): Pair<Int, Int>? {
        val parts = streamId?.trim()?.split(':') ?: return null
        if (parts.size < 3) return null
        val episode = parts[parts.size - 1].toIntOrNull() ?: return null
        val season = parts[parts.size - 2].toIntOrNull() ?: return null
        return season to episode
    }

    /**
     * The show id a series stream id was written under, or null when the id
     * names no episode at all.
     *
     * The mirror of [requestedFrom] - the same parse, the part it drops - and
     * it answers null on exactly the ids that one does, so the two can never
     * disagree about whether a given id says where it points.
     *
     * It exists because a stream id the app was HANDED is not necessarily one
     * the app would build now: a playback-history row or a deep link carries
     * the show the id was filed under at the time, and a row written before the
     * root was verified carries the catalog's id instead of TMDB's. Its episode
     * half is still the file that was played, so the caller that has the right
     * root re-reads the id against it rather than asking for a stream under an
     * id it can no longer vouch for (see `DetailScreen`'s play target).
     */
    fun seriesRootFrom(streamId: String?): String? {
        val id = streamId?.trim() ?: return null
        if (requestedFrom(id) == null) return null
        return id.split(':').dropLast(2).joinToString(":")
    }

    /**
     * The episode [stream]'s own text declares, or null when it declares none.
     *
     * The fields are read in the order a viewer reads them on the picker card
     * (title, description, name) and the two filename sources last, and the
     * first thing that names an episode wins — matching how the ranker reads
     * the same text. A season-level "S03" with no episode after it names
     * nothing, which is the correct answer for a season pack file.
     */
    fun declared(stream: Stream): Declared? {
        val stamped = stampedDeclared(stream)
        val filename = filenameDeclared(stream)
        // C3: when the actual filename/link names a different episode than an
        // addon-stamped field, the filename wins instead of being masked by
        // first-field-wins. With no conflict this is byte-identical to the old
        // title → description → name → filename → link order.
        return if (filename != null && stamped != null && !sameDeclared(filename, stamped)) {
            filename
        } else {
            stamped ?: filename
        }
    }

    /** A3: filename/link contradicts the addon-stamped S/E marker, or null. */
    fun crossFieldContradiction(stream: Stream): String? {
        val stamped = stampedDeclared(stream) ?: return null
        val filename = filenameDeclared(stream) ?: return null
        return if (!sameDeclared(stamped, filename)) "filename-vs-stamped" else null
    }

    private fun sameDeclared(left: Declared, right: Declared): Boolean =
        left.episodes == right.episodes &&
            (left.season == null || right.season == null || left.season == right.season)

    private fun stampedDeclared(stream: Stream): Declared? {
        for (text in listOfNotNull(stream.title, stream.description, stream.name)) {
            if (text.isBlank()) continue
            parseDeclaredText(text)?.let { return it }
        }
        return null
    }

    private fun filenameDeclared(stream: Stream): Declared? {
        for (text in listOfNotNull(stream.behaviorHints?.filename, linkFileName(stream))) {
            if (text.isBlank()) continue
            parseDeclaredText(text)?.let { return it }
        }
        return null
    }

    /**
     * The episode a plain filename declares, using the exact same patterns as
     * [declared]. This is the pack-file half of the same rule: a TorBox file
     * name is text just like a stream title, so filename and stream parsing
     * cannot drift into two different answers.
     */
    fun declaredIn(name: String?): Declared? {
        val text = name?.takeIf { it.isNotBlank() } ?: return null
        return parseDeclaredText(text)
    }

    /**
     * C1: parse the full declared episode set. `S01E02-E05` and `S01E02E05`
     * declare every named episode, not just the first marker.
     */
    private fun parseDeclaredText(raw: String): Declared? {
        val lower = raw.lowercase()
        RAW_SEASON_EPISODE.find(lower)?.let { match ->
            val season = match.groupValues[1].toInt()
            val first = match.groupValues[2].toInt()
            val episodes = linkedSetOf(first)
            var rest = lower.substring(match.range.last + 1)
            RAW_RANGE.find(rest)?.let { range ->
                val end = range.groupValues[1].toInt()
                if (end > first && end <= 999) {
                    for (ep in first + 1..end) episodes += ep
                }
                rest = rest.substring(range.range.last + 1)
            }
            while (true) {
                val next = RAW_NEXT_EPISODE.find(rest) ?: break
                val ep = next.groupValues[1].toInt()
                if (ep > 0) episodes += ep
                rest = rest.substring(next.range.last + 1)
            }
            return Declared(season, first, episodes)
        }
        val text = SEPARATORS.replace(lower, " ")
        SEASON_EPISODE.find(text)?.let { match ->
            return Declared(
                season = match.groupValues[1].toInt(),
                episode = match.groupValues[2].toInt()
            )
        }
        SEASON_WORD_EPISODE.find(text)?.let { match ->
            return Declared(
                season = match.groupValues[1].toInt(),
                episode = match.groupValues[2].toInt()
            )
        }
        SEASON_X_EPISODE.find(text)?.let { match ->
            return Declared(
                season = match.groupValues[1].toInt(),
                episode = match.groupValues[2].toInt()
            )
        }
        BARE_EPISODE.find(text)?.let { match ->
            return Declared(season = null, episode = match.groupValues[1].toInt())
        }
        return null
    }

    /**
     * Whether [stream] is the episode [season]/[episode] asked for.
     *
     * A declaration of another season is [Verdict.UNKNOWN] rather than
     * [Verdict.DIFFERENT]: two numbering schemes that disagree about which
     * season an episode is in cannot be compared, and guessing would refuse to
     * auto-play exactly the shows whose releases are numbered absolutely.
     */
    fun verdict(
        stream: Stream,
        season: Int,
        episode: Int,
        context: Context = Context()
    ): Verdict {
        // A2/A4: a confidently wrong show/movie title is DIFFERENT before any
        // episode/size logic can excuse it. Unknown/alternate titles fall
        // through to the episode verdict, so today's behavior is unchanged.
        if (titleVerdict(stream, context) == Verdict.DIFFERENT) return Verdict.DIFFERENT
        return episodeVerdict(stream, season, episode, context)
    }

    private fun episodeVerdict(
        stream: Stream,
        season: Int,
        episode: Int,
        context: Context = Context()
    ): Verdict {
        val declared = declared(stream) ?: return Verdict.UNKNOWN

        if (!declared.contains(episode)) {
            // C2: a bare or other-season declaration is a confident mismatch,
            // not a playable UNKNOWN fallback. Same-season mismatches still get
            // the segment-equivalence check.
            if (declared.season == null || declared.season != season) {
                return Verdict.DIFFERENT
            }
            return if (equivalenceFor(declared, stream, season, episode, context) != null) {
                Verdict.MATCHES
            } else {
                Verdict.DIFFERENT
            }
        }
        if (declared.season != null) {
            return if (declared.season == season) Verdict.MATCHES else Verdict.DIFFERENT
        }
        // C3: a bare E02 matches only when no season appears anywhere in the
        // row, or the row's season agrees with the request.
        val rowSeason = rowSeasonMarker(stream)
        return if (rowSeason == null || rowSeason == season) Verdict.MATCHES else Verdict.DIFFERENT
    }

    /** Filename season first, then stamped fields; null when none names one. */
    private fun rowSeasonMarker(stream: Stream): Int? {
        val filenameTexts = listOfNotNull(stream.behaviorHints?.filename, linkFileName(stream))
        val stampedTexts = listOfNotNull(stream.title, stream.description, stream.name)
        for (text in filenameTexts + stampedTexts) {
            if (text.isBlank()) continue
            val lower = text.lowercase()
            RAW_SEASON_EPISODE.find(lower)?.let { return it.groupValues[1].toInt() }
            val normalized = SEPARATORS.replace(lower, " ")
            SEASON_WORD_EPISODE.find(normalized)?.let { return it.groupValues[1].toInt() }
            SEASON_X_EPISODE.find(normalized)?.let { return it.groupValues[1].toInt() }
            SEASON_MARKER.find(normalized)?.let { return it.groupValues[1].toInt() }
        }
        return null
    }

    /**
     * The bundle equivalence that makes [stream] the requested episode, or null
     * when the source is a different episode.
     *
     * A persisted scheme answers directly. Without one, only factor 2 is ever
     * guessed, and only under the corroboration guards: short runtime for
     * segments-per-file, long runtime for files-per-episode, a bundle-sized
     * source rather than a pack, no active alternate order, and (for the reverse
     * direction) a second source in the same list naming a number in the same
     * doubled range. That last rule is the chosen extra signal for F2; segment
     * shows learn factors 3 and 4 only from a played file.
     */
    fun equivalence(
        stream: Stream,
        season: Int,
        episode: Int,
        context: Context = Context()
    ): Equivalence? {
        val declared = declared(stream) ?: return null
        return equivalenceFor(declared, stream, season, episode, context)
    }

    private fun equivalenceFor(
        declared: Declared,
        stream: Stream,
        season: Int,
        episode: Int,
        context: Context
    ): Equivalence? {
        val declaredSeason = declared.season ?: return null
        if (declared.isMultiEpisode) return null
        if (season <= 0 || declaredSeason <= 0) return null
        if (declaredSeason != season || declared.episode == episode) return null
        if (context.orderActive) return null
        val seasonCount = context.seasonCount?.takeIf { it > 0 }
        if (seasonCount != null && episode > seasonCount) return null

        val persisted = context.scheme?.takeIf { it.kind != SchemeKind.ONE_TO_ONE }
        if (persisted != null) {
            // Season-pack exclusion stays absolute even when the factor is known.
            if (isSeasonPack(stream, context.runtimeMinutes)) return null
            return if (persisted.fileHolds(declared.episode, episode)) {
                Equivalence(
                    kind = persisted.kind,
                    factor = persisted.factor,
                    coveredEpisodes = persisted.episodesOfFileClamped(declared.episode, seasonCount)
                )
            } else {
                null
            }
        }

        val runtime = context.runtimeMinutes?.takeIf { it > 0 } ?: return null
        // Forward: requested short segments, declared broadcast file number.
        if (runtime <= 15) {
            val candidate = EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, 2)
            val bundleCovers = candidate.fileHolds(declared.episode, episode)
            val seasonShapeOk = seasonCount == null || 2 * declared.episode <= seasonCount + 1
            val sizeIsBundle = !isSeasonPack(stream, runtime) &&
                !exceedsEpisodeDensityFor(stream, runtime * 2.0)
            if (bundleCovers && seasonShapeOk && sizeIsBundle) {
                return Equivalence(
                    kind = candidate.kind,
                    factor = candidate.factor,
                    coveredEpisodes = candidate.episodesOfFileClamped(declared.episode, seasonCount)
                )
            }
        }
        // Reverse: requested broadcast episode, declared segment file. Bare
        // arithmetic is not enough here - a normal show's S01E15 vs S01E30 is
        // indistinguishable without corroboration, so require two sources in the
        // same list naming numbers in the same doubled range. If a guard is
        // fooled by a wrong file, playing it detects its real duration against
        // the TMDB runtime: a ~1.0 ratio writes ONE_TO_ONE, and
        // EpisodeSchemeStore.put removes the stored entry, restoring plain
        // comparison on the next request.
        if (runtime >= 20) {
            val candidate = EpisodeScheme(SchemeKind.FILES_PER_EPISODE, 2)
            val bundleCovers = candidate.fileHolds(declared.episode, episode)
            val corroborated = seasonDeclarationsInGroup(
                requested = episode,
                seasonDeclarations = context.seasonDeclarations,
                scheme = candidate
            )
            val sizeIsHalf = !isSeasonPack(stream, runtime) &&
                !exceedsEpisodeDensityFor(stream, runtime / 2.0)
            if (bundleCovers && corroborated && sizeIsHalf) {
                return Equivalence(
                    kind = candidate.kind,
                    factor = candidate.factor,
                    coveredEpisodes = candidate.episodesOfFileClamped(declared.episode, seasonCount)
                )
            }
        }
        return null
    }

    private fun seasonDeclarationsInGroup(
        requested: Int,
        seasonDeclarations: List<Int>,
        scheme: EpisodeScheme
    ): Boolean = seasonDeclarations.count { declaredFile ->
        scheme.fileHolds(declaredFile, requested)
    } >= 2

    /**
     * The picker line for an equivalent source: "Covers S03E29–S03E30".
     * Clamped to the known season count by [Equivalence.coveredEpisodes].
     */
    fun coversLabel(
        equivalence: Equivalence,
        season: Int,
        context: android.content.Context? = null
    ): String {
        val episodes = equivalence.coveredEpisodes
        if (episodes.isEmpty()) return ""
        val res = context?.let {
            com.kennyb1201.kbstream.data.settings.AppLanguage.localizedContext(it)
        }
        if (res != null) {
            fun padded(value: Int): String {
                val format = java.text.NumberFormat.getIntegerInstance(
                    com.kennyb1201.kbstream.data.settings.AppLanguage.displayLocale(res)
                )
                format.isGroupingUsed = false
                format.minimumIntegerDigits = 2
                format.maximumFractionDigits = 0
                return format.format(value)
            }
            return if (episodes.size == 1) {
                res.getString(
                    com.kennyb1201.kbstream.R.string.streams_covers_episode,
                    padded(season),
                    padded(episodes.first())
                )
            } else {
                res.getString(
                    com.kennyb1201.kbstream.R.string.streams_covers_range,
                    padded(season),
                    padded(episodes.first()),
                    padded(season),
                    padded(episodes.last())
                )
            }
        }
        if (episodes.size == 1) return "Covers S%02dE%02d".format(season, episodes.first())
        return "Covers S%02dE%02d\u2013S%02dE%02d".format(
            season,
            episodes.first(),
            season,
            episodes.last()
        )
    }

    /** The compact range for the rank-report bracket: "S03E29+E30". */
    fun equivalenceRangeLabel(equivalence: Equivalence, season: Int): String {
        val episodes = equivalence.coveredEpisodes
        if (episodes.isEmpty()) return ""
        return "S%02dE%02d".format(season, episodes.first()) +
            episodes.drop(1).joinToString("") { "+E%02d".format(it) }
    }

    /**
     * The declaration in the form the picker and the diagnostics report show
     * it: "S03E15", or "E15" when the source named no season.
     */
    fun declaredLabel(stream: Stream): String? = declaredLabel(declared(stream))

    /** The same paste-safe label for a declaration already parsed. */
    fun declaredLabel(declared: Declared?): String? =
        declared?.let {
            val season = it.season
            val sorted = it.episodes.sorted()
            when {
                sorted.size > 1 && season != null -> {
                    val consecutive = sorted.zipWithNext().all { (a, b) -> b == a + 1 }
                    if (consecutive) {
                        "S%02dE%02d-E%02d".format(season, sorted.first(), sorted.last())
                    } else {
                        "S%02d".format(season) + sorted.joinToString("") { ep -> "E%02d".format(ep) }
                    }
                }
                sorted.size > 1 -> sorted.joinToString(" ") { ep -> "E%02d".format(ep) }
                season == null -> "E%02d".format(it.episode)
                else -> "S%02dE%02d".format(season, it.episode)
            }
        }

    /** True when [verdict] would refuse to play [stream] by itself. */
    fun isOtherEpisode(
        stream: Stream,
        season: Int?,
        episode: Int?,
        context: Context = Context()
    ): Boolean = season != null && episode != null &&
        episodeVerdict(stream, season, episode, context) == Verdict.DIFFERENT

    /**
     * B2: identity tier for post-pick checks. A MATCHES row (2) may only be
     * replaced by another MATCHES row; UNKNOWN (1) and DIFFERENT (0) never
     * cross up into its place.
     */
    fun identityTier(
        stream: Stream,
        season: Int?,
        episode: Int?,
        context: Context = Context()
    ): Int {
        if (season == null || episode == null) return 2
        return when (verdict(stream, season, episode, context)) {
            Verdict.MATCHES -> 2
            Verdict.UNKNOWN -> 1
            Verdict.DIFFERENT -> 0
        }
    }

    /** True when a manual press points at a different episode or show. */
    fun manualPickMismatch(
        stream: Stream,
        season: Int?,
        episode: Int?,
        context: Context = Context()
    ): Boolean = season != null && episode != null &&
        verdict(stream, season, episode, context) == Verdict.DIFFERENT

    /**
     * The source auto-play should start, or null when it should hand the viewer
     * to the picker instead.
     *
     * The episode the request is for wins outright; failing that, a source that
     * says nothing about the episode (the unlabeled release, the absolute
     * numbering) is the next best thing. A source that declares another episode
     * of the same season is never taken by itself — that is the whole point: it
     * is a file the app *knows* holds something else, and starting it silently
     * is the "playing the wrong episodes" report. Neither is a whole season: a
     * pack declares no episode, so it used to qualify as "says nothing" and be
     * taken, and it then plays from its own beginning — which is the same
     * complaint arriving by a different route, and the one a diagnostics
     * capture showed outright (11 sources for S03E35, and the head of the list
     * a 13 GB file against a 12-minute episode). When nothing is left, the
     * answer is null and the picker is shown, labeled, with the filenames in
     * front of the viewer.
     *
     * Two refinements sit on top of that order, both read from facts this
     * object already computes:
     *
     *  - A copy the ranker sank ([StreamRanker.isKnownBadStream]: a CAM, a 3D
     *    pair, a foreign dub, a nuked release) is only ever autoplay's last
     *    resort — the same place the ranker's own tiers put it. Without this,
     *    "first MATCHES row" handed the head to a sunk copy whenever it was the
     *    only one that named the episode, and three separate paths (the ranker's
     *    sort, the addon-memory reorder, this pick) could each put a known-bad
     *    row at the head.
     *  - A source that declares *nothing* outranks one whose declaration cannot
     *    be compared with the request (another season's numbering). The two used
     *    to share one bucket, so a file the app knows is another season's
     *    same-numbered episode could start ahead of a file that says nothing at
     *    all. Absolute-numbering tolerance is unchanged: the wrong-season row is
     *    still playable by fallback, only after the truly silent one.
     *
     * [runtimeMinutes] is the requested episode's own length, used only to read
     * a size: without one, a pack is recognized by the way it names itself
     * instead (see [isSeasonPack]).
     *
     * [preferBinge] is the identity this session is continuing with — the
     * previous episode's bingeGroup, or failing that its add-on (see
     * BingeGroupMemory) — and it is a TIE-BREAK INSIDE a tier, never across
     * one (audit S-F4, decided here rather than left open). The reorder the
     * resolver already makes puts the same provider first in the list, but the
     * tier scan below does not read list order once a row declares the episode:
     * a same-provider file that names no episode used to lose to another
     * provider's file that does, and the binge jumped provider for one episode.
     * Making the identity outrank the declaration would fix that and break
     * something worse — the whole reason the tiers exist is that a file which
     * says it is another episode must never start by itself, and "it came from
     * the same add-on" is not evidence about which episode it holds. So the
     * declared episode still wins outright; the identity decides between two
     * rows that stand equally well (two declared matches, two silent rows, two
     * other-season rows), which is where continuity costs nothing.
     *
     * With no episode in the request (a movie, a live channel) this is the
     * first playable source, exactly as before.
     */
    fun autoplayPick(
        streams: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int? = null,
        preferBinge: (Stream) -> Boolean = { false },
        context: Context = Context(),
        showTitle: String? = null,
        showYear: Int? = null
    ): Stream? {
        val effectiveContext = context
            .let {
                val safeShowTitle = matchableShowTitle(showTitle)
                val safeContextTitle = matchableShowTitle(it.showTitle)
                if (safeShowTitle != null || safeContextTitle != it.showTitle || showYear != null) {
                    it.copy(
                        showTitle = safeShowTitle ?: safeContextTitle,
                        showYear = showYear ?: it.showYear
                    )
                } else {
                    it
                }
            }
            .let { if (it.runtimeMinutes == null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(streams, season)
        val candidates = streams.filter { isAutoplayCandidate(it) }
        // The honest/sunk split applies to a MOVIE too (spec 2026-12-08). The
        // reported case is a film - PAW Patrol: The Dino Movie - and with no
        // episode to match this used to return the first row it was handed,
        // whatever class it was in: an add-on-order list whose head was a
        // foreign-only dub started that dub. The split is the list's own ranking
        // when the caller ranked it, and the guard when it did not.
        val preferred = effectiveContext.preferredLanguage
        val (honest, sunk) = candidates.partition {
            !StreamRanker.isKnownBadStream(it, preferred)
        }
        if (season == null || episode == null) {
            // A1/A2: movie parity - a confidently wrong title is never started
            // automatically, while MATCHES/UNKNOWN keep today's first playable order.
            val honestSafe = honest.filterNot {
                titleVerdict(it, effectiveContext) == Verdict.DIFFERENT
            }
            val sunkSafe = sunk.filterNot {
                titleVerdict(it, effectiveContext) == Verdict.DIFFERENT
            }
            return honestSafe.firstOrNull() ?: sunkSafe.firstOrNull()
        }

        return pickAmong(honest, season, episode, runtimeMinutes, preferBinge, effectiveContext)
            ?: pickAmong(sunk, season, episode, runtimeMinutes, preferBinge, effectiveContext)
    }

    /**
     * The best of [candidates] for this episode, or null when every one of them
     * declares another episode of this season.
     *
     * In order: the episode itself, a source that declares nothing, then a
     * source whose declaration cannot be compared with the request (a different
     * season — see [verdict]). A whole season is skipped at every step: a pack
     * declares no episode and would otherwise read as "says nothing".
     *
     * Within each of those three tiers [preferBinge] decides, and the FIRST
     * identity match in a tier is kept while the scan continues: a later
     * declared match still beats an earlier silent row, so no tier is ever
     * crossed for continuity (see [autoplayPick]).
     */
    private fun pickAmong(
        candidates: List<Stream>,
        season: Int,
        episode: Int,
        runtimeMinutes: Int?,
        preferBinge: (Stream) -> Boolean,
        context: Context
    ): Stream? {
        // 6918, F4: continuity is a tie-break, not a trump. The list arrives
        // ranked (language tier above debrid class above score), so its head
        // names the best cell; a binge row may only win INSIDE that cell. On the
        // paste the binge row sat at 42/53, silent HTTP, and took the press
        // ahead of English rows above it.
        val preferred = context.preferredLanguage
        val bestTier = candidates.firstOrNull()?.let { StreamRanker.languageClass(it, preferred) }
        fun inBestCell(stream: Stream) =
            StreamRanker.languageClass(stream, preferred) == bestTier

        var matched: Stream? = null
        var undeclared: Stream? = null
        var undeclaredPreferred: Stream? = null
        var otherSeason: Stream? = null
        var otherSeasonPreferred: Stream? = null
        for (stream in candidates) {
            // C4: a pack (including a declared range/set) is never a single
            // episode answer, even when the set contains the requested number.
            if (isSeasonPack(stream, runtimeMinutes)) continue
            val preferred = preferBinge(stream) && inBestCell(stream)
            when (verdict(stream, season, episode, context)) {
                Verdict.MATCHES -> {
                    if (preferred) return stream
                    if (matched == null) matched = stream
                }

                Verdict.UNKNOWN -> {
                    if (isSeasonPack(stream, runtimeMinutes)) continue
                    if (declared(stream) == null) {
                        if (preferred) {
                            if (undeclaredPreferred == null) undeclaredPreferred = stream
                        } else if (undeclared == null) {
                            undeclared = stream
                        }
                    } else if (preferred) {
                        if (otherSeasonPreferred == null) otherSeasonPreferred = stream
                    } else if (otherSeason == null) {
                        otherSeason = stream
                    }
                }

                Verdict.DIFFERENT -> Unit
            }
        }
        return matched
            ?: undeclaredPreferred ?: undeclared
            ?: otherSeasonPreferred ?: otherSeason
    }

    /**
     * True when [stream] is a whole season (or a whole series) rather than one
     * episode.
     *
     * A pack is the one wrong file this object could not previously see: it
     * contradicts no episode, because it names none — so [verdict] calls it
     * [Verdict.UNKNOWN], the tier auto-play falls back to, and the file that
     * starts is a season beginning at its own first episode.
     *
     * Two readings, and the size wins when both are available. A size against a
     * length is a fact about the file: 13 GB in 12 minutes needs 150 Mbps, which
     * no release of that length carries, while a 700 MB file named for its
     * season is one episode whose name simply omitted the number. With no
     * length, or no size to read against it, the name is all there is: a source
     * that pins a season and never an episode is a pack.
     */
    /**
     * Whether auto-play may CONSIDER [stream] at all.
     *
     * A row that carries its own link starts as it always did. A row that is
     * only a torrent hash does too - when the account holds the torrent, TorBox
     * can hand back a CDN link for it (see TorBoxResolve), and refusing to look
     * at those rows at all is why autoplay stopped dead in a P2P-first add-on's
     * world: the fastest add-on's head rows were hashes, the list looked empty
     * to the picker, and the viewer was handed a picker showing one add-on.
     *
     * UNDECIDED here rather than "playable": whether the hash can actually be
     * prepared is the resolver's question, and autoplay answers it by trying -
     * walking to the next candidate when one will not resolve. A manual press is
     * different and still gets its one attempt (see the pickers' selectSource).
     */
    fun isAutoplayCandidate(stream: Stream): Boolean =
        !stream.url.isNullOrBlank() || TorBoxResolve.isUnresolved(stream)

    /**
     * True when the row names a season AND an episode of it — the declaration
     * that proves a row holds an episode.
     *
     * A bare "E15" is not this: it names an episode without saying which
     * season, so it can neither prove the row is an episode of the requested
     * show nor contradict one. Exposed for [RowMediaType], whose whole job is
     * to stay as conservative as [verdict] is about weak signals.
     */
    internal fun declaresEpisode(stream: Stream): Boolean = declared(stream)?.season != null

    /**
     * True when the row's own text pins a season without ever naming an episode
     * of it - "S03", "Season 3", "S03 COMPLETE".
     *
     * This is the pack signal that SAVES a row from [RowMediaType]'s movie
     * verdict: a season pack is a wrong answer to an episode query, but it is
     * an episode-show answer, not a film, and dropping it as movie-typed would
     * be the wrong classification (the episode rules, not the type guard, are
     * what keep it out of autoplay).
     */
    internal fun hasSeasonMarker(stream: Stream): Boolean =
        textFields(stream).any { SEASON_MARKER.containsMatchIn(it) }

    /**
     * True when the row's size, read against [runtimeMinutes], needs more than
     * [MAX_EPISODE_MBPS] - the one quantitative proof a file cannot be one
     * episode of that length.
     *
     * False when either number is missing, deliberately: an unread size or an
     * unknown runtime proves nothing, and guessing there is how an honest
     * episode file gets thrown away.
     */
    internal fun exceedsEpisodeDensity(stream: Stream, runtimeMinutes: Int?): Boolean {
        val runtime = runtimeMinutes?.takeIf { it > 0 } ?: return false
        return exceedsEpisodeDensityFor(stream, runtime.toDouble())
    }

    /** Density check for a fractional/factored length (e.g. 2x runtime). */
    private fun exceedsEpisodeDensityFor(stream: Stream, runtimeMinutes: Double): Boolean {
        if (runtimeMinutes <= 0.0) return false
        val sizeGb = StreamRanker.sizeGb(stream) ?: return false
        // GB to bits, over the episode's own seconds, in Mbps.
        return sizeGb * 8_000.0 / (runtimeMinutes * 60.0) > MAX_EPISODE_MBPS
    }

    fun isSeasonPack(stream: Stream, runtimeMinutes: Int?): Boolean {
        val declared = declared(stream)
        // C1/C4: a declared range or multi-episode set is a pack, and a name
        // that says pack/complete season stays a pack regardless of density.
        if (declared != null && declared.isMultiEpisode) return true
        val fields = textFields(stream)
        val namedPack = fields.any { PACK_WORD.containsMatchIn(it) } ||
            (declared == null && fields.any { SEASON_MARKER.containsMatchIn(it) })
        if (namedPack) return true
        // A single declared episode is authoritative: the size density rule only
        // judges rows that name no episode, or it would reject a large REMUX.
        if (declared != null) return false
        val runtime = runtimeMinutes?.takeIf { it > 0 } ?: return false
        val sizeGb = StreamRanker.sizeGb(stream) ?: return false
        // GB to bits, over the episode's own seconds, in Mbps.
        return sizeGb * 8_000.0 / (runtime * 60.0) > MAX_EPISODE_MBPS
    }

    /**
     * True when the list holds candidates and every one of them declares
     * another episode — the case the picker explains in words instead of
     * leaving the viewer to wonder why auto-play stopped.
     *
     * The candidate set is [autoplayPick]'s own, hash rows included: a list
     * whose URL rows are all another episode but whose hash rows include this
     * one is not "only other episodes", and saying so would contradict what
     * autoplay does with the same list.
     */
    fun onlyOtherEpisodes(
        streams: List<Stream>,
        season: Int?,
        episode: Int?,
        context: Context = Context()
    ): Boolean {
        if (season == null || episode == null) return false
        val effectiveContext = context.withStreamDeclarations(streams, season)
        val candidates = streams.filter { isAutoplayCandidate(it) }
        return candidates.isNotEmpty() &&
            candidates.all { episodeVerdict(it, season, episode, effectiveContext) == Verdict.DIFFERENT }
    }

    /**
     * The text of a source's own fields, lowercased and separator-normalized,
     * in reading order.
     */
    private fun textFields(stream: Stream): List<String> =
        listOfNotNull(
            stream.title,
            stream.description,
            stream.name,
            stream.behaviorHints?.filename,
            linkFileName(stream)
        )
            .filter { it.isNotBlank() }
            .map { SEPARATORS.replace(it.lowercase(), " ") }

    /**
     * The filename in the source's link, percent-decoded, or null for a link
     * that has none.
     *
     * The query string is dropped — it carries tokens rather than release
     * names — and the path is decoded so an encoded name reads like the plain
     * one the same add-on sends elsewhere. Read last: direct-link add-ons put
     * the whole release name here and nothing anywhere else, which is exactly
     * how a file that names its own episode went unread.
     */
    private fun linkFileName(stream: Stream): String? =
        stream.url
            ?.substringBefore('?')
            ?.substringAfterLast('/')
            ?.let { path ->
                runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
            }
}
