package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch F (fifth sweep): parallel table sync and signed-in realtime gate. */
class BatchFFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `pull and push tables run in parallel and realtime requires sign-in`() {
        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        assertTrue(sync.contains("val history = async { pullHistory(context, profileId) }"))
        assertTrue(sync.contains("val watched = async { pullWatched(context, profileId) }"))
        assertTrue(sync.contains("val overrides = async { pullOverrides(context, profileId) }"))
        assertTrue(sync.contains("val prefBlobs = async { pushPrefsBlobs(context) }"))
        assertTrue(sync.contains("if (!isSignedIn()) {\n            _realtimeStatus.value = \"stopped\""))
    }
}
