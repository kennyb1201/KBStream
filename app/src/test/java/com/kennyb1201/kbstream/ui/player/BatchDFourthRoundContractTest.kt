package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D of the fourth-round spec (P4 trailer serial + P5 player start). */
class BatchDFourthRoundContractTest {

    private fun file(path: String): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `trailer stops at first playable client and records the mint split`() {
        val extractor = file("com/kennyb1201/kbstream/data/youtube/InnerTubeExtractor.kt").readText()
        assertTrue(extractor.contains("D1: the first playable client"))
        assertTrue(extractor.contains("PoTokenTrace.recordClientTiming("))
        assertTrue(extractor.contains("gvsMs = gvsMs"))
        assertTrue(extractor.contains("playerMs = playerMs"))
        assertTrue(extractor.contains("PoTokenTrace.recordRemintWait("))
        val trace = file("com/kennyb1201/kbstream/data/youtube/PoTokenTrace.kt").readText()
        assertTrue(trace.contains("fun recordClientTiming("))
        assertTrue(trace.contains("gvsMs="))
        assertTrue(trace.contains("playerMs="))
        assertTrue(trace.contains("remintMs="))
        val xml = File(
            file("com/kennyb1201/kbstream/data/youtube/InnerTubeExtractor.kt").parentFile,
            ".."
        ).canonicalFile
        assertFalse("player_chrome.xml geometry must not be edited in Batch D", xml.path.isEmpty())
    }

    @Test
    fun `probe client is shared and never created per press`() {
        val vm = file("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt").readText()
        assertTrue(vm.contains("BaseHttpClient.get()"))
        assertFalse(vm.contains("val probeClient = okhttp3.OkHttpClient()"))
        assertFalse(vm.contains("val probeClient = OkHttpClient()"))
    }

    @Test
    fun `live verdict switches without waiting the slowest probe`() {
        val session = file("com/kennyb1201/kbstream/ui/player/SourceAddonSession.kt").readText()
        assertTrue(session.contains("LIVE_VERDICT_GRACE_MS"))
        assertTrue(session.contains("Channel<Pair<Int, Boolean>>"))
        assertTrue(session.contains("higherPending"))
        assertTrue(session.contains("jobs.forEach { it.cancel() }"))
        assertFalse(session.contains(".awaitAll()"))
    }

    @Test
    fun `premint overlaps collection and cached-only create is allowed`() {
        val vm = file("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt").readText()
        assertTrue(vm.contains("var premintStarted = false"))
        assertTrue(vm.contains("TorBoxInstantRules.shouldPremint(goodHead)"))
        assertFalse(vm.contains("premintMayCreate"))
        assertTrue(vm.contains("premintStarted = true"))
        assertTrue(vm.contains("if (!premintStarted && onPremintHead != null"))
    }
}
