package com.kennyb1201.kbstream.data.youtube

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The warm-page guard for ANDROID-1Z (Fire Stick ANR: 22 Chromium frames on the
 * main thread, 23 MiB free of 384 MiB, GC thrashing).
 *
 * The rule is that the warm PROCESS is the asset and the warm DOCUMENT is the
 * cost. A WebView may stay; a live YouTube player document may not outlive the
 * mint that loaded it, and no page is created into a heap that is already short.
 *
 * The heap verdict is pure and is checked here. The park and expiry wiring
 * cannot run without a WebView, so it is pinned at the source, the same way the
 * held-pin and delete-order pins are.
 */
class WarmPageLifecycleTest {

    /**
     * Reads a source file from whichever directory the test runs in (Gradle uses
     * the module, the local harness the repo root).
     */
    private fun readSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun minterSource(): String =
        readSource(
            "app/src/main/java/com/kennyb1201/kbstream/data/youtube/WebViewPoTokenProvider.kt"
        )

    @Test
    fun `the anr's own heap refuses a speculative page`() {
        val free = 23L * 1024 * 1024
        val max = 384L * 1024 * 1024
        assertFalse(
            "6% free is the state the freeze recorded: no new renderer",
            WebViewPoTokenMinter.heapAllowsWarm(free, max)
        )
    }

    @Test
    fun `a roomy heap still warms`() {
        val max = 512L * 1024 * 1024
        assertTrue(
            "a third of the heap free is plenty",
            WebViewPoTokenMinter.heapAllowsWarm(max / 3, max)
        )
        assertTrue(
            "an unknown ceiling cannot refuse anything",
            WebViewPoTokenMinter.heapAllowsWarm(1L, 0L)
        )
    }

    @Test
    fun `both the mint and the warm park the document they loaded`() {
        val source = minterSource()
        val parks = Regex("""mintOn\([^)]*\)\s*\.also \{ parkPage\(page\) \}""")
            .findAll(source)
            .count()
        assertTrue(
            "park after the mint AND after the pre-warm, not only on cancellation",
            parks >= 2
        )
    }

    @Test
    fun `an unused page expires, and expiry is rescheduled on each use`() {
        val source = minterSource()
        assertTrue(
            "a one-minute idle clock",
            source.contains("WARM_IDLE_TTL_MS = 60_000L")
        )
        assertTrue(
            "rescheduled on every use, so the clock starts at the last mint",
            source.contains("private fun noteUse()")
        )
        assertTrue(
            "and the expiry releases the page",
            source.contains("expired")
        )
    }

    @Test
    fun `the trim release happens at running low`() {
        val app = readSource("app/src/main/java/com/kennyb1201/kbstream/MainApplication.kt")
        val index = app.indexOf("PoTokens.releaseWarm()")
        assertTrue("the release is still called", index > 0)
        val guardStart = app.lastIndexOf("TRIM_MEMORY_RUNNING_LOW", index)
        assertTrue(
            "and the level above it is LOW: CRITICAL is too late on a Stick",
            guardStart > 0
        )
    }
}
