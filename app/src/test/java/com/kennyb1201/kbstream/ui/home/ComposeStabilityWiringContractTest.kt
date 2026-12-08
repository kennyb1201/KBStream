package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compose compiler's stability half (F2, spec 2026-12-08).
 *
 * The app pays for callback-stability contract tests but had no way to see the
 * compiler's own opinion: no reports, no metrics, and therefore no evidence for
 * any class declared stable. This pins the wiring rather than the classes - the
 * class list is what a report run fills in, and a config entry without a report
 * behind it is exactly the lie the spec forbids.
 */
class ComposeStabilityWiringContractTest {

    @Test
    fun `reports are wired and stay off unless asked for`() {
        val build = buildFile().readText()
        assertTrue(
            "the compiler block exists, so a report can be produced at all",
            build.contains("composeCompiler {")
        )
        assertTrue(
            "and both destinations are set inside the property gate",
            build.contains("reportsDestination = layout.buildDirectory.dir(\"compose_reports\")") &&
                build.contains("metricsDestination = layout.buildDirectory.dir(\"compose_reports\")")
        )
        assertTrue(
            "gated on a gradle property, so a release build does not pay for it",
            build.contains("providers.gradleProperty(\"composeReports\").orNull == \"true\"")
        )
        val block = build.substringAfter("composeCompiler {")
        assertFalse(
            "no report destination is set outside the property gate",
            block.indexOf("reportsDestination") < block.indexOf("composeReports")
        )
    }

    private fun buildFile(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/build.gradle.kts")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("could not find app/build.gradle.kts")
    }
}
