package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The service-credential blob on the wire: whose blank wins, and when it publishes.
 *
 * The 2026-12-12 field report (build 0.9.862, the Dad profile): OMDb, Anime Skip,
 * OpenSubtitles and Fanart keys read as MISSING while the account copy held them -
 * ring unlocked, `secretBlobs plain=0,enc=24`, `ring=unlocked`, sync clean. Two
 * halves of the blob treated an empty value as an opinion:
 *
 *  - the applier adopted a blank from the cloud over a value the profile held, and
 *    stamped the blank with the remote time, so the good value could never be
 *    published back. A blank now neither publishes nor applies;
 *  - the push gate walked the stores a second time instead of reading the payload
 *    the builder had just stamped, so a device that pasted its keys before this
 *    blob existed could compute 0 and publish nothing.
 *
 * Source-reading style: these are the call sites, and [ApiKeySyncRulesTest] is the
 * rule itself.
 */
class ApiKeyBlobBlankContractTest {

    private val builder = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    private val sync = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")

    private val build = builder.slice("fun buildApiKeys(context: Context)", "fun apiKeysEditedAt(")
    private val apply = builder.slice("private fun applyApiKeys(", "private fun applyIptv(")
    private val gate = sync.slice(
        "if (key == PrefsPayloadBuilder.KEY_API_KEYS &&",
        "// The home order is a full-replace blob too"
    )

    @Test
    fun `the builder never puts a blank key in the blob`() {
        assertTrue(
            "a key with an edit stamp but no value must not travel - a blank is not a " +
                "clear, it is the absence of an opinion",
            build.contains("if (!ApiKeySyncRules.valueTravels(value)) return@forEach")
        )
        assertTrue(
            "and the skip comes after the stamping of a pasted-but-unstamped value, so " +
                "that device still stamps the keys it holds",
            build.indexOf("stampApiKeyEdit(context, key, now)") <
                build.indexOf("if (!ApiKeySyncRules.valueTravels(value)) return@forEach")
        )
    }

    @Test
    fun `the applier never writes a blank over the account copy`() {
        assertTrue(
            "a blank remote value is skipped before the adoption",
            apply.contains("if (!ApiKeySyncRules.valueTravels(value)) return@forEach") &&
                apply.indexOf("if (!ApiKeySyncRules.valueTravels(value)) return@forEach") <
                apply.indexOf("adoptApiKeyFromSync")
        )
        assertTrue(
            "so the local value and its stamp are left exactly as they were",
            apply.contains("leave both the value and the stamp alone")
        )
    }

    @Test
    fun `the publish gate reads the stamp the builder just made`() {
        assertTrue(
            "the payload's own updatedAt is the local side of the gate",
            gate.contains("(payload[\"updatedAt\"] as? kotlinx.serialization.json.JsonPrimitive)")
        )
        assertFalse(
            "not a second walk of the stores, which computed 0 for a key that was " +
                "pasted before the blob existed",
            gate.contains("PrefsPayloadBuilder.apiKeysEditedAt(context)")
        )
        assertTrue(
            "and the adopted copy still suppresses the echo",
            gate.contains("ApiKeySyncRules.shouldPublish(") &&
                gate.contains("apiKeysCloudAt(context)")
        )
    }

    // ── Source helpers ────────────────────────────────────────────────────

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
        return file.readText().replace(Regex("\\s+"), " ")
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
        throw AssertionError("could not find src/main/java from ${System.getProperty("user.dir")}")
    }
}
