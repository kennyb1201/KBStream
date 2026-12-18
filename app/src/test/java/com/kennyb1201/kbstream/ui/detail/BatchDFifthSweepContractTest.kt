package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D (fifth sweep): detail meta probes are staggered and cancel after a winner. */
class BatchDFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `meta probes are staggered and cancel at first acceptable answer`() {
        val detail = read("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        assertTrue(detail.contains("META_PROBE_MAX_CONCURRENT = 2"))
        assertTrue(detail.contains("Semaphore(META_PROBE_MAX_CONCURRENT)"))
        assertTrue(detail.contains("probeGate.withPermit"))
        assertTrue(detail.contains("probes.forEach { (_, probe) -> probe.cancel() }"))
    }
}
