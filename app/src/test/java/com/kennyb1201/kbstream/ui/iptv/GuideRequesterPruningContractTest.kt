package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A guide focus requester lives exactly as long as the node it belongs to
 * (2026-12-07).
 *
 * The TCL paste carried the cost of the old shape:
 *
 *  - grid handoff channel-right row=3 cell=cell|tvg:wsazdt.us|… onScreen=true requester=true direct=false
 *
 * `requester=true` was read off the map and was wrong: the cell had been dropped
 * from the row's composed slice, its node was gone, and the ask returned false -
 * so a press that should have landed in the same frame fell through to the
 * pending landing (a row scroll plus frame-by-frame retries), where the next
 * press cancelled it. The maps were written during composition and never cleaned.
 *
 * What this pins is the shape that fixes it: every requester is filed by a
 * composition that takes it back out when it leaves, conditionally on the entry
 * still being that requester, so a recycled node can never answer for a live one.
 */
class GuideRequesterPruningContractTest {

    private val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")

    @Test
    fun `the registration is disposed with its node`() {
        assertTrue(
            "a single registration helper, filed on compose and removed on dispose",
            grid.contains("private fun RegisterGridRequester(")
        )
        assertTrue(
            "and the removal is conditional: a replacement under the same key must " +
                "survive the old node's disposal",
            grid.contains(
                "requesters[key] = requester\n" +
                    "        onDispose {\n" +
                    "            if (requesters[key] === requester) requesters.remove(key)\n"
            )
        )
    }

    @Test
    fun `every map the grid asks is filed that way`() {
        val callSites = Regex(
            "^\\s+RegisterGridRequester\\(",
            RegexOption.MULTILINE
        ).findAll(grid).count()
        assertEquals(
            "three call sites - the channel column, the cells and the sidebar - and " +
                "no fourth map with its own rules",
            callSites,
            3
        )
        assertTrue(
            "the channel row files its own requester",
            grid.contains("RegisterGridRequester(channelRequesters, row.channelKey, rowRequester)")
        )
        assertTrue(
            "so does every cell, inside the same key() the node is composed in",
            grid.contains("RegisterGridRequester(requesters, cell.id, cellRequester)")
        )
        assertTrue(
            "and every group row",
            grid.contains("RegisterGridRequester(requesters, label, requester)")
        )
    }

    @Test
    fun `no requester is filed during composition any more`() {
        assertFalse(
            "the shape that outlived its node: a requester created and filed in one " +
                "remember, with nothing to remove it",
            grid.contains("FocusRequester().also {")
        )
        assertTrue(
            "the call sites hand the remembered requester to the node unchanged",
            grid.contains("requester = rowRequester,") &&
                grid.contains("requester = cellRequester,")
        )
    }

    @Test
    fun `the data prune is still there for ids that leave the rows`() {
        assertTrue(
            "an id the rows no longer carry is dropped even if its node had no " +
                "disposal to run",
            grid.contains("cellRequesters.keys.retainAll(liveCells)") &&
                grid.contains("channelRequesters.keys.retainAll(rows.mapTo(HashSet())") &&
                grid.contains("sidebarRequesters.keys.retainAll(groups.toHashSet())")
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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
