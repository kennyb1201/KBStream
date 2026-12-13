package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A tracker key that belongs to another profile still reaches the device
 * (field 2026-12-13).
 *
 * Dad's profile lived on the Fire Stick. The other devices had Trakt, Simkl and
 * AniList sessions saved for it, sealed under the account's data key - and the
 * Stick showed none of them. `pullPrefs` filtered every row to the ACTIVE
 * profile's scope, so a sibling's SECRET row was dropped at cold start and only
 * ever read after switching to that profile, which the Stick never does.
 *
 * The realtime path has applied a row by its OWNER for a long time
 * ([PrefsPayloadApplier.applyForProfile]); the pull is the one that had to catch
 * up. Pinned here, from the source, because nothing about this failure is
 * visible: a dropped row and an account with no keys look the same on screen.
 */
class SecretKeysReachTheirOwnProfileContractTest {

    private val sync = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")

    private val pullPrefs = sync.slice(
        "private suspend fun pullPrefs(",
        "private suspend fun pushHistory("
    )

    @Test
    fun `a secret row is applied to the profile its key names`() {
        assertTrue(
            "the owner is read from the stored key, never from the active profile",
            pullPrefs.contains("val owner = SyncKeys.scopeOf(storedKey)")
        )
        assertTrue(
            "and a SECRET row is applied to that owner's store",
            pullPrefs.contains("PrefsPayloadApplier.applyForProfile(") &&
                pullPrefs.contains("context, owner, unscopedKey(storedKey), row.payload")
        )
        assertTrue(
            "before the active-profile filter can drop it",
            pullPrefs.indexOf("if (secret && owner != null)") <
                pullPrefs.indexOf("if (!storedKeyMatchesProfile(storedKey, pid)) continue")
        )
    }

    @Test
    fun `the owner is validated exactly as the realtime path validates it`() {
        assertTrue(
            "a deleted or unknown owner's row is refused, not written",
            pullPrefs.contains("RealtimePrefRules.ownerAllowed(owner, known, gone)")
        )
        assertTrue(
            "and the refusal is counted without naming the payload",
            pullPrefs.contains("pull prefs: secret row dropped (owner ")
        )
    }

    @Test
    fun `the plain rows keep the filter they always had`() {
        assertTrue(
            "a non-secret row is still the active profile's business only",
            pullPrefs.contains("if (!storedKeyMatchesProfile(storedKey, pid)) continue")
        )
        assertTrue(
            "and the profiles blob is still applied before any scoped row",
            pullPrefs.indexOf("PrefsPayloadBuilder.KEY_PROFILES") <
                pullPrefs.indexOf("if (!storedKeyMatchesProfile(storedKey, pid)) continue")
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
