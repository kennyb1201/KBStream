package com.kennyb1201.kbstream.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tint stands aside while the viewer walks (2026-12-10).
 *
 * The field paste for build 0.9.754 carried both halves of the problem in one
 * report: `input: presses=106 n=64 p50=33ms p95=95ms over33=33` (half of the
 * presses waited two frames or more) beside `walkQuiet: yields=0 waited=0ms` -
 * nothing on the screen ever asked the walk gate. Meanwhile every focus step asked
 * for a tint: a disk sample plus two colour crossfades and a fade, all on the frame
 * thread, in the frames the viewer's presses were drawing.
 *
 * A strip of colour is the least urgent thing on the screen, so it waits. This
 * pins that the sampler asks the gate BEFORE it samples, on both triggers - the
 * window and an art arrival - because a gate that is only asked on one of them
 * still samples under half the presses.
 */
class TintYieldsToWalkContractTest {

    private val tint by lazy { source("ui/theme/ArtworkTint.kt") }

    private fun resolver(): String = tint
        .substringAfter("internal fun rememberArtworkTintState(")
        .substringBefore("internal object ArtworkTintArrivals")

    @Test
    fun `the tint asks the walk gate at all`() {
        assertTrue(
            "imported from the components package that owns the gate",
            tint.contains("import com.kennyb1201.kbstream.ui.components.yieldToWalk")
        )
        assertTrue(
            "and asked from the resolver both triggers run through",
            resolver().contains("yieldToWalk()")
        )
    }

    @Test
    fun `the ask comes before the sample on both triggers`() {
        val body = resolver()
        val asks = body.split("yieldToWalk()").size - 1
        assertTrue("both triggers ask - the window and the arrival", asks == 2)
        // Each ask must sit in front of the sample it protects, not after it.
        assertEquals(
            "the window's ask precedes its first sample",
            2,
            body.substringBefore("withContext(Dispatchers.IO) { sampleFromCache(context, key) }")
                .split("yieldToWalk()").size
        )
        assertEquals(
            "and the arrival's ask precedes the second",
            3,
            body.substringBeforeLast("withContext(Dispatchers.IO) { sampleFromCache(context, key) }")
                .split("yieldToWalk()").size
        )
    }

    @Test
    fun `the answer still arrives after the walk - nothing is dropped`() {
        assertTrue(
            "the sample is still taken, just later",
            resolver().contains("sampleFromCache(context, key)")
        )
        assertTrue(
            "and a hit still short-circuits the arrival's work",
            resolver().contains("ArtworkTintCache.get(key) != null) return@collect")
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
