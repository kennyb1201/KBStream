package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.player.HostFailureMemory
import com.kennyb1201.kbstream.ui.player.MpvHostTally
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F3 of the 2026-12-16 spec: add-on first-try completion. */
class FirstTryCompletionTest {

    @After
    fun tearDown() {
        HostFailureMemory.clear()
    }

    private fun row(url: String, name: String = "HDHub") =
        Stream(url = url, title = "1080p", name = name)

    @Test
    fun `recently failed family demotes within tier and never crosses language`() {
        HostFailureMemory.clear()
        HostFailureMemory.noteFailure("cdn.bad.example", null, 0L)
        val failed = row("https://cdn.bad.example/a.mkv")
        val good = row("https://good.example/b.mkv")
        val englishRs = StreamRanker.rank(listOf(failed, good), preferredLanguage = "en")
        assertEquals("good.example", englishRs.first().urlHostForTest())

        // A foreign row never jumps above an English failed row: the language
        // tier is above the failure demotion.
        val foreign = Stream(url = "https://foreign.example/c.mkv", title = "1080p DUBBED PL", name = "HDHub")
        val withForeign = StreamRanker.rank(listOf(failed, foreign), preferredLanguage = "en")
        assertEquals(
            "demotion never crosses the language tier",
            "cdn.bad.example",
            withForeign.first().urlHostForTest()
        )
    }

    @Test
    fun `failure memory remembers working engine and success clears the stamp`() {
        HostFailureMemory.clear()
        HostFailureMemory.noteFailure("cdn.bad.example", "mpv", 1_000L)
        assertEquals("mpv", HostFailureMemory.failedEngineFor("nexus.cdn.bad.example"))
        HostFailureMemory.noteSuccess("nexus.cdn.bad.example", "exo", 2_000L)
        assertEquals("exo", HostFailureMemory.workedEngineForUrl("https://other.cdn.bad.example/x"))
        assertFalse(HostFailureMemory.recentlyFailed("x.cdn.bad.example", 2_001L))
        HostFailureMemory.noteFailure("cdn.bad.example", "exo", 3_000L)
        assertTrue(HostFailureMemory.recentlyFailed("x.cdn.bad.example", 3_001L))
    }

    @Test
    fun `multi label public suffixes keep their service label`() {
        assertEquals("example.co.uk", MpvHostTally.registrableDomain("edge.cdn.example.co.uk"))
        assertEquals("tb-cdn.io", MpvHostTally.registrableDomain("nexus-1.snam.tb-cdn.io"))
    }

    @Test
    fun `hash head stays held while debrid is outstanding and fast clock respects it`() {
        assertTrue(
            AutoplayDebridWait.holdOpen(
                debridOutstanding = 1,
                hasDebridHead = true,
                headIsProbed = false
            )
        )
        val root = findSourceRoot()
        fun src(rel: String) = File(root, rel).readText()
        val vm = src("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
        assertTrue(vm.contains("val fastNow = headReleases && headLive &&"))
        assertTrue(vm.contains("SourceAddonSession"))
        assertTrue(vm.contains("rangedGetServable("))
        assertTrue(vm.contains("probe = probeVerdictWord"))
        assertTrue(vm.contains("family = probeFamilyWord"))
        assertTrue(vm.contains("demoted = demotedByMemory"))
        val engine = src("com/kennyb1201/kbstream/data/player/PlayerEngine.kt")
        assertTrue(engine.contains("workedEngineForUrl("))
        val diag = src("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diag.contains("HostFailureMemory.statusLine("))
    }

    private fun Stream.urlHostForTest(): String? =
        url?.substringAfter("://")?.substringBefore('/')

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
