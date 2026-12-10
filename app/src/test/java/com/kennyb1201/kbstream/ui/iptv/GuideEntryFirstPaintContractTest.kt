package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide entry's first paint is the viewport's rows, not the last channel's
 * answer (spec 2026-12-09, F1).
 *
 * Kenny's 18:02 paste on the main profile reads `guide.entry=7.7s` with
 * `query=3.5s` and `grid=2.6s`. One entry read every channel it was asked for
 * and published when the LAST of them answered, so the rows above the fold
 * waited on the slowest channel's query and resolve - work the rows in hand had
 * already finished. The read is now a head chunk that publishes, then a tail
 * chunk behind it.
 *
 * [GuideEntryFirstPaintTest] pins the split itself. This pins the wiring a pure
 * test cannot see: that the head is read and published before the tail is asked
 * for, that each chunk marks only its own channels (so a failed tail is still
 * read again), and that the merge is the one that never blanks a row - the
 * "no visible content/order/badge/count change" half of the spec.
 */
class GuideEntryFirstPaintContractTest {

    private val viewModel: String by lazy { normalized(stripComments(source(VIEW_MODEL))) }

    private val split: String by lazy {
        source("com/kennyb1201/kbstream/data/iptv/GuideEntryFirstPaint.kt")
    }

    /** The window request's own body, and nothing else in the ViewModel. */
    private val request: String by lazy {
        viewModel.substringAfter("fun requestGuideGridWindow(")
            .substringBefore("private fun gridWindowKey(")
    }

    @Test
    fun `the viewport's rows are read and published before the rest is asked for`() {
        assertTrue(
            "the request is cut into a head and a tail",
            request.contains(
                "val (headIds, restIds) = GuideEntryFirstPaint.split(missing.map { it.id })"
            )
        )
        assertTrue(
            "and both are read in that order",
            request.contains("listOf(headIds, restIds).forEach { chunkIds ->")
        )
        assertEquals(
            "one read call, used twice - never two code paths to keep in step",
            1,
            Regex(Regex.escape("repository.loadGuideGridWindow(")).findAll(request).count()
        )
        val read = request.indexOf("repository.loadGuideGridWindow(")
        val publish = request.indexOf("publishGridPrograms(")
        assertTrue("the chunk is read", read >= 0)
        assertTrue(
            "and its answer is published inside the same chunk, so the head's rows " +
                "are on screen before the tail is asked for",
            publish > read
        )
    }

    @Test
    fun `each chunk answers for its own channels only`() {
        assertTrue(
            "the head's success marks the head's keys",
            request.contains(
                "chunk.forEach { gridWindowReads += gridWindowKey(it.id, windowStart, windowEnd) }"
            )
        )
        assertFalse(
            "the old all-at-once marking would mark a tail that never answered, " +
                "which is the blank row that never heals",
            request.contains("missing.forEach { gridWindowReads")
        )
        assertTrue(
            "both the success and the failure arm publish the merge for the chunk " +
                "they actually asked about",
            Regex(Regex.escape("requestedIds = chunkKeyIds,")).findAll(request).count() == 2
        )
        assertTrue(
            "and the chunk stops being 'loading' when its own read settles, so the " +
                "rows behind the head keep their loading cue until they answer",
            request.contains(
                "_gridLoadingChannelIds.value = _gridLoadingChannelIds.value - chunkKeyIds"
            )
        )
    }

    @Test
    fun `the entry trace still reports the first rows, and the merge still never blanks`() {
        assertTrue(
            "a chunk that carries programs closes the entry leg",
            request.contains("GuideEntryTrace.onFirstRows(")
        )
        assertTrue(
            "a success merges over what the rows hold",
            request.contains("existing = _gridPrograms.value,") &&
                request.contains("loaded = loaded,")
        )
        assertTrue(
            "and a failure merges an empty answer over them rather than clearing them",
            request.contains("loaded = emptyMap(),")
        )
    }

    @Test
    fun `the head is a documented prefix, not a sample`() {
        assertTrue(
            "the constant is one place",
            split.contains("const val HEAD_CHANNELS = 8")
        )
        assertTrue(
            "and it says why a prefix is the right shape",
            split.contains("deliberately a PREFIX, not a sample")
        )
        assertTrue(
            "the split keeps the input's order",
            split.contains("channelIds.take(size) to channelIds.drop(size)")
        )
    }

    private fun source(relativePath: String): String =
        File(findMainSourceRoot(), relativePath).readText()

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    return candidate
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt"
    }
}
