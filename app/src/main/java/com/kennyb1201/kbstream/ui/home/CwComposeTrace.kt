package com.kennyb1201.kbstream.ui.home

/**
 * Where the Continue Watching rail sits when a load publishes, composes and
 * paints (spec 2026-12-11, F1), and what each tracker feed added when it landed
 * (F3).
 *
 * Build 6898's paste reads `home.cwPublish=3784ms`, `home.cwComposed=44041ms`,
 * `home.cwFirstPaint=44042ms` - forty seconds between publishing 48 cards and
 * the rail composing them. The paste cannot say WHICH forty seconds those were:
 * whether the rail sat below the composed window until the viewer scrolled,
 * whether Home was not in front, or whether the composition itself was late.
 * `noteContinueWatchingComposed` recorded the clock and nothing else, and the
 * rail's position in the merged order, the list's first visible item and the
 * screen's own state were all invisible to the report.
 *
 * So each of the three events carries the same facts, built here as one line:
 * the rail's entry index and the column's length, the list's first visible item,
 * whether this rail was in the composed window at all, whether Home was in front,
 * and how long after Home's entry the event landed. `belowFold=true` is the
 * honest answer "the viewer's own arrangement put this rail below the viewport",
 * which is a different thing from "the rail was starved".
 *
 * Pure: a clock and a set of facts in, a line out, so the shape is a unit test
 * rather than a promise.
 */
data class CwComposeFacts(
    /** This rail's item index in the merged order, 0-based; negative = unknown. */
    val entry: Int = -1,
    /** How many entries the merged order has; 0 = unknown. */
    val total: Int = 0,
    /** The rails column's first visible item index; negative = unknown. */
    val firstVisible: Int = -1,
    /** That item's own scroll offset, in px; negative = unknown. */
    val firstVisibleOffset: Int = -1,
    /** Whether this rail's item is in the column's composed window. */
    val visible: Boolean = false,
    /** Whether Home is in front right now. */
    val foreground: Boolean = true,
    /** ms since Home's entry into composition; negative = unknown. */
    val sinceHomeEntryMs: Long = -1L
) {
    /** `2/31` for the second of thirty-one entries, `-/-` when unknown. */
    val entryText: String
        get() = if (entry < 0 || total <= 0) "-/-" else "${entry + 1}/$total"

    /**
     * Below the composed window, by the viewer's own arrangement.
     *
     * A rail that is not in the window is not a failure; F2 forbids forcing it
     * to compose off-screen, and the diagnostic's job is to say so.
     */
    val belowFold: Boolean get() = !visible
}

/** `publishToCompose` / `firstPaint` budgets for a rail in the first window (TCL). */
internal const val CW_PUBLISH_TO_COMPOSE_BUDGET_MS = 500L
internal const val CW_FIRST_PAINT_BUDGET_MS = 3_000L
internal const val CW_COMPOSE_TO_PAINT_BUDGET_MS = 50L

/** How long feed arrivals are gathered before one publish (spec 2026-12-11, F3). */
internal const val CW_FEED_COALESCE_MS = 120L

/**
 * One `cwCompose:` line's text, without the `build=`/`t=` prefix
 * [com.kennyb1201.kbstream.data.reporting.CwLoadTrace] adds.
 *
 * [event] is `publish`, `compose`, `paint` or `repaint`. The two spans are
 * printed only when they are known: `publishToCompose` on the compose event,
 * `composeToPaint` on the paint, so a paste reads the distance without a
 * subtraction.
 */
internal fun cwComposeLine(
    event: String,
    facts: CwComposeFacts,
    cards: Int = -1,
    publishToComposeMs: Long = -1L,
    composeToPaintMs: Long = -1L
): String {
    val text = StringBuilder("cwCompose: event=")
    text.append(event)
    text.append(" entry=").append(facts.entryText)
    text.append(" firstVisible=").append(facts.firstVisible)
    text.append(" offset=").append(facts.firstVisibleOffset)
    text.append(" visible=").append(facts.visible)
    text.append(" belowFold=").append(facts.belowFold)
    text.append(" home=").append(if (facts.foreground) "foreground" else "background")
    text.append(" sinceHomeEntry=").append(offset(facts.sinceHomeEntryMs))
    if (cards >= 0) text.append(" cards=").append(cards)
    if (publishToComposeMs >= 0L) {
        text.append(" publishToCompose=").append(offset(publishToComposeMs))
    }
    if (composeToPaintMs >= 0L) {
        text.append(" composeToPaint=").append(offset(composeToPaintMs))
    }
    return text.toString()
}

/**
 * One `cwFeed:` line: what a tracker leg added, when it landed, and how big the
 * publish it caused was.
 *
 * Build 6898 published 108 cards at +72 s and 134 at +82 s with no line naming
 * who caused either, so "is 134 the account's real content or two feeds'
 * duplicates" could not be answered from the paste. Every arrival now says its
 * feed, when the leg launched, when it arrived, what it carried and what the
 * publish changed.
 */
internal fun cwFeedLine(
    feed: String,
    launchedAtMs: Long,
    arrivedAtMs: Long,
    cards: Int,
    publishCards: Int,
    change: String
): String {
    val text = StringBuilder("cwFeed: feed=")
    text.append(feed)
    text.append(" launched=").append(offset(launchedAtMs))
    text.append(" arrived=").append(offset(arrivedAtMs))
    text.append(" cards=").append(cards)
    text.append(" publish=").append(publishCards)
    if (change.isNotBlank()) text.append(" changed=").append(change)
    return text.toString()
}

/**
 * One `cwFeed:` line for a feed that did NOT answer (2026-12-13, F7).
 *
 * A feed that failed used to write nothing at all, and the reason it could not
 * be found in the paste is the 19:55 TCL diagnostics: KITSU, MAL, MDBLIST and
 * BINGECAT each have a `cwFeed:` line, and SIMKL and TRAKT have none - so "both
 * trackers were quietly failing" and "both were still waiting when the paste was
 * exported" read the same, and the rail's contents were the only evidence left.
 *
 * The slot's cards are KEPT, never cleared (no answer is not an empty answer),
 * and `cards=kept` says so in the line rather than leaving it to be inferred.
 * `reason=` is the failure's own class, and `msg=` the message that came with
 * it, on one line.
 */
internal fun cwFeedFailedLine(
    feed: String,
    launchedAtMs: Long,
    failedAtMs: Long,
    error: Throwable?
): String {
    val text = StringBuilder("cwFeed: feed=")
    text.append(feed)
    text.append(" launched=").append(offset(launchedAtMs))
    text.append(" failed=").append(offset(failedAtMs))
    text.append(" cards=kept reason=").append(error?.javaClass?.simpleName ?: "no-answer")
    val message = error?.message.orEmpty().replace(Regex("\\s+"), " ").trim()
    if (message.isNotEmpty()) text.append(" msg=").append(message.take(80))
    return text.toString()
}

/**
 * The season/walk burn of one build, against the spec's own budget (F4).
 *
 * Carried over from the 6880 spec, whose season budget has not taken effect yet:
 * build 6898 still shows `home.cw:net590` and `buildMs ~5.6s`. The number and the
 * verdict are printed together so "over budget" is a fact in the paste rather
 * than an inference from a raw count.
 */
internal fun cwSeasonLine(net: Int, cards: Int, buildMs: Long, budget: Int = CW_SEASON_NET_BUDGET) =
    "cwSeason: net=$net budget=$budget over=${net > budget} cards=$cards buildMs=$buildMs"

/** The 6880 spec's per-build ceiling on the CW season/walk network calls. */
internal const val CW_SEASON_NET_BUDGET = 150

/** `+1234ms` for a build offset, `-` when the caller did not know it. */
private fun offset(ms: Long): String = if (ms < 0L) "-" else "+${ms}ms"

/**
 * The position part of any other kind of line - the publish line's addition
 * (spec 2026-12-11, F1) - so every line that can be read against a rail names
 * the same facts in the same words.
 */
internal fun cwPositionSuffix(facts: CwComposeFacts): String =
    " entry=${facts.entryText} firstVisible=${facts.firstVisible}" +
        " offset=${facts.firstVisibleOffset}" +
        " visible=${facts.visible} belowFold=${facts.belowFold}" +
        " home=${if (facts.foreground) "foreground" else "background"}" +
        " sinceHomeEntry=" + offset(facts.sinceHomeEntryMs)
