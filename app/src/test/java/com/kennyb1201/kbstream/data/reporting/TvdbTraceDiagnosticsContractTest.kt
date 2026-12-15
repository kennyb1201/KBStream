package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TVDB episode-order lines in COPY DIAGNOSTICS (F0, follow-up 3).
 *
 * The field report was a picker that showed nothing and a paste with no TVDB
 * line in it: the F0 diagnostics lines went to logcat only, and a paste carries
 * no logcat. These pins hold that every `tvdb.orders` writer (the repository
 * for a series, the ViewModel for the opens that never reach it) and the login
 * line go into the ring [Diagnostics] prints, that an empty ring adds nothing to
 * a report, and that no line can carry a key, a PIN or a digest.
 */
class TvdbTraceDiagnosticsContractTest {

    private val diagnostics by lazy { source(DIAGNOSTICS) }
    private val repository by lazy { source(TVDB_ORDER_REPOSITORY) }
    private val detailVm by lazy { source(DETAIL_VIEW_MODEL) }
    private val client by lazy { source(TVDB_API_CLIENT) }
    private val trace by lazy { source(TRACE) }

    @After
    fun tearDown() {
        TvdbTrace.reset()
    }

    // ── The ring ───────────────────────────────────────────────────────────

    @Test
    fun `seventeen notes keep the last sixteen, oldest first`() {
        (1..17).forEach { TvdbTrace.note("tvdb.orders line $it") }

        val lines = TvdbTrace.lines()
        assertEquals("sixteen lines, not eight", 16, lines.size)
        assertEquals("tvdb.orders line 2", lines.first())
        assertEquals("tvdb.orders line 17", lines.last())
    }

    @Test
    fun `a trim and a blank note cannot waste a line`() {
        TvdbTrace.note("  tvdb.orders configured=yes key=builtin  ")
        TvdbTrace.note(" ")

        assertEquals(listOf("tvdb.orders configured=yes key=builtin"), TvdbTrace.lines())
    }

    @Test
    fun `the ring is DetailTrace's shape and nothing in production clears it`() {
        assertTrue(
            "the same bounded ring as the other traces",
            trace.contains("private const val MAX_LINES = 16") &&
                trace.contains(
                    "synchronized(lock) { lines = (lines + trimmed).takeLast(MAX_LINES) }"
                ) &&
                trace.contains("fun note(line: String)") &&
                trace.contains("fun lines(): List<String>")
        )
        assertEquals(
            "only reset() empties it: the report is taken from Settings AFTER the repro",
            0,
            occurrences(diagnostics, "TvdbTrace.reset(") +
                occurrences(repository, "TvdbTrace.reset(") +
                occurrences(detailVm, "TvdbTrace.reset(") +
                occurrences(client, "TvdbTrace.reset(")
        )
    }

    // ── The writers ────────────────────────────────────────────────────────

    @Test
    fun `the repository and the ViewModel put the tvdb orders line into the ring`() {
        assertTrue(
            "the repository notes the same line it logs",
            repository.contains("TvdbTrace.note(line)") &&
                repository.contains("Log.i(TAG, line)")
        )
        assertTrue(
            "the ViewModel notes the opens that never reach the repository",
            detailVm.contains("TvdbTrace.note(line)") &&
                detailVm.contains("Log.i(\"TvdbOrders\", line)")
        )
        assertTrue(
            "the login line (leg and fallback) travels too",
            client.contains("TvdbTrace.note(loginLine)") &&
                client.substringAfter("val token = (outcome as? LoginOutcome.Token)?.value")
                    .substringBefore("if (token.isNullOrEmpty())")
                    .contains("loginLine")
        )
    }

    @Test
    fun `no line in the ring can carry a key, a PIN or a digest`() {
        listOf("repository" to repository, "detailVm" to detailVm, "client" to client)
            .forEach { (name, src) ->
                val noteLine = src.substringAfter("TvdbTrace.note(").substringBefore("\n")
                listOf("apiKey", "pin", "fingerprint", "credentials").forEach { forbidden ->
                    assertFalse(
                        "$name: the noted line must not carry '$forbidden': $noteLine",
                        noteLine.contains(forbidden)
                    )
                }
            }
    }

    // ── The report ─────────────────────────────────────────────────────────

    @Test
    fun `the paste prints the tvdb ring after detail and before loads`() {
        val detail = diagnostics.indexOf("DetailTrace.lines().forEach { report.appendLine(\"detail: \$it\") }")
        val block = diagnostics.indexOf("TvdbTrace.lines().forEach { report.appendLine(it) }")
        val loads = diagnostics.indexOf("report.begin(\"loads\")")
        assertTrue("the detail block exists", detail >= 0)
        assertTrue("the tvdb block follows it", block > detail)
        assertTrue("and precedes the loads block", loads > block)
        assertTrue(
            "its own section, with the lines verbatim (they already start with tvdb)",
            diagnostics.contains("report.begin(\"tvdb\")")
        )
    }

    @Test
    fun `an empty ring adds nothing to a report`() {
        assertEquals("the ring starts empty", emptyList<String>(), TvdbTrace.lines())
        val block = diagnostics.substringAfter("if (TvdbTrace.lines().isNotEmpty()) {")
            .substringBefore("// What the review rail's two legs last did")
        assertTrue(
            "the block is conditional on a non-empty ring, so a paste with no TVDB read " +
                "has no TVDB heading",
            block.contains("report.begin(\"tvdb\")") &&
                block.contains("TvdbTrace.lines().forEach { report.appendLine(it) }") &&
                !diagnostics.contains("report.appendLine(\"tvdb:")
        )
    }

    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    if (file.isFile) return file.readText()
                    throw AssertionError("source missing: ${file.absolutePath}")
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val REPORTING = "com/kennyb1201/kbstream/data/reporting/"
        const val TRACE = "${REPORTING}TvdbTrace.kt"
        const val DIAGNOSTICS = "${REPORTING}Diagnostics.kt"
        const val TVDB_ORDER_REPOSITORY =
            "com/kennyb1201/kbstream/data/tvdb/TvdbOrderRepository.kt"
        const val TVDB_API_CLIENT = "com/kennyb1201/kbstream/data/tvdb/TvdbApiClient.kt"
        const val DETAIL_VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
    }
}
