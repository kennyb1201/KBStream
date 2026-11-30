package com.kennyb1201.kbstream.ui.player

/**
 * The season strip's focus arithmetic (spec 2026-11-30, F1).
 *
 * The field's fourth "no visible focus indicator" was not a missing style: the
 * four marks - the 3dp ring, the bold cut, `kb_text_hi` and the 1.05x scale -
 * ride on ONE thing, the chip's own `OnFocusChangeListener`, and when focus
 * lands on the strip's RecyclerView or on a chip's root instead, nothing fires
 * and every mark is absent at once. Which is why the adapter owns the focused
 * position now ([SeasonStripAdapter.setFocusedPosition]): several observers can
 * write it, so no single missing listener can zero the marks again.
 *
 * What is left once the state is the adapter's is arithmetic - which chips a
 * move touches, and what a chip's own focus event means - and that lives here,
 * where a JVM test can check it without a window, a RecyclerView or a remote.
 * Same pattern as [SeasonStripReveal] and [PickerDpadRules]: the decision is a
 * pure function, and [SeasonStripAdapter] is the thing that applies it.
 */
internal object SeasonStripFocus {

    /**
     * The positions whose look changes when the marks move from [current] to
     * [next].
     *
     * Exactly two at most, and none when nothing moved: a chip that keeps the
     * marks is not re-styled on every focus event that names it twice (the
     * chip's listener and the window's guard both report the same move).
     */
    fun restyledPositions(current: Int?, next: Int?): List<Int> =
        if (current == next) emptyList() else listOfNotNull(current, next).distinct()

    /**
     * The position a chip's focus event names, or null when the chip has lost
     * focus - or when it has no position any more, which is what a recycled
     * chip reports (`bindingAdapterPosition` is `NO_POSITION`, -1).
     */
    fun positionFor(focused: Boolean, position: Int): Int? =
        if (focused && position >= 0) position else null
}
