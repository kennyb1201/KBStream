package com.kennyb1201.kbstream.ui.screensaver

import com.kennyb1201.kbstream.data.addon.MetaPreview

/**
 * How many slides one show draws (spec 2026-11-30, screensaver rotation F2).
 *
 * The same thirty the idle wait can warm per pass, and the same five minutes of
 * unique show the dwell was sized for. The number matters more than it looks:
 * a show that drew EVERY warmed title would consume the whole rotation in one
 * arming, so the next show would have nothing unshown to draw and would have to
 * repeat the same set - which is the bug this rule exists to kill. A bounded
 * draw leaves the rest of the warmed set for the next show.
 */
// Deliberately the same number as SCREENSAVER_PRERESOLVE_LIMIT (ScreensaverRules),
// and spelled here rather than imported so this rule stays a pure file its test
// can compile on its own: the two are one budget read from both ends - what the
// wait may warm, and what one show may draw. The wiring contract pins them equal.
internal const val SCREENSAVER_SHOW_LIMIT = 30

/**
 * One show's draw: the slides for this arming, plus the new shown-set to persist.
 */
internal data class ScreensaverRotation(
    val slides: List<MetaPreview>,
    val shown: List<String>,
    /** How many of [slides] are oldest-shown titles topped up behind the unseen ones. */
    val toppedUp: Int = 0
)

/** The identity a shown-set records - one entry per TITLE, like the pool's. */
internal fun screensaverRotationKey(item: MetaPreview): String =
    "${item.id}:${item.type}"

/**
 * Which titles this show may draw, given everything shown since the last full
 * cycle (spec 2026-11-30, screensaver rotation F2).
 *
 * The defect: both shuffles already existed, but the SET being shuffled never
 * changed. Every show drew every warmed title, and the warm pass (F1) could not
 * grow that set past its first thirty, so the same ~30 titles came back in a new
 * order every time. Rotation is what makes the second show a different show:
 * a drawn title is recorded as shown, and the next arming draws only the warmed
 * titles that are not in the set.
 *
 * The rules, in order:
 *
 *  - [arming] is the warmed candidates this surface can actually draw, already
 *    sampled by the caller (so [slides] is a random slice, and this function
 *    stays deterministic for its tests). Duplicates collapse by
 *    [screensaverRotationKey].
 *  - Anything shown is skipped. If what is left is empty, the cycle is complete:
 *    the shown-set clears and the whole warmed set is drawable again, so a title
 *    repeats only after every warmed title has been shown once.
 *  - At most [limit] slides are drawn. The remainder stays unshown for the next
 *    show, which is what keeps two consecutive shows disjoint.
 *  - The returned [ScreensaverRotation.shown] is oldest-first, and is pruned to
 *    the titles still in the pool: a title that left the rails should not keep a
 *    slot in the rotation for an evening it can never be drawn again.
 *
 * A pool smaller than [limit] simply yields the whole pool per show; rotation
 * cannot invent titles, which is why F1 (grow the warmed set) and F5 (broaden
 * Detail's pool) are part of the same fix.
 */
internal fun screensaverRotation(
    arming: List<MetaPreview>,
    shown: Collection<String>,
    limit: Int = SCREENSAVER_SHOW_LIMIT
): ScreensaverRotation {

    if (arming.isEmpty() || limit <= 0) {
        return ScreensaverRotation(slides = emptyList(), shown = shown.toList(), toppedUp = 0)
    }

    // One slide per title, the same identity the pool dedupes on.
    val warmed = arming.distinctBy(::screensaverRotationKey)
    val warmedKeys = warmed.mapTo(HashSet()) { screensaverRotationKey(it) }
    // Only titles this pool could still draw matter: a key for a title that has
    // left the rails is dropped here rather than lingering in the store.
    val previous = shown.filter { it in warmedKeys }
    val previousKeys = previous.toSet()

    var base = previous
    var unseen = warmed.filterNot { screensaverRotationKey(it) in previousKeys }

    if (unseen.isEmpty()) {
        // The cycle is complete: a new cycle starts from the whole warmed set.
        base = emptyList()
        unseen = warmed
    }

    // C1: draw unseen first, then top up the rest of the show from the oldest
    // shown titles so a 35-warmed / 30-shown pool still shows 30 slides with
    // the 5 unseen ones leading. The remainder-only show (the exact "sometimes
    // shows few items" report) is impossible while warmed > drawn.
    val byKey = warmed.associateBy(::screensaverRotationKey)
    val fresh = unseen.take(limit)
    val freshKeys = fresh.mapTo(HashSet()) { screensaverRotationKey(it) }
    val remainingSlots = (limit - fresh.size).coerceAtLeast(0)
    val toppedUp = if (remainingSlots > 0) {
        base.asSequence()
            .filterNot { it in freshKeys }
            .mapNotNull { byKey[it] }
            .take(remainingSlots)
            .toList()
    } else {
        emptyList()
    }
    val slides = fresh + toppedUp
    val shownNow = LinkedHashSet(base)
    slides.forEach { shownNow += screensaverRotationKey(it) }

    return ScreensaverRotation(
        slides = slides,
        shown = shownNow.toList(),
        toppedUp = toppedUp.size
    )
}
