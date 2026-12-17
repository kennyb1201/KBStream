package com.kennyb1201.kbstream.work

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F8: periodic workers defer during fullscreen playback and spread long intervals. */
class WorkerPlaybackDeferContractTest {

    @Test
    fun `playback deferral retries then skips after the cap`() {
        assertEquals(
            WorkPolicies.PlaybackDeferDecision.RUN,
            WorkPolicies.playbackDeferDecision(playbackActive = false, runAttemptCount = 0)
        )
        assertEquals(
            WorkPolicies.PlaybackDeferDecision.DEFER,
            WorkPolicies.playbackDeferDecision(playbackActive = true, runAttemptCount = 0)
        )
        assertEquals(
            WorkPolicies.PlaybackDeferDecision.DEFER,
            WorkPolicies.playbackDeferDecision(
                playbackActive = true,
                runAttemptCount = WorkPolicies.PLAYER_DEFER_MAX_ATTEMPTS - 1
            )
        )
        assertEquals(
            WorkPolicies.PlaybackDeferDecision.SKIP,
            WorkPolicies.playbackDeferDecision(
                playbackActive = true,
                runAttemptCount = WorkPolicies.PLAYER_DEFER_MAX_ATTEMPTS
            )
        )
        assertEquals(30L, WorkPolicies.PLAYER_DEFER_BACKOFF_MINUTES)
        assertEquals(12, WorkPolicies.PLAYER_DEFER_MAX_ATTEMPTS)
    }

    @Test
    fun `the five long-running workers defer at doWork head and never use EpgWriteGate`() {
        listOf(
            "work/SimklSyncWorker.kt",
            "work/AddonManifestRefreshWorker.kt",
            "work/NewEpisodeWorker.kt",
            "work/TorBoxLibraryWorker.kt",
            "work/TvdbUpdatesWorker.kt"
        ).forEach { path ->
            val src = source("com/kennyb1201/kbstream/" + path)
            val head = src.substringAfter("override suspend fun doWork(): Result")
            assertTrue("$path defers on PlaybackPresence", head.contains("PlaybackPresence.isActive"))
            assertFalse("$path must not use EpgWriteGate", src.contains("EpgWriteGate"))
            assertTrue("$path returns retry", head.contains("PlaybackDeferDecision.DEFER -> return Result.retry()"))
            assertTrue("$path skips after cap", head.contains("PlaybackDeferDecision.SKIP -> return Result.success()"))
        }
    }

    @Test
    fun `long intervals carry flex and retry workers carry linear backoff`() {
        val app = source("com/kennyb1201/kbstream/MainApplication.kt")
        assertTrue(app.contains("setFlexPeriod(4, TimeUnit.HOURS)"))
        assertTrue(app.contains("setFlexPeriod(6, TimeUnit.HOURS)"))
        assertTrue(app.contains("BackoffPolicy.LINEAR"))
        assertTrue(app.contains("ExistingPeriodicWorkPolicy.UPDATE"))
        assertFalse("KEEP must not survive on the long workers", app.contains("ExistingPeriodicWorkPolicy.KEEP"))

        val newEpisode = source("com/kennyb1201/kbstream/work/NewEpisodeWorker.kt")
        val torBox = source("com/kennyb1201/kbstream/work/TorBoxLibraryWorker.kt")
        val tvdb = source("com/kennyb1201/kbstream/work/TvdbUpdatesWorker.kt")
        val cache = source("com/kennyb1201/kbstream/work/CacheMaintenanceWorker.kt")
        val epg = source("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt")
        listOf(newEpisode, torBox, tvdb).forEach { src ->
            assertTrue(src.contains("setFlexPeriod("))
            assertTrue(src.contains("BackoffPolicy.LINEAR"))
        }
        assertTrue(cache.contains("ExistingPeriodicWorkPolicy.UPDATE"))
        assertTrue(cache.contains("setFlexPeriod(6, TimeUnit.HOURS)"))
        assertTrue(epg.contains("setFlexPeriod(1, TimeUnit.HOURS)"))
    }

    @Test
    fun `sports is excluded from playback deferral and keeps no flex`() {
        val sports = source("com/kennyb1201/kbstream/work/SportsNotificationWorker.kt")
        assertFalse(sports.contains("playbackDeferDecision"))
        assertFalse(sports.contains("setFlexPeriod"))
        assertTrue(sports.contains("no flex"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
