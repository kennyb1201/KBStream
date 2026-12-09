package com.kennyb1201.kbstream.work

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Maintenance stays out of the way (spec 2026-12-08, F4/F6).
 *
 * The pass deletes files, prunes rows and takes a VACUUM lock, and it used to
 * start the instant the process did - on the same first frame it was meant to
 * stay behind. Two rules now hold it: the one-off run waits
 * [START_DELAY_MINUTES], and every run stands down while a player is active.
 *
 * Pinned by reading the source: a Worker needs the Android framework to build,
 * so this module cannot construct one.
 */
class CacheMaintenanceIdleContractTest {

    private val worker by lazy { source("src/main/java/com/kennyb1201/kbstream/work/CacheMaintenanceWorker.kt") }

    @Test
    fun `playback stops the whole pass, with a retry rather than a failure`() {
        val gate = worker.indexOf("if (EpgWriteGate.isPlayerActive)")
        assertTrue("the gate exists", gate >= 0)
        assertTrue(
            "and it is the first thing doWork does, before a store is touched",
            gate < worker.indexOf("TmdbJsonCacheMaintenance.trim(dao)")
        )
        assertTrue(
            "a retry, not a failure: the same work arrives once the film ends",
            worker.substring(gate, gate + 200).contains("Result.retry()")
        )
    }

    @Test
    fun `the launch pass waits for Home to be interactive`() {
        assertTrue(
            "an initial delay on the one-off request",
            worker.contains(".setInitialDelay(START_DELAY_MINUTES, TimeUnit.MINUTES)")
        )
        assertTrue(
            "and a reason written before the number",
            worker.contains("private const val START_DELAY_MINUTES = 2L")
        )
    }

    @Test
    fun `both requests are platform-gated but never on charging`() {
        assertTrue("one shared builder", worker.contains("private fun constraints(): Constraints"))
        assertTrue(
            "low battery defers the pass",
            worker.contains(".setRequiresBatteryNotLow(true)")
        )
        assertFalse(
            "a charging requirement would mean \"never\" on a TV that reports no battery",
            worker.contains("setRequiresCharging")
        )
        assertFalse("and nothing asks for a network", worker.contains("setRequiredNetworkType"))
    }

    private fun source(relativePath: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix$relativePath")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relativePath")
    }
}
