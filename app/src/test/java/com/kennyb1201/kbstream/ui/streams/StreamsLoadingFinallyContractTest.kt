package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.ui.components.splashBackConsumes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's loading flag always settles (CW splash fix, Batch B).
 *
 * `load` set `_isLoading = true` and cleared it only on the success path, so a
 * throw or a superseded early return left "Finding sources" up forever. Both
 * `load` and `resolve` now clear in a generation-guarded finally, and a late
 * finally from a superseded/profile-reset request cannot clear the newer one.
 */
class StreamsLoadingFinallyContractTest {

    private val viewModel by lazy { read("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt") }
    private val activity by lazy { read("com/kennyb1201/kbstream/MainActivity.kt") }

    @Test
    fun `the loading guard clears only the owning generation`() {
        assertTrue(
            "the current load or resolve settles the picker",
            streamsLoadingSettlesFor(generation = 4, stateGeneration = 4)
        )
        assertFalse(
            "a superseded request must not clear the newer request's loading state",
            streamsLoadingSettlesFor(generation = 3, stateGeneration = 4)
        )
        assertFalse(
            "a profile-change reset bumps the generation, so the cancelled old load is stale",
            streamsLoadingSettlesFor(generation = 4, stateGeneration = 5)
        )
        assertTrue(
            "the reset's next load/resolve owns the flag and settles it",
            streamsLoadingSettlesFor(generation = 5, stateGeneration = 5)
        )
    }

    @Test
    fun `load catches failures and clears loading in finally`() {
        val load = memberBody(viewModel, "fun load(")
        assertTrue("the body has a try", load.contains("try {"))
        assertTrue(
            "cancellation is rethrown untouched",
            load.contains("catch (cancelled: CancellationException) {") &&
                load.contains("throw cancelled")
        )
        assertTrue(
            "other throws are noted with the error class in debug and trace",
            load.contains("catch (error: Exception) {") &&
                load.contains(
                    "val failureLine = \"streams: load failed error=\${error.javaClass.simpleName}\""
                ) &&
                load.contains("debugLines += failureLine") &&
                load.contains("_debug.value = debugLines") &&
                load.contains("PlaybackSessionTrace.note(failureLine)")
        )
        val finallyAt = load.indexOf("} finally {")
        assertTrue("the body has a finally", finallyAt > 0)
        val finallyBody = load.substring(finallyAt)
        assertTrue(
            "the finally clears loading only for the owning generation",
            finallyBody.contains("if (streamsLoadingSettlesFor(generation, stateGeneration)) {") &&
                finallyBody.contains("_isLoading.value = false")
        )
        val earlyReturnAt = load.indexOf("if (generation != stateGeneration) return@launch")
        assertTrue(
            "the superseded early return goes through the same finally",
            load.indexOf("try {") in 0 until earlyReturnAt && earlyReturnAt < finallyAt
        )
        assertTrue(
            "the success path no longer clears loading outside the finally",
            load.indexOf("_isLoading.value = false") > finallyAt
        )
    }

    @Test
    fun `resolve clears loading in finally without changing publish semantics`() {
        val resolve = memberBody(viewModel, "suspend fun resolve(")
        val finallyAt = resolve.indexOf("} finally {")
        assertTrue("resolve has a try/finally", resolve.contains("try {") && finallyAt > 0)
        val finallyBody = resolve.substring(finallyAt)
        assertTrue(
            "resolve clears loading only for the owning generation",
            finallyBody.contains("if (streamsLoadingSettlesFor(generation, stateGeneration)) {") &&
                finallyBody.contains("_isLoading.value = false")
        )
        assertTrue(
            "resolve still returns its result through the try",
            resolve.substring(0, finallyAt).contains("return resolved")
        )
        assertTrue(
            "the guarded publish condition is unchanged",
            resolve.contains("generation == stateGeneration && ticket == fetchGeneration")
        )
        assertTrue(
            "resolve does not clear loading outside the finally",
            resolve.indexOf("_isLoading.value = false") > finallyAt
        )
    }

    @Test
    fun `profile reset bumps both generations before setting loading`() {
        val reset = memberBody(viewModel, "fun resetForProfileChange(")
        assertTrue(reset.contains("loadJob?.cancel()"))
        val stateBump = reset.indexOf("stateGeneration++")
        val fetchBump = reset.indexOf("fetchGeneration++")
        val loadingAt = reset.indexOf("_isLoading.value = true")
        assertTrue(
            "both tickets are bumped before the reset sets loading",
            stateBump >= 0 && fetchBump >= 0 && loadingAt > stateBump && loadingAt > fetchBump
        )
    }

    @Test
    fun `back across both phases keeps the truth table`() {
        assertEquals(
            "pre-phase falls through to Detail's one-press handler, pending cancels " +
                "without navigating, neither and both follow the pinned table",
            "false/false/false/true",
            listOf(
                splashBackConsumes(pending = false, detailAutoPlay = true),
                splashBackConsumes(pending = false, detailAutoPlay = false),
                splashBackConsumes(pending = true, detailAutoPlay = true),
                splashBackConsumes(pending = true, detailAutoPlay = false)
            ).joinToString("/")
        )
        assertTrue(
            "pre-phase Back retires the attempt before navigating away",
            activity.contains("retireDetailAttempt(\"back\")") &&
                activity.contains("navSeam.navigateTo(destination)")
        )
        assertTrue(
            "pending Back clears pendingAutoPlay and does not navigate",
            activity.contains(
                "BackHandler(\n" +
                    "        enabled = splashBackConsumes(shellPending != null, " +
                    "shellDetailAutoPlay != null)\n" +
                    "    ) {\n" +
                    "        pendingAutoPlay = null\n" +
                    "    }"
            )
        )
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun memberBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("source missing member: $signature", start >= 0)
        val brace = source.indexOf('{', start + signature.length)
        assertTrue("source missing body: $signature", brace >= 0)
        val rest = source.substring(brace + 1)
        val end = rest.indexOf("\n    }")
        return if (end < 0) rest else rest.substring(0, end)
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
