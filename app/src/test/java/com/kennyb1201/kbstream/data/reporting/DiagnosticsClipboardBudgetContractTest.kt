package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * COPY DIAGNOSTICS must copy, whatever the report weighs (spec 2026-12-01).
 *
 * Field report, build 0.9.610: `copy failed: android.os.TransactionTooLargeException:
 * data parcel size 1540896 bytes`. The row told the truth - it never claimed a
 * copy it did not make - but Android's Binder transaction buffer is about 1 MB,
 * so a 1.5 MB report can never be carried by `setPrimaryClip`. The clipboard is
 * Kenny's transport (he pastes the report into chat), so a file on the TV that
 * he cannot reach is not a fix.
 *
 * The fix is a bounded clipboard rendering: the FILE and the logcat mirror keep
 * the complete report, the clipboard takes [DiagnosticsClipboard.BUDGET_BYTES]
 * of it, trimmed largest-section-first with each trimmed section keeping its
 * newest lines and starting with a marker naming the file.
 *
 * F0 measurement (this tip; the exact `guide-match` row format, and each capped
 * ring at its cap with a representative line length):
 *
 *   guide-match unmatched   1,000 rows   ~58 KiB
 *                           10,000 rows  ~585 KiB
 *                           19,000 rows  ~1.25 MiB  (the fixture below)
 *                           26,000 rows  ~1.5 MiB   <- the field capture
 *   every capped ring combined            ~50 KiB
 *     (playback sessions 40 x ~170B, upcoming 64, spotlight 32, frames/reveal/
 *      cw/kids/filter 24 each, detail/guide 16, poster 10, stream rank 36,
 *      perf summary 9, recent errors 10)
 *   header + meters + parks               ~2-4 KiB, fixed lines
 *
 * So one section is the whole problem: `guide-match` lists EVERY unmatched
 * playlist channel and has no cap. It is also the section the trimmer picks
 * first, by construction - it picks by size, not by a hardcoded name. Clipping
 * the fixture took ~40 ms on the JVM.
 */
class DiagnosticsClipboardBudgetContractTest {

    // ── T1: the bug - a maximal report still copies, under the budget ─────

    @Test
    fun `T1 a maximal report clips under the budget instead of failing`() {
        val sections = maximalReport()
        val full = DiagnosticsClipboard.fullText(sections)
        assertTrue(
            "the fixture has to reproduce the field size, or it proves nothing: " +
                "${full.length} bytes",
            full.length >= 1_200_000
        )
        assertTrue(
            "and the budget has to be comfortably under the ~1MB Binder limit",
            DiagnosticsClipboard.BUDGET_BYTES < 1_048_576 &&
                DiagnosticsClipboard.BUDGET_BYTES >= 256 * 1024
        )

        val clipped = DiagnosticsClipboard.clip(sections, "kbstream-diagnostics-20261201-150803.txt")

        assertTrue("the report was trimmed, so the copy is bounded", clipped.trimmed)
        assertTrue(
            "clipboard text must fit the budget: ${clipped.bytes} bytes",
            clipped.bytes <= DiagnosticsClipboard.BUDGET_BYTES
        )
        assertEquals(
            "the byte count is the text's own UTF-8 size",
            DiagnosticsClipboard.byteSize(clipped.text),
            clipped.bytes
        )
        assertTrue(
            "and it names the section that gave way: ${clipped.trimmedSections}",
            clipped.trimmedSections == listOf("guide-match")
        )
        assertTrue(
            "the marker names the saved file, so the paste never silently omits data",
            clipped.text.contains("[guide-match trimmed \u2014 full report in " +
                "kbstream-diagnostics-20261201-150803.txt]")
        )
    }

    @Test
    fun `T1b press copies the clipped text and saves the full one`() {
        val diagnostics = source(DIAGNOSTICS)
        val press = diagnostics.substringAfter("suspend fun press(")
            .substringBefore("private fun deviceLine(")
        assertTrue(
            "the clipboard rendering is derived from the report's sections",
            press.contains(
                "val clipped = DiagnosticsClipboard.clip(report.sections, file?.name)"
            )
        )
        assertTrue(
            "the clipboard gets the bounded text, not report.text",
            press.contains("copyToClipboard(context, clipped.text)") &&
                !press.contains("copyToClipboard(context, report.text)")
        )
        assertTrue(
            "and the file was saved from the report BEFORE the clip is rendered - " +
                "the marker has to be able to name it",
            press.indexOf("saveReport(context, report)") <
                press.indexOf("DiagnosticsClipboard.clip(report.sections")
        )
        assertTrue(
            "saveReport writes the FULL report text",
            diagnostics.substringAfter("internal fun saveReport(")
                .substringBefore("/**")
                .contains("text = report.text")
        )
        assertTrue(
            "logcat is still the full text, chunked, inside build()",
            diagnostics.contains(
                "text.trimEnd().chunked(LOGCAT_CHUNK).forEach { Log.i(LOGCAT_TAG, it) }"
            )
        )
    }

    // ── T2: the file stays complete ───────────────────────────────────────

    @Test
    fun `T2 the saved report keeps the lines the clipboard trimmed away`() {
        val sections = maximalReport()
        val full = DiagnosticsClipboard.fullText(sections)
        val clipped = DiagnosticsClipboard.clip(sections, FILE_NAME)

        val oldest = GUIDE_MATCH_OLDEST
        assertTrue("the full text still carries the oldest guide row", full.contains(oldest))
        assertFalse(
            "the clipboard text dropped it (that is what made the copy fit)",
            clipped.text.contains(oldest)
        )
        assertTrue(
            "and the complete report is what the file is written from - the " +
                "Report's own text, not the clipped one",
            source(DIAGNOSTICS).contains("return Report(text, generatedAt, report.sections())")
        )
    }

    // ── T3: the tail survives - newest lines are what a diagnosis reads ───

    @Test
    fun `T3 the newest lines of the trimmed section survive`() {
        val clipped = DiagnosticsClipboard.clip(maximalReport(), FILE_NAME)
        assertTrue(
            "the newest guide-match row is still in the paste",
            clipped.text.contains(GUIDE_MATCH_NEWEST)
        )
        assertFalse(
            "while the oldest is gone",
            clipped.text.contains(GUIDE_MATCH_OLDEST)
        )
        assertTrue(
            "the section kept a usable chunk, not just its marker: " +
                "${clipped.bytes} bytes",
            clipped.bytes > DiagnosticsClipboard.BUDGET_BYTES / 2
        )
    }

    // ── T4: a report that already fits is copied verbatim ─────────────────

    @Test
    fun `T4 a short report copies verbatim, with no marker and no trimming`() {
        val sections = listOf(
            DiagnosticsSection(
                "header",
                protected = true,
                lines = listOf(
                    "KBStream diagnostics",
                    "generated: 2026-12-01 15:08:03",
                    "build: 0.9.610 (6496) sha a66d2b0f"
                )
            ),
            DiagnosticsSection(
                "perf",
                protected = false,
                lines = listOf("perf: samples=4 \u00b7 uptime=3m")
            )
        )
        val clipped = DiagnosticsClipboard.clip(sections, FILE_NAME)

        assertFalse("nothing needed trimming", clipped.trimmed)
        assertTrue(clipped.trimmedSections.isEmpty())
        assertEquals(
            "the text is the report's own text",
            DiagnosticsClipboard.fullText(sections),
            clipped.text
        )
        assertFalse("no marker", clipped.text.contains("trimmed"))
        assertTrue(clipped.bytes <= DiagnosticsClipboard.BUDGET_BYTES)
        assertEquals("and the KB figure is what the status would print", 1, clipped.trimmedKb)
    }

    // ── T5: the header is never trimmed ───────────────────────────────────

    @Test
    fun `T5 the header, the meters and the read-park block always survive`() {
        // A tiny budget forces every trimmable section to give way, so the
        // protected ones are proven protected rather than merely small.
        val clipped = DiagnosticsClipboard.clip(maximalReport(), FILE_NAME, budgetBytes = 4096)

        HEADER_LINES.forEach { line ->
            assertTrue("header line missing from the paste: $line", clipped.text.contains(line))
        }
        METER_LINES.forEach { line ->
            assertTrue("meter line missing from the paste: $line", clipped.text.contains(line))
        }
        PARK_LINES.forEach { line ->
            assertTrue("read-park line missing from the paste: $line", clipped.text.contains(line))
        }
        assertTrue(
            "the trimmer still bounded the text",
            clipped.bytes <= 4096
        )
    }

    @Test
    fun `T5b build marks the same blocks protected`() {
        val diagnostics = source(DIAGNOSTICS)
        listOf("\"header\"", "\"meters\"", "\"parks\"").forEach { section ->
            assertTrue(
                "$section must be declared protected in build()",
                diagnostics.contains("report.begin($section, protected = true)")
            )
        }
        assertTrue(
            "and the unbounded section is its own, so the trim lands there",
            diagnostics.contains("report.begin(\"guide-match\")")
        )
    }

    // ── the status line (F1's third case) ─────────────────────────────────

    @Test
    fun `a trimmed copy says copied, how big, and where the full report is`() {
        val at = 1_791_900_420_000L
        val status = DiagnosticsCapture.trimmedStatus(
            clipboardKb = 512,
            at = at,
            build = "0.9.610",
            file = File("/tmp", FILE_NAME)
        )
        assertTrue("it DID copy: $status", status.startsWith("copied (trimmed to "))
        assertTrue("the size is named: $status", status.contains("512 KB"))
        assertTrue("the full report is named: $status", status.contains(FILE_NAME))
        assertTrue(
            "the same time and build as an untrimmed copy: $status",
            status.contains(DiagnosticsCapture.timeOfDay(at)) &&
                status.contains("build 0.9.610")
        )
        assertFalse(
            "a trimmed copy is not a failure, so it must not read like one",
            status.contains("copy failed")
        )
    }

    // ── fixtures ──────────────────────────────────────────────────────────

    /**
     * A report at the field's size: the guide-match block filled past the
     * budget and every other section at its ring cap (F0's measurement).
     */
    private fun maximalReport(): List<DiagnosticsSection> = buildList {
        add(DiagnosticsSection("header", protected = true, lines = HEADER_LINES))
        add(section("local", "storage: code=126MB data=240MB cache=88MB"))
        add(section("guide", "guide: sources=3 channels=21400 programs=181000"))
        add(
            DiagnosticsSection(
                name = "guide-match",
                protected = false,
                lines = buildList {
                    add("guide-match: channels=21400 matched=4400 unmatched=17000")
                    add("guide-match by source: kanya=3100, locals=1200, rokus=100")
                    add("guide-match unmatched:")
                    add(GUIDE_MATCH_OLDEST)
                    repeat(GUIDE_MATCH_ROWS) { index ->
                        add(
                            "- Channel $index HD | tvg-id=ch$index.us | " +
                                "group=International Movies"
                        )
                    }
                    add(GUIDE_MATCH_NEWEST)
                }
            )
        )
        add(section("guide-plan", "guide plan: SCAN epg_programs"))
        add(section("events", "torbox: sources=12 hashed=11 torbox=9"))
        add(DiagnosticsSection("meters", protected = true, lines = METER_LINES))
        add(section("launch", "startup: cold=412ms warm=88ms"))
        add(section("surfaces", "cwload: cards=23 kept=21"))
        add(section("loads", "detail.load: paint=210ms tail=880ms"))
        add(section("poster", "poster: key=still fanart=hit"))
        add(section("session", "session: tt1 linked 2→3 handoff=2.1s"))
        add(section("tracker", "tracker: simkl write ok"))
        add(DiagnosticsSection("parks", protected = true, lines = PARK_LINES))
        add(section("perf", "perf\u00b7 home.load n=6 total=1200ms avg=200ms p95=410ms max=460ms"))
        add(section("frames", "frame: home p50=16 p95=33 missed16=4 missed33=0"))
        add(section("reveal", "reveal: season 2 fit delta=0"))
        add(section("errors", "recent errors (2):", "  15:07:02 [net] timeout"))
    }

    private fun section(name: String, vararg lines: String): DiagnosticsSection =
        DiagnosticsSection(name, protected = false, lines = lines.toList())

    private fun source(relative: String): String {
        var root: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (root != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(root, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            root = root.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        const val FILE_NAME = "kbstream-diagnostics-20261201-150803.txt"

        /** Enough rows to reproduce the field's 1.5 MB at this row length. */
        const val GUIDE_MATCH_ROWS = 19_000

        const val GUIDE_MATCH_OLDEST =
            "- OLDEST unmatched row | tvg-id=oldest.us | group=International Movies"
        const val GUIDE_MATCH_NEWEST =
            "- NEWEST unmatched row | tvg-id=newest.us | group=International Movies"

        val HEADER_LINES = listOf(
            "KBStream diagnostics",
            "generated: 2026-12-01 15:08:03",
            "build: 0.9.610 (6496) sha a66d2b0f",
            "device: Amazon AFTKA · Android 9 (SDK 28) · fireTV=true",
            "profile: Dad (p-dad) · kids=false"
        )

        val METER_LINES = listOf(
            "api: total=214 tmdb=88 simkl=64 trakt=30 mdblist=20",
            "tmdb.leg: detail=54 images=12 rail=22",
            "simkl.leg: cwFetch=18 cwPages=6 scrobble=4",
            "simkl day: 214/1200 requests \u00b7 resets in 5h 12m"
        )

        val PARK_LINES = listOf(
            "simkl completion: queue=3 parked 12min (429 DAILY)",
            "simkl read-park: parked 23min (429 DAILY) \u00b7 until 15:31",
            "trakt completion: queue depth 0",
            "mdblist completion: queue depth 0"
        )
    }
}
