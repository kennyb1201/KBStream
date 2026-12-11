package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero switches when its art is ready (2026-12-10, spec F1).
 *
 * The complaint was "the hero takes forever to switch on scroll", and the cause
 * was three waits in series: a 150 ms host debounce, a second 150 ms ViewModel
 * dwell, and a 600 ms art dwell measured from the resolve start - ~750 ms before
 * the backdrop URL was even published, on top of its fetch and decode.
 *
 * This pins the shape of the fix: ONE settle window, art published on readiness,
 * a settled marker that does not wait on the add-on leg, and a line that measures
 * the switch the viewer actually waits for.
 */
class HeroSwitchWiringContractTest {

    private val viewModel = source("ui/home/HomeViewModel.kt")
    private val screen = source("ui/home/HomeScreen.kt")
    private val diagnostics = source("data/reporting/Diagnostics.kt")

    @Test
    fun `the settle window is paid once`() {
        assertTrue(
            "both hosts already wait the window before calling resolveHeroMeta",
            screen.contains("delay(HERO_RESOLVE_DEBOUNCE_MS)") &&
                screen.contains("onResolveHeroMeta(it)")
        )
        assertFalse(
            "the ViewModel must not delay the same window a second time",
            viewModel.contains("delay(HERO_RESOLVE_DWELL_MS)")
        )
    }

    @Test
    fun `art publishes on readiness, not on a clock`() {
        assertFalse(
            "the fixed art dwell is gone",
            viewModel.contains("awaitHeroArtDwell") || viewModel.contains("HERO_ART_DWELL_MS")
        )
        assertTrue(
            "readiness decodes through the draw's own request, so there is no second decode",
            viewModel.contains("awaitHeroArtReady(") &&
                viewModel.contains("allowBackdropHardware(application)")
        )
        assertTrue(
            "and a fetch that will not finish cannot pin the old art: the URL publishes anyway",
            viewModel.contains("withTimeoutOrNull(HERO_ART_READY_TIMEOUT_MS)")
        )
        assertTrue(
            "readiness runs inside the resolve job, which focus cancels - a crossed card is never decoded",
            viewModel.contains("heroResolveJob = viewModelScope.launch {")
        )
    }

    @Test
    fun `the settled marker does not wait on the add-on leg`() {
        val dollar = '\$'
        assertTrue(
            "two legs - text and art - and the marker at the second",
            viewModel.contains("fun markHeroLegReady()") &&
                viewModel.contains("if (readyLegs.incrementAndGet() != 2) return") &&
                viewModel.contains("_heroSettledKey.value = \"${dollar}requestedId:${dollar}requestedType\"")
        )
    }

    @Test
    fun `the switch is measured from the settle to the drawn art`() {
        val dollar = '\$'
        assertTrue(
            "one end at the settle, filed by title",
            viewModel.contains("val switchKey = \"${dollar}requestedId:${dollar}requestedType\"") &&
                viewModel.contains("HeroSwitchTrace.settled(switchKey)")
        )
        assertTrue(
            "and the two middle stages are measured where they happen (2026-12-11): " +
                "the URL publish and the ready bitmap, so the line names the stage",
            viewModel.contains("HeroSwitchTrace.resolved(switchKey)") &&
                viewModel.contains("HeroSwitchTrace.ready(switchKey)")
        )
        assertTrue(
            "the other end where the hero draws, with Coil's own memory answer for the split",
            screen.contains("HeroSwitchTrace.drawn(switchKey, fromMemory)")
        )
        assertTrue(
            "the sample is keyed by title, not by url: the drawn url is the display site's",
            screen.contains("val heroSwitchKey = \"$dollar{preview.id}:$dollar{preview.type}\"")
        )
        assertTrue(
            "and the line reaches the paste",
            diagnostics.contains("report.begin(\"hero\")") &&
                diagnostics.contains("HeroSwitchTrace.lines()")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
