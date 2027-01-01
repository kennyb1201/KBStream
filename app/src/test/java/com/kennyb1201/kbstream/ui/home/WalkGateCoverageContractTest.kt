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
    fun `background rails writes stay gated, but the switch clear is atomic`() {
        val producers = listOf(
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
        assertFalse(
            "A2: a profile-switch clear must never wait on the walk gate",
            home.contains("yieldToWalk(\"rails-profile-reset\"")
        )
    }

    @Test
    fun `Upcoming and Top Picks first correct publishes are not gated`() {
        listOf("upcoming-early", "upcoming-publish", "top-picks").forEach { pass ->
            assertFalse(
                "A2: first-correct publish gate must be gone: $pass",
                home.contains("yieldToWalk(\"$pass\"")
            )
        }
        listOf(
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
                "background producer gate missing: $pass",
                home.contains("yieldToWalk(\"$pass\", SettlePriority.")
            )
        }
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
    fun `CW publish never waits under the arrivals mutex or walk gate`() {
        val publishBlock = arrivals
            .substringAfter("private suspend fun publishNow(")
            .substringBefore("/**")
        assertFalse(
            "A2: the first correct CW paint must not wait on a walk",
            publishBlock.contains("yieldToWalk(")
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
