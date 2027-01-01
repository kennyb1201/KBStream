package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.player.BingeGroupMemory
import com.kennyb1201.kbstream.data.player.SourcePickMemory
import com.kennyb1201.kbstream.data.player.episodeMatchContext
import com.kennyb1201.kbstream.data.settings.AppLanguage

/**
 * THE auto-play pick, in one place, for every surface that starts an episode by
 * itself.
 *
 * There used to be three near-copies of "what would auto-play start": the
 * background resolve in MainActivity (episode rules + quality ceiling +
 * the binge tie-break), the TV picker's own auto-select (the same, minus the
 * tie-break), and the phone picker's via [com.kennyb1201.kbstream.ui.mobile.autoplayPickFor].
 * They agreed on the episode and the ceiling, and disagreed on the binge
 * identity - so a binge kept one provider on the Continue Watching path and
 * jumped on the first Play pressed from a picker (spec C19). One constructor
 * makes that divergence impossible: every caller passes the identity it has and
 * gets the same tie-break out.
 *
 * The identity itself is resolved the same way everywhere too ([binge]): what
 * was handed over wins, and a show with nothing handed over is recalled from
 * [BingeGroupMemory] - the cold-start case that made a binge change provider
 * after an app restart.
 *
 * A declared-episode match still beats the identity outright: the tie-break
 * only orders rows inside the same episode tier, which is [EpisodeMatch]'s rule
 * and not this object's business.
 */
internal object AutoplayPick {

    /** The identity a launch continues from: a tagging group and/or its add-on. */
    data class Binge(
        val group: String? = null,
        val addonName: String? = null
    ) {
        val isBlank: Boolean
            get() = group.isNullOrBlank() && addonName.isNullOrBlank()
    }

    /**
     * The identity to continue with.
     *
     * [handedGroup]/[handedAddon] are the player's handoff; when BOTH are blank
     * the show's remembered identity is used, which is the cold-start case (see
     * [BingeGroupMemory]). Either half is enough: the group is what a tagging
     * provider continues with, the add-on is the fallback for one that stopped
     * tagging consecutive files.
     */
    fun binge(
        memory: BingeGroupMemory.Identity?,
        handedGroup: String?,
        handedAddon: String?
    ): Binge {
        val group = handedGroup?.takeIf { it.isNotBlank() }
        val addon = handedAddon?.takeIf { it.isNotBlank() }
        if (group != null || addon != null) return Binge(group, addon)
        return Binge(
            memory?.bingeGroup?.takeIf { it.isNotBlank() },
            memory?.addonName?.takeIf { it.isNotBlank() }
        )
    }

    /**
     * The within-tier preference: this row is served by the provider the binge
     * has been continuing with.
     *
     * [addonOf] is the caller's own lookup, because the three surfaces keep that
     * association differently (a parallel array in the picker, a stream-keyed
     * map after the background resolve) and a row served by two add-ons must
     * read as the one each surface would show.
     */
    fun preferBinge(
        binge: Binge,
        addonOf: (Stream) -> String?
    ): (Stream) -> Boolean = { stream ->
        (binge.group != null && stream.bingeGroup == binge.group) ||
            (binge.addonName != null && addonOf(stream) == binge.addonName)
    }

    /**
     * The row this surface would start by itself, or null when nothing in
     * [remaining] may be started automatically.
     *
     * The order is: the episode rules ([EpisodeMatch] - never a file that
     * declares another episode, never a whole season), the binge tie-break
     * inside those tiers, the viewer's own ceiling ([AutoPlayQuality]), and
     * last the learned bitrate gate ([AutoplayBitrate]).
     *
     * The gate is a PICK rule like the ceiling, and it is the only new step: it
     * may move auto-play to a lighter row the line has already proven it can
     * hold, and it never touches a debrid pick (by host, tag, or the debrid-
     * backed add-on set in [debridAddons]), never touches a hash row (the walk
     * resolves it through TorBox, so the resolved link IS debrid), and never
     * vetoes playback: when every candidate is too heavy the original pick is
     * what starts, exactly as today.
     *
     * [debridAddons] is the same set the caller hands [StreamRanker.rank].
     * Every caller must pass it: a surface that passes nothing silently
     * disables the exemption, and an AIOStreams row would be gated like a
     * hoster link.
     */
    fun pick(
        context: android.content.Context,
        remaining: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        binge: Binge,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String> = emptySet(),
        /**
         * The show this episode belongs to, for the viewer's remembered pick
         * (spec 2026-11-15). Null writes and reads nothing, so a caller that
         * cannot name the show behaves exactly as before.
         */
        parentId: String? = null,
        tmdbId: Int? = null,
        seasonCount: Int? = null,
        episodeContext: EpisodeMatch.Context? = null,
        showTitle: String? = null,
        showYear: Int? = null
    ): Stream? {
        val safeShowTitle = EpisodeMatch.matchableShowTitle(showTitle)
        val matchContext = (episodeContext ?: episodeMatchContext(
            context = context,
            parentId = parentId,
            tmdbId = tmdbId,
            runtimeMinutes = runtimeMinutes,
            season = season,
            seasonCount = seasonCount,
            streams = remaining,
            showTitle = safeShowTitle,
            showYear = showYear,
            episode = episode
        ))
            .let {
                val safeContextTitle = EpisodeMatch.matchableShowTitle(it.showTitle)
                if (safeShowTitle != null || safeContextTitle != it.showTitle || showYear != null) {
                    it.copy(
                        showTitle = safeShowTitle ?: safeContextTitle,
                        showYear = showYear ?: it.showYear
                    )
                } else {
                    it
                }
            }
            .let { if (it.runtimeMinutes == null && runtimeMinutes != null) it.copy(runtimeMinutes = runtimeMinutes) else it }
            .withStreamDeclarations(remaining, season)
            .copy(preferredLanguage = AppLanguage.preferredContentLanguage(context))
        val preferredLanguage = matchContext.preferredLanguage
        val cap = com.kennyb1201.kbstream.data.settings.AppPreferences
            .getEffectiveAutoPlayQuality(context)
        // The viewer's own pick for THIS episode, when this resolve still
        // offers it. Checked before the ranking because a manual press is not a
        // ranking outcome: the ranker puts a cached debrid copy above a better
        // HTTP link by design, and that is exactly why the viewer had to switch
        // by hand in the first place. The memory never invents a link - a pick
        // the fresh list no longer carries falls through to the ranker below.
        val rememberedPick = SourcePickMemory.recall(
            context = context,
            parentId = parentId,
            season = season,
            episode = episode,
            fresh = remaining
        )
        // SourcePicker Batch E4: a remembered row is revalidated before it may
        // auto-start. Episode match, season-pack membership and known-bad class
        // are re-checked; a failed check falls through to the ranked pick and
        // marks the memory stale so it is not silently reused next time.
        val rememberedValid = rememberedPick != null && rememberedPickValid(
            stream = rememberedPick,
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes ?: matchContext.runtimeMinutes,
            context = matchContext,
            preferredLanguage = preferredLanguage,
            candidates = remaining
        )
        if (rememberedPick != null && !rememberedValid) {
            SourcePickMemory.markStale(context, parentId, season, episode)
            com.kennyb1201.kbstream.data.reporting.AutoplayPickTrace.note(
                "autoplay.pick memory=stale reason=revalidation"
            )
        }
        // ... and it is still their ceiling's business (F3): a pick that breaks
        // it falls back to the ranker like any other row above the ceiling.
        if (rememberedPick != null && rememberedValid &&
            AutoPlayQuality.atOrUnderCap(rememberedPick, cap)
        ) {
            val demoted = demoteRecentlyFailed(
                picked = rememberedPick,
                rows = remaining,
                addonOf = addonOf,
                debridAddons = debridAddons,
                season = season,
                episode = episode,
                runtimeMinutes = runtimeMinutes,
                cap = cap,
                context = matchContext,
                preferredLanguage = preferredLanguage
            )
            trace(demoted, remaining, season, episode, cap, matchContext)
            notePick(demoted, remaining, WHY_REMEMBERED, addonOf, debridAddons, preferredLanguage, matchContext)
            return demoted
        }
        // A blank identity answers false for every row (see [preferBinge]), so
        // the tier's own order stands untouched.
        val preferBinge = preferBinge(binge, addonOf)
        // The same decision without the binge tie-break, so a pick the identity
        // moved can say so instead of claiming the ranker did it (spec F2).
        val plainPick = AutoPlayQuality.cappedPick(
            pick = EpisodeMatch.autoplayPick(
                remaining,
                season,
                episode,
                runtimeMinutes,
                context = matchContext
            ),
            candidates = remaining,
            season = season,
            episode = episode,
            runtimeMinutes = runtimeMinutes,
            cap = cap,
            context = matchContext,
            preferredLanguage = preferredLanguage
        )
        // What the ranker + ceiling + binge landed on, captured on its way
        // through the bitrate gate: the gate may move the pick one row lighter,
        // and that is its own reason word.
        var beforeGate: Stream? = null
        val picked = AutoplayBitrate.gatedPick(
            candidates = remaining,
            ceilingMbps = com.kennyb1201.kbstream.data.settings.AppPreferences
                .getLearnedSustainableMbps(context),
            runtimeMinutes = runtimeMinutes,
            debridAddons = debridAddons,
            addonOf = addonOf,
            fullPick = { rows ->
                AutoPlayQuality.cappedPick(
                    pick = EpisodeMatch.autoplayPick(
                        rows,
                        season,
                        episode,
                        runtimeMinutes,
                        preferBinge = preferBinge,
                        context = matchContext
                    ),
                    candidates = rows,
                    season = season,
                    episode = episode,
                    runtimeMinutes = runtimeMinutes,
                    cap = cap,
                    context = matchContext,
                    preferredLanguage = preferredLanguage
                ).also { beforeGate = it }
            }
        )
        // Spec F2: the reason is COMPUTED, never a literal. `ceiling` covers the
        // every-row-too-tall answer, which starts nothing on purpose.
        val why = when {
            picked == null -> WHY_CEILING
            picked !== beforeGate -> WHY_BITRATE
            beforeGate !== plainPick -> WHY_BINGE
            else -> WHY_RANK
        }
        val demoted = if (picked == null) {
            null
        } else {
            demoteRecentlyFailed(
                picked = picked,
                rows = remaining,
                addonOf = addonOf,
                debridAddons = debridAddons,
                season = season,
                episode = episode,
                runtimeMinutes = runtimeMinutes,
                cap = cap,
                context = matchContext
            )
        }
        trace(demoted, remaining, season, episode, cap, matchContext)
                    notePick(demoted, remaining, why, addonOf, debridAddons, preferredLanguage, matchContext)
        return demoted
    }

    /**
     * SourcePicker Batch E4: whether a remembered pick still describes this
     * episode and an honest release. Pure so the rule can be pinned without a
     * resolver.
     */
    internal fun rememberedPickValid(
        stream: Stream,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String = context.preferredLanguage,
        candidates: List<Stream> = emptyList()
    ): Boolean {
        if (StreamRanker.isKnownBadStream(stream, preferredLanguage)) return false
        if (EpisodeMatch.titleVerdict(stream, context) == EpisodeMatch.Verdict.DIFFERENT) return false
        if (season != null && episode != null) {
            if (EpisodeMatch.isOtherEpisode(stream, season, episode, context)) return false
            if (EpisodeMatch.isSeasonPack(stream, runtimeMinutes ?: context.runtimeMinutes)) return false
            val rememberedTier = EpisodeMatch.identityTier(stream, season, episode, context)
            if (rememberedTier <= 0) return false
            val bestTier = candidates.maxOfOrNull {
                EpisodeMatch.identityTier(it, season, episode, context)
            } ?: rememberedTier
            if (bestTier > rememberedTier) return false
        }
        return true
    }

    /**
     * Final within-tier demotion for every autoplay walk (spec 2026-12-16, F3):
     * a row on a host family that refused recently yields to the first non-failed
     * row of the SAME language+debrid tier. It never crosses a tier and never
     * returns null when [picked] was non-null.
     */
    private fun demoteRecentlyFailed(
        picked: Stream,
        rows: List<Stream>,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        season: Int? = null,
        episode: Int? = null,
        runtimeMinutes: Int? = null,
        cap: Int = AutoPlayQuality.CAP_AUTO,
        context: EpisodeMatch.Context = EpisodeMatch.Context(),
        preferredLanguage: String = context.preferredLanguage
    ): Stream {
        if (!com.kennyb1201.kbstream.data.player.HostFailureMemory.recentlyFailedUrl(picked.url)) {
            return picked
        }
        val tier = StreamRanker.withinTierKey(picked, addonOf, debridAddons, preferredLanguage)
        val pickedTier = if (season != null && episode != null) {
            EpisodeMatch.identityTier(picked, season, episode, context)
        } else {
            2
        }
        return rows.firstOrNull { row ->
            !com.kennyb1201.kbstream.data.player.HostFailureMemory.recentlyFailedUrl(row.url) &&
                StreamRanker.withinTierKey(row, addonOf, debridAddons, preferredLanguage) == tier &&
                !StreamRanker.isKnownBadStream(row, preferredLanguage) &&
                EpisodeMatch.isAutoplayCandidate(row) &&
                EpisodeMatch.titleVerdict(row, context) != EpisodeMatch.Verdict.DIFFERENT &&
                AutoPlayQuality.atOrUnderCap(row, cap) &&
                (season == null || episode == null || (
                    EpisodeMatch.identityTier(row, season, episode, context) >=
                        pickedTier.coerceAtLeast(1) &&
                        !EpisodeMatch.isOtherEpisode(row, season, episode, context) &&
                        !EpisodeMatch.isSeasonPack(row, runtimeMinutes)
                    ))
        } ?: picked
    }

    /** The reason words [notePick] prints, one per mechanism. */
    const val WHY_REMEMBERED = "remembered"
    const val WHY_BINGE = "binge"
    const val WHY_CEILING = "ceiling"
    const val WHY_BITRATE = "bitrate"
    const val WHY_RANK = "rank"

    /**
     * The line that names the TRUE pick beside the collection's head (spec
     * 2026-12-11, F2).
     *
     * Written from the list the walk is handed and the surface's own add-on
     * lookup, so `addon=` and `class=` describe the row that starts - not a
     * second opinion built from the answer-order hand.
     */
    private fun notePick(
        picked: Stream?,
        rows: List<Stream>,
        why: String,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        preferredLanguage: String = "",
        context: EpisodeMatch.Context? = null
    ) {
        val index = if (picked == null) -1 else rows.indexOfFirst { it === picked }
        val addon = picked?.let(addonOf)
        // 6918 F5/R6: the word names the add-on's family, so a hash row that
        // only plays through TorBox is not reported as `http`.
        val addonWord = DebridAddons.familyWord(addon)
        val classWord = picked?.let { row ->
            AutoPlayQuality.fastClass(
                stream = row,
                addonOf = addonOf,
                debridAddons = debridAddons,
                cachedHashes = com.kennyb1201.kbstream.data.debrid.TorBoxClient
                    .knownCached(listOf(row.infoHash))
            )
        } ?: AutoPlayQuality.CLASS_NONE
        val titleContext = context?.let { ctx ->
            EpisodeMatch.matchableShowTitle(ctx.showTitle)?.let { ctx.copy(showTitle = it) }
        }
        val titleVerdict = when {
            picked == null || titleContext == null -> "none"
            else -> EpisodeMatch.titleVerdict(picked, titleContext).name
        }
        val titleDemoted = titleContext?.let { ctx ->
            rows.count { EpisodeMatch.titleVerdict(it, ctx) == EpisodeMatch.Verdict.DIFFERENT }
        } ?: 0
        com.kennyb1201.kbstream.data.reporting.AutoplayPickTrace.note(
            "autoplay.pick pick=${describe(picked, preferredLanguage)} addon=$addonWord class=$classWord " +
                // 6918, F6: the tier the pick carries and the signal that set it.
                "lang=${picked?.let { AutoPlayQuality.languageWord(it, preferredLanguage) } ?: "none"} " +
                "evidence=${picked?.let { StreamRanker.languageEvidence(it, preferredLanguage) } ?: "none"} " +
                "titleVerdict=$titleVerdict titleDemoted=$titleDemoted " +
                "why=$why index=${if (index < 0) "none" else "${index + 1}"}/${rows.size}"
        )
    }

    /** `1080p/english/url`, the same shape `autoplay.start` prints. */
    private fun describe(stream: Stream?, preferredLanguage: String = ""): String {
        if (stream == null) return "none"
        val resolution = when (StreamRanker.resolutionRank(stream)) {
            5 -> "2160p"
            4 -> "1440p"
            3 -> "1080p"
            2 -> "720p"
            1 -> "480p"
            else -> "unlabeled"
        }
        // One word per tier, from the same rule the pick uses (6918, F2/F6):
        // a foreign-declaring row must not print "silent".
        val language = AutoPlayQuality.languageWord(stream, preferredLanguage)
        return "$resolution/$language/${if (stream.url.isNullOrBlank()) "hash" else "url"}"
    }

    /**
     * One line per decision (spec 2026-12-08): which row, where in the list, and
     * why every row above it was passed.
     *
     * "It played the 8th down" was unanswerable from the session log; with this
     * line the next report names the reasons (sunk / above-ceiling /
     * wrong-episode) and the reviewer does not have to reproduce the evening.
     */
    private fun trace(
        picked: Stream?,
        rows: List<Stream>,
        season: Int?,
        episode: Int?,
        cap: Int,
        context: EpisodeMatch.Context
    ) {
        android.util.Log.i(
            "AUTOPLAY",
            AutoplayTrace.line(picked, rows, season, episode, cap, context = context)
        )
    }
}
