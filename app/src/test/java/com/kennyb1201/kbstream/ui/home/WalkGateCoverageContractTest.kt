package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 2 Batch B: all background `_rails` writes, Upcoming/Top Picks/art
 * arrivals/bulk prefetch, touch-scroll arming, reconcile's uncapped wait, and
 * the CW publish lock ordering.
 */
class WalkGateCoverageContractTest {

    private val home: String by lazy { source("ui/home/HomeViewModel.kt") }
    private val arrivals: String by lazy { source("ui/home/ContinueWatchingArrivals.kt") }
    private val meter: String by lazy { source("ui/components/ScrollFrameMeter.kt") }
    private val reconcile: String by lazy { source("data/library/LibraryHomeRailReconcile.kt") }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }

    @Test
    fun `all nine background rails writes are gated by name`() {
        val producers = listOf(
            "rails-profile-reset",
            "rail-load-more",
            "rails-stream",
            "rails-publish",
            "catalog-filter",
            "rails-kids",
            "rails-kids-targeted",
            "rails-pinned",
            "rails-snapshot"
        )
        producers.forEach { pass ->
            assertTrue(
                "background rails write gate missing: $pass",
                home.contains("yieldToWalk(\"$pass\", SettlePriority.")
            )
        }
        assertTrue(
            "the profile switch reset gates before clearing",
            home.indexOf("yieldToWalk(\"rails-profile-reset\"") <
                home.indexOf("_rails.value = emptyList()")
        )
    }

    @Test
    fun `Upcoming Top Picks art arrivals and bulk prefetch stand aside`() {
        listOf(
            "upcoming-early",
            "upcoming-publish",
            "top-picks",
            "top-picks-art",
            "rail-art",
            "rail-art-chunk",
            "landscape-warm",
            "hero-art-prefetch",
            "hero-url-prefetch",
            "hero-art-images",
            "detail-prefetch"
        ).forEach { pass ->
            assertTrue(
                "producer gate missing: $pass",
                home.contains("yieldToWalk(\"$pass\", SettlePriority.")
            )
        }
        assertTrue(
            "Upcoming early publish is after the gate",
            home.indexOf("yieldToWalk(\"upcoming-early\"") <
                home.indexOf("_upcomingSchedule.value = early")
        )
        assertTrue(
            "Upcoming final publish is after the gate",
            home.indexOf("yieldToWalk(\"upcoming-publish\"") <
                home.indexOf("_upcomingSchedule.value = built")
        )
        assertTrue(
            "Top Picks list is after the gate",
            home.indexOf("yieldToWalk(\"top-picks\"") <
                home.indexOf("_topPicks.value = picks")
        )
    }

    @Test
    fun `phone touch scroll continuously arms the walk gate`() {
        assertTrue(meter.contains("walkQuiet.noteMotion()"))
        assertTrue(
            "re-arms while the scroll keeps moving",
            meter.contains("delay(WALK_QUIET_REARM_MS)") &&
                meter.indexOf("delay(WALK_QUIET_REARM_MS)") <
                meter.lastIndexOf("walkQuiet.noteMotion()")
        )
        assertTrue(meter.contains("collectLatest { scrolling ->"))
    }

    @Test
    fun `Library reconcile has no mid-walk cap resume and watches touch walks`() {
        assertFalse(reconcile.contains("WALK_YIELD_MAX_MS"))
        assertTrue(
            reconcile.contains("while (UiFrameTrace.inWalkWindow() || walkQuiet.isQuiet()) {")
        )
        assertTrue(
            reconcile.contains("walkQuiet.noteProducerDeferred(\"library-reconcile\")")
        )
        assertTrue(reconcile.contains("val walkWaited = yieldToWalk()"))
    }

    @Test
    fun `CW publish never waits under the arrivals mutex`() {
        val publishBlock = arrivals
            .substringAfter("private suspend fun publishNow(")
            .substringBefore("/**")
        assertTrue(
            "the walk gate is awaited outside the arrivals lock",
            publishBlock.indexOf("yieldToWalk(\"cw-publish\"") in
                0 until publishBlock.indexOf("publishGate.withLock")
        )
        assertTrue(
            "the actual sink call is serialized by the fair publish gate",
            publishBlock.contains("publishGate.withLock")
        )
        assertFalse(
            "no publishNow call is wrapped inside arrivals.withLock",
            arrivals.contains("arrivals.withLock {\n            publishNow") ||
                arrivals.contains("arrivals.withLock {\n                publishNow")
        )
        assertTrue(
            "feeds keep queueing fairly",
            arrivals.contains("publishGate = Mutex()")
        )
    }
}
