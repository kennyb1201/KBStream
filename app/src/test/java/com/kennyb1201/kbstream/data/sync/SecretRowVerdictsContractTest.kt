package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A SECRET row says what happened to it (field 2026-12-13).
 *
 * Dad's keys were missing on the Fire Stick and the paste could not say why:
 * "no row in the cloud", "the envelope would not open", "the row was retired or
 * the profile deleted", "the stamp gate refused it as stale" and "applied but
 * the store kept nothing" all read the same. The counters already in the
 * `sync secrets:` line count skips and failures; they do not name the path the
 * row took. Pinned here from the source, because the honest failure mode is a
 * quiet `return` that leaves the paste silent again.
 */
class SecretRowVerdictsContractTest {

    private val payloads = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    private val trace = source(
        "com/kennyb1201/kbstream/data/sync/secret/SyncSecretTrace.kt"
    )
    private val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")

    private val applyForProfile = payloads.slice(
        "suspend fun applyForProfile(",
        "suspend fun applyRestore("
    )

    @Test
    fun `every way a secret row is dropped has a name`() {
        listOf("unopened", "retired", "deleted").forEach { word ->
            assertTrue(
                "\"$word\" must be recorded before the row is dropped",
                applyForProfile.contains("return verdict(\"$word\")")
            )
        }
        assertTrue(
            "field 2026-12-13: the stamp gate told the two halves apart, because " +
                "this device's OWN rows come back with the stamp it already " +
                "applied and used to read `=stale` on every pull",
            applyForProfile.contains("\"held\"") &&
                applyForProfile.contains("\"stale\"") &&
                applyForProfile.contains(
                    "RealtimePrefRules.sameStamp(incomingStamp, appliedStamp)"
                )
        )
        assertTrue(
            "and a row that is written says so too",
            applyForProfile.contains("return verdict(\"applied\")")
        )
        assertTrue(
            "nothing is recorded for a key that is not a credential",
            applyForProfile.contains("if (isSecretKey) {")
        )
    }

    @Test
    fun `the verdict survives to the paste, one word per key`() {
        assertTrue(
            "the trace keeps the latest verdict per bare key",
            trace.contains("fun recordVerdict(prefKey: String, verdict: String)") &&
                trace.contains("SyncKeys.unscoped(prefKey)")
        )
        assertTrue(
            "and reads back as key=verdict pairs",
            trace.contains("fun verdictLines(): List<String>")
        )
        assertTrue(
            "the paste carries them next to the counts",
            diagnostics.contains("SyncSecretTrace.verdictLines()") &&
                diagnostics.contains("\"secret rows: \"")
        )
    }

    @Test
    fun `a fresh run starts with no verdicts`() {
        assertTrue(
            "the test hook clears the map, or every later case reads the last one",
            trace.contains("verdicts.clear()")
        )
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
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
        throw AssertionError("could not find src/main/java")
    }
}
