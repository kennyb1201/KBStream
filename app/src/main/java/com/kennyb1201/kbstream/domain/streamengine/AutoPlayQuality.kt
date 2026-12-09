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
     * so "1080p" admits a 1080p stream and nothing taller; [CAP_AUTO] admits
     * everything.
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
     * resolution that declares itself at or under it. A stream that declares
     * nothing passes - an unlabeled file is not evidence of a big one, which is
     * the rule [cappedPick] already follows for its own unlabeled head.
     *
     * This exists for the remembered manual pick (spec 2026-11-15): the viewer's
     * own press is honoured ahead of the ranking, but not past their own
     * ceiling. The ceiling is their other quality choice, and a remembered pick
     * that breaks it falls back to the ranker rather than starting anyway.
     */
    fun atOrUnderCap(stream: Stream, cap: Int): Boolean {
        if (cap == CAP_AUTO) return true
        val rank = StreamRanker.resolutionRank(stream)
        return rank == 0 || rank <= capRank(cap)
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
     * An unlabeled copy is only the fallback behind those declared ones. Both
     * are allowed — an unlabeled file is not evidence of a big one — but only
     * the declared copy is *evidence of a small one*, and the unlabeled head is
     * exactly where a 4K remux hides behind a fill-only size hint. Preferring
     * the unlabeled head is what made a declared 1080p ceiling start 4K: the
     * head said nothing, so the ceiling saw nothing to apply. A title whose
     * sources carry no resolution labels at all still behaves as it always did.
     *
     * When every copy plainly claims MORE than the ceiling, this returns null
     * and auto-play starts nothing: the picker opens with the whole list, one
     * tap from playing. That is what the setting says it does ("never starts
     * above 1080p", "never starts above 720p"), and a ceiling that quietly
     * started the 4K anyway is the report this rule exists to answer. It is
     * still not a veto on playing the title — only on picking for the viewer.
     */
    fun cappedPick(
        pick: Stream?,
        candidates: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int
    ): Stream? {
        if (pick == null || cap == CAP_AUTO) return pick
        val limit = capRank(cap)
        // A cap moves the pick down, never up: a pick that already declares a
        // resolution at or under the ceiling is the answer, even if a taller
        // source exists higher in some other sense.
        val pickRank = StreamRanker.resolutionRank(pick)
        if (pickRank in 1..limit) return pick
        val eligible = candidates.filter { stream ->
            EpisodeMatch.isAutoplayCandidate(stream) &&
                qualifiesForEpisode(stream, season, episode, runtimeMinutes)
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
        val honest = eligible.filterNot { StreamRanker.isKnownBadStream(it) }
        val pool =
            when {
                honest.isNotEmpty() -> honest
                StreamRanker.isKnownBadStream(pick) -> eligible
                else -> emptyList()
            }
        // 1. a copy that SAYS it fits ...
        pool.firstOrNull { StreamRanker.resolutionRank(it) in 1..limit }
            ?.let { return it }
        // 2. ... then one that says nothing, the pick itself first because that
        //    is where the ranker and the episode rules already landed ...
        if (pickRank == 0) return pick
        pool.firstOrNull { StreamRanker.resolutionRank(it) == 0 }?.let { return it }
        // 3. ... and otherwise nothing, so the picker opens instead of a copy
        //    the viewer's own ceiling excludes.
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
        cap: Int
    ): Boolean {
        val capped = cappedPick(
            pick = EpisodeMatch.autoplayPick(rows, season, episode, runtimeMinutes),
            candidates = rows,
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes,
            cap = cap
        )
        return !capped?.url.isNullOrBlank()
    }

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
     * Only when EVERY candidate for this episode plainly declares more than the
     * ceiling: an unlabeled source would have been taken by [cappedPick], and a
     * list with no candidates at all is the wrong-episode case's business, not
     * this one's. The candidate set is [cappedPick]'s own — hash rows included —
     * or the notice could claim "every source is above your ceiling" while an
     * under-cap hash row sat in the same list uncounted.
     */
    fun ceilingNotice(
        streams: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        cap: Int
    ): String? {
        if (cap == CAP_AUTO || streams.isEmpty()) return null
        val limit = capRank(cap)
        val candidates = streams.filter { stream ->
            EpisodeMatch.isAutoplayCandidate(stream) &&
                qualifiesForEpisode(stream, season, episode, runtimeMinutes)
        }
        if (candidates.isEmpty()) return null
        val everyCandidateTaller = candidates.all { stream ->
            StreamRanker.resolutionRank(stream).let { rank -> rank != 0 && rank > limit }
        }
        if (!everyCandidateTaller) return null
        val subject = if (season == null || episode == null) "title" else "episode"
        return "Every source for this $subject is above your ${name(cap)} auto-play " +
            "ceiling, so none was started. Pick one below, or raise Maximum " +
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
        runtimeMinutes: Int?
    ): Boolean {
        if (season == null || episode == null) return true
        return !EpisodeMatch.isOtherEpisode(stream, season, episode) &&
            !EpisodeMatch.isSeasonPack(stream, runtimeMinutes)
    }
}
