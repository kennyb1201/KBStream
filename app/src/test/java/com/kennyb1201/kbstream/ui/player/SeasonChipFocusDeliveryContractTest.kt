package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the season chip's focus marks come from (spec 2026-11-30).
 *
 * The fourth field report of "no visible focus indicator" came with a photo of
 * Season 10 selected, the D-pad on Season 11, and no mark of any kind on Season
 * 11 - all four at once, which no missing style can produce. The style was fine
 * and had shipped; the delivery was not. Everything here is about who writes the
 * focus state and where the D-pad is allowed to be parked:
 *
 *  - F1.2/F1.3: the chip's listener and each engine's window-level focus guard
 *    both write it, so a focus that never reaches a chip still moves the marks;
 *  - F2.1/F2.2: the strip's RecyclerView - focusable, and drawing nothing - is
 *    never asked for focus and never remembered as the picker's last focus;
 *  - F2.3: MPV's breadth-first park does not land on a focusable container;
 *  - F2.4: a rebind parks on the panel and restores the season being browsed.
 *
 * Read out of the sources, like this module's other wiring contracts: the run
 * that settles it needs two engines, a window and a remote (V1-V7).
 */
class SeasonChipFocusDeliveryContractTest {

    private val strip by lazy { source("ui/player/SeasonStripAdapter.kt") }
    private val chipStyle by lazy { source("ui/player/SeasonChipStyle.kt") }
    private val native by lazy { source("ui/player/NativePlayerActivity.kt") }
    private val mpv by lazy { source("ui/player/MpvPlayerActivity.kt") }
    private val nativeGuard by lazy {
        blockContaining(
            native,
            "window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener",
            "pickerLastFocus"
        )
    }
    private val mpvGuard by lazy {
        blockContaining(
            mpv,
            "window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener",
            "pickerOpen"
        )
    }

    // ── F1.1/F1.4: one state, written from two observers ──────────────────

    @Test
    fun `the adapter owns the focused position and restyles through it`() {
        assertTrue(
            "the state and its one writer exist",
            strip.contains("private var focusedPosition: Int? = null") &&
                strip.contains("fun setFocusedPosition(position: Int?)")
        )
        assertTrue(
            "the bind path styles from the state, not from the chip's own flag",
            strip.contains("val focused = position == focusedPosition") &&
                strip.contains("SeasonChipStyle.apply(chip, item.isSelected, focused)")
        )
        assertFalse(
            "and the old bind-time restyle - the single carrier this spec exists for - is gone",
            strip.contains("restyle(chip.isFocused)")
        )
    }

    @Test
    fun `the chip's own listener is a writer, not the carrier`() {
        assertTrue(
            "the chip reports its focus as a position, through the shared rule",
            strip.contains("SeasonStripFocus.positionFor(focused, holder.bindingAdapterPosition)") &&
                strip.contains("setFocusedPosition(")
        )
        assertTrue(
            "and the reveal still rides the focus, so the chip is shown whole",
            strip.contains("if (focused && holder.itemView.hasFocus()) holder.itemView.post { reveal(holder) }")
        )
    }

    @Test
    fun `both engines' window guards write the state as a second path`() {
        listOf("the main player" to nativeGuard, "MPV" to mpvGuard).forEach { (engine, guard) ->
            assertTrue(
                "$engine: the global guard feeds the strip's state on every focus change inside the panel",
                guard.contains("seasonStripAdapter?.setFocusedPosition(") &&
                    guard.contains("seasonStripFocusPosition(")
            )
        }
        assertTrue(
            "and the position is resolved from the focused VIEW, so a chip's root counts too",
            strip.contains("internal fun seasonStripFocusPosition(") &&
                strip.contains("strip.findContainingViewHolder(focus)") &&
                strip.contains("if (focus == null || focus === strip) return null")
        )
    }

    // ── F2.1/F2.2: the strip is never a destination ───────────────────────

    @Test
    fun `the strip is never remembered as the picker's last focus`() {
        assertTrue(
            "the main player's guard excludes it",
            nativeGuard.contains("newFocus !== pickerSeasons")
        )
        assertTrue(
            "and mpv's, which names it locally",
            mpvGuard.contains("newFocus !== strip")
        )
    }

    // ── F2.3: the park does not land on a container ───────────────────────

    @Test
    fun `mpv's park descends past a focusable container instead of stopping on it`() {
        assertTrue(
            "a focusable group with a focusable descendant is descended into",
            mpv.contains("private fun hasFocusableDescendant(group: ViewGroup): Boolean") &&
                mpv.contains("(group == null || !hasFocusableDescendant(group))")
        )
        assertTrue(
            "which is what keeps it off the strip's RecyclerView once the strip is up",
            mpv.contains("if (focusFirstPill(container)) return")
        )
        assertFalse(
            "the main player's park already targets the first list row, and is deliberately left as it is",
            native.contains("private fun hasFocusableDescendant(")
        )
    }

    // ── F2.4: a rebind does not yank the D-pad out of the strip ───────────

    @Test
    fun `a rebind parks on the panel, so a chip that holds focus keeps it`() {
        assertTrue(
            "the main player checks the container, not the list",
            block(native, "private fun bindEpisodePicker()").contains("pickerContainer.findFocus() == null")
        )
        assertTrue(
            "and so does mpv",
            block(mpv, "private fun bindEpisodePicker()").contains("pickerContainer?.findFocus() == null")
        )
    }

    // ── F3: the marks a viewer can actually see ───────────────────────────

    @Test
    fun `the ring is drawn whole and the focused plate is not the panel`() {
        assertTrue(
            "the ring is inset by half its stroke (F3.1)",
            chipStyle.contains("internal fun ringInsetPx(context: Context): Int") &&
                chipStyle.contains("InsetDrawable(ringOutline(context, selected), ringInsetPx(context))") &&
                chipStyle.contains("RING_DP * context.resources.displayMetrics.density / 2f")
        )
        assertFalse(
            "and the background no longer carries a second, half-clipped copy of it",
            chipStyle.contains("setStroke((RING_DP * density).toInt().coerceAtLeast(1), ringFor(context, fill))")
        )
        assertTrue(
            "the focused-unselected fill is its own token (F3.3)",
            chipStyle.contains("focused -> themedTone(context, R.color.kb_chip_focused)")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun block(source: String, declaration: String): String {
        val at = source.indexOf(declaration)
        require(at >= 0) { "missing: $declaration" }
        val bodyStart = source.indexOf("{", at)
        require(bodyStart > at) { "no body: $declaration" }
        var depth = 0
        var i = bodyStart
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(at, i + 1)
                }
            }
            i++
        }
        throw AssertionError("unbalanced: $declaration")
    }

    private fun blockContaining(source: String, declaration: String, marker: String): String {
        var from = 0
        while (true) {
            val at = source.indexOf(declaration, from)
            require(at >= 0) { "missing: $declaration containing $marker" }
            val body = block(source.substring(at), declaration)
            if (body.contains(marker)) return body
            from = at + declaration.length
        }
    }

    private fun source(relativePath: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate =
                    File(dir, "$prefix" + "src/main/java/com/kennyb1201/kbstream/$relativePath")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relativePath")
    }
}
