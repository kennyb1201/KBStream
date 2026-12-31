package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * A ceiling on what auto-play is allowed to start.
 *
 * The ranker already knows what this *device* can decode (see
 * [com.kennyb1201.kbstream.data.device.DeviceCapability]) and downshifts 4K on
 * a low-RAM box, but it cannot know that the network is congested tonight, that
 * the viewer is on a metered connection, or that they simply do not want a
 * 40 Mbps remux to be the thing that starts on its own. This is that missing
 * input: a viewer-set resolution ceiling applied to the auto-play pick.
 *
 * Deliberately a *pick* rule, not a sort rule: the picker still lists every
 * source and still shows its badges, and a viewer who wants the 4K can always
 * press it. Only the head that auto-play reaches for is constrained — which is
 * the source of the "it started a remux I did not choose" report.
 *
 * Pure, so the choice is unit tested rather than discovered on the TV.
 */
internal object AutoPlayQuality {

    /** No ceiling: whatever the ranker put first is what auto-play takes. */
    const val CAP_AUTO = 0

    /** 2160p / 4K and below. */
    const val CAP_2160 = 1

    /** 1080p and below. */
    const val CAP_1080 = 2

    /** 720p and below. */
    const val CAP_720 = 3

    /**
     * The resolution tier a cap admits. Mirrors [StreamRanker.resolutionRank],
     * so "1080p" admits a 1080p stream and nothing taller; 4320p/8K (rank 6)
     * is taller than every explicit cap. [CAP_AUTO] admits everything.
     */
    fun capRank(cap: Int): Int = when (cap) {
        CAP_2160 -> 5
        CAP_1080 -> 3
        CAP_720 -> 2
        else -> Int.MAX_VALUE
    }

    /**
     * Whether [stream] may be started under [cap] at all.
     *
     * The same test [cappedPick] applies to its own pick: no ceiling, or a
     * resolution that declares itself at or under it. Batch D5: unlabeled text
     * (rank 0) never passes a ceiling by default - it is not evidence of a
     * small file, and letting it through was how an unlabeled 4K/8K copy
     * bypassed the setting. [CAP_AUTO] still admits everything.
     *
     * This exists for the remembered manual pick (spec 2026-11-15): the viewer's
     * own press is honoured ahead of the ranking, but not past their own
     * ceiling. The ceiling is their other quality choice, and a remembered pick
     * that breaks it falls back to the ranker rather than starting anyway.
     */
    fun atOrUnderCap(stream: Stream, cap: Int): Boolean {
        if (cap == CAP_AUTO) return true
        val rank = StreamRanker.resolutionRank(stream)
        return rank in 1..capRank(cap)
    }

    /**
     * The source auto-play should actually start, given the pick the episode
     * rules already made and the viewer's ceiling.
     *
     * [pick] is what [EpisodeMatch.autoplayPick] chose with no ceiling in mind;
     * [candidates] is the same ranked list it read. When no ceiling is set, or
     * the pick already DECLARES a resolution at or under it, the pick is
     * returned untouched — a cap may only ever move auto-play *down* the list,
     * never up.
     *
     * Otherwise a source that declares its own resolution at or under the
     * ceiling wins, keeping the ranker's own order among the qualifiers. The
     * episode rules are re-applied here rather than trusted from [pick]: a
     * lower-ranked source at the cap is only a candidate when it is still
     * *this* episode — never one that declares another episode of the season,
     * and never a whole-season pack.
     *
     * "Candidate" is [EpisodeMatch.isAutoplayCandidate], the same test
     * auto-play itself uses, and it includes hash-only rows: TorBox can hand
     * back a CDN link for a torrent the account holds, which is what
     * [AutoplayWalk] exists for. A URL-only set here could therefore find
     * nothing under the ceiling while every under-cap row was a hash — the
     * pick would be an over-cap hash, the walk would ask again, and autoplay
     * would stop dead with the picker open in the debrid-first setup this app
     * is built around. The ceiling still holds: the fallback resolves that hash
     * row only because its own text declares a resolution at or under the cap.
     *
     * Batch D5: an unlabeled copy is not a cap-passing fallback. It is not
     * evidence of a small file, and the unlabeled head is exactly where a 4K/8K
     * remux hides behind a fill-only size hint. Only a copy that declares a
     * resolution at or under the ceiling qualifies; when none does (including
     * a list that declares no resolutions at all), this returns null and the
     * picker opens with the whole list so the viewer can choose.
     *
     * When every copy plainly claims MORE than the ceiling, this also returns
     * null and auto-play starts nothing: that is what the setting says it does
     * ("never starts above 1080p", "never starts above 720p"), and a ceiling
     * that quietly started the 4K anyway is the report this rule exists to
     * answer. It is still not a veto on playing the title — only on picking for
     * the viewer.
     */
    fun cappedPick(
        pick: Stream?,
        candidates: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String = context.preferredLanguage
    ): Stream? {
        if (pick == null || cap == CAP_AUTO) return pick
        val effectiveContext = context
            .let { if (it.runtimeMinutes == null && runtimeMinutes != null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(candidates, season)
        val limit = capRank(cap)
        // A cap moves the pick down, never up: a pick that already declares a
        // resolution at or under the ceiling is the answer, even if a taller
        // source exists higher in some other sense.
        val pickRank = StreamRanker.resolutionRank(pick)
        if (pickRank in 1..limit) return pick
        val pickTier = if (season != null && episode != null) {
            EpisodeMatch.identityTier(pick, season, episode, effectiveContext)
        } else {
            2
        }
        val eligible = candidates.filter { stream ->
            EpisodeMatch.isAutoplayCandidate(stream) &&
                qualifiesForEpisode(stream, season, episode, runtimeMinutes, effectiveContext) &&
                (season == null || episode == null ||
                    EpisodeMatch.identityTier(stream, season, episode, effectiveContext) >=
                    pickTier.coerceAtLeast(1))
        }
        // The ceiling may move the pick DOWN the ranked list, never into the
        // sink (spec 2026-12-08). Without this, an English-bearing 2160p above a
        // 1080p ceiling handed auto-play the foreign-only 1080p beneath it - the
        // "8th down" report: a language class is not a quality the ceiling may
        // trade away. The carve-outs:
        //
        //  - a set with no honest row at all (every candidate is a dub, or the
        //    pick itself already is one) keeps today's behaviour, so a title with
        //    only foreign sources still starts the best of them;
        //  - a set that has honest rows but none under the ceiling starts
        //    nothing, and the picker opens - the same answer as "every source is
        //    above the ceiling", and the viewer chooses there.
        val honest = eligible.filterNot { StreamRanker.isKnownBadStream(it, preferredLanguage) }
        val pool =
            when {
                // F3: inside the honest class, prefer the higher language tier
                // (preferred-bearing > dual-assumed > silent) before the list order.
                honest.isNotEmpty() -> honest.sortedByDescending {
                    StreamRanker.languageClass(it, preferredLanguage)
                }
                StreamRanker.isKnownBadStream(pick, preferredLanguage) -> eligible
                else -> emptyList()
            }
        // 1. a copy that SAYS it fits ...
        pool.firstOrNull { StreamRanker.resolutionRank(it) in 1..limit }
            ?.let { return it }
        // 2. ... and otherwise nothing: unlabeled is not cap-passing by default
        //    (Batch D5), so the picker opens instead of starting an unknown copy.
        return null
    }

    /**
     * Whether [rows] hold a head auto-play could start RIGHT NOW — a row whose
     * own link is what would open, no round trip in between.
     *
     * This is the test behind auto-play's short collection grace (see
     * StreamsViewModel): a press-of-Play resolve may stop collecting 2.5 s after
     * an answer only when the hand in front of it is STRONG. Anything else is
     * WEAK — a hash-only set, a set whose url-bearing rows declare another
     * episode or sit above the viewer's ceiling, a set the ceiling emptied
     * entirely — and a weak hand keeps the collection open for the add-ons that
     * have not answered yet. The add-on that answers FIRST is not necessarily
     * the one holding the best row, and the reported case is exactly that: the
     * fastest add-on answered with hashes, the grace closed on them, and a
     * slower add-on's url-bearing row never landed at all.
     *
     * The composition is autoplay's own, so the grace's question and
     * [AutoplayWalk]'s cannot become two opinions about the same hand: the
     * episode rules and the ceiling are applied by the same calls autoplay
     * makes. A pick the walk would only reach by RESOLVING a hash is
     * deliberately NOT strong, cap fallback included — that resolve is a
     * network round trip, which is the cost the grace exists to keep off the
     * path to the first frame. No I/O here either: whether a hash is cached is
     * the walk's business, not the grace's.
     */
    fun hasStrongHead(
        rows: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String = context.preferredLanguage
    ): Boolean = !headPick(
        rows,
        season,
        episode,
        runtimeMinutes,
        cap,
        context,
        preferredLanguage
    )?.url.isNullOrBlank()

    /**
     * The row auto-play would start from [rows] right now: the episode rules,
     * then the ceiling (see [cappedPick]).
     *
     * Public so the grace's report and [hasStrongHead] name the same row: a
     * capture that says `pick=1080p/english/url` has to describe the pick the
     * walk would take, not a second opinion about the same hand.
     */
    fun headPick(
        rows: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String = context.preferredLanguage
    ): Stream? {
        val effectiveContext = context
            .let { if (it.runtimeMinutes == null && runtimeMinutes != null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(rows, season)
        return cappedPick(
            pick = EpisodeMatch.autoplayPick(
                rows,
                season,
                episode,
                runtimeMinutes,
                context = effectiveContext
            ),
            candidates = rows,
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes,
            cap = cap,
            context = effectiveContext.copy(preferredLanguage = preferredLanguage),
            preferredLanguage = preferredLanguage
        )
    }

    /**
     * The first row in [rows] that is good enough to start WITHOUT waiting for
     * the rest of the list (spec F6), or null when none is.
     *
     * "Good enough" is five facts, all of which the row has to declare itself:
     *
     *  1. it is this episode or title (never another episode, never a whole
     *     season - see [qualifiesForEpisode]);
     *  2. English-bearing (a row that says nothing about English is not
     *     evidence of it) and not known-bad;
     *  3. at or under the viewer's ceiling, and declaring at least 1080p - or at
     *     least the ceiling's own rank when the ceiling is 720p. An UNLABELED
     *     resolution is not good-enough evidence: the head that hides a 4K
     *     remux behind a silent label is the case the ceiling already guards;
     *  4. under no ceiling, still 1080p or better - the point of the short grace
     *     is that the file it starts is one the viewer would have chosen;
     *  5. startable NOW: a direct/debrid link, or a hash the viewer's own TorBox
     *     account is already proven to hold ([cachedHashes]). An uncached hash
     *     is a create and a wait, which is exactly what the grace is not.
     *
     * ... and one fact about WHO serves it (spec 2026-12-10): while a
     * debrid-capable add-on has not answered yet, only a debrid-class row earns
     * the fast window (see [fastClass]). A plain HTTP row stays in hand as the
     * fallback and the collection keeps listening, because a faster HTTP answer
     * from HDHub or Penguplay used to close the window before AIOStreams' row -
     * the one the ranker ranks above it - had even been collected. When the
     * last debrid-capable add-on answers (or none is installed, or no debrid
     * account is configured), [debridOutstanding] reaches zero and the HTTP row
     * may take the window exactly as before.
     *
     * Nothing here reads the network: [cachedHashes] is the answer a batch
     * already gave (see TorBoxClient), so this is the same no-I/O test the
     * collection loop needs on the path to the first frame. [addonOf] is the
     * add-on that offered each row, the same evidence the ranker's debrid tier
     * reads; it is a function so this rule does not depend on the picker's map.
     */
    fun goodEnoughHead(
        rows: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int,
        cachedHashes: Set<String>,
        addonOf: (Stream) -> String? = { null },
        debridAddons: Set<String> = emptySet(),
        debridOutstanding: Int = 0,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String = context.preferredLanguage
    ): Stream? {
        if (rows.isEmpty()) return null
        val effectiveContext = context
            .let { if (it.runtimeMinutes == null && runtimeMinutes != null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(rows, season)
        val limit = capRank(cap)
        // At least the ceiling when the ceiling is 720p; 1080p otherwise.
        val floor = minOf(GOOD_ENOUGH_RANK, limit)
        return rows.firstOrNull { stream ->
            if (!qualifiesForEpisode(stream, season, episode, runtimeMinutes, effectiveContext)) return@firstOrNull false
            if (StreamRanker.isKnownBadStream(stream, preferredLanguage)) return@firstOrNull false
            // A silent row is not good enough (it never was): the tier is
            // preferred-bearing or dub, and an other-language-declaring row is out.
            if (StreamRanker.languageClass(stream, preferredLanguage) < StreamRanker.LANG_DUB) {
                return@firstOrNull false
            }
            val rank = StreamRanker.resolutionRank(stream)
            if (rank < floor || rank > limit) return@firstOrNull false
            if (!startableNow(stream, cachedHashes)) return@firstOrNull false
            // Debrid above HTTP is the ranker's own promise; the collection
            // must not stop before the add-on that can keep it has answered.
            fastClass(stream, addonOf, debridAddons, cachedHashes) != CLASS_HTTP ||
                debridOutstanding <= 0
        }
    }

    /**
     * Which class of row [stream] is for the fast-good decision (spec F1/F3):
     *
     *  - `hash`  - a hash row the memo already proved cached, so it starts now;
     *  - `debrid` - debrid-served by the ranker's own evidence: a debrid host or
     *    completion tag in the row ([StreamRanker.isDebridServed]), or an add-on
     *    the install classifies as debrid-backed with an account configured
     *    ([StreamRanker.isDebridBackedByAddon]);
     *  - `http`  - anything else: a plain hoster link.
     *
     * The rule and the report read this one function, so a paste that says
     * `fastHead=debrid` cannot describe a window the rule opened for another
     * reason. A hash row counts as `hash` even though a debrid service is what
     * resolves it: "proven cached" is the stronger fact and the one the report
     * needs to tell a pre-mint-shaped start from a direct link.
     */
    fun fastClass(
        stream: Stream,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        cachedHashes: Set<String>
    ): String {
        if (isCachedHash(stream, cachedHashes)) return CLASS_HASH
        // Spec 2026-12-11, F6: a completion TAG in the row's text alone does not
        // make this a debrid row for the WINDOW. A dual-source listing carries
        // `[TB+]` on a plain hoster link, and that closed the collection 1.5 s
        // after it arrived with AIOStreams still out - the impossible
        // `fastHead=debrid debridOutstanding>0` combination. The window asks for
        // the debrid HOST, a debrid-family add-on, or a proven-cached hash. The
        // ranker's tier keeps the tag (see StreamRanker.isDebridServed).
        return if (
            StreamRanker.isDebridHost(stream) ||
            StreamRanker.isDebridBackedByStream(stream, addonOf, debridAddons)
        ) {
            CLASS_DEBRID
        } else {
            CLASS_HTTP
        }
    }

    /** A row that needs no round trip to play: a link, or a cached hash. */
    private fun startableNow(stream: Stream, cachedHashes: Set<String>): Boolean {
        if (!stream.url.isNullOrBlank()) return true
        return isCachedHash(stream, cachedHashes)
    }

    /** A hash row the process memo already says TorBox holds. */
    private fun isCachedHash(stream: Stream, cachedHashes: Set<String>): Boolean {
        val hash = StreamDedup.normalizeHash(stream.infoHash) ?: return false
        if (hash.isEmpty()) return false
        return cachedHashes.any { raw ->
            val normalized = StreamDedup.normalizeHash(raw) ?: raw.trim().lowercase()
            normalized == hash
        }
    }

    /**
     * The line the report shows for a press-of-Play collection (spec F6): why
     * it closed, how long the viewer waited, how many add-ons had answered, and
     * which row it started on - `res/language/kind`, never a URL or a hash.
     */
    fun graceLine(
        reason: String,
        waitedMs: Long,
        answered: Int,
        addons: Int,
        /**
         * The row the RAW collected hand would start, by answer order (spec
         * 2026-12-11, F2 renamed this `head` from `pick`).
         *
         * It is NOT the row autoplay plays: the played row comes from the
         * ranked, deduped and fenced list, which this line is written before.
         * Calling both "pick" is how the field paste came to read
         * `pickAddon=http pickClass=hash` for a press that played an AIOSInstant
         * hash row - two different rows with the same `res/language/kind`. The
         * true pick is named by the `autoplay.pick` line (see
         * [AutoplayPick]), from the list the walk was handed.
         */
        head: Stream?,
        /**
         * Hashes the collection checked while it was still open (spec F4), so a
         * paste can tell a cold-process `fast-good` close (checks landed and
         * opened the window) from a memo-warm one (nothing was asked).
         */
        cachedChecked: Int = 0,
        /**
         * The class of row that opened the fast window (spec F3):
         * `debrid`, `http`, `hash`, or `none` when no window ever opened.
         * [fastClass]'s own words, so the line and the rule cannot differ.
         */
        fastHead: String = CLASS_NONE,
        /**
         * Debrid-capable add-ons still unanswered when the collection closed
         * (spec F3). `fastHead=http` beside a number above zero is the bug this
         * shape fixed; it must not appear in a paste after it.
         */
        debridOutstanding: Int = 0,
        /**
         * The viewer's Auto-play Wait, in seconds (spec 2026-12-11, F7). Read
         * beside `waited` so "it shut out the debrid add-on" is distinguishable
         * from "the viewer asked for four seconds".
         */
        waitSetting: Long = 0L,
        /** How many installed add-ons this press classified debrid-capable (F2). */
        debridCapable: Int = 0,
        /**
         * What the debrid-capable add-ons answered, in one word:
         * `rows`, `empty`, `failed`, `timeout`, `none` or `mixed` (F7). This is
         * the word that separates "AIOStreams had nothing" from "AIOStreams was
         * still out when the clock ran out".
         */
        debridAnswered: String = AutoplayDebridWait.ANSWER_NONE,
        /** `debrid-family`, `http` or `unknown` - whose row the HEAD is (F3). */
        headAddon: String = "unknown",
        /** `debrid`, `http`, `hash` or `none` - the head's own class (F7). */
                headClass: String = CLASS_NONE,
        /**
         * The outstanding debrid-capable add-ons by family, or `none` (6918,
         * F6). A count alone cannot say which add-on the press waited for.
         */
        outstanding: String = "none",
        /**
         * Which deadline closed the collection (spec F1): `fast`, `wait`,
         * `debrid-deadline`, or `none` for a wait-all.
         */
        closeClock: String = "none",
        /** Whether the ranker ran for this press (F7): a setting, not a bug. */
        ranker: Boolean = true,
        /** `profile`, `other-profile` or `none` - where the TorBox key lives (F2/F7). */
        torboxKey: String = "none",
        /**
         * Which add-on pool this press was allowed to ask (spec 2026-12-14, F2):
         * `all`, or `custom(n)` for the viewer's own selection. Counts only -
         * the line must never carry an add-on name or URL.
         */
        pool: String = "all",
        /** F3 (2026-12-16): `live`, `dead`, `skipped` or `timeout`. */
        probe: String = "skipped",
        /** Host family of the probed head, or `none`. */
        family: String = "none",
        /** Rows demoted by failure memory this press. */
        demoted: Int = 0
    ): String = "autoplay.start reason=$reason closeClock=$closeClock " +
        "waited=${waitedMs}ms " +
        "addons=$answered/$addons cachedChecked=$cachedChecked " +
        "fastHead=$fastHead debridOutstanding=$debridOutstanding " +
        // 6918, F6: the add-on still out, by family, so a paste says which one
        // the press was waiting for.
        "outstanding=$outstanding " +
        "head=${describePick(head)} waitSetting=$waitSetting " +
        "debridCapable=$debridCapable debridAnswered=$debridAnswered " +
        "headAddon=$headAddon headClass=$headClass " +
        // 6918, F6: the head's language tier (english/dub/silent/foreign/none),
        // read from the same row the line describes. The paste could only argue
        // language from the played file; this names what the rule saw.
        "headLang=${head?.let { languageWord(it) } ?: "none"} " +
        "ranker=${if (ranker) "on" else "off"} torboxKey=$torboxKey " +
        "pool=$pool probe=$probe family=$family demoted=$demoted"

    /** The words [fastClass] and [graceLine] use for a row's class. */
    const val CLASS_DEBRID = "debrid"
    const val CLASS_HTTP = "http"
    const val CLASS_HASH = "hash"

    /** No row opened the fast window. */
    const val CLASS_NONE = "none"

    /** `1080p/english/url` - the pick, in words a report can print. */
    private fun describePick(stream: Stream?, preferredLanguage: String = ""): String {
        if (stream == null) return "none"
        val resolution = when (StreamRanker.resolutionRank(stream)) {
            5 -> "2160p"
            4 -> "1440p"
            3 -> "1080p"
            2 -> "720p"
            1 -> "480p"
            else -> "unlabeled"
        }
        val language = languageWord(stream, preferredLanguage)
        val kind = if (stream.url.isNullOrBlank()) "hash" else "url"
        return "$resolution/$language/$kind"
    }

    /**
     * The one word a diagnostics line may use for a row's language tier (F2/F6).
     *
     * Four tiers, four words: the old model printed `silent` for both a silent
     * row and a foreign-declaring one, which is exactly the distinction a paste
     * needs to answer "why did it play a Polish dub".
     */
    fun languageWord(stream: Stream, preferredLanguage: String = ""): String =
        when (StreamRanker.languageClass(stream, preferredLanguage)) {
        StreamRanker.LANG_ENGLISH -> if (StreamRanker.normalizePreferredLanguage(preferredLanguage) == "en") {
            "english"
        } else {
            StreamRanker.normalizePreferredLanguage(preferredLanguage)
        }
        StreamRanker.LANG_DUB -> "dub"
        StreamRanker.LANG_SILENT -> "silent"
        else -> "foreign"
    }

    /**
     * Whether [head] may release the debrid hold - both clocks (6918, F1).
     *
     * Round 2 held only the WAIT clock, so the fast window still closed the
     * collection 1.5 s after any good-enough head; on the paste that was a Comet
     * dub while AIOStreams main was still out, and the press played a silent
     * foreign file. A head releases the hold only when it is proven debrid class
     * (a cached hash or a debrid-served row) AND its language tier is plain
     * English - a dub or a silent head waits like any other.
     */
    fun headReleasesHold(
        head: Stream,
        addonOf: (Stream) -> String? = { null },
        debridAddons: Set<String> = emptySet(),
        cachedHashes: Set<String> = emptySet(),
        preferredLanguage: String = ""
    ): Boolean =
        fastClass(head, addonOf, debridAddons, cachedHashes) != CLASS_HTTP &&
            StreamRanker.languageClass(head, preferredLanguage) == StreamRanker.LANG_ENGLISH

    /** The rank a good-enough head has to declare at least: 1080p (see [goodEnoughHead]). */
    private const val GOOD_ENOUGH_RANK = 3

    /**
     * The name the Settings pickers use for a cap: "Auto", "4K", "1080p",
     * "720p".
     *
     * Here rather than in either picker so a notice on the phone and the same
     * notice on the TV cannot call the same ceiling two things.
     */
    fun name(cap: Int): String = when (cap) {
        CAP_2160 -> "4K"
        CAP_1080 -> "1080p"
        CAP_720 -> "720p"
        else -> "Auto"
    }

    /**
     * The sentence the picker shows when the ceiling, and nothing else, is why
     * auto-play started nothing — or null when it is not the reason.
     *
     * [cappedPick] answers null in that case and both pickers then simply stay
     * open (see its call sites), which without a word on screen reads as its
     * own bug: a viewer who pressed Play lands on a list of sources with no
     * explanation. The same shape as the picker's wrong-episode notice, and for
     * the same reason.
     *
     * Only when EVERY candidate is blocked by the ceiling — either it plainly
     * declares more than the limit, or its size is unknown so it never ranks as
     * cap-passing (Batch D5). The candidate set is [cappedPick]'s own — hash
     * rows included — so an under-cap hash row keeps the notice quiet.
     */
    fun ceilingNotice(
        streams: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        uiContext: android.content.Context? = null
    ): String? {
        if (cap == CAP_AUTO || streams.isEmpty()) return null
        val effectiveContext = context
            .let { if (it.runtimeMinutes == null && runtimeMinutes != null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(streams, season)
        val limit = capRank(cap)
        val candidates = streams.filter { stream ->
            EpisodeMatch.isAutoplayCandidate(stream) &&
                qualifiesForEpisode(stream, season, episode, runtimeMinutes, effectiveContext)
        }
        if (candidates.isEmpty()) return null
        val everyCandidateBlocked = candidates.all { stream ->
            StreamRanker.resolutionRank(stream).let { rank -> rank == 0 || rank > limit }
        }
        if (!everyCandidateBlocked) return null
        val isTitle = season == null || episode == null
        val localized = uiContext?.let {
            com.kennyb1201.kbstream.data.settings.AppLanguage.localizedContext(it)
        }
        if (localized != null) {
            val subjectText = localized.getString(
                if (isTitle) com.kennyb1201.kbstream.R.string.streams_ceiling_subject_title
                else com.kennyb1201.kbstream.R.string.streams_ceiling_subject_episode
            )
            return localized.getString(
                com.kennyb1201.kbstream.R.string.streams_ceiling_notice,
                subjectText,
                name(cap)
            )
        }
        val subject = if (isTitle) "title" else "episode"
        return "No source for this $subject fits your ${name(cap)} auto-play " +
            "ceiling, so none was started. Sources above the limit, or with " +
            "unknown size, are skipped. Pick one below, or raise Maximum " +
            "auto-play quality in Settings."
    }

    /**
     * True when [stream] may stand in for the requested episode: it is playable,
     * does not declare another episode of the same season, and is not a whole
     * season. With no episode in the request (a movie, a live channel) every
     * playable source qualifies.
     */
    private fun qualifiesForEpisode(
        stream: Stream,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        context: EpisodeMatch.Context
    ): Boolean {
        // A1/A2: a confidently wrong title never passes the fast-good/ceiling
        // path, for a movie (no season/episode) as well as an episode.
        if (EpisodeMatch.titleVerdict(stream, context) == EpisodeMatch.Verdict.DIFFERENT) return false
        if (season == null || episode == null) return true
        return !EpisodeMatch.isOtherEpisode(stream, season, episode, context) &&
            !EpisodeMatch.isSeasonPack(stream, runtimeMinutes)
    }
}
