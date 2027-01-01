package com.kennyb1201.kbstream.ui.player

/**
 * The decisions behind automatic intro/credits skipping, kept pure so the
 * behavior is unit-testable without a player or a network. The activity only
 * supplies the two prefs and acts on what comes back.
 *
 * Nothing here ever fires for [IntroDbMarkerType.PostCredits] or
 * [IntroDbMarkerType.Preview]: those mark content the viewer is waiting for
 * (the scene after the credits, the next-episode preview), not filler to jump.
 */
internal object AutoSkipRules {

    /**
     * Same ceiling the skip button uses before it offers anything: a "segment"
     * longer than this is a bad crowd-sourced row, not an intro.
     */
    const val MAX_SEGMENT_MS = 10 * 60 * 1000L

    /**
     * F2: credits rolls are longer than intros. The credits-kind cap is raised
     * to 30 minutes so a normal film roll auto-skips when enabled; every other
     * kind keeps [MAX_SEGMENT_MS].
     */
    const val MAX_CREDITS_SEGMENT_MS = 30 * 60 * 1000L

    /**
     * A reported confidence below this is a guess. The segment is still offered
     * as a button — it is only never skipped without a press.
     */
    const val MIN_CONFIDENCE = 0.5

    data class Settings(
        val skipIntros: Boolean,
        val skipCredits: Boolean,
        val skipRecaps: Boolean = skipIntros,
        val skipOutros: Boolean = skipCredits
    )

    /**
     * Whether this kind of segment may be skipped with no press at all.
     *
     * Source is part of the answer since the skip-source chain (2026-11-13):
     * [IntroDbSource.AniSkip] and [IntroDbSource.AnimeSkip] rows never auto-skip,
     * whatever the toggles say. Neither states a confidence value - so
     * [MIN_CONFIDENCE] cannot protect them - and both identify the show through an
     * id resolved from a title match, so a wrong show must not be able to yank the
     * viewer out of the episode. The rule is hard on purpose: no toggle, no
     * settings row, and the button still offers the segment exactly as it does for
     * a below-threshold row.
     */
    fun autoSkipsType(type: IntroDbMarkerType, settings: Settings): Boolean = when (type) {
        IntroDbMarkerType.Intro -> settings.skipIntros
        IntroDbMarkerType.Recap -> settings.skipRecaps
        IntroDbMarkerType.Credits -> settings.skipCredits
        IntroDbMarkerType.Outro -> settings.skipOutros
        IntroDbMarkerType.PostCredits, IntroDbMarkerType.Preview -> false
    }

    /**
     * The end of [stamp] as a position in the file being played.
     *
     * A row can carry a start with no end: v4 serves the credits that way
     * whenever the submitter marked where they begin and nobody marked where
     * they stop (see [IntroDbStamp.endMs]). The only end such a segment can
     * have is the end of the file, so that is what the duration supplies.
     *
     * Null means "no position can be named yet": the segment is open-ended and
     * the file's duration is not known (a player that is still opening the
     * stream reports 0 or `C.TIME_UNSET`). Callers treat that as nothing to
     * offer rather than inventing an end - the same segment is offered a tick
     * later, once the duration arrives.
     */
    fun segmentEndMs(stamp: IntroDbStamp, durationMs: Long): Long? =
        stamp.endMs ?: durationMs.takeIf { it > 0L }

    /**
     * Whether the playhead is inside [stamp]. An open-ended stamp runs to the
     * end of the file, so "inside" never stops being true once it is reached.
     */
    fun isInside(stamp: IntroDbStamp, positionMs: Long): Boolean =
        positionMs >= stamp.startMs && (stamp.endMs?.let { positionMs < it } ?: true)

    /**
     * True when [stamp] should be skipped automatically right now.
     *
     * A null confidence is a guess and stays button-only; an unknown duration
     * can never auto-skip either.
     */
    fun shouldAutoSkip(
        stamp: IntroDbStamp,
        settings: Settings,
        durationMs: Long
    ): Boolean {
        // Button-only sources (see [IntroDbSource.buttonOnly]): the viewer
        // presses them. AniSkip/Anime Skip resolve a show through a title
        // match, and a chapter title is a guess about wording - neither states
        // a confidence the threshold below could act on.
        if (stamp.source.buttonOnly) return false
        if (!autoSkipsType(stamp.type, settings)) return false
        if (durationMs <= 0L) return false
        val confidence = stamp.confidence ?: return false
        if (confidence < MIN_CONFIDENCE) return false
        return isSkippableSegment(stamp, durationMs)
    }

    /**
     * Button offerability: any real window, including a long intro row over
     * the ten-minute auto-skip cap (which is offered button-only).
     */
    fun isOfferableSegment(stamp: IntroDbStamp, durationMs: Long): Boolean {
        val end = segmentEndMs(stamp, durationMs) ?: return false
        if (end <= stamp.startMs) return false
        if (durationMs > 0L && stamp.startMs >= durationMs) return false
        return true
    }

    /**
     * Sane length and direction — the guard the skip button also applies.
     *
     * [durationMs] is what an open-ended segment is measured against, so a
     * credits row with no end that would cover hours of the file is still
     * refused, and one whose runtime is not known yet is not offered at all.
     */
    fun isSkippableSegment(stamp: IntroDbStamp, durationMs: Long): Boolean {
        val end = segmentEndMs(stamp, durationMs) ?: return false
        val cap = if (stamp.type == IntroDbMarkerType.Credits) {
            MAX_CREDITS_SEGMENT_MS
        } else {
            MAX_SEGMENT_MS
        }
        return end > stamp.startMs && end - stamp.startMs <= cap
    }

    /**
     * Where a skip of [stamp] should land. When the title has a post-credits
     * scene inside the credits, the skip stops *at* the scene instead of at the
     * end of the file, so skipping credits never eats the scene.
     *
     * An open-ended segment is clamped to the known runtime. With neither an
     * end nor a runtime there is nowhere to go, so the answer is the playhead's
     * own position - a no-op seek - which callers never reach, because they
     * only ever offer a segment [isSkippableSegment] accepted.
     */
    fun targetMs(stamp: IntroDbStamp, all: List<IntroDbStamp>, durationMs: Long): Long {
        val resolved = segmentEndMs(stamp, durationMs) ?: return stamp.startMs
        // Pressing inside the post-credits stamp itself moves to the file end,
        // never to its own start (a no-op) or backwards.
        if (stamp.type == IntroDbMarkerType.PostCredits) {
            return if (durationMs > resolved) durationMs else resolved
        }
        // A stated end past the runtime is a bad row or an unclamped one: never
        // seek beyond the file.
        val end = if (durationMs > 0L) resolved.coerceAtMost(durationMs) else resolved

        val scene = all
            .filter { it.type == IntroDbMarkerType.PostCredits && it != stamp }
            .filter { it.startMs > stamp.startMs && it.startMs < end }
            .minOfOrNull { it.startMs }
        val base = scene?.coerceAtMost(end) ?: end
        // A recap pressed while it overlaps an intro jumps past the intro too,
        // so one press never lands mid-intro.
        if (stamp.type == IntroDbMarkerType.Recap) {
            val intro = all
                .filter { it.type == IntroDbMarkerType.Intro && it.startMs < base }
                .mapNotNull { candidate ->
                    val introEnd = segmentEndMs(candidate, durationMs) ?: return@mapNotNull null
                    val clamped = if (durationMs > 0L) introEnd.coerceAtMost(durationMs) else introEnd
                    if (clamped > base) clamped else null
                }
                .maxOrNull()
            if (intro != null) return intro
        }
        return base
    }

    /**
     * The segment that owns [positionMs]: earliest start wins label and target,
     * ties resolve by kind priority, and PostCredits never wins over a Credits
     * containing it. Unofferable rows (unknown duration, bad bounds) are skipped.
     */
    fun activeSegment(
        stamps: List<IntroDbStamp>,
        positionMs: Long,
        durationMs: Long
    ): IntroDbStamp? {
        // Single pass, no per-tick lists: D7's tick path allocates nothing
        // here, whatever the number of stamps or chapters.
        var best: IntroDbStamp? = null
        var bestNonPost: IntroDbStamp? = null
        for (stamp in stamps) {
            if (!isInside(stamp, positionMs) || !isOfferableSegment(stamp, durationMs)) continue
            if (betterStamp(stamp, best)) best = stamp
            if (stamp.type != IntroDbMarkerType.PostCredits &&
                betterStamp(stamp, bestNonPost)
            ) {
                bestNonPost = stamp
            }
        }
        return bestNonPost ?: best
    }

    private fun betterStamp(candidate: IntroDbStamp, current: IntroDbStamp?): Boolean {
        if (current == null) return true
        if (candidate.startMs != current.startMs) return candidate.startMs < current.startMs
        return kindPriority(candidate.type) < kindPriority(current.type)
    }

    private fun kindPriority(type: IntroDbMarkerType): Int = when (type) {
        IntroDbMarkerType.Recap -> 0
        IntroDbMarkerType.Intro -> 1
        IntroDbMarkerType.Credits -> 2
        IntroDbMarkerType.Outro -> 3
        IntroDbMarkerType.Preview -> 4
        IntroDbMarkerType.PostCredits -> 5
    }

    /**
     * Whether [stamp] may time the end-of-episode panel.
     *
     * The panel only needs a start - the first frame of the credits - so a
     * Credits / Outro row is eligible whatever its length: a 12-minute roll is a
     * normal movie, not a bad crowd-sourced row, and an open-ended row (no end
     * stated) is measured against the file duration by [segmentEndMs], which is
     * what the 10-minute cap in [isSkippableSegment] was refusing. The end is
     * never consulted, stated or resolved: a row whose stated end sits before its
     * start is garbage for skipping, but its start may still be right.
     *
     * This is deliberately NOT [isSkippableSegment]: skipping needs a sane
     * *length*, the panel needs a sane *start*. The two must never be re-merged -
     * a change here must not move the skip button, and a change to the skip guard
     * must not move the panel.
     *
     * No source or confidence check, on purpose: the panel filter never made one
     * (only [shouldAutoSkip] does), a low-confidence credits start still beats a
     * percentage that lands mid-roll, and [IntroDbMarkerType.PostCredits] marks
     * the scene *after* the credits - a type check, not a source check. A marker
     * sitting at 0 is refused: the engines' own `triggerAt <= 0` guard would
     * otherwise read it as "the panel is due" the moment playback starts.
     */
    fun isPanelCreditsMarker(stamp: IntroDbStamp, durationMs: Long): Boolean {
        if (stamp.type != IntroDbMarkerType.Credits &&
            stamp.type != IntroDbMarkerType.Outro
        ) return false
        // Chapter titles are guesses: button-only everywhere, never panel timing.
        if (stamp.source == IntroDbSource.ChapterTitles) return false
        if (stamp.startMs <= 0L) return false
        if (durationMs > 0L && stamp.startMs >= durationMs) return false
        return true
    }

    /**
     * How far ahead of the resume point a segment may begin and still be skipped
     * up front by [handoffSkipTarget]. A recap opens the episode at 0:00 and an
     * intro is a few seconds in, so this covers both without reaching across a
     * cold open that is part of the episode itself.
     */
    const val HANDOFF_AHEAD_WINDOW_MS = 30_000L

    /**
     * The segment an external hand-off should start past, or null.
     *
     * ExoPlayer and MPV raise a SKIP button the moment the playhead reaches a
     * segment. The External engine cannot: another app owns the screen, so
     * there is nowhere to draw one and no way to seek once we have let go. The
     * hand-off is therefore the last moment a segment can be skipped at all,
     * and a segment the session is about to run into — or is already inside,
     * which is what resuming into a recap looks like — is skipped up front.
     * That is what turning auto-skip on asked for; with both prefs off this is
     * never consulted.
     *
     * [positionMs] is the resume point, and the earliest qualifying segment
     * wins so a recap never shadows the intro that follows it.
     */
    fun handoffSkipTarget(
        stamps: List<IntroDbStamp>,
        positionMs: Long,
        settings: Settings,
        durationMs: Long
    ): IntroDbStamp? = stamps
        .filter { shouldAutoSkip(it, settings, durationMs) }
        // Not yet reached, or already inside it - never one the resume point is
        // past, which seeking back into would be fighting the viewer.
        .filter { it.startMs > positionMs || isInside(it, positionMs) }
        .filter { it.startMs <= positionMs + HANDOFF_AHEAD_WINDOW_MS }
        .minByOrNull { it.startMs }

    /**
     * Identity of one segment, so it is auto-skipped at most once per session —
     * seeking back into an intro deliberately must not be fought.
     */
    fun key(stamp: IntroDbStamp): String =
        "${stamp.type.name}:${stamp.startMs}:${stamp.endMs ?: "eof"}"
}
