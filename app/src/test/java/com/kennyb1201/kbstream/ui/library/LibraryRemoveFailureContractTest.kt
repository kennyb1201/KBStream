package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A refused remote removal is reported, and the row stays (spec 2026-11-30,
 * audit L2).
 *
 * The bug these pin: every remote branch of `removeItem` logged a failure and
 * then filtered the row out of the canonical anyway, so a refused removal looked
 * successful - the title silently came back on the next refresh with nothing
 * said, and there was no message to tell the viewer the service had not agreed.
 * The feedback channel exists and every sibling list write uses it
 * (`noteListAction` → the list-action toast); `removeItem` never called it.
 *
 * One rule for every awaitable leg: the row leaves the screen only when the
 * service said it left. The MDBList leg cannot await its remove (the mirror is
 * fire-and-forget by design), so it drops the row optimistically and reports a
 * late refusal - never silence.
 */
class LibraryRemoveFailureContractTest {

    private val vm = source(VIEW_MODEL)
    private val mirror = source(MIRROR)
    private val body = block(vm, "fun removeItem(")

    /** One `when` branch of `removeItem`: its marker up to the next source marker. */
    private fun branch(marker: String): String {
        val from = body.indexOf(marker)
        require(from >= 0) { "missing branch: $marker" }
        val next = body.indexOf("LibrarySource.", from + marker.length)
        return body.substring(from, if (next > from) next else body.length)
    }

    @Test
    fun `every awaitable remote removal keeps its row when the service refuses`() {
        listOf(
            "LibrarySource.TRAKT_LIST ->",
            "LibrarySource.TRAKT_WATCHLIST ->",
            "LibrarySource.BINGECAT_LIST ->",
            "LibrarySource.BINGECAT_WATCHLIST ->",
            "LibrarySource.SIMKL_WATCHLIST ->"
        ).forEach { marker ->
            val slice = branch(marker)
            assertTrue(
                "$marker must run through the reporting removal, not the log-only one",
                slice.contains("remoteRemove(item) {")
            )
            assertTrue(
                "$marker must leave the row where it is when the service refused it",
                slice.contains("if (!removed) return@launch")
            )
            assertTrue(
                "$marker must reach the canonical filter only AFTER that guard - the " +
                    "old order dropped the row whether or not the remove landed",
                slice.indexOf("if (!removed) return@launch") in
                    0 until slice.indexOf("canonical")
            )
            assertTrue(
                "$marker keeps today's behaviour on success",
                slice.contains("pushDisplay()") || slice.contains("recomputeAll()")
            )
        }
    }

    @Test
    fun `a refused removal says so through the channel every list write uses`() {
        val helper = block(vm, "private suspend fun remoteRemove(")
        assertTrue(
            "the log line stays - it is the diagnostic, not the only signal",
            helper.contains("Log.w(TAG,")
        )
        assertTrue(
            "and a refusal is reported, cancellation is not: the check is on a " +
                "FAILED result, which runCatchingCancellable only produces for a real fault",
            helper.contains("if (result.isFailure) reportRemoveRefused(item)") &&
                helper.contains("return result.isSuccess")
        )

        val report = block(vm, "private fun reportRemoveRefused(")
        assertTrue(
            "the toast is noteListAction - the list-action message create/rename/delete use",
            report.contains("noteListAction(")
        )
        assertTrue(
            "with the copy pattern of those (the title, and the list or its service)",
            report.contains("R.string.library_remove_refused") &&
                report.contains("item.title") &&
                report.contains("from")
        )
        assertTrue(
            "the refused-removal copy keeps the title and source placeholders",
            strings().contains("Couldn\\'t remove \\\"%1\$s\\\" from %2\$s.")
        )
    }

    @Test
    fun `a cancelled removal neither filters the row nor toasts`() {
        val helper = block(vm, "private suspend fun remoteRemove(")
        assertTrue(
            "runCatchingCancellable rethrows CancellationException, so a cancelled " +
                "remove never reaches the failure branch",
            helper.contains("runCatchingCancellable {")
        )
        assertFalse(
            "a plain runCatching would turn cancellation into a 'failed removal' toast",
            body.contains("runCatching {")
        )
    }

    @Test
    fun `the MDBList leg reports a late refusal instead of dying in a log line`() {
        val mdb = branch("LibrarySource.MDBLIST_LIST ->")
        assertTrue(
            "the mirror's fire-and-forget remove gets a failure callback",
            mdb.contains("onFailure = { viewModelScope.launch { reportRemoveRefused(item) } }")
        )
        assertTrue(
            "the row still drops optimistically - the call returns before the network - " +
                "and the report is what makes that honest",
            mdb.contains("canonicalListItems = canonicalListItems.filter") &&
                mdb.contains("pushDisplay()")
        )

        val remove = block(mirror, "fun removeFromMdbList(")
        assertTrue(
            "the mirror's caller can hear about it",
            remove.contains("onFailure: (() -> Unit)? = null")
        )
        assertTrue(
            "the log line runs first, then the callback, contained so it cannot take " +
                "the mirror scope down",
            remove.indexOf("Log.e(TAG, \"mdblist removeFromList failed") in
                0 until remove.indexOf("runCatching { onFailure?.invoke() }")
        )
    }

    @Test
    fun `the local branches are untouched by the refusal rule`() {
        listOf("LibrarySource.LOCAL ->", "LibrarySource.LOCAL_LIST ->").forEach { marker ->
            assertFalse(
                "$marker has no remote refusal to report - it either applied or it did not",
                branch(marker).contains("reportRemoveRefused")
            )
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────

    private fun block(source: String, declaration: String): String {
        val at = source.indexOf(declaration)
        require(at >= 0) { "missing: $declaration" }
        val bodyStart = source.indexOf("{", at)
        require(bodyStart > at) { "no body: $declaration" }
        var depth = 0
        for (i in bodyStart until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(at, i + 1)
                }
            }
        }
        error("unbalanced: $declaration")
    }

    private fun source(relative: String): String {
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
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }

    private fun strings(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("app", "").forEach { prefix ->
                val candidate = File(
                    dir,
                    if (prefix.isEmpty()) "src/main/res/values/strings.xml"
                    else "app/src/main/res/values/strings.xml"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("strings.xml not found above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val VIEW_MODEL = "ui/library/LibraryViewModel.kt"
        const val MIRROR = "data/library/LibraryMirror.kt"
    }
}
