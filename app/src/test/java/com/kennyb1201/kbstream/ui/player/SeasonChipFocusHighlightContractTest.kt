package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Why the second ring fix is about the PLATFORM, not about the fill (spec
 * 2026-11-15, second attempt — F1, F2, F4).
 *
 * The field verdict on the first fix: the pill is white and no outline shows on
 * any chip. Neither is something this code can draw — the palette has no white,
 * the stored accent resolves through a palette with no white entry, the fills are
 * the accent or the two dark tones, and the theme walk already skips the chip. So
 * F1's answer is the framework: a focusable view whose focus indicator the system
 * does not recognise gets `drawDefaultFocusHighlight`, and `View.draw()` runs that
 * at step 7, after `onDrawForeground` (step 6) — the step a foreground ring lives
 * in. One system rectangle, over the fill and over the ring, explains both
 * symptoms without a single line of this app's colour code being wrong.
 *
 * What is pinned here: the highlight is off in both places it can be turned on,
 * the fills are still what F2 says, the ring is still chosen from the fill, the
 * ring is set in the same function as the fill on bind AND on focus change (so a
 * season-switch rebind cannot drop it), and both engines still share one strip.
 */
class SeasonChipFocusHighlightContractTest {

    @Test
    fun `the platform's own focus highlight is off on the chip`() {
        val layout = read("app/src/main/res/layout/picker_season_chip.xml")
        assertTrue(
            "the layout turns it off - it defaults to TRUE on API 26+ and is " +
                "painted after the foreground",
            layout.contains("android:defaultFocusHighlightEnabled=\"false\"")
        )
        val adapter = read("ui/player/SeasonStripAdapter.kt")
        assertTrue(
            "and the adapter turns it off again on every chip it creates, so a " +
                "layout edit cannot bring the white pill back",
            adapter.contains(".setDefaultFocusHighlightEnabled(false)")
        )
    }

    @Test
    fun `the fills are the accent, the raised tone and the surface - in that order`() {
        val style = read("ui/player/SeasonChipStyle.kt")
        val fills = style.substringAfter("fun fillFor(").substringBefore("*/ }").take(700)
        assertTrue(
            "selected is the themed accent, never a resolved XML colour",
            fills.contains("selected -> themeAccentColor(context)")
        )
        assertTrue(
            "focused-unselected is its own plate (spec 2026-11-30, F3.3: the raised tone " +
                "was the panel's own background)",
            fills.contains("focused -> themedTone(context, R.color.kb_chip_focused)")
        )
        assertTrue("unfocused-unselected is the surface", fills.contains("else -> themedTone(context, R.color.kb_surface)"))
        assertFalse(
            "and the accent is not read from the XML resource the field's 317 did",
            style.contains("accent = ContextCompat.getColor(context, R.color.kb_accent)")
        )
    }

    @Test
    fun `the ring is chosen from its fill, not from the chip's state`() {
        val style = read("ui/player/SeasonChipStyle.kt")
        assertTrue(
            "the contrast rule decides",
            style.contains("SeasonChipContrast.ringColor(")
        )
        assertFalse(
            "the old state rule (near-white whenever selected) is gone",
            style.contains("if (selected) {\n            ContextCompat.getColor(context, R.color.kb_text_hi)")
        )
        assertTrue(
            "and the one ring it draws is chosen from that fill through the same rule",
            style.contains("internal fun ringOutline(context: Context, selected: Boolean): GradientDrawable") &&
                style.contains("outline(context, ringFor(context, fillFor(context, selected, focused = true)))")
        )
        assertFalse(
            "with no second copy stroked on the background: that one was centred on the " +
                "chip's bounds and half-clipped at the panel's edge (spec 2026-11-30, F3.1)",
            style.contains("setStroke((RING_DP * density).toInt().coerceAtLeast(1), ringFor(context, fill))")
        )
    }

    @Test
    fun `the ring is set with the fill on every bind and every focus change`() {
        val adapter = read("ui/player/SeasonStripAdapter.kt")
        // Spec 2026-11-30, F1.4: the chip is styled in one place now - the
        // adapter's `style(holder, position)`, which the bind path and
        // `setFocusedPosition` both come through.
        val restyle = adapter.substringAfter("private fun style(holder: ViewHolder, position: Int) {")
            .substringBefore("fun submit(")
        assertTrue("the fill is applied there", restyle.contains("SeasonChipStyle.apply("))
        assertTrue(
            "and the ring in the SAME function, so a rebind cannot keep one " +
                "without the other",
            restyle.contains("chip.foreground = if (focused) SeasonChipStyle.ring(")
        )
        assertTrue(
            "the bind runs it",
            adapter.contains("style(holder, position)")
        )
        assertTrue(
            "and a focus change writes the state that styles it (and, on a gain, " +
                "reveals the chip - spec 2026-11-17, F3)",
            adapter.contains("chip.setOnFocusChangeListener { _, focused ->") &&
                adapter.contains("setFocusedPosition(")
        )
        assertTrue(
            "FOCUS IS UNCONDITIONAL (spec 2026-11-17, amendment to F2): the " +
                "touch-mode gate that zeroed the ring out is gone",
            restyle.contains("SeasonChipStyle.apply(chip, item.isSelected, focused)") &&
                !restyle.contains("isInTouchMode")
        )
        assertTrue(
            "a season switch rebinds the SAME adapter, so focus (and its ring) " +
                "survives the switch",
            adapter.contains("notifyDataSetChanged()") && !adapter.contains("newAdapter")
        )
    }

    @Test
    fun `the theme walk still cannot reach the chip's state`() {
        assertTrue(
            "the walk skips the chip outright",
            read("ui/player/PlayerChromeTheme.kt").contains("if (view.id == R.id.picker_season_chip) return")
        )
    }

    @Test
    fun `a press on the strip forwards to its chip whatever the input mode`() {
        // Spec audit 2026-11-18, Player M2: the style stopped caring about touch
        // mode (2026-11-17 amendment), but the FORWARD from the strip's own
        // RecyclerView to the selected chip was still gated on it - so a press
        // landing on the strip in touch mode stayed on a view that draws no ring
        // and `focusSelected` never ran. That is the surviving shape of the
        // field's "no visible indicator".
        listOf("ui/player/MpvPlayerActivity.kt", "ui/player/NativePlayerActivity.kt").forEach { engine ->
            val src = read(engine)
                .lineSequence()
                .filterNot { line ->
                    val trimmed = line.trim()
                    trimmed.startsWith("//") || trimmed.startsWith("*")
                }
                .joinToString("\n")
            assertFalse(
                "$engine must not gate its strip/list focus forward on touch mode",
                src.contains("isInTouchMode")
            )
            assertTrue(
                "$engine still forwards the strip's focus to the selected chip",
                src.contains("focusSelected(")
            )
        }
    }

    @Test
    fun `both engines still draw the strip from one adapter`() {
        listOf("ui/player/MpvPlayerActivity.kt", "ui/player/NativePlayerActivity.kt").forEach { engine ->
            assertTrue(
                "$engine builds the shared strip",
                read(engine).contains("seasonStripAdapter = SeasonStripAdapter(items)")
            )
        }
        listOf("ui/player/MpvPlayerActivity.kt", "ui/player/NativePlayerActivity.kt").forEach { engine ->
            assertFalse(
                "neither engine styles or rings a chip itself - one strip, one fix",
                read(engine).contains("chip.foreground") ||
                    read(engine).contains("SeasonChipStyle.apply(")
            )
        }
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/src/main/java/com/kennyb1201/kbstream/", "app/src/main/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "$prefix$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
