package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Round 2 D: honest input rings, landing split and paste coverage lines. */
class BatchDInstrumentsTest {

    private fun ms(n: Long) = n * 1_000_000L

    @Test
    fun `input samples are filed per surface`() {
        InputLatency.reset()
        InputLatency.surface("home")
        InputLatency.press(ms(1_000))
        InputLatency.frame(ms(1_030))
        InputLatency.surface("detail")
        InputLatency.press(ms(2_000))
        InputLatency.frame(ms(2_080))

        assertNull("named surfaces do not share the unnamed ring", InputLatency.line())
        val lines = InputLatency.surfaceLines()
        assertTrue(lines.toString(), lines.any { it.contains("input[home]: presses=1 n=1 p50=30ms") })
        assertTrue(lines.toString(), lines.any { it.contains("input[detail]: presses=1 n=1 p50=80ms") })
    }

    @Test
    fun `only D-pad keys open input samples`() {
        assertTrue(InputLatency.isDpadKey(19))
        assertTrue(InputLatency.isDpadKey(23))
        assertTrue(InputLatency.isDpadKey(66))
        assertFalse(InputLatency.isDpadKey(24))
        assertFalse(InputLatency.isDpadKey(4))
        assertFalse(InputLatency.isDpadKey(82))

        InputLatency.reset()
        InputLatency.keyDown(ms(1_000), 24)
        InputLatency.focusGain(ms(1_050))
        assertNull("a volume key is not a focus sample", InputLatency.line())

        InputLatency.keyDown(ms(2_000), 20)
        InputLatency.focusGain(ms(2_042))
        assertTrue(
            InputLatency.line().orEmpty(),
            InputLatency.line().orEmpty().contains("keyFocusN=1 keyFocusP95=42ms")
        )
    }

    @Test
    fun `snap and tween landings keep separate latency rings`() {
        RailLandingTrace.reset()
        RailLandingTrace.note(snap = true, durationMs = 8)
        RailLandingTrace.note(snap = true, durationMs = 12)
        RailLandingTrace.note(snap = false, durationMs = 140)
        val line = RailLandingTrace.line().orEmpty()
        assertTrue(line, line.contains("snapN=2 snapP50=8ms snapP95=12ms snapMax=12ms"))
        assertTrue(line, line.contains("tweenN=1 tweenP50=140ms tweenP95=140ms tweenMax=140ms"))
    }

    @Test
    fun `D1 and D2 instruments are wired into sources and paste`() {
        val activity = read("MainActivity.kt")
        assertTrue(
            "only D-pad keys start a press/repeat sample",
            activity.contains("InputLatency.isDpadKey(event.keyCode)") &&
                activity.contains("InputLatency.press(System.nanoTime())") &&
                activity.contains("InputLatency.repeat(System.nanoTime())")
        )
        val input = read("data/reporting/InputLatency.kt")
        assertTrue(
            "per-surface rings and D-pad key set",
            input.contains("private val rings = LinkedHashMap<String, Ring>()") &&
                input.contains("fun surface(name: String)") &&
                input.contains("fun surfaceLines(): List<String>") &&
                input.contains("private val DPAD_KEYS = setOf(19, 20, 21, 22, 23, 66)")
        )
        val meter = read("ui/components/ScrollFrameMeter.kt")
        assertTrue(
            "trackers publish their surface before sampling",
            meter.contains("InputLatency.surface(label)") &&
                meter.contains("InputLatency.scrollNote(scrolling, System.nanoTime())") &&
                meter.contains("InputLatency.focusGain(System.nanoTime())")
        )
        assertTrue(
            "Detail and Settings have their own keydown-to-focus tracker",
            read("ui/detail/DetailScreen.kt").contains("TrackFocusSteps(label = \"detail\"") &&
                read("ui/settings/SettingsScreen.kt").contains("TrackFocusSteps(label = \"settings\"")
        )
        assertTrue(
            "Detail's rail splits first composition from invalidation",
            read("ui/detail/DetailScreen.kt").contains("firstComposition = firstComposition")
        )
        val rail = read("ui/components/RailCardLanding.kt")
        assertTrue(
            "the shared landing helper measures snap vs tween",
            rail.contains("RailLandingTrace.note(") && rail.contains("snap = !composed")
        )
        val diagnostics = read("data/reporting/Diagnostics.kt")
        assertTrue(
            "the paste prints per-surface input, landing and D2 lines",
            diagnostics.contains("InputLatency.line()") &&
                diagnostics.contains("InputLatency.surfaceLines()") &&
                diagnostics.contains("RailLandingTrace.line()") &&
                diagnostics.contains("walkQuiet.coverageLine()") &&
                diagnostics.contains("settleRelease.line()") &&
                diagnostics.contains("decoderArbiter.line()")
        )
        val arbiter = read("ui/components/DecoderArbiter.kt")
        assertTrue(
            "arbiter line names queue, reserved slot and preemptions",
            arbiter.contains("queue=\$queuedTotal queueMax=\$maxQueueDepth") &&
                arbiter.contains("reservedHero=\$reservedHeroSlots") &&
                arbiter.contains("preemptions=\$preemptions")
        )
        val settle = read("ui/components/SettleRelease.kt")
        assertTrue(
            "settle line carries stagger counts",
            settle.contains("staggerTicks=\$staggerTicks releaseBurstMax=\$maxBurst") &&
                settle.contains("passes=")
        )
        val walk = read("ui/components/WalkQuiet.kt")
        assertTrue(
            "gate coverage is deferred per producer",
            walk.contains("deferredByProducer") && walk.contains("deferredTotal=\$total")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
