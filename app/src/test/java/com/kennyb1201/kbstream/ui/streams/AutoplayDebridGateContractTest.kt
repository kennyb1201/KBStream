package com.kennyb1201.kbstream.ui.streams

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fast-good window's debrid gate, where pure tests cannot reach it
 * (spec 2026-12-10, F1-F3).
 *
 * The rules are pinned in AutoplayFastGraceTest and DebridAddonsTest. What is
 * left is the shape of the wiring: the collection knows which add-ons are
 * debrid-capable (from every name an install holds), re-reads what is still
 * outstanding on each pass, hands both facts to the pure rule, and reports which
 * class of row opened the window.
 */
class AutoplayDebridGateContractTest {

    private val viewModel: String by lazy { read(VIEW_MODEL) }

    private fun slice(from: String, to: String): String =
        viewModel.substringAfter(from).substringBefore(to)

    @Test
    fun `the press knows which add-ons can answer with a debrid row`() {
        val fetch = slice("private suspend fun fetch(", "val results: List<AddonLoadResult>")
        assertTrue(
            "the set is built from the press's own enabled stream add-ons",
            fetch.contains("streamAddons.indices.filterTo(mutableSetOf())")
        )
        assertTrue(
            "every name the install holds is asked, so a rename cannot hide the family",
            fetch.contains("DebridAddons.isDebridCapable(addon.id, addon.name, addon.customName)")
        )
        assertTrue(
            "spec 2026-12-11, F2: the family is the fact, not THIS profile's TorBox " +
                "key - AIOStreams may serve debrid from an account inside itself, and " +
                "a key on another profile is invisible here",
            fetch.contains("if (firstResultGraceMs != null) {") &&
                !fetch.contains("firstResultGraceMs != null && hasDebridServiceConfigured()")
        )
    }

    @Test
    fun `the collection re-reads what is still out on every pass`() {
        val loop = slice("while (collected.size < streamAddons.size) {", "if (next == null) {")
        assertTrue(
            "an answer on this pass removes its add-on from the count",
            loop.contains("val debridOutstandingNow = debridOutstanding(debridCapable, collected)")
        )
        assertTrue(
            "and the pure rule is asked with it, so an HTTP row cannot close the window early",
            loop.contains("debridOutstandingNow,") &&
                loop.contains("debridAddons")
        )
    }

    @Test
    fun `the rule is handed the same debrid facts the ranker gets`() {
        val body = slice("private fun goodEnoughHead(", "private fun headPick(")
        assertTrue(
            "the add-on of each row is the one the answer carried, not text re-derived",
            body.contains("addonOf = addonOfCollected(collected)")
        )
        assertTrue(
            "and the debrid-backed set is the ranker's own",
            body.contains("debridAddons = debridAddons")
        )
        assertTrue(
            "the outstanding count travels with the hand",
            body.contains("debridOutstanding = debridOutstanding")
        )
        assertFalse(
            "a plain string compare in the collection loop would be a second opinion",
            viewModel.contains("addon.name == \"AIOStreams\"") ||
                viewModel.contains("addon.id == \"aiostreams\"")
        )
    }

    @Test
    fun `the report names the class that opened the window and what was still out`() {
        val loop = slice("while (collected.size < streamAddons.size) {", "outcomes.close()")
        assertTrue(
            "the class is read through the same pure function the rule decided with",
            loop.contains("fastHeadKind = fastHeadClass(collected, goodHead, debridAddons)")
        )
        assertTrue(
            "and the line carries both new words",
            loop.contains("fastHead = fastHeadKind") &&
                loop.contains("debridOutstanding = debridOutstanding(debridCapable, collected)")
        )
        val quality = read("com/kennyb1201/kbstream/domain/streamengine/AutoPlayQuality.kt")
        assertTrue(
            "a paste can tell an HTTP close with debrid still out from a proper one",
            quality.contains("fastHead=\$fastHead debridOutstanding=\$debridOutstanding")
        )
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/$path")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $path")
    }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
    }
}
