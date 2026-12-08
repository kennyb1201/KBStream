package com.kennyb1201.kbstream.data.network

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the tuning is applied (F1, spec 2026-12-08).
 *
 * The gate itself is unit-tested in [PlaybackSocketTuningTest]; this pins the
 * set of clients, because the failure mode of this change is not a wrong
 * decision but a client nobody wired: the Exo stack and the download stack are
 * the ones that stream video, and the API/tracker clients must stay untouched.
 */
class PlaybackSocketTuningWiringContractTest {

    private val exo = source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
    private val headStart = source("com/kennyb1201/kbstream/data/player/NextEpisodeHeadStart.kt")
    private val downloads = source("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
    private val base = source("com/kennyb1201/kbstream/data/network/BaseHttpClient.kt")

    @Test
    fun `the Exo playback stack and its lanes use the tuned factory`() {
        assertTrue(
            "the shared playback client carries the receive window",
            exo.substringAfter("private val httpClient: OkHttpClient by lazy {")
                .substringBefore("private val liveChannelPrefetch")
                .contains(".socketFactory(PlaybackSocketTuning.socketFactory)")
        )
        assertTrue(
            "and so does every fetch lane client",
            exo.substringAfter("private fun oneLaneHttpClient()")
                .substringBefore("// --- IntroDb ---")
                .contains(".socketFactory(PlaybackSocketTuning.socketFactory)")
        )
    }

    @Test
    fun `the read-ahead and download clients use it too`() {
        assertTrue(headStart.contains(".socketFactory(PlaybackSocketTuning.socketFactory)"))
        assertTrue(downloads.contains("socketFactory(PlaybackSocketTuning.socketFactory)"))
    }

    @Test
    fun `the decision reaches COPY DIAGNOSTICS from the Exo stack only`() {
        assertTrue(
            exo.contains("PlaybackSessionTrace.note(PlaybackSocketTuning.decision.line)")
        )
        assertFalse(
            "the base API client stays untuned: small documents, and its pool is shared",
            base.contains("PlaybackSocketTuning")
        )
    }

    private fun source(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun sourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("could not find src/main/java")
    }
}
