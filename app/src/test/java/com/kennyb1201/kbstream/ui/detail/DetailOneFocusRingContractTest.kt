package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TV episode screen's one strong ring (spec 2026-11-28, option A).
 *
 * The field problem was not a missing cue but three of them: the selected season
 * poster, the focused episode card and the open tab pill all drew an emerald ring
 * at once, two of them at the same 2dp weight, so none of the three could say
 * "this is where the focus is". The fix demotes the SELECTED-but-unfocused marks -
 * the poster's ring and the pill's border - while leaving the app-wide focus
 * language (2dp accent + glow on the focused element) exactly as it was.
 *
 * What is pinned here is the shape of that demotion, because it is the kind of
 * styling three separate specs could quietly undo: the poster ring's third input
 * and its 1dp/0.35 weight, the row-level focus fact both surfaces hoist, the
 * pill's border gated on the strip's focus, and the phone's ring left alone (a
 * touch strip has no focus to demote against).
 */
class DetailOneFocusRingContractTest {

    private val row: String by lazy { normalized(stripComments(read(SEASON_ROW))) }
    private val screen: String by lazy { normalized(stripComments(read(DETAIL))) }
    private val phone: String by lazy { normalized(stripComments(read(MOBILE))) }

    /** `seasonPosterRingColor` itself, definition to the width helper. */
    private val ringColor: String by lazy {
        row.substringAfter("internal fun seasonPosterRingColor(")
            .substringBefore("internal fun seasonPosterRingWidth(")
    }

    /** `seasonPosterRingWidth` itself, definition to the next declaration. */
    private val ringWidth: String by lazy {
        row.substringAfter("internal fun seasonPosterRingWidth(")
            .substringBefore("internal data class SeasonPosterLookup(")
    }

    /** The poster's border call: from the clip to its closing shape argument. */
    private val posterBorder: String by lazy {
        row.substringAfter(".clip(seasonPosterShape) .border(")
            .substringBefore("), seasonPosterShape )")
    }

    /** The TV season row, from its function header to its first item. */
    private val tvRow: String by lazy {
        screen.substringAfter("private fun SeasonPosterRow(")
            .substringBefore("items = seasons,")
    }

    /** The strip, from its function header through the Row to the first pill. */
    private val strip: String by lazy {
        screen.substringAfter("private fun DetailTabStrip(")
            .substringBefore("tabs.forEach { tab ->")
    }

    /** `DetailTabPill`'s rest border, the `remember` block itself. */
    private val pillBorder: String by lazy {
        screen.substringAfter("val pillBorder = remember(selected, stripFocused, KBAccent) {")
            .substringBefore("val pillFocusedBorder = remember(KBAccent) {")
    }

    /** The phone's season item, from its shared draw to the surface label. */
    private val phoneItem: String by lazy {
        phone.substringAfter("SeasonPosterArt( posterUrl = posterUrl,")
            .substringBefore("surface = \"phone\"")
    }

    // ── F1: the selected poster's ring demotes when the row has no focus ────

    @Test
    fun `the selected poster's accent ring belongs to the row's focus`() {
        assertTrue(
            "the ring gains the row's focus as its third input: $ringColor",
            row.contains("internal fun seasonPosterRingColor(") &&
                ringColor.contains("focusOnRow: Boolean = true")
        )
        assertTrue(
            "selected with the focus elsewhere is the FAINT accent, not the accent",
            ringColor.contains(
                "selected && !focusOnRow -> KBAccent.copy(" +
                    "alpha = SEASON_POSTER_SELECTED_RING_DIM_ALPHA)"
            )
        )
        assertTrue(
            "and the full accent ring is still the selected-first branch",
            ringColor.contains("selected -> KBAccent")
        )
        assertTrue(
            "the faint mark is one third of the accent - readable as a mark, not " +
                "as a focus",
            read(SEASON_ROW).contains(
                "internal const val SEASON_POSTER_SELECTED_RING_DIM_ALPHA = 0.35f"
            )
        )
    }

    @Test
    fun `the focus colour and the unselected state are untouched`() {
        assertTrue(
            "a focused, unselected poster is still the bright text colour",
            ringColor.contains("focused -> KBTextHi")
        )
        assertTrue(
            "and an unselected, unfocused poster still draws no ring at all",
            ringColor.contains("else -> Color.Transparent")
        )
        assertTrue(
            "the third input defaults to 'the row has it', which is the phone's " +
                "answer and keeps every other caller unchanged",
            ringColor.contains("focusOnRow: Boolean = true")
        )
    }

    @Test
    fun `the demoted ring is a lighter line in the same place, never a resize`() {
        assertTrue(
            "1dp once demoted, 2dp otherwise: $ringWidth",
            ringWidth.contains("if (selected && !focusOnRow) 1.dp else 2.dp")
        )
        assertTrue(
            "the poster's border takes its weight from that helper: $posterBorder",
            posterBorder.contains("seasonPosterRingWidth(") &&
                posterBorder.contains("focusOnRow = focusOnRow")
        )
        assertFalse(
            "and no literal 2dp is left hard-coded in that border - a fixed weight " +
                "would keep the demoted ring as strong as the focus one: $posterBorder",
            posterBorder.contains("2.dp")
        )
        assertFalse(
            "a border draws inside its bounds, so the demotion must not arrive " +
                "with padding of its own (Detail L2 - a focus cue never moves the row)",
            posterBorder.contains("padding")
        )
    }

    @Test
    fun `the row hoists one focus fact and hands it to every poster`() {
        assertTrue(
            "the row owns the 'focus is in here' state: $tvRow",
            tvRow.contains("var rowFocused by remember { mutableStateOf(false) }")
        )
        assertTrue(
            "read with hasFocus on the container - the focused node is an item's " +
                "Box, never the LazyRow: $tvRow",
            tvRow.contains(
                ".onFocusChanged { focusState -> rowFocused = focusState.hasFocus }"
            )
        )
        assertTrue(
            "and it is handed to the shared draw",
            screen.contains("focusOnRow = rowFocused")
        )
        assertTrue(
            "the per-item focus argument is still the item's own - this did not " +
                "become a second focus-tracking system",
            screen.contains("focused = posterFocused,")
        )
    }

    // ── F2: the selected pill's border belongs to the strip's focus ─────────

    @Test
    fun `the selected pill keeps its accent border while unselected pills use the plate and hairline`() {
        assertTrue(
            "the border is remembered on the selection: $pillBorder",
            screen.contains("val pillBorder = remember(selected, stripFocused, KBAccent) {")
        )
        assertTrue(
            "selected wears the accent border even when the focus is in the content",
            pillBorder.contains(
                "if (selected) KBAccent.copy(alpha = 0.7f)"
            )
        )
        assertTrue(
            "unselected wears the legible hairline, not a faded low-alpha line",
            pillBorder.contains("else KBHairline")
        )
        assertFalse(
            "the old transparent unselected pill is gone",
            screen.contains("containerColor = if (selected) KBSurfaceRaised else Color.Transparent")
        )
        assertTrue(
            "unselected sits on the opaque-enough pill plate and selected stays raised",
            screen.contains(
                "containerColor = if (selected) KBSurfaceRaised else KBPillSurface"
            )
        )
        assertTrue(
            "the strip's pills still receive the focus fact",
            screen.contains("stripFocused = stripFocused,")
        )
    }

    @Test
    fun `the strip hoists its focus fact on the container, not per pill`() {
        assertTrue(
            "the screen hoists the strip's focus state: $screen",
            screen.contains("var tabStripFocused by remember { mutableStateOf(false) }")
        )
        assertTrue(
            "observed with hasFocus on the Row, exactly as the poster row does: $strip",
            strip.contains(
                ".horizontalScroll(rememberScrollState()) .padding( " +
                    "start = KBScreenEdge, end = KBScreenEdge, top = KBFocusChipInset, " +
                    "bottom = KBFocusChipInset ) .focusGroup() " +
                    ".onFocusChanged { focusState -> onStripFocusChanged(focusState.hasFocus) }"
            )
        )
        // A LEFT/RIGHT move keeps hasFocus true, so stepping the strip cannot
        // recompose every pill for a border that did not change.
        assertTrue(
            "the per-pill node still only traces its own GAIN/LOST",
            screen.contains("pillHadFocus = state.isFocused")
        )
    }

    @Test
    fun `the focused pill keeps the one strong ring`() {
        assertTrue(
            "the focused border is still the 2dp accent + glow focus language",
            screen.contains("KBFocusBorder") &&
                screen.contains("focusedBorder = pillFocusedBorder")
        )
        assertTrue(
            "and the rest border is only ever 1dp, so demoting it cannot resize " +
                "the pill: $pillBorder",
            pillBorder.contains("BorderStroke( 1.dp,") && !pillBorder.contains("2.dp")
        )
    }

    // ── F3: the phone's selected ring is not demoted ────────────────────────

    @Test
    fun `the phone's touch strip keeps the full selected ring`() {
        assertTrue(
            "the phone item passes no focus fact: $phoneItem",
            !phoneItem.contains("focusOnRow")
        )
        assertTrue(
            "and draws the poster unfocused, as a touch surface must",
            phoneItem.contains("focused = false,")
        )
        assertTrue(
            "the shared draw's default is therefore the full ring, which is what " +
                "the phone gets",
            row.contains("focusOnRow: Boolean = true")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private companion object {
        const val SEASON_ROW = "ui/detail/SeasonPosterRow.kt"
        const val DETAIL = "ui/detail/DetailScreen.kt"
        const val MOBILE = "ui/mobile/DetailScreenMobile.kt"
    }
}
