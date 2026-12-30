package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * Orders a fetched source list best-first.
 *
 * This list is what the picker shows and what auto-play takes the head of, so a
 * wrong head is not cosmetic: it is the stream that starts by itself - and then
 * stalls, or opens the wrong thing - without the viewer ever choosing it.
 *
 * Priority, highest first:
 *
 *  1. **Playability here.** An http(s) URL opens right now; an infoHash-only
 *     entry has no engine in this app at all, so it may never outrank something
 *     that does, whatever its labels say.
 *  2. **Known-bad releases.** A CAM / telecine / screener copy, a 3D pair, a
 *     sample/trailer clip, or a foreign-dubbed or hardcoded-subtitle copy sits
 *     under every honest source. A 2160p CAM is still a CAM, which is exactly
 *     how a high resolution label used to carry one to the top. This is a tier
 *     rather than a score penalty for a reason: as points a CAM penalty had to
 *     out-shout the bonuses below, and the cache bonus that arrived with the
 *     debrid addons could hand a *cached* CAM right back over an honest 480p.
 *  3. **The episode itself.** When the request names a series episode, a
 *     source whose own text declares another episode of that season sits under
 *     every source that declares the episode asked for or declares nothing at
 *     all. A file the app *knows* holds something else is not a worse copy of
 *     the right thing - it is the wrong thing, and the picker's head is what
 *     auto-play starts. See [EpisodeMatch].
 *  4. **Debrid-served links.** A link served by the viewer's own debrid service
 *     comes before a plain hoster link, whatever that one is labeled: the
 *     URL's host is the service itself, or the entry carries that service's own
 *     completion tag, or the entry came from an addon that is itself
 *     debrid-backed (see `debridAddons` on [rank]). It sits above availability
 *     because it is a fact about the URL rather than a claim in a title - an
 *     addon writes its own titles, so a scraper addon can print "Instant"
 *     beside a hoster link as readily as a debrid addon can write "cached", but
 *     it cannot print someone else's domain into the link it serves the file
 *     from. That is the difference between a completed file on a CDN and one
 *     hoster's copy of it, and it is the one this ranker kept missing: a
 *     scraper addon's 4K direct link kept taking the head of the list from the
 *     TorBox copy the viewer's own addon had sent, because only the quality
 *     labels were ever compared.
 *
 *     The addon half of that rule exists because the URL half cannot see every
 *     debrid addon. AIOStreams is debrid-first: what it hands over is a torrent
 *     infoHash it expects the viewer's account to resolve, so the link names no
 *     debrid host and carries no completion tag at rank time - neither signal
 *     fires, the entry scored on its labels alone, and it lost to a finicky
 *     hoster link with a better-looking label (AIOStreams 193 under
 *     Flix-Streams 195). Which addon a stream came from is a fact the caller
 *     already holds; where that addon is debrid-configured, the entry is
 *     debrid-served by definition, whatever shape its URL has.
 *  5. **Availability.** A copy the debrid service already holds starts now; an
 *     uncached one of the same title waits for peers, whatever its resolution
 *     label says. AIOStreams sorts on exactly this first, and it is the one
 *     criterion a re-sort by quality labels alone got backwards - which is how
 *     a 4K that had to find its swarm ended up heading a list whose addon had
 *     deliberately put a cached 1080p there.
 *  6. Resolution, HDR/DV, release type, size (or density, when the title's
 *     runtime is known), seeders and a resolution label its own file size
 *     contradicts, in that order of weight. Resolution reads the same on every
 *     box: 4K takes the full bonus on a 2 GB TV stick exactly as on a phone,
 *     because RAM is not a decode test - the low-memory boxes play 4K fine,
 *     50 GB files included. This ranker used to read RAM as that proxy and
 *     demote 4K below 1080p on a low-memory device; the proxy was wrong, and it
 *     is gone. The viewer's control for "I do not want heavy streams" is
 *     Settings -> auto-play quality cap (`max_auto_play_quality`), a pick rule
 *     (see [AutoPlayQuality]) that moves only the head auto-play starts, never
 *     the picker's order.
 *
 *     The Dolby Vision half of the HDR
 *     bonus is paid only where this box can actually show it (see [rank]'s
 *     `dolbyVisionUseful`). Two small nudges sit in here as well: a
 *     PROPER/REPACK/RERIP copy of an otherwise identical release (the scene's
 *     own fix for a copy it nuked), and a source that declares English audio -
 *     see [PROPER_RELEASE] and [ENGLISH_AUDIO]. Both are score terms on purpose:
 *     they break ties between similar copies, they never move a source across a
 *     tier.
 *
 * Every rule but the debrid one above reads the stream's *text*, and that text
 * is every field the addon
 * sent plus the filename its link carries - not just `title ?: description ?:
 * name`. Two consequences of that were visible in the app: an addon that puts
 * the release name in `description` while `title` holds something short scored
 * as if it declared nothing, and direct-link addons - which routinely put the
 * resolution only in the path (`/Movies/Some Film (2024) 1080p BluRay.mkv`) -
 * never scored for their quality at all. That second one is why a hash-only
 * 4K entry could sit above a real 1080p link.
 */
object StreamRanker {

    /** Episode tiers of [episodeRank], best first. */
    private const val EPISODE_MATCH = 0
    private const val EPISODE_NONE = 1
    private const val EPISODE_OTHER = 2

    /**
     * Releases that are not the film, or not a copy of it worth watching: a
     * CAM/telecine/screener capture, or a sample/trailer clip. All of them are
     * what a viewer means by "a problematic stream".
     *
     * WEBRip is deliberately NOT in this group. It is an ordinary source, and
     * penalizing it the way a CAM is penalized pushed good web releases below
     * unlabeled ones.
     */
    private val UNWATCHABLE_RELEASE =
        Regex(
            """\b(hdcam|newcam|webcam|camrip|hdts|telesync|telecine|tc|ts|r5|r6|r7|screener|scr|dvdscr|predvd|pdvd)\b"""
        )

    /**
     * SourcePicker Batch E2: words that are ordinary film-title words as often
     * as they are release tags. They sink only in release shape, never merely
     * because they occur in a title ("Trailer Park Boys" is a show, not a clip).
     * Rows that omit the title are judged on the fields they do carry, so a
     * description-only `1080p WEB-DL CAM` still sinks.
     */
    private val TITLE_WORD_UNWATCHABLE = Regex("""\b(cam|sample|trailer|teaser)\b""")

    /** Release tokens that may follow a title-word tag without making it a title. */
    private val CODEC_OR_RELEASE_FOLLOWER = Regex(
        """^(?:rip|x264|x265|h264|h265|hevc|avc|aac|ac3|eac3|ddp?|dts|10bit|8bit|hdr|dv|multi|dual|audio|internal|proper|repack|rerip|remux|web|webrip|webdl|bluray|bdrip|brrip|hdrip|hdtv|dvdrip|mkv|mp4|cached|instant|torrent|stream|gb|mb|tb|seeders?|peers?|s\d{1,2}e\d{1,2}|english|eng|en|spanish|french|german|japanese|korean|chinese|russian|italian|portuguese|hindi|subs?|subtitles?)$"""
    )

    private fun hasReleaseShapedClipWord(text: String): Boolean =
        TITLE_WORD_UNWATCHABLE.findAll(text).any { match ->
            val before = text.substring(0, match.range.first)
            val after = text.substring(match.range.last + 1)
            val beforeSignal = RELEASE_SIGNAL.findAll(before).lastOrNull()?.let { signal ->
                before.length - signal.range.last <= 24
            } == true
            val afterSignal = RELEASE_SIGNAL.find(after)?.let { signal ->
                signal.range.first <= 24
            } == true
            val separatorAdjacent =
                (before.lastOrNull()?.let { it in "._-" } == true) ||
                    (after.firstOrNull()?.let { it in "._-" } == true)
            val nextWord = Regex("""^[\s._-]*([A-Za-z0-9]+)""")
                .find(after)?.groupValues?.get(1)?.lowercase()
            // A following ordinary word means the token is part of a title
            // phrase ("Trailer Park Boys"), even when a resolution follows it.
            if (nextWord != null &&
                !nextWord.all { it.isDigit() } &&
                !CODEC_OR_RELEASE_FOLLOWER.matches(nextWord) &&
                RELEASE_SIGNAL.find(nextWord) == null
            ) {
                return@any false
            }
            if (nextWord == null) return@any true
            beforeSignal || afterSignal || separatorAdjacent
        }

    /**
     * A non-English dub, or a copy whose subtitles are burned into the picture.
     *
     * This is an English-first app — Settings → Browse & discover is English-only
     * by default and the discover rails ask TMDB for `with_original_language=en`
     * — and a foreign-dubbed or hardcoded-sub copy of an English title is a
     * common head of the picker: it still carries every quality label (1080p
     * WEB-DL, a large size) so it scored like a real release while playing the
     * wrong audio.
     *
     * The markers are deliberately audio/subtitle-specific. Bare Western language
     * names ("italian", "french", "german") are NOT listed because they are also
     * film titles ("The Italian Job"), and demoting those would sink the real
     * release. The Indic dub tags and the explicit "dubbed"/"dublado" tags have
     * no such collision.
     *
     * Scene TAG forms are where the coverage comes from, because a release names
     * its audio with a short tag far more often than with a full language name:
     * `PAW.Patrol.S03E15.1080p.WEB-DL.RUS` is the usual shape of such a row, and
     * no marker above matched it - so it scored like an honest release and
     * headed the picker and auto-play. The tags below are 2-3 letters that do
     * not stand alone as words in plausible titles or descriptions (unlike
     * `nor`, `dan`, `may`, `per`, `rum`, `chi`, `fin`, which stay out), so they
     * are safe bare. Full names stay out for the same reason as before
     * ("Russian Doll", "The Danish Girl"), and `ru` stays out until a real row
     * proves it safe - `rus` is the tag releases actually print.
     *
     * Only markers that mean the AUDIO was replaced may be listed. A subtitled
     * copy keeps its original audio and a dual/multi-audio copy includes
     * English, so `sub`, `dual` and `multi` must never appear here. (`rus` does
     * sink a row reading `RUS SUB` as well, because no row set available to this
     * landing distinguishes subtitle-only rows from dubs; that is the
     * conservative direction for an English-first viewer, and it is recorded as
     * a field-verification item rather than hidden.)
     */
    private val FOREIGN_DUB_RELEASE =
        Regex(
            """\b(hindi|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|urdu""" +
                // Russian is the reported one (RuDub lowercases to `rudub`; `rus`
                // is the standard scene tag), then the rest of the tag set.
                """|rus|rudub|ukr|pol|cze|slo|svk|ger|deu|fre|fra|ita|spa|esp|dut|nld""" +
                """|tur|jpn|kor|bul|srp|hrv|heb|fas|farsi""" +
                // `dubbin\w*` covers the pasted row's `[Dubbin…` (a truncated
                // "Dubbing"), and `dubbing` the untruncated spelling; `lektor`
                // is the Polish/Czech voice-over tag. `pl` is listed as a bare
                // token (word-bounded, so only a standalone `pl` matches) - the
                // paste's `[ENG-Dubbing PL]` carries it as a tag, and a title
                // that spells "Pl" alone is a word this rule already treats as
                // a release tag everywhere else.
                """|dubbin\w*|dubbing|lektor|pl|dubbed|dublado|latino|castellano""" +
                """|vostfr|truefrench)\b"""
        )

    /**
     * A copy whose subtitles are burned into the picture (spec 2026-12-08: split
     * from [FOREIGN_DUB_RELEASE] so the two can be exempted separately).
     *
     * This one has no exemption. A hardsubbed copy cannot lose the burned text,
     * so it sinks whether or not it also declares English audio.
     */
    private val HARDSUB_RELEASE =
        Regex("""\b(hc|hardsub|hardcoded|esub|esubs|korsub)\b""")

    /**
     * A 3D encode (side-by-side or over-under, including the half variants):
     * without a 3D mode this is a doubled, squashed picture - the other way a
     * well-labeled stream turns out to be unwatchable.
     *
     * The bare two-letter forms are NOT here. `sbs` is also SBS, the Australian
     * and Korean broadcaster, whose releases carry the tag exactly this way
     * (`Show.S01E01.720p.SBS`), and `ou` is the French word "or", which appears
     * as a standalone word in French titles and descriptions. Unlike the
     * PROPER rule there is no release-name gate to disambiguate either: a
     * broadcaster tag arrives next to release signals like any other. The
     * unambiguous spellings (`3d`, `hsbs`, `hou`, `half-sbs`, `half-ou`) still
     * sink, and they are how a 3D pair is actually named.
     */
    private val THREE_D_RELEASE =
        Regex("""\b(3d|hsbs|hou)\b|\bhalf[.\s_-]?(?:sbs|ou)\b""")

    /**
     * HDR / Dolby Vision markers. Word-bounded on purpose: `"dv" in text` also
     * matches "DVDRip", which handed a plain DVD rip the Dolby Vision bonus.
     *
     * `Dolby Vision` takes every separator a release name uses between its
     * words (`Dolby.Vision`, `Dolby-Vision`, `Dolby_Vision`) - see
     * [RELEASE_TIERS] for why this is a separator class rather than
     * normalization of the whole text.
     */
    private val HDR_RELEASE =
        Regex("""\b(hdr10\+?|hdr|dolby[.\s_-]?vision|dv)\b""")

    /**
     * The Dolby Vision half of [HDR_RELEASE], and only that half.
     *
     * Read separately because the bonus is not paid for both markers on every
     * box: HDR10 is a static grade every HDR panel can show, while DV needs a
     * decoder this device may not have and a display the viewer may not own. On
     * such a box a DV copy is not the better copy - it is the one the player has
     * to strip first, or, where stripping is off, the pink/green screen - so the
     * bonus waits for [rank]'s `dolbyVisionUseful`.
     *
     * `\bdv\b` still cannot match "dvdrip" (no word boundary between the `v`
     * and the `d`), for the same reason [HDR_RELEASE] is word-bounded.
     */
    private val DV_RELEASE = Regex("""\b(dolby[.\s_-]?vision|dv)\b""")

    /**
     * Release types worth a nudge, best tier first.
     *
     * Multi-word tags take whatever separator the naming style uses, because
     * `WEB-DL`, `WEB.DL` and `WEBDL` are one release type: a dot-separated
     * `WEB.DL` used to match nothing here and lose its +15 against an otherwise
     * equal copy. The separator class is written into these patterns rather
     * than normalized out of the whole text, because [SIZE_IN_TEXT] reads
     * decimals - collapsing dots would turn `24.5 GB` into `24 5 GB`.
     *
     * DVDrip is deliberately not a tier: it is an ordinary, lower-quality
     * release type rather than one of the types this ladder is about, so it
     * ties an unlabeled copy instead of being promoted or sunk.
     */
    private val RELEASE_TIERS = listOf(
        Regex("""\bremux\b""") to 30,
        Regex("""\b(blu[.\s_-]?ray|bdrip|brrip)\b""") to 20,
        Regex("""\bweb[.\s_-]?dl\b""") to 15,
        Regex("""\b(webrip|hdtv)\b""") to 5
    )

    /**
     * A marker that the text is a RELEASE NAME rather than a film's own title: a
     * resolution, or one of [RELEASE_TIERS]' own types.
     *
     * Read by [PROPER_RELEASE]' bonus and by it alone, because that bonus is the
     * one tag a title can plausibly carry by accident: "A Proper Introduction"
     * is a film, and a bare word-bounded `proper` would hand it the scene's
     * fix bonus for having a word in its name. A release name is not ambiguous
     * the same way - a scene tag only means anything next to the encode it
     * describes. Deliberately composed from [RELEASE_TIERS] rather than
     * restating those types, so adding a release type cannot leave this rule
     * behind.
     *
     * The NUKED rule does NOT use this: a copy the scene flagged as bad has to
     * sink even when its text is sparse (a direct link carrying little more than
     * the release name), and that is the failure it exists to prevent.
     */
    private val RELEASE_SIGNAL = Regex(
        (
            listOf("""\b(2160p|2160i|1440p|1080p|1080i|fhd|720p|480p|4k|uhd)\b""") +
                RELEASE_TIERS.map { (pattern, _) -> pattern.pattern }
            ).joinToString("|")
    )

    /**
     * A release the scene itself flagged as bad: a bad encode, wrong content, a
     * desync.
     *
     * Sunk as a class with the unwatchable releases (see [isKnownBad]) rather
     * than penalized in the score, because a nuked copy usually carries every
     * quality label and a big size - the same argument that made the CAM rule a
     * tier. The one exception is text that ALSO names a fix: a PROPER's own
     * description routinely says which release it was nuked for ("nuked for
     * ..."), and sinking that entry would sink the fix while the bad copy it
     * replaces stayed above it.
     */
    private val NUKED_RELEASE = Regex("""\bnuked\b""")

    /**
     * A corrected re-release of the same encode: PROPER, REPACK, RERIP.
     *
     * Word-bounded like every other marker here, so the tag is not read out of
     * the middle of a word ("improperly", "prepackage").
     */
    private val PROPER_RELEASE = Regex("""\b(proper|repack|rerip|rerepack)\b""")

    /**
     * A source that declares English audio.
     *
     * This is an English-first app - Settings' Browse & discover is English-only
     * by default and the discover rails ask TMDB for `with_original_language=en`
     * - so between two otherwise identical copies the one that SAYS it carries
     * English is the safer pick, and the one that says nothing is not punished
     * for it. `en` is read as well as `english`/`eng` because that is the tag
     * addons actually print (`Some.Film.2024.1080p.WEB-DL.EN`).
     *
     * `en` is also the French and Spanish preposition, so a title like "En el
     * nombre del padre" collects the nudge - and that is harmless, which is why
     * it is accepted rather than guarded: the bonus only separates texts that
     * DIFFER, and two copies of that film share the title word, so they collect
     * it together or not at all. Where a language SETTING lands, this regex
     * becomes the viewer's own language and the nudge stays exactly this shape.
     */
    private val ENGLISH_AUDIO = Regex("""\b(english|eng|en)\b""")

    /**
     * Preferred-language aliases used by the +10 audio nudge. English keeps
     * [ENGLISH_AUDIO]'s exact pattern; other supported languages match their
     * English name, own-language name and common 2/3-letter release tags.
     */
    private val PREFERRED_AUDIO_ALIASES: Map<String, String> = mapOf(
        "es" to "spanish|español|espanol|castellano|spa|esp|es",
        "fr" to "french|français|francais|fre|fra|fr",
        "de" to "german|deutsch|ger|deu|de",
        "ja" to "japanese|日本語|jpn|ja",
        "ko" to "korean|한국어|kor|ko",
        "zh" to "chinese|中文|zho|chi|zh",
        "pt" to "portuguese|português|portugues|por|pt",
        "it" to "italian|italiano|ita|it",
        "ru" to "russian|русский|rus|ru"
    )

    internal fun normalizePreferredLanguage(preferredLanguage: String?): String =
        AudioLanguageClaims.normalizePreferredLanguage(preferredLanguage)

    private fun preferredAudioPattern(preferredLanguage: String): Regex {
        val preferred = normalizePreferredLanguage(preferredLanguage)
        if (preferred == "en") return ENGLISH_AUDIO
        val aliases = PREFERRED_AUDIO_ALIASES[preferred] ?: return Regex("""\b$preferred\b""")
        return Regex("""(?i)(?<![\p{L}])(?:$aliases)(?![\p{L}])""")
    }

    /**
     * The English half of a release name, as a DECLARATION rather than a nudge
     * (spec 2026-12-08).
     *
     * Field report: PAW Patrol's source list led with `WEB-DL MKV DUBBED`
     * (`DUBBED/PL`, TorBox) above a row reading
     * `[Hindi (DD5.1) & English] Dual Audio`. Both were sunk by the dub tier,
     * and inside the sunk pile a Polish-only copy can win on debrid/instant/score
     * - so a foreign-only row headed a list whose second row carries English.
     * The rule was always meant to be "a dual/multi-audio copy includes English",
     * but a foreign marker in the same text sank it anyway.
     *
     * So a copy that declares English is exempt from the dub sink. The signals
     * are strong ones, not [ENGLISH_AUDIO]'s loose word match: `english`/`eng` as
     * words, `dual audio`/`multi audio`, or `en` as a member of a language list
     * (`[Hindi & EN]`, `EN/PL`, `PL+EN`). A bare `en` in prose stays out: it is
     * a French/Spanish preposition, fine for the +10 nudge and not enough to lift
     * a dub out of the sink.
     */
    private val ENGLISH_DECLARATION = Regex(
        """\b(english|eng)\b""",
        RegexOption.IGNORE_CASE
    )

    /** `Dual Audio`, `Dual-Audio`, `Dual.Audio`, `DualAudio`, likewise `multi`. */
    private val DUAL_AUDIO_DECLARATION = Regex(
        """\b(dual|multi)[.\s_-]?audio\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * `en` inside a language list or tag: `[Hindi & EN]`, `EN/PL`, `PL+EN`,
     * `EN,PL`, `[EN]`.
     *
     * Reading it out of the list rather than as a bare word is what keeps "En el
     * nombre del padre" from declaring English audio: a preposition is not
     * adjacent to another language tag.
     */
    private val ENGLISH_LIST_TAG = Regex(
        """\ben\b\s*[&/,+|]\s*[a-z]{2,}|[a-z]{2,}\s*[&/,+|]\s*\ben\b|\[\s*en\s*]""",
        RegexOption.IGNORE_CASE
    )

    /**
     * True when [text] declares English audio - the exemption from
     * [FOREIGN_DUB_RELEASE], and the reason [explain] prints
     * `english-bearing`.
     */
    internal fun declaresEnglishAudio(text: String): Boolean =
        declaresPreferredAudio(text, "en")

    internal fun declaresPreferredAudio(
        text: String,
        preferredLanguage: String
    ): Boolean {
        val claim = AudioLanguageClaims.analyze(text, "", preferredLanguage)
        return claim.explicitEnglish || claim.englishAssumed
    }

    /**
     * True when the English exemption is what kept this row out of the dub sink.
     *
     * Read by [explain] only: a paste has to show why a Hindi-tagged row ranked
     * as honest, or the next report of the same shape cannot be answered.
     */
    internal fun isEnglishBearingDub(text: String): Boolean =
        isPreferredBearingDub(text, "en")

    internal fun isPreferredBearingDub(
        text: String,
        preferredLanguage: String
    ): Boolean {
        val claim = AudioLanguageClaims.analyze(text, "", preferredLanguage)
        return claim.foreign.isNotEmpty() && claim.explicitEnglish
    }

    /** [declaresEnglishAudio] for a caller that has not read the row's text. */
    internal fun isEnglishBearing(stream: Stream): Boolean =
        isPreferredBearing(stream, "en")

    internal fun isPreferredBearing(
        stream: Stream,
        preferredLanguage: String
    ): Boolean {
        val claim = audioClaim(stream, preferredLanguage)
        return claim.explicitEnglish || claim.englishAssumed
    }

    /**
     * How a row speaks about English, as three classes a rule may not cross:
     * 2 = declares English audio and is not a foreign dub, 1 = a dub that
     * declares English anyway (the exemption, not a promise), 0 = says nothing.
     *
     * Exists for the cached-row promotion (see [CachedInstantPromotion]) and the
     * good-enough head (see [AutoPlayQuality]): both move or start a row past its
     * neighbours, and "same language class" has to mean one thing on both paths.
     */
    internal fun languageClass(stream: Stream, preferredLanguage: String): Int =
        audioClaim(stream, preferredLanguage).languageClass

    private fun audioClaim(
        stream: Stream,
        preferredLanguage: String
    ): AudioLanguageClaim =
        AudioLanguageClaims.analyze(
            listingText(stream),
            filenameText(stream),
            preferredLanguage
        )

    /**
     * Which signal classified a row's language (6918, F6): `eng`, `dual`,
     * `dub-marker` or `silent`.
     *
     * The tier alone says what the rule decided; this says why, so a paste can
     * answer "you called that English" with the tag that did it.
     */
    internal fun languageEvidence(stream: Stream, preferredLanguage: String): String =
        audioClaim(stream, preferredLanguage).evidence

    /**
     * Declares English and nothing foreign: the only tier a fast head may carry.
     */
    const val LANG_ENGLISH = 3

    /**
     * Declares English *and* a foreign marker - a dual-audio or dubbing tag.
     *
     * Not a promise of English: `[ENG-Dubbing PL]` names its own dub. The old
     * model put this at 1 and gave it the same value as a silent row, so no rule
     * downstream could fence "English-bearing" against "says nothing" (6918,
     * F2).
     */
    const val LANG_DUB = 2

    /** Says nothing about audio. Neutral, and never a better tier than a dub. */
    const val LANG_SILENT = 1

    /** Names a foreign language and does not declare English: sunk with known-bad. */
    const val LANG_FOREIGN = 0

    // Preferred-language aliases: the tiers are relative to the preferred
    // language (App language when explicit, English under Auto).
    const val LANG_PREFERRED = LANG_ENGLISH
    const val LANG_PREFERRED_DUB = LANG_DUB
    const val LANG_OTHER = LANG_FOREIGN

    /**
     * A source that starts playing now instead of hunting for peers: the addon
     * says the copy is cached, or marks it the way Torrentio and AIOStreams mark
     * a completed download (`\u26a1`, `[RD+]`, `[TB+]`).
     *
     * `cached` is word-bounded here, not the bare substring it used to be.
     * "Uncached" contains "cached", so every line that spelled out that the copy
     * was NOT ready collected the bonus for saying it was — the exact opposite
     * of the claim, and in the one place it matters most, since this tier is
     * what decides the head of an AIOStreams list.
     *
     * The bracketed tag is spelled with whatever debrid service the viewer
     * configured — `[RD+]` for Real-Debrid, but equally `[PM+]`, `[AD+]`,
     * `[DL+]`, `[OC+]`, `[ED+]`, `[EZ+]` — so it is matched by SHAPE (a short
     * tag, a plus) rather than by naming two of them. Only RD and TB used to
     * count, which meant a Premiumize or AllDebrid account got no availability
     * signal at all: its cached copies fell back to being ranked on labels, and
     * a plain 4K direct link headed the list over the cached copy the viewer's
     * own addon had deliberately put first.
     */
    private val INSTANT_WORD = Regex("""\b(cached|instant)\b""", RegexOption.IGNORE_CASE)

    /**
     * SourcePicker Batch D4: instant is a word claim, not a lightning bolt or
     * an arbitrary bracketed tag. A negation (`not cached`, `never instant`)
     * is not a claim and must not collect the availability tier.
     */
    internal fun hasInstantHint(text: String): Boolean {
        if (text.isBlank()) return false
        return INSTANT_WORD.findAll(text).any { match ->
            val before = text.substring(0, match.range.first).trimEnd()
            if (before.isEmpty()) return@any true
            val tail = before.takeLast(24).lowercase()
            if (NEGATED_INSTANT.matches(tail) || NEGATED_INSTANT_SUFFIX.containsMatchIn(tail)) {
                false
            } else {
                true
            }
        }
    }

    private val NEGATED_INSTANT = Regex("""(?:^|[^a-z])(?:not|never|no|isn't|isnt|aren't|arent|without)\b""")
    private val NEGATED_INSTANT_SUFFIX = Regex("""(?:not|never|no|n't)\s*[\p{Punct}]?\s*$""")

    /**
     * The links a debrid service serves itself: the URLs those services hand
     * back once they have resolved a torrent, and the only links in a source
     * list whose bytes come from a CDN the viewer already pays for.
     *
     * Matched on the category word and on the services whose names do not carry
     * it, so one rule covers whichever account the viewer configured instead of
     * a list that has to be extended per service; the word may sit anywhere in
     * the host, so a service whose name carries another's (alldebrid.com) still
     * counts, where a leading word boundary would have missed it. Read on the
     * URL's HOST (see [hostOf]): an addon writes its own titles, but it cannot
     * print someone else's domain into the link it serves the file from.
     */
    /** Exact DNS labels that belong to a debrid service, never a substring. */
    private val DEBRID_HOST_LABELS: Set<String> = setOf(
        "debrid",
        "real-debrid",
        "realdebrid",
        "alldebrid",
        "torbox",
        "premiumize",
        "offcloud",
        "seedr",
        "debrid-link",
        "debridlink"
    )

    /**
     * Peers a release reports, in any of the shapes addons print them: the
     * `\uD83D\uDC65 42` marker, and plain "42 seeders" / "Seeders: 42".
     */
    private val SEEDERS = Regex(
        """(?:\uD83D\uDC65\s*(\d{1,3}(?:,\d{3})+|\d+))|(?:(\d{1,3}(?:,\d{3})+|\d+)\s*seeders?\b)|(?:\bseeders?\s*[:=]?\s*(\d{1,3}(?:,\d{3})+|\d+))""",
        RegexOption.IGNORE_CASE
    )

    /** A size written into the release name, in whichever unit it used. */
    private val SIZE_IN_TEXT = Regex(
        """(\d+(?:[.,]\d+)?)\s?(mib|mb|gib|gb|tib|tb)\b""",
        RegexOption.IGNORE_CASE
    )

    /** An explicit per-episode size beats a pack total in the same row (E1). */
    private val PER_EPISODE_AFTER = Regex(
        """^[\s)\]|,;·/:-]{0,8}(?:per|each|/)\s*(?:episode|ep)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PER_EPISODE_BEFORE = Regex(
        """\b(?:per|each)\s*(?:episode|ep)\b[^\d]{0,8}$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Smallest plausible AVERAGE bitrate, in Mbps, for a real encode at each
     * resolution tier: a "2160p" tag on a file that cannot carry 2160p is an
     * upscale or a mislabel, the other way a garbage entry carries a
     * good-looking label to the top.
     *
     * Read against the runtime when the request carries one. Read as fixed
     * sizes before that, a 5-minute 4K short at 1 GB - a healthy 27 Mbps - ate
     * the whole penalty, while the 1440p, 720p and 480p tiers were not checked
     * at all. The numbers are ordinary-encode floors (1.6 Mbps over a two-hour
     * film is the old 1.5 GB; 0.7 Mbps over a 45-minute episode is the old
     * 0.25 GB), so nothing an honest release carries reaches them.
     */
    private const val MIN_PLAUSIBLE_8K_MBPS = 3.2
    private const val MIN_PLAUSIBLE_4K_MBPS = 1.6
    private const val MIN_PLAUSIBLE_1440P_MBPS = 1.0
    private const val MIN_PLAUSIBLE_1080P_MBPS = 0.7
    private const val MIN_PLAUSIBLE_720P_MBPS = 0.35
    private const val MIN_PLAUSIBLE_480P_MBPS = 0.2

    /**
     * The same floors as absolute sizes, for a title whose length is unknown:
     * the old [MIN_PLAUSIBLE_4K_GB] and [MIN_PLAUSIBLE_1080P_GB] (1.5 GB and
     * 0.25 GB, the two tiers checked before this) plus the tiers below them.
     */
    private const val MIN_PLAUSIBLE_8K_GB = 3.0
    private const val MIN_PLAUSIBLE_4K_GB = 1.5
    private const val MIN_PLAUSIBLE_1440P_GB = 0.75
    private const val MIN_PLAUSIBLE_1080P_GB = 0.25
    private const val MIN_PLAUSIBLE_720P_GB = 0.12
    private const val MIN_PLAUSIBLE_480P_GB = 0.07

    /**
     * The corrected copy of an encode the scene had nuked: enough to separate it
     * from the identical original, far below any resolution or release-type
     * step, so it can only ever break a tie it belongs in.
     */
    private const val PROPER_BONUS = 15

    /**
     * A declared English audio track, when nothing better separates two copies.
     *
     * Between the smallest release-type step (WEBRip/HDTV, +5) and the next one
     * (WEB-DL, +15): enough to lift the tagged copy of the same kind of release,
     * never enough to outvote a better one - a 4K or a 1080p copy wins on
     * resolution whether or not it mentions its audio at all.
     */
    private const val ENGLISH_AUDIO_BONUS = 10

    /**
     * SourcePicker Batch E2: an alternate audio track is a tiebreak, never a
     * quality-tier step. It sits below the 25-point 2160p -> 1440p step (even
     * beside the English-audio nudge), so it can never lift 1440p over 2160p.
     */
    private const val AUDIO_URL_BONUS = 10

    /**
     * The size nudge, for a title whose runtime is unknown: its cap and its
     * slope. 20 GB × 1.5 is the +30 that [DENSITY_POINTS_PER_GB_PER_HOUR] also
     * caps at, so the two are one nudge measured two ways rather than a
     * re-weighting of size against the other signals.
     */
    private const val SIZE_CAP_GB = 20.0
    private const val SIZE_POINTS_PER_GB = 1.5

    /**
     * The density nudge, for a title whose runtime IS known: GB per hour, capped
     * where an encode stops being likely to look better and starts being likely
     * to stall this device. ~10 GB/h is remux-tier for 1080p and high for 4K.
     */
    private const val DENSITY_CAP_GB_PER_HOUR = 10.0
    private const val DENSITY_POINTS_PER_GB_PER_HOUR = 3.0

    /**
     * One stream and the facts the rules read, worked out once per stream. The
     * comparator runs O(n log n) times, so NOTHING that reads the text may
     * happen inside a selector - not the join, not a tier test, and not
     * [score], which is dozens of text rules by itself.
     *
     * Every tier and the score are therefore read here, once per stream. They
     * used to sit in the comparator: a few hundred sources then meant a
     * few thousand full passes over every text, on the calling thread - the
     * caller is the picker's own coroutine, which runs on Main - and a slow
     * box spent seconds there before it drew a row. That is exactly the ANR
     * Sentry reported inside [isKnownBad] (ANDROID-19, a Smart TV), and moving
     * the work out of the sort is the fix: the order is identical, because
     * every one of these values is per-stream and never depends on the
     * comparison.
     */
    private class Candidate(
        val stream: Stream,
        val text: String,
        val debridServed: Boolean,
        /** A hash row the memo proved cached, so it starts without a wait. */
        val provenCached: Boolean = false,
        val episodeRank: Int,
        /** Can this app open the URL itself (see [isPlayable]). */
        val playable: Boolean,
        /** A CAM, a sample, a 3D pair, a dub - see [isKnownBad]. */
        val knownBad: Boolean,
        /** The addon's own text claims the copy is ready (see [INSTANT_HINT]). */
        val instant: Boolean,
        /** The whole score, see [score]. */
        val score: Int,
        /** The language tier, see [languageClass] (6918, F3). */
        val language: Int = LANG_SILENT,
        /** Host family refused recently (F3, 2026-12-16); demotes inside tier. */
        val failedRecently: Boolean = false
    )

    /**
     * One stream and every rank fact that does NOT depend on which add-on it
     * came from. [debridByLink] is the URL/text half of the debrid tier; the
     * add-on half is supplied by [rankPrepared].
     *
     * The picker ranks the merged hand and then each add-on's tab. Those tabs
     * contain the same Stream objects, so preparing once and sorting each tab
     * from this list removes the second full text pass the old two-call shape
     * paid for.
     */
    internal class Prepared internal constructor(
        val stream: Stream,
        val text: String,
        /** A hash row the TorBox memo already proved the account holds (F4). */
        val provenCached: Boolean = false,
        val debridByLink: Boolean,
        val episodeRank: Int,
        val playable: Boolean,
        val knownBad: Boolean,
        val instant: Boolean,
        val score: Int,
        val failedRecently: Boolean = false,
        /** Language tier against the preferred language (default en). */
        val language: Int = LANG_SILENT
    )

    /**
     * Prepares the per-stream facts once, for one or more [rankPrepared] calls.
     * Filters exactly as [rank] does; a stream this drops is absent from every
     * prepared result.
     */
    internal fun prepare(
        streams: List<Stream>,
        episode: Pair<Int, Int>? = null,
        dolbyVisionUseful: Boolean = true,
        runtimeMinutes: Int? = null,
        /**
         * Hashes the TorBox memo already says the account holds (spec
         * 2026-12-11, F4). A hash row this proves cached is startable now, so it
         * ranks beside a debrid-served URL instead of under every hoster link -
         * while an uncached hash keeps sinking, exactly as before.
         */
        cachedHashes: Set<String> = emptySet(),
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        /** App language when explicit, otherwise en (Auto stays byte-identical). */
        preferredLanguage: String
    ): List<Prepared> {
        val preferred = normalizePreferredLanguage(preferredLanguage)
        val effectiveContext = context
            .let { if (it.runtimeMinutes == null && runtimeMinutes != null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(streams, episode?.first)
        return streams
            .filter { stream -> isPlayable(stream) || !stream.infoHash.isNullOrBlank() }
            .map { stream ->
                val text = searchableText(stream)
                val claim = audioClaim(stream, preferred)
                Prepared(
                    provenCached = StreamDedup.normalizeHash(stream.infoHash)?.let { hash ->
                        cachedHashes.any { raw ->
                            (StreamDedup.normalizeHash(raw) ?: raw.trim().lowercase()) == hash
                        }
                    } == true,
                    stream = stream,
                    text = text,
                    debridByLink = isDebridServed(stream, text),
                    episodeRank = episodeRank(stream, episode, effectiveContext),
                    playable = isPlayable(stream),
                    knownBad = isKnownBad(text, claim),
                    instant = hasInstantHint(text) || hasInstantHint(stream.instantHint.orEmpty()),
                    score = score(stream, text, dolbyVisionUseful, runtimeMinutes, preferred),
                    failedRecently = com.kennyb1201.kbstream.data.player.HostFailureMemory
                        .recentlyFailedUrl(stream.url),
                    language = claim.languageClass
                )
            }
    }

    /**
     * Orders an already-[prepared] list best-first. Same comparator as [rank];
     * only the add-on half of the debrid tier is evaluated here.
     */
    internal fun rankPrepared(
        prepared: List<Prepared>,
        addonOf: (Stream) -> String? = { null },
        debridAddons: Set<String> = emptySet()
    ): List<Stream> =
        prepared
            .map { item ->
                Candidate(
                    stream = item.stream,
                    text = item.text,
                    debridServed = item.debridByLink ||
                        isDebridBackedByStream(item.stream, addonOf, debridAddons),
                    provenCached = item.provenCached,
                    episodeRank = item.episodeRank,
                    playable = item.playable,
                    knownBad = item.knownBad,
                    instant = item.instant,
                    score = item.score,
                    language = item.language,
                    failedRecently = item.failedRecently
                )
            }
            .sortedWith(rankOrder)
            .map { it.stream }

    /**
     * What the head of the list is allowed to be, before anything about labels
     * (spec 2026-12-11, F4).
     *
     * Playability used to be the first key, so every hoster link sat above a
     * hash row - including a hash the viewer's own TorBox account was already
     * proven to hold, which starts as fast as any link. A P2P-only AIOStreams
     * config therefore lost its head to HDHub's 1080p even though the ranker's
     * own debrid tier is meant to promise the opposite. The class is:
     *
     *  2 - a debrid-served link, or a hash proven cached (starts now);
     *  1 - a plain playable link;
     *  0 - an uncached/unknown hash, which needs a create and a wait.
     *
     * So playable still beats an unproven hash, and a debrid row still beats a
     * plain link. Only the proven-cached hash moved, and only when the caller
     * handed the memo's answer in (see [prepare]).
     */
    /** Language+debrid tier key for within-tier demotion outside the sort. */
    internal fun withinTierKey(
        stream: Stream,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        preferredLanguage: String
    ): Int {
        val text = searchableText(stream)
        val proven = StreamDedup.normalizeHash(stream.infoHash)?.let { hash ->
            com.kennyb1201.kbstream.data.debrid.TorBoxClient
                .knownCached(listOf(hash)).isNotEmpty()
        } == true
        val debrid = isDebridServed(stream, text) ||
            isDebridBackedByStream(stream, addonOf, debridAddons) ||
            proven
        return (languageClass(stream, preferredLanguage) + 1) * 8 + (if (debrid) 1 else 0)
    }

    private fun classRank(candidate: Candidate): Int = when {
        // A proven-cached hash starts now, so it is startable in the same sense a
        // link is - but a known-bad copy still sinks below an honest one, and a
        // playable CAM still beats a torrent nobody has proven cached. This is
        // the old playability key with the memo's answer folded in, nothing more.
        candidate.playable || candidate.provenCached -> 1
        else -> 0
    }

    private val rankOrder = compareByDescending<Candidate> { classRank(it) }
        // Known-bad copies sink as a class, above every question of
        // quality or availability - the only way a cached CAM stays
        // under an honest 480p, which no score bonus can promise.
        .thenBy { if (it.knownBad) 1 else 0 }
        // The episode the request is for, then a source that says
        // nothing about the episode, then one that names another.
        // Where the known-bad tier keeps a bad copy of the right
        // thing out of the head, this keeps the wrong thing out of
        // it - content before labels, the same argument.
        .thenBy { it.episodeRank }
        // Served by the debrid service the viewer pays for. Its own
        // tier, and above availability, because it is a fact about
        // the link rather than a claim in a title: a scraper addon
        // can call a hoster link instant, but it cannot put someone
        // else's domain in the URL it hands over (see
        // [isDebridServed]).
        // Spec 2026-12-11, F4: a debrid-served link and a hash the memo proved
        // cached both start now, so they lead a plain hoster link inside the
        // same honest/episode tier. An uncached hash is not here at all - it
        // sank with classRank above.
        // 6918, F3: the language tier outranks the debrid class, so a silent
        // debrid row never heads an English HTTP row - the paste played a silent
        // foreign file over English rows that were already in hand. Tier order:
        // playability/known-bad/episode, then language, then debrid class, then
        // availability, then score. Inside one language tier the debrid class
        // still decides, which is what the fence below promises.
        .thenByDescending { it.language }
        .thenByDescending { if (it.debridServed || it.provenCached) 1 else 0 }
        // F3 (2026-12-16): a host family that refused recently sinks inside its
        // language+debrid tier, before availability and score. It never crosses
        // tiers and never removes a row.
        .thenBy { if (it.failedRecently) 1 else 0 }
        // Availability, because it is what the sorted addons sort on
        // first and what the viewer's configuration asked for.
        .thenByDescending { if (it.instant) 1 else 0 }
        .thenByDescending { it.score }

    /**
     * Orders a fetched list best-first, for the picker and for auto-play.
     *
     * [episode] is the (season, episode) the request was for, when it names
     * one: the comparator then keeps a source that declares another episode of
     * that season under every other source. Null (a movie, a live channel, an
     * id that carries no episode) leaves the order exactly as it was.
     */
    fun rank(
        streams: List<Stream>,
        episode: Pair<Int, Int>? = null,
        // Default = today's behaviour: every existing caller keeps the DV bonus
        // it has always had, and a caller that knows better opts out.
        dolbyVisionUseful: Boolean = true,
        // The title's own length in minutes, when the caller knows it. Null = no
        // density signal, which is exactly the old bulk-size scoring.
        runtimeMinutes: Int? = null,
        // Which addon each stream came from. The caller already has this - the
        // picker carries it beside every row - and with it the debrid tier can
        // see the addons whose links do not LOOK debrid-served: see
        // `debridAddons`. Defaults to "no addon known", which is today's
        // behaviour exactly.
        addonOf: (Stream) -> String? = { null },
        // Normalized names of the addons that are debrid-backed (see
        // [com.kennyb1201.kbstream.domain.streamengine.DebridAddons]). Empty =
        // every entry is judged on its URL and text alone, exactly as before.
        debridAddons: Set<String> = emptySet(),
        // Hashes the TorBox memo already proved cached (spec F4). Empty keeps
        // the old order exactly: a hash row sinks under every playable row.
        cachedHashes: Set<String> = emptySet(),
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        /** App language when explicit, otherwise en (Auto stays byte-identical). */
        preferredLanguage: String
    ): List<Stream> =
        rankPrepared(
            prepared = prepare(
                streams,
                episode,
                dolbyVisionUseful,
                runtimeMinutes,
                cachedHashes,
                context,
                preferredLanguage
            ),
            addonOf = addonOf,
            debridAddons = debridAddons
        )

    /**
     * One line saying why [rank] placed a stream where it did: the tiers it
     * cleared, the score it earned, and the numbers behind that score.
     *
     * For the diagnostics report. "The ranker keeps putting this add-on above
     * that one" cannot be answered from the ordered list alone — the list shows
     * where an entry landed and never which rule put it there — and the two
     * rules that outrank every label (playability and the debrid link) are
     * invisible in the picker. Read-only: it walks exactly the paths [rank]
     * does.
     */
    internal fun explain(
        stream: Stream,
        episode: Pair<Int, Int>? = null,
        dolbyVisionUseful: Boolean = true,
        runtimeMinutes: Int? = null,
        // The same two facts [rank] sorted on, for the same reason the DV verdict
        // and the runtime are here: a report that read the defaults would
        // explain an order that was never built.
        addonOf: (Stream) -> String? = { null },
        debridAddons: Set<String> = emptySet(),
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String,
        /** E5: the same host-failure verdict the painted sort read. */
        failedRecently: Boolean = com.kennyb1201.kbstream.data.player.HostFailureMemory
            .recentlyFailedUrl(stream.url),
        /** E5: the same learned language demotion the painted list applied. */
        languageDemoted: Boolean = false
    ): String {
        val preferred = normalizePreferredLanguage(preferredLanguage)
        val text = searchableText(stream)
        val claim = audioClaim(stream, preferred)
        val knownBad = isKnownBad(text, claim)
        val effectiveContext = if (context.runtimeMinutes == null && runtimeMinutes != null) {
            context.copy(runtimeMinutes = runtimeMinutes)
        } else {
            context
        }
        return buildString {
            append(if (isPlayable(stream)) "playable" else "hash-only")
            if (knownBad) append(" known-bad")
            // Why a row carrying a Hindi/Polish/Russian tag ranked as honest: the
            // English exemption fired. Without this word the line above says the
            // opposite of what the order did (spec 2026-12-08).
            if (!knownBad && claim.foreign.isNotEmpty() && claim.explicitEnglish) {
                append(if (preferred == "en") " english-bearing" else " $preferred-bearing")
            }
            val titleDifferent = EpisodeMatch.titleVerdict(stream, effectiveContext) == EpisodeMatch.Verdict.DIFFERENT
            if (!titleDifferent && episodeRank(stream, episode, effectiveContext) == EPISODE_OTHER) {
                append(" other-episode")
            }
            if (titleDifferent) append(" title-different")
            EpisodeMatch.titleDiagnosticLabel(stream, effectiveContext)?.let {
                append(" ").append(it)
            }
            EpisodeMatch.crossFieldContradiction(stream)?.let {
                if (EpisodeMatch.titleDiagnosticLabel(stream, effectiveContext)?.contains("titleContradiction") != true) {
                    append(" field-contradiction=").append(it)
                }
            }
            if (
                isDebridServed(stream, text) ||
                isDebridBackedByStream(stream, addonOf, debridAddons)
            ) {
                append(" debrid-served")
            }
            if (hasInstantHint(text) || hasInstantHint(stream.instantHint.orEmpty())) append(" instant")
            if (failedRecently) append(" failed-recently")
            if (languageDemoted) append(" lang-demoted")
            if (!dolbyVisionUseful) append(" dv-stripped")
            append(" lang=")
                .append(claim.languages.joinToString("+").ifEmpty { "unknown" })
            append(" evidence=").append(claim.evidence)
            // The same score [rank] sorted on, read through the same parameters:
            // a report that quietly kept the default would print a number that
            // is not the one that decided the order.
            append(" score=")
                .append(score(stream, text, dolbyVisionUseful, runtimeMinutes, preferred))
            sizeInGb(stream)?.let { size ->
                append(" size=")
                    .append(String.format(java.util.Locale.US, "%.1f", size))
                    .append("GB")
            }
            seeders(stream)?.let { peers -> append(" peers=").append(peers) }
            append(" · ").append(labelOf(stream))
            // What the file says it is, and what that means for the request:
            // "[S03E15 != S03E30]" is a whole report in one line, and it is the
            // line that was missing when the complaint was "it plays the wrong
            // episodes" and every session line agreed with itself.
            EpisodeMatch.declaredLabel(stream)?.let { declared ->
                append(" [").append(declared)
                if (episode != null) {
                    val requested = "S%02dE%02d".format(episode.first, episode.second)
                    val equivalence = EpisodeMatch.equivalence(
                        stream,
                        episode.first,
                        episode.second,
                        effectiveContext
                    )
                    if (equivalence != null) {
                        append(" = ")
                            .append(EpisodeMatch.equivalenceRangeLabel(equivalence, episode.first))
                    } else if (declared != requested) {
                        append(" != ").append(requested)
                    }
                }
                append(']')
            }
        }
    }

    /**
     * Where a source belongs relative to the episode the request named:
     * [EPISODE_MATCH] for the episode itself, [EPISODE_NONE] for a source that
     * says nothing about it, [EPISODE_OTHER] for one that names another
     * episode of the same season. All three collapse to [EPISODE_MATCH] when
     * the request named no episode, so a movie's order is untouched.
     */
    private fun episodeRank(
        stream: Stream,
        episode: Pair<Int, Int>?,
        context: EpisodeMatch.Context = EpisodeMatch.Context()
    ): Int {
        // A1/A2/A4: title identity demotes beside episode identity, for a movie
        // as well as an episode. UNKNOWN/MATCHES leave today's order untouched.
        if (EpisodeMatch.titleVerdict(stream, context) == EpisodeMatch.Verdict.DIFFERENT) {
            return EPISODE_OTHER
        }
        if (episode == null) return EPISODE_MATCH
        return when (EpisodeMatch.verdict(stream, episode.first, episode.second, context)) {
            EpisodeMatch.Verdict.MATCHES -> EPISODE_MATCH
            EpisodeMatch.Verdict.UNKNOWN -> EPISODE_NONE
            EpisodeMatch.Verdict.DIFFERENT -> EPISODE_OTHER
        }
    }

    /**
     * The stream's own label for a log or report line.
     *
     * `title` alone was read here, and the add-ons this app is configured with
     * (AIOStreams above all) leave it empty while the release name sits in
     * `description` - so every reported source line read "(no title)", which
     * is exactly the field that would have answered "which file did it play?".
     */
    internal fun labelOf(stream: Stream): String =
        listOfNotNull(
            stream.title,
            stream.description,
            stream.name,
            stream.behaviorHints?.filename
        )
            .firstOrNull { it.isNotBlank() }
            ?.take(60)
            ?: "(no title)"

    /** True when this app can open the stream directly. */
    private fun isPlayable(stream: Stream): Boolean {
        val url = stream.url?.lowercase() ?: return false
        return url.startsWith("http://") || url.startsWith("https://") ||
            url.startsWith("file://") || url.startsWith("rtmp://") ||
            url.startsWith("kbstream-torbox-cloud://") ||
            url.startsWith("kbstream-torbox-web://")
    }

    /**
     * The spellings of each resolution tier, as [resolutionRankOf] reads them.
     *
     * A bare `"2160p" in text` list was blind to how releases actually name
     * 4K: `UHD` is the commonest tag of all (and "UHD BluRay" names no pixel
     * count), `2160i` exists, and a release that writes `3840x2160` names the
     * resolution twice without ever writing the word. Batch D5 extends the
     * same reading to 4320p/8K and to dimension-labeled rows (WIDTHxHEIGHT) so
     * an 8K copy cannot fall through as unlabeled and pass a 4K/1080p ceiling.
     * Read here only, so the two cannot drift apart.
     */
    private val RES_4320 = Regex("""\b(4320p|4320i|8k)\b|7680\s?[x×]\s?4320""")
    private val RES_2160 = Regex("""\b(2160p|2160i|4k|uhd)\b|3840\s?[x×]\s?2160""")
    private val RES_1440 = Regex("""\b1440p\b""")
    private val RES_1080 = Regex("""\b(1080p|1080i|fhd)\b""")
    private val RES_720 = Regex("""\b720p\b""")
    private val RES_480 = Regex("""\b480p\b""")
    private val RES_DIMENSIONS = Regex("""\b(\d{3,4})\s*[x×]\s*(\d{3,4})(?![0-9])""")

    /**
     * The resolution tier a stream's own text claims: 6 = 4320p/8K, 5 =
     * 2160p/4K, 4 = 1440p, 3 = 1080p, 2 = 720p, 1 = 480p, and 0 when it claims
     * no resolution at all. Unlabeled text returns 0 and never counts as
     * cap-passing under a ceiling (Batch D5).
     *
     * Read from the same text every scoring rule reads ([searchableText]), and
     * using the same tokens [score] awards the resolution bonus on, so the
     * auto-play quality ceiling ([AutoPlayQuality]) cannot disagree with the
     * order the ranker produced. Exposed rather than private so the ceiling is
     * decided from one reading of the resolution instead of a second, drifting
     * copy of these tokens.
     */
    internal fun resolutionRank(stream: Stream): Int {
        // SourcePicker Batch E1: parse per field. A title's own resolution is
        // authoritative; a description mentioning "also in 2160p" cannot
        // relabel a 1080p release just because it is scanned later.
        val fields = listOf(
            stream.title to false,
            stream.name to false,
            stream.behaviorHints?.filename to false,
            linkFilename(stream) to false,
            stream.description to true
        )
        for ((raw, prose) in fields) {
            val field = raw?.replace(MEDIA_EXTENSION, "") ?: continue
            if (field.isBlank()) continue
            val rank = if (prose) resolutionRankInProse(field) else resolutionRankOf(field.lowercase())
            if (rank != 0) return rank
        }
        return 0
    }

    /** "also in 2160p" is a comparison, not this row's own quality (Batch E1). */
    private val NON_PRIMARY_RESOLUTION_BEFORE = Regex(
        """\b(?:also|others?|other\s+(?:qualities|resolutions?)|including|up\s*to|besides)\b[^.;\n]{0,24}$""",
        RegexOption.IGNORE_CASE
    )

    private fun resolutionRankInProse(text: String): Int {
        val lower = text.lowercase()
        val patterns = listOf(
            RES_4320 to 6,
            RES_2160 to 5,
            RES_1440 to 4,
            RES_1080 to 3,
            RES_720 to 2,
            RES_480 to 1
        )
        var best = 0
        for ((pattern, rank) in patterns) {
            val unqualified = pattern.findAll(lower).any { match ->
                isUnqualifiedResolutionMatch(lower, match)
            }
            if (unqualified && rank > best) best = rank
        }
        for (match in RES_DIMENSIONS.findAll(lower)) {
            if (!isUnqualifiedResolutionMatch(lower, match)) continue
            val rank = dimensionMatchRank(match) ?: continue
            if (rank > best) best = rank
        }
        return best
    }

    private fun isUnqualifiedResolutionMatch(lower: String, match: MatchResult): Boolean {
        val before = lower.substring(0, match.range.first).takeLast(32)
        return !NON_PRIMARY_RESOLUTION_BEFORE.containsMatchIn(before)
    }

    /** Maps a WIDTHxHEIGHT match by its short side, so portrait labels work too. */
    private fun dimensionMatchRank(match: MatchResult): Int? {
        val width = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return null
        val height = match.groupValues.getOrNull(2)?.toIntOrNull() ?: return null
        val shortSide = minOf(width, height)
        return when {
            shortSide >= 4320 -> 6
            shortSide >= 2160 -> 5
            shortSide >= 1440 -> 4
            shortSide >= 1080 -> 3
            shortSide >= 720 -> 2
            shortSide >= 480 -> 1
            else -> null
        }
    }

    private fun dimensionRankOf(text: String): Int {
        var best = 0
        for (match in RES_DIMENSIONS.findAll(text)) {
            val rank = dimensionMatchRank(match) ?: continue
            if (rank > best) best = rank
        }
        return best
    }

    /** [resolutionRank] for text a caller has already read (see [searchableText]). */
    internal fun resolutionRankOf(text: String): Int {
        val lower = text.lowercase()
        val named = when {
            RES_4320.containsMatchIn(lower) -> 6
            RES_2160.containsMatchIn(lower) -> 5
            RES_1440.containsMatchIn(lower) -> 4
            RES_1080.containsMatchIn(lower) -> 3
            RES_720.containsMatchIn(lower) -> 2
            RES_480.containsMatchIn(lower) -> 1
            else -> 0
        }
        return maxOf(named, dimensionRankOf(lower))
    }

    /**
     * True when the link is being served by a debrid service: the URL's host is
     * one of the services themselves (see [DEBRID_HOST]), or the entry carries
     * that service's own completion tag (see [DEBRID_TAG]).
     *
     * The distinction is not how good the file looks but who is on the other end
     * of the socket. A resolved debrid link is a completed file on a CDN that is
     * paid to serve video; a scraper addon's direct link is one hoster's copy of
     * the film on a host that throttles, expires its links and stalls. Compared
     * on labels alone the two were interchangeable, and the bigger label won -
     * which is how a 4K hoster link kept taking the head of the list from the
     * copy the viewer's own debrid service was already holding.
     */
    internal fun isDebridServed(stream: Stream, text: String): Boolean =
        isDebridHost(stream)

    /**
     * [isDebridServed] for a caller that has not read the stream's text itself.
     *
     * The ranker reads the text once per stream (see [searchableText]) because
     * it sorts with it; a pick rule asking whether a row is debrid-served only
     * needs the answer, and must read the same text the sort did rather than
     * its own copy of the fields.
     */
    internal fun isDebridServed(stream: Stream): Boolean =
        isDebridServed(stream, searchableText(stream))

    /**
     * True when the row's link POINTS AT a debrid host - the URL half alone
     * (spec 2026-12-11, F6).
     *
     * The fast-good window may no longer be opened by a completion tag in the
     * text: a dual-source listing can carry `[TB+]` on a plain hoster link, and
     * that tag closed the collection 1.5 s after it arrived with AIOStreams still
     * out. The ranker's tier keeps the tag (it is evidence about the file), the
     * window asks the one question an add-on cannot fake by writing text.
     */
    internal fun isDebridHost(stream: Stream): Boolean =
        isCloudRefUrl(stream.url) || isDebridHostName(hostOf(stream.url))

    /** SourcePicker Batch D6: a cloud row is served from the viewer's account. */
    internal fun isCloudRefUrl(url: String?): Boolean {
        val value = url?.trim() ?: return false
        return value.startsWith("kbstream-torbox-cloud://") ||
            value.startsWith("kbstream-torbox-web://")
    }

    /**
     * SourcePicker Batch D4: a debrid host is matched by exact DNS labels, so
     * `faketorbox.example` and `notdebrid.example` are not debrid. Subdomains
     * of a real service (`api.torbox.app`) still match on the service label.
     */
    internal fun isDebridHostName(host: String): Boolean {
        val clean = host.trim().lowercase().substringBefore(':')
        if (clean.isEmpty()) return false
        if (clean == "put.io" || clean.endsWith(".put.io")) return true
        val labels = clean.split('.').filter { it.isNotEmpty() }
        // The service label must be the registrable domain label: a host such
        // as `torbox.evil.example` or `faketorbox.example` is not the service.
        val service = labels.getOrNull(labels.size - 2) ?: labels.singleOrNull()
        return service in DEBRID_HOST_LABELS
    }

    /**
     * True when the addon an entry came from is itself debrid-backed.
     *
     * The URL/tag rule above reads evidence the addon leaves in the entry; this
     * one reads what the caller knows about the addon that produced it, which is
     * the only way an AIOStreams infoHash can be recognized as debrid-served - it
     * names no debrid host and carries no completion tag, because the resolution
     * has not happened yet.
     *
     * Both sides go through [SourceAddonPreference.normalize], the same spelling
     * of an addon the memory tier uses, so "AIOStreams", "aiostreams" and a
     * renamed "AIO Streams!" are one key everywhere. An empty or unknown addon
     * name is not in [debridAddons] and never will be, so the default path
     * ("caller passed nothing") decides nothing.
     */
    internal fun isDebridBackedByStream(
        stream: Stream,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>
    ): Boolean {
        if (debridAddons.isEmpty()) return false
        val streamKey = stream.addonKey?.trim()
        if (!streamKey.isNullOrEmpty() && streamKey in debridAddons) return true
        return isDebridBackedByAddon(addonOf(stream), debridAddons)
    }

    internal fun isDebridBackedByAddon(addon: String?, debridAddons: Set<String>): Boolean {
        // SourcePicker Batch D4: exact URL identity only. Names and name
        // prefixes never earn a debrid tier or hold the autoplay window.
        if (debridAddons.isEmpty() || addon.isNullOrBlank()) return false
        val key = addon.trim()
        if (key in debridAddons) return true
        // A caller may still pass a manifest URL; hash it through Addons B.
        val urlKey = if (key.startsWith("http://", ignoreCase = true) ||
            key.startsWith("https://", ignoreCase = true)
        ) {
            com.kennyb1201.kbstream.data.addon.AddonIdentity.keyOf(key)
        } else {
            null
        }
        return urlKey != null && urlKey in debridAddons
    }

    /**
     * The URL's host, lowercased, or an empty string when it has none.
     *
     * The one rule that reads the link rather than the text reads it here: the
     * host is the part of a stream an addon cannot fabricate, since a link that
     * streams from a debrid service has to point at that service to work.
     */
    private fun hostOf(url: String?): String {
        val authority = url?.substringAfter("://", "")?.substringBefore('/') ?: return ""
        return authority.substringAfterLast('@').lowercase()
    }

    /**
     * True for a copy a viewer would call broken: a CAM / telecine / screener,
     * a sample or trailer clip, a 3D pair, a foreign dub, or a copy whose
     * subtitles are burned into the picture.
     *
     * Checked as a tier in [rank] rather than subtracted from the score, so the
     * class keeps its promise ("under every honest source") no matter how the
     * bonuses below are weighted.
     */
    private fun isKnownBad(
        text: String,
        claim: AudioLanguageClaim = AudioLanguageClaims.analyze(text, "")
    ): Boolean =
        UNWATCHABLE_RELEASE.containsMatchIn(text) ||
            hasReleaseShapedClipWord(text) ||
            THREE_D_RELEASE.containsMatchIn(text) ||
            // Hardsubs sink unconditionally (the burned text cannot be removed),
            // and a foreign-only claim sinks unless explicit English audio was
            // named. A bare dual/multi assumption never overrides a named foreign
            // language, and a filename naming only a foreign language refutes the
            // listing's English claim.
            HARDSUB_RELEASE.containsMatchIn(text) ||
            claim.knownWrongAudio ||
            // A nuked copy sinks - unless the text ALSO names the fix, which is
            // how a PROPER describes itself ("nuked for bad audio, proper
            // fixes it"). That entry is the fix, not the problem, and sinking it
            // would leave the bad copy it replaces as the best of the two.
            (NUKED_RELEASE.containsMatchIn(text) &&
                !PROPER_RELEASE.containsMatchIn(text))

    /**
     * [isKnownBad] for a whole stream, read from the same text [rank] sorted on.
     *
     * Exposed for [BingeGroupResolver]: promotion outranks the order built
     * here, so it has to know which rows this tier already sank - otherwise a
     * binge group / addon match lifts a foreign-dubbed copy straight back over
     * the honest head for the next episode.
     */
    internal fun isKnownBadStream(stream: Stream, preferredLanguage: String): Boolean {
        val claim = audioClaim(stream, preferredLanguage)
        return isKnownBad(searchableText(stream), claim)
    }

    private fun score(
        stream: Stream,
        text: String,
        dolbyVisionUseful: Boolean,
        runtimeMinutes: Int?,
        preferredLanguage: String
    ): Int {
        var score = 0

        // --- Signals from the stream's own fields ---

        // Widevine: the main player negotiates the license, so DRM is a small
        // quality signal and nothing more. It used to be +60, which is larger
        // than every step between two resolution tiers (25 between 2160p and
        // 1440p, 50 between 1080p and 720p), so a DRM 1080p
        // scored 210 against an open 4K's 200 - the exact promotion this
        // comment used to promise could not happen. 10 is a tiebreak below the
        // smallest resolution step, level with the English-audio nudge, and a
        // DRM copy still cannot be handed to the MPV engine at all.
        if (stream.drm != null) score += 10

        // Separate audio track = often higher quality or proper muxing, but
        // only a tiebreak below a quality tier step (Batch E2).
        if (!stream.audioUrl.isNullOrBlank()) score += AUDIO_URL_BONUS

        // --- Resolution ---
        //
        // The 4K bonus is unconditional. It used to drop to something
        // deliberately BELOW the 1080p bonus on a low-memory box, because RAM
        // was read as a decode test - and the field says it is not one: the 2 GB
        // boxes decode 4K, including 50 GB remuxes. Demoting on that proxy
        // silently overrode the viewer, whatever their box. Preferring a smaller
        // stream is the viewer's own call, through Settings -> auto-play quality
        // cap (`max_auto_play_quality`, see [AutoPlayQuality]), which moves the
        // auto-play pick and never the picker's order.
        // The tiers come from [resolutionRankOf], not a second list of tokens:
        // the ceiling reads the same function, and a copy that read only
        // "2160p"/"4k" scored a `UHD` remux as unlabeled while the ceiling
        // below let it through for the same reason.
        when (resolutionRank(stream)) {
            6 -> score += 225
            5 -> score += 200
            4 -> score += 175
            3 -> score += 150
            2 -> score += 100
            1 -> score += 50
        }

        // HDR is a signal on every box; Dolby Vision is one only where it can be
        // shown. On a device with no DV decoder - or where the viewer told
        // Settings the display has no DV (AppPreferences.DV_COMPAT_ALL) - a DV
        // copy is not better than the same release's HDR10/SDR fallback: the
        // player has to strip it first, and unstripped it is a pink/green screen
        // on exactly this class of hardware. Promoting it on the label alone is
        // how the ranker handed the head of the list to a file this box cannot
        // show. A copy labeled HDR10 on its own still keeps the bonus: it has a
        // grade every HDR panel can render. A copy labeled BOTH HDR10 and DV
        // does not - the file that opens is still the DV one, so it loses the
        // bonus exactly like a DV-only release. The label is not a promise
        // this box can show the file.
        val isDolbyVision = DV_RELEASE.containsMatchIn(text)
        if (HDR_RELEASE.containsMatchIn(text) && (dolbyVisionUseful || !isDolbyVision)) {
            score += 30
        }

        // Only the best matching tier counts: a "WEB-DL BluRay REMUX" is a
        // remux, not three bonuses.
        RELEASE_TIERS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }
            ?.let { (_, bonus) -> score += bonus }

        // The scene's own fix for a copy it nuked: PROPER, REPACK, RERIP. A small
        // bonus rather than a tier, because it says nothing about the film - only
        // that this is the corrected copy of an encode whose original was bad. It
        // has to beat the identical non-PROPER release and nothing more, so it
        // must not leapfrog a genuinely better one (a PROPER 720p still sits
        // under a 1080p WEB-DL).
        //
        // Gated on the text looking like a release name (see [RELEASE_SIGNAL]):
        // "A Proper Introduction" is a title, not a repack, and a bare
        // word-bounded `proper` would pay it the fix bonus for its own name.
        if (PROPER_RELEASE.containsMatchIn(text) && RELEASE_SIGNAL.containsMatchIn(text)) {
            score += PROPER_BONUS
        }

        // A source that declares English audio, between two copies that are
        // otherwise the same. This is the NUDGE, and it is separate from the
        // declaration that exempts a dub from the sink (see
        // [declaresEnglishAudio]): loose on purpose, because a stray `en` costs
        // nothing between two otherwise equal rows. Small on purpose too: a
        // debrid 720p EN still loses to a debrid 1080p with no language tag,
        // because resolution is the stronger fact and language only whispers.
        if (preferredAudioPattern(preferredLanguage).containsMatchIn(text)) score += ENGLISH_AUDIO_BONUS

        // --- Peers, which only the uncached copies have to find ---
        //
        // AIOStreams sorts on seeders; this app read none of them, so two
        // uncached copies with the same labels were separated only by the
        // addon's own order. Tiered rather than linear: the gap between 4 and
        // 40 peers decides whether a stream starts at all, the gap between 400
        // and 900 does not.
        seeders(stream)?.let { peers ->
            score += when {
                peers >= 100 -> 25
                peers >= 30 -> 18
                peers >= 10 -> 10
                peers >= 3 -> 4
                else -> 0
            }
        }

        // --- Size, as density when the title's length is known ---
        //
        // Bigger usually means less compressed, so size is a nudge next to
        // resolution and HDR - but it is a nudge against BULK, and bulk means
        // something different for a 45-minute episode (4 GB is 5.3 GB/h, a
        // healthy encode) than for a two-hour film (2 GB/h, thin). Scored raw,
        // it systematically preferred long runtimes over dense encodes and put a
        // bloated file of a short episode over a properly encoded longer one.
        // With the runtime in hand the nudge reads GB per HOUR instead, capped at
        // the same +30; without it the bulk reading below is untouched, and an
        // unknown size earns nothing either way ("an unknown swarm is not an
        // empty one").
        val sizeGb = sizeInGb(stream)
        val runtime = runtimeMinutes?.takeIf { it > 0 }
        if (sizeGb != null && runtime != null) {
            val gbPerHour = sizeGb / (runtime / 60.0)
            score +=
                (gbPerHour.coerceAtMost(DENSITY_CAP_GB_PER_HOUR) *
                    DENSITY_POINTS_PER_GB_PER_HOUR).toInt()
        } else {
            sizeGb?.let { score += (it.coerceAtMost(SIZE_CAP_GB) * SIZE_POINTS_PER_GB).toInt() }
        }

        // --- The one penalty left in the score ---
        //
        // The unwatchable, 3D and foreign-dub rules are tiers now (see
        // [isKnownBad]): as points each had to outweigh every bonus above, and
        // the answer - a bigger penalty - only ever met the next bonus head-on.
        // A contradicted resolution label is different in kind. The file still
        // plays; it simply is not the resolution it advertises, so it stays a
        // score term sitting next to the resolution it claims.
        score -= fakeQualityPenalty(stream, runtimeMinutes)

        // Prefer streams that have a name (more metadata = more reliable source)
        if (!stream.name.isNullOrBlank()) score += 10
        if (!stream.title.isNullOrBlank()) score += 10

        return score
    }

    /**
     * Everything the rules may read, as one lowercase string.
     *
     * The link contributes its *filename* and nothing else. The query string is
     * dropped because it carries tokens and signatures rather than release
     * names, the path is percent-decoded so an encoded release name
     * ("Some%20Film%201080p.mkv") reads like the plain one the same addon sends
     * elsewhere, and the trailing media extension is dropped because a
     * container name is not a release tag.
     *
     * The host and the directories used to be read too, and every one of them
     * was a sink: an `en.` subdomain paid the English-audio bonus, a `cached` or
     * `instant` directory paid the availability tier, an `sbs` directory
     * tripped the 3D rule, and a link ending `.ts` - an MPEG-TS container, not
     * a telesync - carried a standalone `ts` token that sank an honest copy as
     * known-bad. An addon names its release in the filename, which is also the
     * part [EpisodeMatch] reads, so that is the part this reads. A direct-link
     * addon that puts the release name in a *directory* still scores on its
     * title, which is where the addon puts the same text on every other row.
     *
     * [Stream.badges] are not consulted - they are a user-imported pack,
     * matched after ranking.
     */
    private fun listingText(stream: Stream): String = listOfNotNull(
        stream.name,
        stream.title,
        stream.description
    ).filter { it.isNotBlank() }
        .joinToString(" ") { it.replace(MEDIA_EXTENSION, "") }

    private fun linkFilename(stream: Stream): String? = stream.url
        ?.substringBefore('?')
        ?.substringAfterLast('/')
        ?.let { path ->
            runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        }

    private fun filenameText(stream: Stream): String =
        listOfNotNull(stream.behaviorHints?.filename, linkFilename(stream))
            .filter { it.isNotBlank() }
            .joinToString(" ") { it.replace(MEDIA_EXTENSION, "") }

    /**
     * SourcePicker Batch E1: the fields in authority order for scalar facts.
     * The title's own value wins; the filename hint, link filename and finally
     * prose description are fallbacks only when no earlier field says anything.
     */
    private fun rankedFields(stream: Stream): List<String> = listOfNotNull(
        stream.title,
        stream.name,
        stream.behaviorHints?.filename,
        linkFilename(stream),
        stream.description
    ).map { it.replace(MEDIA_EXTENSION, "") }
        .filter { it.isNotBlank() }

    private fun searchableText(stream: Stream): String =
        listOf(listingText(stream), filenameText(stream))
            .filter { it.isNotBlank() }
            // Keep a field boundary between the listing and the URL filename:
            // a filename word like "clip" must not turn an ending SAMPLE/CAM
            // tag into a title phrase ("sample clip").
            .joinToString(" | ")
            .lowercase()

    /**
     * A container extension at the end of a filename, which names no release.
     *
     * Stripped before the rules run for one concrete reason: `Some.Show.S01E01
     * .1080p.ts` is an MPEG-TS copy, and [UNWATCHABLE_RELEASE]'s `\bts\b` read
     * the extension as a telesync tag and sank it under every honest row.
     */
    private val MEDIA_EXTENSION =
        Regex(
            """\.(mkv|mp4|m4v|avi|mov|webm|ts|m2ts|mpg|mpeg|wmv|flv|ogv|vob|divx|m3u8|nzb)$"""
        )

    /**
     * Peers the stream reports, or null when it reports none — an unknown swarm
     * is not an empty one, and guessing would demote honest sources.
     *
     * Every count in the text, then the LARGEST, which is the same rule
     * [sizeInGb] reads a size with. First-match was order-sensitive: a title
     * saying "100 seeders" over a description saying 500 scored 100, and the
     * seeder tiers are coarse enough (100/30/10/3) that this flipped tiers
     * rather than points.
     */
    internal fun seeders(stream: Stream): Int? {
        // E1: read the first authoritative field that reports peers; a low
        // number in the title is not out-voted by a stray number in prose.
        for (field in rankedFields(stream)) {
            val match = SEEDERS.find(field) ?: continue
            val raw = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: continue
            return raw.replace(",", "").toIntOrNull()
        }
        return null
    }

    /**
     * Penalty for a resolution label the file's own size does not support: the
     * tier's own floor, read as a bitrate when the request carries the title's
     * runtime and as an absolute size when it does not. Zero when the size is
     * unknown — an unlabeled size is not evidence of a fake, and guessing would
     * demote honest sources.
     *
     * Two defects are closed here. The check covered only 4K (-300) and 1080p
     * (-200), so a "1440p" tag on a 100 MB file kept its full +175. And the
     * floors were absolute, so a five-minute 4K short - a dense, healthy encode
     * by the density rule right above it - was measured against a feature's
     * minimum and lost 300 points.
     */
    private fun fakeQualityPenalty(
        stream: Stream,
        runtimeMinutes: Int?
    ): Int {
        val sizeGb = sizeInGb(stream) ?: return 0
        val rank = resolutionRank(stream)
        val floorMbps = when (rank) {
            6 -> MIN_PLAUSIBLE_8K_MBPS
            5 -> MIN_PLAUSIBLE_4K_MBPS
            4 -> MIN_PLAUSIBLE_1440P_MBPS
            3 -> MIN_PLAUSIBLE_1080P_MBPS
            2 -> MIN_PLAUSIBLE_720P_MBPS
            1 -> MIN_PLAUSIBLE_480P_MBPS
            else -> return 0
        }
        val floorGb = when (rank) {
            6 -> MIN_PLAUSIBLE_8K_GB
            5 -> MIN_PLAUSIBLE_4K_GB
            4 -> MIN_PLAUSIBLE_1440P_GB
            3 -> MIN_PLAUSIBLE_1080P_GB
            2 -> MIN_PLAUSIBLE_720P_GB
            else -> MIN_PLAUSIBLE_480P_GB
        }
        val runtime = runtimeMinutes?.takeIf { it > 0 }
        val plausible = if (runtime != null) {
            // GB to Mbit, over the title's own seconds, in Mbps - the same
            // reading [EpisodeMatch.isSeasonPack] makes of a size.
            sizeGb * 8_000.0 / (runtime * 60.0) >= floorMbps
        } else {
            sizeGb >= floorGb
        }
        if (plausible) return 0
        return when (rank) {
            6 -> 350
            5 -> 300
            4 -> 250
            3 -> 200
            2 -> 150
            else -> 100
        }
    }

    /**
     * The release's size in GB: the server's own hint when it sent one
     * (`behaviorHints.videoSize`, in bytes), otherwise the largest unit written
     * in the text. MB and TB used to be invisible to this - only "N gb" matched
     * - so a "700 MB" and a "1.2 TB" release both scored as unlabeled.
     */
    private fun sizeInGb(stream: Stream): Double? {
        stream.behaviorHints
            ?.videoSize
            ?.takeIf { it > 0 }
            ?.let { bytes -> return bytes / 1024.0 / 1024.0 / 1024.0 }

        val fields = rankedFields(stream)
        fun sizesIn(field: String): List<Pair<Double, Boolean>> =
            SIZE_IN_TEXT.findAll(field).mapNotNull { match ->
                val value = match.groupValues[1]
                    .replace(',', '.')
                    .toDoubleOrNull() ?: return@mapNotNull null
                val gb = when (match.groupValues[2].lowercase()) {
                    "mb", "mib" -> value / 1024.0
                    "tb", "tib" -> value * 1024.0
                    else -> value
                }
                val after = field.substring(match.range.last + 1).take(24)
                val before = field.substring(0, match.range.first).takeLast(24)
                val perEpisode =
                    PER_EPISODE_AFTER.containsMatchIn(after) ||
                        PER_EPISODE_BEFORE.containsMatchIn(before)
                gb to perEpisode
            }.toList()

        // E1: an explicit per-episode size is the episode row's size, even
        // when the same release also names the pack total.
        val parsed = fields.map { field -> field to sizesIn(field) }
        parsed.forEach { (_, sizes) ->
            sizes.firstOrNull { it.second }?.let { return it.first }
        }
        // Otherwise the first authoritative field that carries a size wins,
        // and inside that field the largest is the file's size.
        parsed.forEach { (_, sizes) ->
            sizes.maxOfOrNull { it.first }?.let { return it }
        }
        return null
    }

    /**
     * The release's own size in GB, read from the text [rank] reads. Exposed
     * for [EpisodeMatch], which needs a size to decide whether a file can be
     * one episode at all — a different question from how good a copy it is,
     * which is all the scoring above asks.
     */
    internal fun sizeGb(stream: Stream): Double? = sizeInGb(stream)
}
