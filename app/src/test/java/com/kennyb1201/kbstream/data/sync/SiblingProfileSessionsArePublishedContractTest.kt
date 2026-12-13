package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A session saved under ANOTHER profile is published, not just the active one
 * (field 2026-12-13, follow-up to [SecretKeysReachTheirOwnProfileContractTest]).
 *
 * Dad's keys were on the phone and still never arrived on the Fire Stick, even
 * after a password unlock and Sync Now. The pull was half the story: the bulk
 * push built its blobs from the ACTIVE profile's stores only, so a device that
 * held its other profiles' tracker sessions enqueued nothing for them and the
 * cloud held no row for the sibling to pull. Reading and publishing have to be
 * symmetric, or the row a sibling needs simply does not exist.
 */
class SiblingProfileSessionsArePublishedContractTest {

    private val sync = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
    private val payloads = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")

    private val pushPrefs = sync.slice(
        "private suspend fun pushPrefsBlobs(",
        "_lastPushedPrefKeys.value = published.joinToString"
    )

    @Test
    fun `the bulk push visits every profile but the active one`() {
        assertTrue(
            "siblings are read from the profile list, not assumed",
            pushPrefs.contains("ProfileManager.profiles.value") &&
                pushPrefs.contains(".filter { sibling -> sibling != pid }")
        )
        assertTrue(
            "each sibling's sessions are built and enqueued under its own scope",
            pushPrefs.contains(
                "PrefsPayloadBuilder.buildSiblingTrackerSessions(context, sibling)"
            ) && pushPrefs.contains("enqueuePrefs(context, key, payload, sibling)")
        )
    }

    @Test
    fun `every tracker session the active profile publishes is published for a sibling`() {
        val sibling = payloads.slice(
            "fun buildSiblingTrackerSessions(",
            "Only keys with a local edit stamp are published"
        )
        listOf(
            "hasSimklAuthToPublish(context, profileId)",
            "hasTraktAuthToPublish(context, profileId)",
            "hasBingeCatAuthToPublish(context, profileId)",
            "hasKitsuAuthToPublish(context, profileId)",
            "hasMalAuthToPublish(context, profileId)",
            "hasAnilistAuthToPublish(context, profileId)"
        ).forEach { gate ->
            assertTrue("sibling pass is missing $gate", sibling.contains(gate))
        }
    }

    @Test
    fun `the sibling builders read the profile they are asked about`() {
        listOf(
            "fun buildTraktAuth(context: Context, profileId: String? = null)",
            "fun buildBingeCatAuth(context: Context, profileId: String? = null)",
            "fun buildKitsuAuth(context: Context, profileId: String? = null)",
            "fun buildMalAuth(context: Context, profileId: String? = null)",
            "fun buildAnilistAuth(context: Context, profileId: String? = null)",
            "fun buildSimklAuth(context: Context, profileId: String? = null)"
        ).forEach { signature ->
            assertTrue("missing $signature", payloads.contains(signature))
        }
        assertTrue(
            "the Trakt store resolves the named profile, not the active one",
            payloads.contains(
                "fun buildTraktAuth(context: Context, profileId: String? = null): JsonObject {\n" +
                    "        val store = traktAuthStore(context, profileId)"
            )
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
