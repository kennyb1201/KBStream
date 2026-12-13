package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `cw.skip` at every LOCAL gate that keeps a show off Continue Watching.
 *
 * F5 of the CW unmark spec added the line for one site - the tracker card this
 * pass can prove is finished - and the field report of 2026-12-13 showed the
 * gap that left: the same four causes looked identical from a paste, because
 * the other three gates dropped a card and wrote nothing.
 *
 * The rule this pins is coverage, not wording: each local gate that removes a
 * card names it, and one helper does the naming so the lines cannot drift.
 */
class CwSkipGatesContractTest {

    private val root: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String =
        File(root, path).readText()

    private val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")

    @Test
    fun `every local gate names what it dropped`() {
        // Each gate passes its own reason word, so a paste can tell a kids gate
        // from a dismissal from a just-completed drop.
        assertTrue(
            "the kids gate names its drops",
            home.contains("noteCwSuppressed(kidsSafe, items, \"kids-mode\")")
        )
        assertTrue(
            "the dismissals gate names its drops",
            home.contains("noteCwSuppressed(filtered, profileSafe, \"dismissed\")")
        )
        assertTrue(
            "the just-completed gate names its drops, on both of its exits",
            home.contains("noteCwSuppressed(kept, profileSafe, \"just-completed\")") &&
                home.contains("noteCwSuppressed(kept, filtered, \"just-completed\")")
        )
        assertTrue(
            "the superseded resume row gate names itself too",
            home.contains("reason=superseded-resume-row")
        )
    }

    @Test
    fun `the naming helper is one place and is bounded`() {
        assertTrue(
            "one helper turns a before/after pair into lines",
            home.contains("private fun noteCwSuppressed(")
        )
        assertTrue(
            "it compares ids, so a reordered list is not a drop",
            home.contains("val keptIds = kept.mapTo(HashSet(kept.size)) { it.id }")
        )
        assertTrue(
            "and it is capped, so a kids profile cannot push the loads out of the ring",
            home.contains("private const val MAX_CW_SKIP_LINES = 6") &&
                home.contains(".take(MAX_CW_SKIP_LINES)")
        )
        assertTrue(
            "the lines go through the existing trace",
            home.contains("CwLoadTrace.noteSkip(")
        )
    }
}
