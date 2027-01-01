package com.kennyb1201.kbstream.ui.home

/**
 * Derives the hero speculation cadence from the walk the viewer is actually
 * making, instead of using one constant for every kind of movement.
 *
 * Two walks reach the hero focus handler:
 *
 *  - a settled step walk - deliberate D-pad presses, roughly 80ms or slower
 *    apart. The speculative warm must start BEFORE the next step arrives, so
 *    its timer is derived from the measured step interval and capped at
 *    [HERO_SPECULATION_CADENCE_MS]; a slower walk gives the warm more lead, a
 *    brisk one still gets the 32ms cadence;
 *  - a continuous glide - key repeat or a held direction, steps below
 *    [HERO_SETTLED_STEP_MIN_MS]. No speculation can finish between steps, so a
 *    cancelled warm is counted as a `skippedWalk` only in this phase. In a
 *    settled walk a cancel is normal rescheduling, not a skipped walk, and
 *    counting it made `skippedWalk` look like speculation lost every race when
 *    the walk was simply moving on.
 */
internal class HeroSpeculationCadence(
    private val settledStepMinMs: Long = HERO_SETTLED_STEP_MIN_MS
) {

    data class Decision(
        val continuousGlide: Boolean,
        val cadenceMs: Long,
        val stepIntervalMs: Long
    )

    private var hasFocus = false
    private var lastFocusAtMs = 0L
    private var lastStepIntervalMs = 0L
    private var continuousGlide = false
    private var lastDecision =
        Decision(continuousGlide = false, cadenceMs = HERO_SPECULATION_CADENCE_MS, stepIntervalMs = 0L)

    fun onFocus(nowMs: Long): Decision {
        if (!hasFocus) {
            hasFocus = true
            lastFocusAtMs = nowMs
            continuousGlide = false
            lastDecision =
                Decision(
                    continuousGlide = false,
                    cadenceMs = HERO_SPECULATION_CADENCE_MS,
                    stepIntervalMs = 0L
                )
            return lastDecision
        }
        val interval = (nowMs - lastFocusAtMs).coerceAtLeast(0L)
        lastFocusAtMs = nowMs
        if (interval > 0L) {
            lastStepIntervalMs = interval
            continuousGlide = interval < settledStepMinMs
        } else {
            continuousGlide = true
        }
        lastDecision =
            Decision(
                continuousGlide = continuousGlide,
                cadenceMs = cadenceFor(continuousGlide, lastStepIntervalMs),
                stepIntervalMs = lastStepIntervalMs
            )
        return lastDecision
    }

    private fun cadenceFor(glide: Boolean, intervalMs: Long): Long {
        if (glide) {
            // Do not start speculative decodes mid-glide; if one is already
            // pending it gets cancelled by the next step and counted as skipped.
            return HERO_GLIDE_CADENCE_MS
        }
        val derived =
            if (intervalMs <= 0L) HERO_SPECULATION_CADENCE_MS
            else intervalMs / 2L
        return derived.coerceIn(HERO_MIN_SPECULATION_CADENCE_MS, HERO_SPECULATION_CADENCE_MS)
    }

    /** Cadence for the next warm timer in the current phase. */
    fun cadenceMs(): Long = lastDecision.cadenceMs

    /** True while the walk is a continuous glide (held direction / key repeat). */
    fun isContinuousGlide(): Boolean = lastDecision.continuousGlide

    /** A cancelled warm is a skipped walk only during continuous glide. */
    fun shouldCountSkippedWalk(): Boolean = lastDecision.continuousGlide

    fun stepIntervalMs(): Long = lastDecision.stepIntervalMs

    fun reset() {
        hasFocus = false
        lastFocusAtMs = 0L
        lastStepIntervalMs = 0L
        continuousGlide = false
        lastDecision =
            Decision(
                continuousGlide = false,
                cadenceMs = HERO_SPECULATION_CADENCE_MS,
                stepIntervalMs = 0L
            )
    }
}

/** Longest hero speculation timer the settled walk will ask for. */
internal const val HERO_SPECULATION_CADENCE_MS = 32L

/** Fastest speculation timer the settled walk will ask for. */
internal const val HERO_MIN_SPECULATION_CADENCE_MS = 8L

/** Glide cadence: long enough that a moving walk does not start new decodes. */
internal const val HERO_GLIDE_CADENCE_MS = 160L

/** Steps faster than this are continuous glide, not settled steps. */
internal const val HERO_SETTLED_STEP_MIN_MS = 60L
