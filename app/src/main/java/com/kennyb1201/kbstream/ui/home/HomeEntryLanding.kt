package com.kennyb1201.kbstream.ui.home

/**
 * Where a fresh Home entry puts focus (spec 2026-12-08).
 *
 * Field report: "on first start the focus isnt starting on cw or too rail its
 * starting like 5 rails down". Two things can strand focus that far down. The
 * Continue Watching landing is a GATED steal: it only moves focus while none of
 * the entry's own evidence says the viewer has chosen - so when the framework's
 * default placement wins the race first, or the rail composes empty, nothing
 * brings focus back to the head of the screen. And the landing only ever knew
 * about the CW row: a fresh profile with no history had no rule at all, and the
 * framework's default stops wherever the last focused node or the first
 * composed card happens to be.
 *
 * So the landing is stated once, as a decision, for the head of the list as a
 * whole: the first Continue Watching card when that row has cards, otherwise the
 * first card of the topmost rail. Never a chip (a genre chip is a menu, not a
 * place), and never whatever rail the framework happened to land on.
 *
 * The rules are pure so the six cases the field report is about can be pinned
 * without a television: a return from Detail owns its own focus, the viewer's
 * first press ends the landing, a hero above the rails owns the entry, and a
 * row with nothing to land on is not a target.
 */
internal enum class EntryLandingStop {
    /** Nothing to do: not a fresh entry, already landed, or no target row. */
    NONE,

    /** The viewer pressed a D-pad key first: their choice stands, for good. */
    CANCELLED,

    /** The hero above the rails claims the entry (see SpotlightHeroSection). */
    HERO,

    /** The head of Continue Watching. */
    CONTINUE_WATCHING,

    /** The first card of the topmost rail that is not a chip row. */
    TOP_RAIL
}

/** [stop], plus the entry the landing targets when there is one. */
internal data class EntryLandingPlan(
    val stop: EntryLandingStop,
    val railKey: String? = null
)

/**
 * The entry landing's decision.
 *
 * Order matters, and each early answer is a field case:
 *
 *  1. [restoreTarget] - a return from Detail restores the card the viewer left
 *     on; moving to the head instead is the 2026-11-05 report.
 *  2. [viewerInput] - the first D-pad press is intent, and the landing never
 *     takes focus back (the 2026-11-29 billboard/CW jumping).
 *  3. [freshEntry]/[alreadyLanded] - one landing per entry, not per rebuild.
 *  4. [heroPresent] - Spotlight's hero is the list's own first item; landing on
 *     a rail scrolls the hero off the top, so the hero owns the entry there.
 *  5. [continueWatchingKey] - a card the viewer was watching is the best place
 *     to start, whatever row it sits on.
 *  6. [topRailKey] - otherwise the first card of the topmost rail.
 */
internal fun entryLandingPlan(
    freshEntry: Boolean,
    alreadyLanded: Boolean,
    viewerInput: Boolean,
    heroPresent: Boolean,
    restoreTarget: Boolean,
    continueWatchingKey: String?,
    topRailKey: String?
): EntryLandingPlan {
    if (restoreTarget) return EntryLandingPlan(EntryLandingStop.NONE)
    if (viewerInput) return EntryLandingPlan(EntryLandingStop.CANCELLED)
    if (!freshEntry || alreadyLanded) return EntryLandingPlan(EntryLandingStop.NONE)
    if (heroPresent) return EntryLandingPlan(EntryLandingStop.HERO)
    if (continueWatchingKey != null) {
        return EntryLandingPlan(EntryLandingStop.CONTINUE_WATCHING, continueWatchingKey)
    }
    if (topRailKey != null) {
        return EntryLandingPlan(EntryLandingStop.TOP_RAIL, topRailKey)
    }
    return EntryLandingPlan(EntryLandingStop.NONE)
}

/**
 * The one line per fresh entry (spec 2026-12-08): what was targeted, where focus
 * actually rested, and whether the viewer's own press ended it.
 *
 * The field question - "why is focus five rails down?" - is answerable from this
 * alone: `target=none` with `landed=false` says nothing was offered, `target=
 * cw-head landed=false` says the ask never took, and `cancelled=true` says the
 * viewer was quicker than the landing.
 */
internal fun entryLandingLine(
    plan: EntryLandingPlan,
    settledIndex: Int?,
    landed: Boolean,
    cancelled: Boolean
): String {
    val target = when (plan.stop) {
        EntryLandingStop.NONE -> "none"
        EntryLandingStop.CANCELLED -> "cancelled"
        EntryLandingStop.HERO -> "hero"
        EntryLandingStop.CONTINUE_WATCHING -> "cw-head"
        EntryLandingStop.TOP_RAIL -> "top-rail"
    }
    return "Fresh-entry landing: target=$target" +
        (plan.railKey?.let { " row=$it" } ?: "") +
        " landed=$landed" +
        " cancelled=$cancelled" +
        " settled=" + (settledIndex?.toString() ?: "none")
}
