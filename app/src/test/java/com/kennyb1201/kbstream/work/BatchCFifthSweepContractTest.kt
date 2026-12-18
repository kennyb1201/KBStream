package com.kennyb1201.kbstream.work

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C (fifth sweep): periodic work diff-skip and constraints. */
class BatchCFifthSweepContractTest {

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
    fun `tv preview skips unchanged payloads`() {
        val pub = read("com/kennyb1201/kbstream/data/tv/TvPreviewChannelPublisher.kt")
        assertTrue(pub.contains("KEY_FINGERPRINT"))
        assertTrue(pub.contains("prefs.getInt(KEY_FINGERPRINT, 0) == fingerprint"))
        assertTrue(pub.contains(".putInt(KEY_FINGERPRINT, fingerprint)"))
    }

    @Test
    fun `epg and update downloads prefer unmetered with a user override`() {
        val prefs = read("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        val epg = read("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt")
        val update = read("com/kennyb1201/kbstream/work/UpdateDownloadWorker.kt")
        assertTrue(prefs.contains("getAllowMeteredUpdates"))
        assertTrue(prefs.contains("KEY_ALLOW_METERED_UPDATES"))
        assertTrue(epg.contains("NetworkType.UNMETERED"))
        assertTrue(epg.contains("setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)"))
        assertTrue(update.contains("NetworkType.UNMETERED"))
    }
}
