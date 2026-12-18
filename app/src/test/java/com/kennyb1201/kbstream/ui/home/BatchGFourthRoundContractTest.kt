package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G of the fourth-round spec (measure-only diagnostics, no cache tuning). */
class BatchGFourthRoundContractTest {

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
    fun `guide warm counters and decision gate are present`() {
        val repo = read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        assertTrue(repo.contains("private var warmHits = 0"))
        assertTrue(repo.contains("private var warmMisses = 0"))
        assertTrue(repo.contains("private var warmOverlaps = 0"))
        assertTrue(repo.contains("warmHits=\$warmHits warmMisses=\$warmMisses warmOverlap=\$warmOverlaps"))
        assertTrue(repo.contains("Decision gate: do not"))
        assertTrue(repo.contains("gridRowsRet=\$gridRowsReturned gridRowsKept=\$gridRowsKept"))
    }

    @Test
    fun `epg dbstat split and snapshot drop counters are measured`() {
        val repo = read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        val dbStat = read("com/kennyb1201/kbstream/data/iptv/EpgDbStat.kt")
        assertTrue(repo.contains("EpgDbStat.line(sqlite)"))
        assertTrue(repo.contains("snapTrimDrop=\$snapshotTrimDrops"))
        assertTrue(repo.contains("snapHeapKb=\${snapshotHeapEstimateKb()}"))
        assertTrue(dbStat.contains("FROM dbstat GROUP BY name"))
        assertTrue(dbStat.contains("PRAGMA freelist_count"))
    }
}
