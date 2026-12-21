package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The half-hour density pass (spec 2026-12-11): 6dp a minute, a real edge
 * between half-hour columns, and two title lines on TV where the cell is wide
 * enough to hold them.
 *
 * The arithmetic is pinned against [GuideGridRules] in `GuideGridRulesTest`;
 * what these tests pin is that the DRAWING sites use it - the title's line count
 * is the gated rule rather than a literal, the border is the F2 alpha rather
 * than the old surface colour, the ruler carries its tick, the alternating shade
 * reads the start half-hour, and the phone and the TV read the same constants.
 * This module has no Compose harness, so the sources are the evidence and the
 * field photo is the render.
 */
class GuideCellDensityContractTest {

    private val minute = 60_000L

    private val rules by lazy { source("com/kennyb1201/kbstream/ui/iptv/GuideGridRules.kt") }
    private val tvGrid by lazy { source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }
    private val phoneGrid by lazy { source("com/kennyb1201/kbstream/ui/mobile/GuideGridMobileView.kt") }

    /** The TV's ProgramCell only: the band and the strip have their own titles. */
    // The end marker is the squashed KDoc opener: `/**` then ` * The top band`,
    // which the helper reads as one line.
    private val tvCell by lazy {
        tvGrid.slice("internal fun ProgramCell(", "/** * The top band")
    }

    private val phoneCell by lazy {
        phoneGrid.slice("private fun MobileProgramCell(", "private fun MobileGridDetailStrip(")
    }

    /** The TV cell's border call only - the fills above it are a different chain. */
    private val tvBorder by lazy { tvCell.slice(".border(", "shape = KBShapeCard") }

    // ── F3: the title's line count is the rule ────────────────────────────

    @Test
    fun `the TV title's maxLines is the gated rule, not a literal 1`() {
        assertTrue(
            "the cell asks the width gate: $tvCell",
            tvCell.contains("maxLines = cellTitleMaxLines(widthDp, secondLine != null)")
        )
        assertFalse(
            "and the literal one-line title is gone from the cell",
            tvCell.contains("maxLines = 1,")
        )
        assertEquals(
            "the gate is one half-hour at the shared scale",
            180,
            TWO_LINE_MIN_WIDTH_DP
        )
    }

    @Test
    fun `the phone reads the same gate and the same scale`() {
        assertTrue(
            "the phone's title takes the width gate: $phoneCell",
            phoneCell.contains("cellTitleMaxLines(widthDp, secondLine != null)")
        )
        assertTrue(
            "the phone still reads one shared scale constant",
            phoneGrid.contains("val pxPerMin = GRID_SCALE_DP_PER_MIN")
        )
    }

    @Test
    fun `the second line wins the slot, so the title caps`() {
        listOf("tv" to tvCell, "phone" to phoneCell).forEach { (surface, cell) ->
            val secondLine = if (surface == "tv") {
                "val secondLine = score?.line ?: \"REMINDER SET\".takeIf { reminderSet }"
            } else {
                "val secondLine = score?.line ?: reminderText.takeIf { reminderSet }"
            }
            assertTrue(
                "$surface: one secondLine value feeds both the title cap and the slot",
                cell.contains(secondLine) &&
                    cell.contains("cellTitleMaxLines(widthDp, secondLine != null)")
            )
        }
        assertTrue(
            "the phone reads the reminder wording from resources",
            phoneCell.contains("R.string.guide_grid_reminder_set")
        )
    }

    // ── F2: the edge, the shade, the ticks ────────────────────────────────

    @Test
    fun `the cell edge is the F2 alpha, not the old surface colour`() {
        assertTrue(
            "TV: unfocused border is the low-tone 0.35 alpha",
            tvBorder.contains("else -> KBTextLo.copy(alpha = 0.35f)")
        )
        assertTrue(
            "TV: live keeps the accent, lifted to 0.45",
            tvBorder.contains("isLive -> KBAccent.copy(alpha = 0.45f)")
        )
        assertFalse(
            "TV: the old near-invisible border colour is gone",
            tvBorder.contains("KBSurfaceRaised")
        )
        assertTrue(
            "phone: the same border, so the two surfaces match",
            phoneCell.contains("KBTextLo.copy(alpha = 0.35f)")
        )
    }

    @Test
    fun `the TV cell insets right and bottom for the gutter`() {
        assertTrue(
            "a 1dp right/bottom inset makes a cell edge a line: $tvCell",
            tvCell.contains(".padding(end = 1.dp, bottom = 1.dp)")
        )
    }

    @Test
    fun `both cells shade by their start half-hour`() {
        listOf("tv" to tvCell, "phone" to phoneCell).forEach { (surface, cell) ->
            assertTrue(
                "$surface: the stripe reads the start half-hour",
                cell.contains("val evenStripe = halfHourStripeEven(cell.startUtcMillis)")
            )
            assertTrue(
                "$surface: even is the plain surface, odd the raised one",
                cell.contains("evenStripe") &&
                    cell.contains("KBSurface") &&
                    cell.contains("KBSurfaceRaised")
            )
        }
        assertTrue(
            "TV: focus lifts to the raised fill regardless of parity",
            tvCell.contains("focused || isFocused -> KBSurfaceRaised")
        )
    }

    @Test
    fun `a long cell draws a tick at each boundary it crosses`() {
        listOf("tv" to tvCell, "phone" to phoneCell).forEach { (surface, cell) ->
            assertTrue(
                "$surface: the cell asks for its boundaries",
                cell.contains("halfHourBoundaryTicks(")
            )
            assertTrue(
                "$surface: hour ticks are stronger than half-hour ticks",
                cell.contains("if (tick.isHour) KBTextLo.copy(alpha = 0.35f)") &&
                    cell.contains("KBTextLo.copy(alpha = 0.18f)")
            )
        }
    }

    @Test
    fun `the ruler locks to the columns with a shade and no tick`() {
        // F1 (2026-12-12): Kenny wants the ticks out of the top ruler. The shade
        // is what still locks the mark to its column, on both surfaces.
        listOf("tv" to tvGrid, "phone" to phoneGrid).forEach { (surface, source) ->
            assertTrue(
                "$surface: the mark carries the half-hour shade",
                source.contains("halfHourStripeEven(")
            )
            assertFalse(
                "$surface: and no 2dp tick at its left edge - one ruler, one look",
                source.contains(".width(2.dp)") && source.contains("KBTextLo.copy(alpha = 0.5f)")
            )
        }
        assertTrue(
            "TV: the hour label is the high tone and SemiBold",
            tvGrid.contains("KBTextHi") && tvGrid.contains("FontWeight.SemiBold")
        )
        assertFalse(
            "and neither ruler dims its :30 any more",
            tvGrid.contains("alpha = 0.65f") || phoneGrid.contains("alpha = 0.65f")
        )
    }

    // ── F3/F5: the row and the paste ──────────────────────────────────────

    @Test
    fun `the TV row is 56dp and comes from the rules`() {
        assertTrue(
            "the row reads GRID_ROW_HEIGHT_DP",
            tvGrid.contains("private val GRID_ROW_HEIGHT: Dp = GRID_ROW_HEIGHT_DP.dp")
        )
        assertEquals(56, GRID_ROW_HEIGHT_DP)
        assertTrue(
            "the rule names itself as the F3 row",
            rules.contains("internal const val GRID_ROW_HEIGHT_DP = 56")
        )
    }

    @Test
    fun `both grids note the geometry once per process`() {
        listOf("tv" to tvGrid, "phone" to phoneGrid).forEach { (surface, source) ->
            assertTrue(
                "$surface: the guide paste names the geometry it drew",
                source.contains("GuideGeometryTrace.note(::guideGeometryLine)")
            )
        }
        assertEquals("grid scale=6 halfDp=180 rowDp=56", guideGeometryLine())
    }

    // ── Source helpers ────────────────────────────────────────────────────

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
