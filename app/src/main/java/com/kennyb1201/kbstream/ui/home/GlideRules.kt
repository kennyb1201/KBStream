package com.kennyb1201.kbstream.ui.home

/**
 * The numbers and arithmetic of "Hold to glide" (see `rememberHoldToGlide` for the
 * behavior itself).
 *
 * Kept free of Compose types on purpose: the velocity ramp, the per-frame cap and
 * the landing choice are the three things that can be wrong without a TV in front
 * of you, so they are pinned by a plain JUnit test
 * (HoldToGlideContractTest) instead of only by a field paste.
 */

/** Which way a glide runs: along one rail row, or down the rails column. */
internal enum class GlideAxis {
    /** Left / Right inside one rail row. */
    Horizontal,

    /** Up / Down across the rails column. */
    Vertical
}

/**
 * The glide's full speed, in dp per second.
 *
 * The upstream numbers, kept: horizontal 1600; vertical 2000 rather than the
 * original 3200, because a row is taller than a card and 2000 dp/s is the rate at
 * which the rows stay legible as they pass.
 */
internal const val GlideHorizontalDpPerSec = 1600f
internal const val GlideVerticalDpPerSec = 2000f

/** How long the speed ramps up from a standstill to full, in ms. */
internal const val GlideRampMs = 130L

/** Ceiling on one frame's dt, in seconds: a paused frame is not paid back. */
internal const val GlideFrameCapSeconds = 0.048f

/**
 * How long a direction has to stay DOWN before it becomes a glide.
 *
 * Long enough that an ordinary step (a tap, and the deliberate card-by-card walk
 * a viewer still does) is over well before it, so a step never glides; short
 * enough that a hold feels like it took over immediately. The FIRST press has
 * already moved focus one step by the time this fires, which is exactly the
 * upstream split: press once, step once; keep holding, glide.
 */
internal const val GlideHoldStartMs = 320L

/**
 * The shortest gap with no key event that ends a glide whose KeyUp was lost.
 *
 * This is the FLOOR, not the window itself: a gap shorter than the remote's own
 * repeat cadence cannot be a lost release, because the next repeat is still on
 * its way. See [glideLostReleaseWindowMs].
 */
internal const val GlideLostReleaseMs = 160L

/**
 * Ceiling on the widened window, so a slow-repeat remote cannot stretch it far.
 *
 * A second with no event is far past any repeat cadence a remote has shown, and
 * the glide's own ceiling ([GlideMaxMs]) still bounds the no-repeat case.
 */
internal const val GlideLostReleaseMaxMs = 1_000L

/**
 * The window used while the remote's cadence is still unknown.
 *
 * The lost-release check can only run once a repeat has arrived (`sawRepeat`),
 * but ONE repeat does not measure a cadence: [glideLostReleaseWindowMs] needs two
 * repeats of the same press before it knows a gap. That left a hole the 0.9.665
 * paste walked into - `H[ev=37 own=20 d=1 r=1 u=1 arm=1 st=2]` with a
 * `frame: home-glide frames=8`, i.e. one press, one kill, one restart - because a
 * repeat-late gap measured against the 160 ms floor is not evidence of a release
 * at all.
 *
 * The 500 ms guess that replaced that floor was still a guess, and the 0.9.668
 * paste is the proof: `V[ev=59 own=10 d=1 r=1 u=1 arm=1 st=2 wd=1 fo=0 o=0
 * nf=0]` - one press, one repeat, one watchdog kill, one restart. The repeat
 * armed the check, its successor arrived more than 500 ms later, and the glide
 * was already dead and landed by then, so the hold still cost two landings on
 * THIS remote - the slowest real cadence here that the horizontal axis (which
 * sent no repeats at all, `H[r=0]`) never had to measure.
 *
 * So while no cadence is known, wait the full cap: a second without an event is
 * past every repeat cadence any of these remotes has shown, and the ceiling is
 * already where a fast remote's doubled gap lands. A release really lost costs
 * at most that second of scroll before the landing, and [GlideMaxMs] still
 * bounds the no-repeat case.
 */
internal const val GlideLostReleaseUnmeasuredMs = GlideLostReleaseMaxMs

/**
 * The no-event gap that means "the release was lost", for a remote whose last
 * two repeats were [observedRepeatGapMs] apart.
 *
 * The fixed 160 ms window was a bug on this hardware, and the 0.9.663 paste is
 * the proof: `glideHook on H[ev=41 own=18 d=1 r=6 u=1 arm=1 st=7]` - ONE press,
 * six repeats and SEVEN glides started, and the glide sample it produced was
 * `frame: home-glide frames=10` - ten frames at 16 ms, i.e. the glide lived
 * exactly as long as the 160 ms window and was then killed between two repeats.
 * Each of those kills landed the focus (`onLanded`), so a two-second hold paid
 * seven focus landings, seven hero resolves and seven glow/recomposition rounds
 * instead of one - which is what a hold that should be one smooth scroll reads as
 * on screen: scroll, stutter, scroll, stutter.
 *
 * So the window follows the remote: twice the observed repeat gap, never below
 * [GlideLostReleaseMs] and never above [GlideLostReleaseMaxMs]. A 170-300 ms
 * cadence (this box) gets 340-600 ms and holds together; a fast-repeat remote
 * keeps today's tight 160 ms. The cost is paid only where the yardstick applies
 * at all - a platform that sends no repeats never reaches this check (see
 * `sawRepeat` in `rememberHoldToGlide`).
 */
internal fun glideLostReleaseWindowMs(observedRepeatGapMs: Long): Long {
    if (observedRepeatGapMs <= 0L) return GlideLostReleaseUnmeasuredMs
    return (observedRepeatGapMs * 2L)
        .coerceIn(GlideLostReleaseMs, GlideLostReleaseMaxMs)
}

/**
 * Whether a repeat KeyDown may START a glide: only while this hook still has a
 * press open.
 *
 * The 0.9.665 paste is the evidence. `H[ev=37 own=20 d=1 r=1 u=1 arm=1 st=2]` is
 * one press, one release, and TWO glides - and the long glide's frames are
 * missing from the report because `frame: home-glide` keeps the longest session it
 * saw, which was `frames=8`, about one watchdog window. A repeat with no press
 * open owns nothing: the release already ended that press, and the repeat is the
 * remote's own tail arriving after its KeyUp (r=1, counted only while no glide
 * runs, proves it arrived while the hook was idle). Starting a glide for it scrolls
 * the list AFTER the viewer let go and lands the focus a second time - the one
 * kill left in the line that went seven glides to two.
 */
internal fun glideRepeatStartsGlide(pressOpen: Boolean): Boolean = pressOpen

/**
 * Absolute ceiling on one glide, so a lost KeyUp can never scroll forever.
 *
 * Only reachable on the hardware the app already documents (KBCard's long
 * press): a remote that never sends repeat KeyDown and then loses the KeyUp as
 * well. Eight seconds is far past any deliberate hold and still finite.
 */
internal const val GlideMaxMs = 8_000L

/** The axis' full speed in dp/s. */
internal fun glideFullSpeed(axis: GlideAxis): Float = when (axis) {
    GlideAxis.Horizontal -> GlideHorizontalDpPerSec
    GlideAxis.Vertical -> GlideVerticalDpPerSec
}

/**
 * The glide's speed [heldMs] into the hold: a linear ramp over [GlideRampMs] to
 * [glideFullSpeed], then constant. A hold that never ramps lurches on its first
 * frame; the ramp is what makes it read as a glide rather than a jump.
 */
internal fun glideDpPerSecond(axis: GlideAxis, heldMs: Long): Float {
    val full = glideFullSpeed(axis)
    if (heldMs <= 0L) return 0f
    if (heldMs >= GlideRampMs) return full
    return full * (heldMs.toFloat() / GlideRampMs.toFloat())
}

/**
 * The distance one frame travels: speed at [heldMs] over [dtSeconds], with the dt
 * capped at [GlideFrameCapSeconds] first, so a frame that arrived late (a GC, a
 * decode) does not teleport the list.
 */
internal fun glideDpForFrame(axis: GlideAxis, heldMs: Long, dtSeconds: Float): Float {
    if (dtSeconds <= 0f) return 0f
    val dt = dtSeconds.coerceAtMost(GlideFrameCapSeconds)
    return glideDpPerSecond(axis, heldMs) * dt
}

/**
 * The item a glide lands on: the first FULLY visible one, falling back to the
 * first item that is at least partly visible, so a release always has somewhere
 * to land even when no whole item fits in the viewport.
 *
 * Offsets are item starts in the list's own coordinate space, sizes are item
 * sizes, and the viewport runs [viewportStart]..[viewportEnd]. Landing on the
 * first fully visible item is what makes the release snap cleanly to the start
 * padding instead of leaving a half tile at the edge.
 */
internal fun glideLandingIndex(
    offsets: List<Int>,
    sizes: List<Int>,
    viewportStart: Int,
    viewportEnd: Int
): Int? {
    if (offsets.isEmpty() || offsets.size != sizes.size) return null
    for (index in offsets.indices) {
        val start = offsets[index]
        val end = start + sizes[index]
        if (start >= viewportStart && end <= viewportEnd) return index
    }
    for (index in offsets.indices) {
        val start = offsets[index]
        val end = start + sizes[index]
        if (end > viewportStart && start < viewportEnd) return index
    }
    return null
}
