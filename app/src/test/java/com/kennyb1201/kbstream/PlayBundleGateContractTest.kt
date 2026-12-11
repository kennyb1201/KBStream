package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Play bundle is gated by CI in four places the decisions of 2026-12-11
 * require: symbols inside the bundle, a version code above the last Play upload,
 * a fail-closed AAB scan, and no FFmpeg escape hatch on the Play build.
 *
 * Each of these lives in a file this JVM test can read but cannot run
 * (`build.gradle.kts`, the workflow, the record file), and each is a gate whose
 * silent absence would be invisible: a bundle with no symbols still uploads, a
 * code Play refuses is only found at upload time, and a scan that skips the AAB
 * prints a green line. So they are pinned here, in the tree's usual way.
 */
class PlayBundleGateContractTest {

    private val gradle by lazy { readFile("app/build.gradle.kts") }
    private val workflow by lazy { readFile(".github/workflows/build.yml") }
    private val versionRecord by lazy { readFile("docs/play_version_code.txt") }

    @Test
    fun `the bundle carries a symbol table`() {
        assertTrue(
            "native crash reports in Play Console need symbols in the AAB; AGP's " +
                "DSL is buildTypes.release.ndk.debugSymbolLevel",
            gradle.contains("debugSymbolLevel = \"symbol_table\"")
        )
    }

    @Test
    fun `CI verifies the symbols and fails when they are absent`() {
        val step = workflow
            .substringAfter("- name: Verify native debug symbols reached the Play bundle")
            .substringBefore("- name: Verify the Play version code")
        assertTrue(
            "the gate reads the bundle's own metadata",
            step.contains("BUNDLE-METADATA/com")
        )
        assertTrue(
            "and it fails rather than warns",
            step.contains("missing=1") && step.contains("exit 1")
        )
        listOf("arm64-v8a", "armeabi-v7a").forEach { abi ->
            assertTrue("$abi is checked by name", step.contains(abi))
        }
    }

    @Test
    fun `the Play version code is checked against the recorded upload`() {
        assertTrue(
            "the record is a number, so the comparison cannot silently pass",
            versionRecord.trim().toIntOrNull() != null
        )
        val step = workflow
            .substringAfter("- name: Verify the Play version code is above the last Play upload")
            .substringBefore("- name: Upload Sentry mappings")
        assertTrue(
            "it reads the record file",
            step.contains("docs/play_version_code.txt")
        )
        assertTrue(
            "and refuses a code that is not above it",
            step.contains("VERSION_CODE <= RECORDED")
        )
    }

    @Test
    fun `the Play bundle refuses the missing-FFmpeg escape hatch`() {
        val step = workflow
            .substringAfter("- name: Build signed release AAB (Play overlay)")
            .substringBefore("- name: Verify 16 KB page alignment")
        assertTrue(
            "a Play build may not ship without the FFmpeg extension, even on a " +
                "run that allowed it for the sideload APK",
            step.contains("ALLOW_MISSING_FFMPEG") &&
                step.contains("exit 1") &&
                step.indexOf("ALLOW_MISSING_FFMPEG") < step.indexOf("bundleRelease")
        )
        assertTrue(
            "and the flag reaches the step's environment",
            step.contains("ALLOW_MISSING_FFMPEG: \${{ inputs.allow_missing_ffmpeg || false }}")
        )
    }

    @Test
    fun `the 16 KB scan fails closed when the AAB is missing`() {
        val step = workflow
            .substringAfter("- name: Verify 16 KB page alignment of native libraries")
            .substringBefore("- name: Verify native debug symbols")
        assertTrue(
            "an absent AAB is a failure, not a line saying it was not checked",
            step.contains("no release AAB in the outputs")
        )
        assertTrue(
            "and the step ends without the old warn-only branch",
            !step.contains("the Play artifact is not checked in this run")
        )
    }

    private fun readFile(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(dir, relative)
            if (file.isFile) return file.readText()
            dir = dir.parentFile
        }
        throw AssertionError("not found walking up from " + System.getProperty("user.dir") + ": $relative")
    }
}
