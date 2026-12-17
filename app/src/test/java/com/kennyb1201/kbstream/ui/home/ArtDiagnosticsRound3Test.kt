package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3, Batch D F4.1 (spec 2026-12-17). */
class ArtDiagnosticsRound3Test {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `write-through diagnostics counters are recorded and printed`() {
        val art = source("com/kennyb1201/kbstream/ui/components/GlobalLandscapeArt.kt")
        assertTrue(art.contains("PerfTrace.recordCount("))
        assertTrue(art.contains("\"home.artDiskWrites\""))
        assertTrue(art.contains("\"home.artDiskWriteFail\""))
        val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("diskWrites=\${PerfTrace.count(\"home.artDiskWrites\")}"))
        assertTrue(
            diagnostics.contains("diskWriteFail=\${PerfTrace.count(\"home.artDiskWriteFail\")}")
        )
        assertTrue(diagnostics.contains("diskRows=\$diskRows"))
        assertTrue(diagnostics.contains("countJsonCacheRowsByPrefix("))
        val tmdb = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(tmdb.contains("internal suspend fun countJsonCacheRowsByPrefix("))
    }
}
