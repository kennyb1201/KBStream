package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The focus marquee waits for its surface to settle (spec 2026-11-30).
 *
 * Kenny's field test settled the diagnosis: the CW title marquee is smooth on a
 * re-focus after the rail loads, and stutters on the first paint. `basicMarquee`
 * advances by frame distance, so a 133ms frame moves the title ~3.2dp in one
 * step - the gate holds the animation until the rail has stopped publishing and
 * decoding, then starts it from its normal initial delay.
 *
 * The decision is executed here through [marqueeApplies] (pure, no Compose); the
 * wiring - all five marquee sites reading the provided signal, Home providing it
 * from the CW-settled flow, and the animation's timings unchanged - is pinned on
 * the sources, the way this repo's contract tests do it. A Compose UI test could
 * only assert frames moved, which is not what "did it stutter" means.
 */
class KBMotionMarqueeTest {

    @Test
    fun `focused and settled runs the marquee`() {
        assertTrue(marqueeApplies(focused = true, reducedMotion = false, settled = true))
    }

    @Test
    fun `focused but unsettled holds the plain ellipsis`() {
        assertFalse(
            "during a saturated load the title must not move at all",
            marqueeApplies(focused = true, reducedMotion = false, settled = false)
        )
    }

    @Test
    fun `an unfocused tile never marquees, settled or not`() {
        assertFalse(marqueeApplies(focused = false, reducedMotion = false, settled = true))
        assertFalse(marqueeApplies(focused = false, reducedMotion = false, settled = false))
    }

    @Test
    fun `reduced motion still wins over everything`() {
        assertFalse(marqueeApplies(focused = true, reducedMotion = true, settled = true))
    }

    @Test
    fun `the gate opening while focused starts from the initial delay`() {
        // The transition the spec asks for: unsettled -> settled with focus
        // held. The decision flips, and because the modifier is only applied
        // once it is true, the animation starts at its own 400ms delay rather
        // than mid-pass - so there is no snap-back or jump.
        assertFalse(marqueeApplies(focused = true, reducedMotion = false, settled = false))
        assertTrue(marqueeApplies(focused = true, reducedMotion = false, settled = true))

        val mod = source(MOTION)
        listOf(
            "fun Modifier.kbFocusMarquee(focused: Boolean, settled: Boolean): Modifier",
            "iterations = Int.MAX_VALUE",
            "initialDelayMillis = 400",
            "repeatDelayMillis = 1_500",
            "velocity = KB_MARQUEE_VELOCITY"
        ).forEach { kept ->
            assertTrue("the marquee's own rule is unchanged: $kept", mod.contains(kept))
        }
    }

    @Test
    fun `every marquee site reads the surface's settle signal`() {
        // The CW card alone would leave the Upcoming card and the poster tiles
        // stuttering in the same window - all five share the modifier:
        // HomeScreen x2 (Upcoming, CW), PosterCaptions x2 (title, role line),
        // LandscapeCard x1 (corner title).
        listOf(HOME_SCREEN to 2, POSTER to 2, LANDSCAPE to 1).forEach { (path, expected) ->
            val calls = source(path).split("kbFocusMarquee(focused, LocalMarqueeSettled.current)").size - 1
            assertEquals("$path: every marquee site must pass the settled signal", expected, calls)
        }
        assertFalse(
            "a one-argument call site would compile only with a default, and the spec " +
                "forbids one",
            source(MOTION).contains("fun Modifier.kbFocusMarquee(focused: Boolean): Modifier")
        )
    }

    @Test
    fun `Home provides the gate from the CW settled flow`() {
        val home = source(HOME_SCREEN)
        assertTrue(
            "Home collects the settled flow",
            home.contains("viewModel.cwSettled.collectAsStateWithLifecycle()")
        )
        assertTrue(
            "and provides it around the rails list, where the cards are composed",
            home.contains("LocalMarqueeSettled provides marqueeSettled")
        )

        val vm = source(VIEW_MODEL)
        assertTrue(
            "a CW build closes the gate",
            vm.contains("fun beginCwBuild(") &&
                vm.substringAfter("fun beginCwBuild(").substringBefore("cwBuildId += 1")
                    .contains("_cwSettled.value = false")
        )
        val settle = vm.substringAfter("fun noteCwSettled(").substringBefore("val late =")
        assertTrue(
            "the settle (or the art timeout) opens it",
            settle.contains("_cwSettled.value = true")
        )
        assertTrue(
            "and a publish with no cards opens it too, or an empty rail never marquees",
            vm.contains("_cwSettled.value = true\n            return")
        )
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("no src/main/java above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val MOTION = "com/kennyb1201/kbstream/ui/components/KBMotion.kt"
        const val POSTER = "com/kennyb1201/kbstream/ui/components/PosterCaptions.kt"
        const val LANDSCAPE = "com/kennyb1201/kbstream/ui/components/LandscapeCard.kt"
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }
}
