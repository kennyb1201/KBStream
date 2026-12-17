package com.kennyb1201.kbstream.baselineprofile

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13: startup profile split, two collects, benchmark compilation legs. */
class BaselineProfileSplitContractTest {

    private val generator = file(
        "baselineprofile/src/main/java/com/kennyb1201/kbstream/" +
            "baselineprofile/BaselineProfileGenerator.kt"
    ).readText()

    private val benchmark = file(
        "benchmark/src/main/java/com/kennyb1201/kbstream/benchmark/HomeBenchmark.kt"
    ).readText()

    @Test
    fun `startup journey is collected into the startup profile and other screens are not`() {
        assertTrue(
            "the startup collect opts into the startup profile",
            generator.contains("includeInStartupProfile = true")
        )
        assertTrue(
            "the other top-level screens opt out of the startup profile",
            generator.contains("includeInStartupProfile = false")
        )
        val startupBlock = generator
            .substringAfter("fun startupAndHome()")
            .substringBefore("fun otherTopLevelScreens()")
        assertTrue(
            "startup + Home + rails + Detail use the shared journey helpers",
            startupBlock.contains("coldStartToHome()") &&
                startupBlock.contains("firstRailWalk()") &&
                startupBlock.contains("openDetailAndBack()")
        )
        val otherBlock = generator
            .substringAfter("fun otherTopLevelScreens()")
            .substringBefore("private fun MacrobenchmarkScope.coldStartToHome")
        assertTrue(
            "Search, Library and Settings stay in the baseline profile only",
            otherBlock.contains("\"SEARCH\"") &&
                otherBlock.contains("\"LIBRARY\"") &&
                otherBlock.contains("\"SETTINGS\"") &&
                otherBlock.contains("coldStartToHome()")
        )
    }

    @Test
    fun `the benchmark compares Full, Partial and None cold-start legs`() {
        assertTrue(benchmark.contains("CompilationMode.Full()"))
        assertTrue(
            "Partial explicitly uses the installed baseline profile if available",
            benchmark.contains("CompilationMode.Partial(") &&
                benchmark.contains("BaselineProfileMode.UseIfAvailable")
        )
        assertTrue(benchmark.contains("CompilationMode.None()"))
        assertTrue(
            "all three legs measure the same cold-start journey",
            benchmark.contains("StartupTimingMetric()") &&
                benchmark.contains("coldStartJourney()")
        )
    }

    @Test
    fun `the refresh workflow uploads and compares both profile files`() {
        val workflow = file(".github/workflows/baseline-profile.yml").readText()
        assertTrue(workflow.contains("baselineProfiles/startup-prof.txt"))
        assertTrue(workflow.contains("profile_metrics"))
        assertTrue(workflow.contains("git add -- \"\$BASELINE\" \"\$STARTUP\""))
    }

    private fun file(path: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, path)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("file missing: $path")
    }
}
