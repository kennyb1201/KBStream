package com.kennyb1201.kbstream.data.memory

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F2 (spec 2026-12-16): the guide snapshot survives a foreground trim.
 *
 * The field paste showed `guideSnapshots=0` beside `guideWindows=8/8` after
 * four RUNNING_CRITICAL trims, so every entry paid the ~3 s snapshot rebuild.
 * The release is split by rebuild cost: CRITICAL drops only the cheap windows
 * and queries; LOW_MEMORY (onLowMemory/COMPLETE) drops all three. A dropped
 * snapshot is re-warmed on foreground return, never during playback.
 */
class GuideCacheReleaseTierTest {

    private companion object {
        const val REPOSITORY = "com/kennyb1201/kbstream/data/iptv/IptvRepository.kt"
        const val APPLICATION = "com/kennyb1201/kbstream/MainApplication.kt"
    }

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private val repository = source(REPOSITORY)
    private val application = source(APPLICATION)

    @Test
    fun `critical keeps the snapshot and drops only windows and queries`() {
        val release = repository
            .substringAfter("override fun releaseCaches(tier: ReleaseTier) {")
            .substringBefore("fun guideSnapshotDropped()")
        val critical = release
            .substringAfter("ReleaseTier.CRITICAL -> {")
            .substringBefore("ReleaseTier.LOW_MEMORY -> {")
        assertTrue(
            "CRITICAL drops the cheap query cache",
            critical.contains("guideQueryCache.clear()")
        )
        assertTrue(
            "CRITICAL drops the cheap grid windows",
            critical.contains("guideGridWindowCache.clear()")
        )
        assertFalse(
            "CRITICAL must keep the ~3 s channel snapshot",
            critical.contains("guideSnapshots.clear()")
        )
        assertTrue(
            "the tier is named for diagnostics",
            critical.contains("lastReleaseNote = \"critical:windows\"")
        )
    }

    @Test
    fun `low memory drops all three caches and names the tier`() {
        val release = repository
            .substringAfter("override fun releaseCaches(tier: ReleaseTier) {")
            .substringBefore("fun guideSnapshotDropped()")
        val low = release.substringAfter("ReleaseTier.LOW_MEMORY -> {")
        assertTrue(low.contains("guideSnapshots.clear()"))
        assertTrue(low.contains("guideQueryCache.clear()"))
        assertTrue(low.contains("guideGridWindowCache.clear()"))
        assertTrue(low.contains("lastReleaseNote = \"lowmem:all\""))
        assertTrue(
            "the iptv: cache line carries the last release tier",
            repository.contains("\" guideRelease=\$lastReleaseNote\"")
        )
    }

    @Test
    fun `the trim handler tiers critical and complete separately`() {
        val trim = application
            .substringAfter("override fun onTrimMemory(level: Int) {")
            .substringBefore("private fun trimLevelName")
        assertTrue(
            "RUNNING_CRITICAL gets the cheap tier",
            trim.contains("ReleaseTier.CRITICAL")
        )
        assertTrue(
            "COMPLETE-level pressure gets the full tier",
            trim.contains("TRIM_MEMORY_COMPLETE") &&
                trim.contains("ReleaseTier.LOW_MEMORY")
        )
        assertTrue(
            "the chosen tier is passed to the release",
            trim.contains("MemoryPressure.releaseBrowsingCaches(tier)")
        )
        val lowMemory = application
            .substringAfter("override fun onLowMemory()")
            .substringBefore("private fun scheduleGuideRewarmIfNeeded")
        assertTrue(
            "onLowMemory drops everything",
            lowMemory.contains("MemoryPressure.releaseBrowsingCaches(ReleaseTier.LOW_MEMORY)")
        )
    }

    @Test
    fun `foreground return re-warms a dropped snapshot but not during playback`() {
        val rewarm = application
            .substringAfter("private fun scheduleGuideRewarmIfNeeded()")
            .substringBefore("override fun onTrimMemory")
        assertTrue(
            "it only runs for a dropped snapshot",
            rewarm.contains("repository.guideSnapshotDropped()")
        )
        assertTrue(
            "it warms off the entry path",
            rewarm.contains("repository.warmConfiguredGuideSnapshots()")
        )
        assertTrue(
            "playback blocks the warm before and inside the coroutine",
            rewarm.contains("PlaybackPresence.isActive") &&
                rewarm.indexOf("PlaybackPresence.isActive") in
                0 until rewarm.indexOf("warmConfiguredGuideSnapshots()")
        )
        assertTrue(
            "foreground entry triggers the check",
            application.contains("if (!wasForeground) {") &&
                application.contains("scheduleGuideRewarmIfNeeded()")
        )
        assertTrue(
            "the repository exposes the dropped flag and the warm",
            repository.contains("fun guideSnapshotDropped(): Boolean") &&
                repository.contains("suspend fun warmConfiguredGuideSnapshots()")
        )
    }

    @Test
    fun `the tier is dispatched to every releasable owner`() {
        val fake = object : MemoryPressure.Releasable {
            var full = 0
            var tier: ReleaseTier? = null
            override fun cacheStats(): String = "fake"
            override fun releaseCaches() {
                full += 1
            }
            override fun releaseCaches(tier: ReleaseTier) {
                this.tier = tier
            }
        }
        MemoryPressure.register(fake)

        MemoryPressure.releaseBrowsingCaches(ReleaseTier.CRITICAL)
        assertEquals(ReleaseTier.CRITICAL, fake.tier)
        assertEquals(0, fake.full)

        MemoryPressure.releaseBrowsingCaches(ReleaseTier.LOW_MEMORY)
        assertEquals(ReleaseTier.LOW_MEMORY, fake.tier)
        assertEquals(0, fake.full)
    }
}
