package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * The one line that says why auto-play took the row it took (spec 2026-12-08).
 *
 * Field report: "ya that link was like 8th down in the list so idk why it played
 * that one". Order alone cannot answer it - seven rows above the pick were passed
 * for seven different possible reasons, and nothing wrote them down. This names
 * the pick's position and the reason for every row above it, so one paste answers
 * the next report instead of a session of guessing.
 *
 * The reasons are the ones the domain layer can know: a row the ranker sank
 * (`sunk`), one over the viewer's ceiling (`above-ceiling`), one declaring another
 * episode (`wrong-episode`), a whole season (`season-pack`), a row auto-play may
 * not start at all (`not-playable`). Rows a walk abandoned later - a hash that
 * would not resolve, a probe that died - are passed in by the caller through
 * `note`, because only the walk knows them.
 */
internal object AutoplayTrace {

    /**
     * One line for a decision over [candidates].
     *
     * [picked] is the row the decision landed on, or null when it landed on
     * nothing. Rows are read by identity: the ranked list holds these objects.
     */
    fun line(
        picked: Stream?,
        candidates: List<Stream>,
        season: Int?,
        episode: Int?,
        cap: Int,
        /** A reason the caller knows and this layer cannot: "resolve failed",
         * "probe dead", "collection set". Null means "ask the rules". */
        note: (Stream) -> String? = { null },
        context: EpisodeMatch.Context = EpisodeMatch.Context()
    ): String {
        val effectiveContext = context.withStreamDeclarations(candidates, season)
        val index = if (picked == null) -1 else candidates.indexOfFirst { it === picked }
        val passed =
            if (index > 0) {
                (0 until index).map { position ->
                    val row = candidates[position]
                    "${position + 1} ${note(row) ?: reasonFor(row, season, episode, cap, effectiveContext)}"
                }
            } else {
                emptyList()
            }
        return buildString {
            append("autoplay pick ")
            if (picked == null || index < 0) {
                append("none/${candidates.size} (nothing startable)")
            } else {
                append("#${index + 1}/${candidates.size} · ")
                append(
                    StreamRanker.explain(
                        picked,
                        episode = if (season != null && episode != null) season to episode else null,
                        runtimeMinutes = effectiveContext.runtimeMinutes,
                        context = effectiveContext,
                        preferredLanguage = effectiveContext.preferredLanguage
                    )
                )
            }
            // Rows ABOVE the pick, in list order: the question the field report
            // asked, answered in the order it was asked.
            if (passed.isNotEmpty()) {
                append(" · above: ")
                append(passed.joinToString(", "))
            }
        }
    }

    /** Why auto-play could not take [row], or a pass-through note when it could. */
    private fun reasonFor(
        row: Stream,
        season: Int?,
        episode: Int?,
        cap: Int,
        context: EpisodeMatch.Context
    ): String {
        if (!EpisodeMatch.isAutoplayCandidate(row)) return "not-playable"
        if (StreamRanker.isKnownBadStream(row, context.preferredLanguage)) return "sunk"
        if (EpisodeMatch.titleVerdict(row, context) == EpisodeMatch.Verdict.DIFFERENT) {
            return "wrong-title"
        }
        if (season != null && episode != null) {
            if (EpisodeMatch.equivalence(row, season, episode, context) != null) {
                return "segment-equivalent"
            }
            if (EpisodeMatch.isOtherEpisode(row, season, episode, context)) return "wrong-episode"
            if (EpisodeMatch.isSeasonPack(row, null)) return "season-pack"
        }
        if (!AutoPlayQuality.atOrUnderCap(row, cap)) return "above-ceiling"
        return "passed"
    }
}
