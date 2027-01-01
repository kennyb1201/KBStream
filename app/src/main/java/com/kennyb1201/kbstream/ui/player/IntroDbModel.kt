package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.R

/**
 * Where a [IntroDbStamp] came from.
 *
 * The chain asks several services for the same segment kinds (see
 * [fetchIntroDbStamps]), so which one answered is part of what a stamp means:
 * the sources do not share data, confidence or identity, and one of them is not
 * allowed to auto-skip at all. Before this existed a stamp was just times and a
 * kind, and "never auto-skip AniSkip" would have had nothing to test.
 *
 * Ordered as the chain queries them, which is also the precedence within a kind
 * ([mergeIntroDbStamps]).
 */
internal enum class IntroDbSource(val label: String) {
    /** IntroDB.app - the original source, IMDb ids only. */
    IntroDbApp("introdb.app"),

    /** TheIntroDB v4 - human-validated, the larger library. */
    TheIntroDb("theintrodb"),

    /** SkipDB - general movies and TV, duration-aware. */
    SkipDb("skipdb"),

    /** AniSkip - anime openings/endings/recaps, button-only (never auto-skipped). */
    AniSkip("aniskip"),

    /**
     * Anime Skip - anime timestamps as POINTS, button-only for the same reasons
     * as [AniSkip] and one more (see [AutoSkipRules.shouldAutoSkip]): the API
     * states no confidence at all, and the show is identified by an external id
     * or a title match.
     */
    AnimeSkip("anime-skip"),

    /**
     * Derived from the file's own chapter titles (spec 2026-12-08, F4). Not a
     * service: the last leg of the chain, filling only the kinds every real
     * source missed, and [buttonOnly] like the two anime legs - a title match
     * is a guess and a wrong automatic skip eats story.
     */
    ChapterTitles("chapters");

    /**
     * Whether rows from this source may only ever be offered, never applied
     * without a press.
     *
     * The two anime legs and chapter titles identify a segment indirectly (an
     * id resolved from a title match, or the wording of a chapter name) and
     * state no confidence, so [AutoSkipRules.MIN_CONFIDENCE] cannot protect
     * them. [AutoSkipRules.shouldAutoSkip] reads this before the toggles.
     */
    val buttonOnly: Boolean
        get() = this == AniSkip || this == AnimeSkip || this == ChapterTitles
}

internal enum class IntroDbMarkerType(val buttonLabelRes: Int, val nounRes: Int) {
    Intro(R.string.player_skip_intro, R.string.player_segment_intro),
    Recap(R.string.player_skip_recap, R.string.player_segment_recap),
    Outro(R.string.player_skip_outro, R.string.player_segment_outro),
    Credits(R.string.player_skip_credits, R.string.player_segment_credits),
    Preview(R.string.player_skip_preview, R.string.player_segment_preview),

    /**
     * The scene after the end credits. It is content, not filler — the button
     * skips *past* it (to the end of the file), and auto-skip never touches it.
     */
    PostCredits(R.string.player_skip_post_credits, R.string.player_segment_post_credits)
}

/** E4: the only place a segment's painted button label is resolved. */
internal fun IntroDbMarkerType.buttonLabel(context: Context): String =
    context.getString(buttonLabelRes)

/** E4: the noun used in wrong-timing and TalkBack sentences. */
internal fun IntroDbMarkerType.segmentNoun(context: Context): String =
    context.getString(nounRes)

internal data class IntroDbStamp(
    val startMs: Long,
    /**
     * Where the segment stops, or null when the source only says where it
     * starts. v4's credits and outro rows are commonly
     * `{"start_ms": 8300000, "end_ms": null}` - a submitter marked where the
     * credits begin and nobody marked where they stop - and the only end such a
     * row can have is the end of the file. Resolving that against a duration is
     * the player's job, since the player is the only part of the app that knows
     * one: see [AutoSkipRules.segmentEndMs].
     */
    val endMs: Long?,
    val type: IntroDbMarkerType,
    /**
     * Crowd-sourced confidence when the source reports one. Null means "not
     * stated": the row is button-only, never auto-skipped. A reported value
     * below [AutoSkipRules.MIN_CONFIDENCE] is also button-only.
     */
    val confidence: Double? = null,
    /**
     * Which service produced this row. Defaults to the chain's first source,
     * which is what every stamp was before the marker existed.
     */
    val source: IntroDbSource = IntroDbSource.IntroDbApp,
    /**
     * AniSkip's per-row id, when this row came from AniSkip. It is used only by
     * the explicit wrong-timing downvote (F4); every other source leaves it null.
     */
    val skipId: String? = null
)
