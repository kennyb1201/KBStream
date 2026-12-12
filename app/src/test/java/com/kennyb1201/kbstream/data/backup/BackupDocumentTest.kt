package com.kennyb1201.kbstream.data.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The backup document's validation (release blocker spec 2026-12-11, F3/F5).
 *
 * The empty-vs-absent distinction is the field bug this pins: a device with an
 * empty library used to have a perfectly valid backup that could never be
 * restored, because "no rows" and "no array" were the same answer.
 */
class BackupDocumentTest {

    private fun document(
        history: JSONArray = JSONArray(),
        watched: JSONArray = JSONArray(),
        withHistory: Boolean = true,
        withWatched: Boolean = true,
        version: Int = 2,
        profile: JSONObject? = null,
        sections: JSONArray? = null
    ): String = JSONObject().apply {
        put("app", "kbstream")
        put("version", version)
        if (profile != null) put("profile", profile)
        if (sections != null) put("sections", sections)
        if (withHistory) put("watchHistory", history)
        if (withWatched) put("watchedStatus", watched)
    }.toString()

    private fun row(id: String, parent: String = "tt1"): JSONObject = JSONObject().apply {
        put("id", id)
        put("parentId", parent)
    }

    private fun watched(key: String): JSONObject = JSONObject().apply {
        put("key", key)
        put("isWatched", true)
    }

    @Test
    fun `an empty library is a valid backup`() {
        val parsed = BackupDocument.parse(document())
        assertEquals(0, parsed.historyRows.size)
        assertEquals(0, parsed.watchedRows.size)
        assertEquals("nothing was dropped", 0, parsed.droppedHistory)
    }

    @Test
    fun `a missing history array is still refused`() {
        try {
            BackupDocument.parse(document(withHistory = false))
            fail("a missing array is a malformed file, not an empty library")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("missing its watch history"))
        }
        try {
            BackupDocument.parse(document(withWatched = false))
            fail("and so is a missing marker array")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("missing its watched markers"))
        }
    }

    @Test
    fun `mostly unreadable rows are refused, and so is all of them`() {
        val half = JSONArray().apply {
            repeat(4) { put(row("tt1:$it:1")) }
            put(JSONObject().put("id", ""))
            put(JSONObject().put("id", "tt9").put("parentId", ""))
        }
        // Two of six unreadable is not "mostly"; six of six is.
        assertNotNull(BackupDocument.parse(document(history = half)))
        assertEquals(2, BackupDocument.parse(document(history = half)).droppedHistory)

        val allBad = JSONArray().apply {
            put(JSONObject().put("id", ""))
            put(JSONObject().put("parentId", "tt1"))
        }
        try {
            BackupDocument.parse(document(history = allBad))
            fail("an all-unreadable library is refused")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("unreadable"))
        }

        val mostlyBad = JSONArray().apply {
            put(row("tt1:1:1"))
            put(JSONObject().put("id", ""))
            put(JSONObject().put("id", ""))
        }
        try {
            BackupDocument.parse(document(history = mostlyBad))
            fail("two of three unreadable is refused")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("damaged"))
        }
    }

    @Test
    fun `a credential section is never accepted`() {
        val sections = JSONArray().apply {
            put(JSONObject().put("key", "trakt_auth").put("payload", JSONObject()))
        }
        try {
            BackupDocument.parse(document(sections = sections))
            fail("a backup claiming to carry a tracker grant is refused")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("credential section"))
        }
    }

    @Test
    fun `the profile list and the api keys are carried, not refused`() {
        // 2026-12-12: a backup that left these out could not set up a device -
        // the profile list was missing and the API keys are masked in Settings,
        // so they could not be copied across by hand either.
        val sections = JSONArray().apply {
            put(JSONObject().put("key", "profiles").put("payload", JSONObject()))
            put(JSONObject().put("key", "api_keys").put("payload", JSONObject()))
        }
        val parsed = BackupDocument.parse(document(sections = sections))
        assertEquals(listOf("profiles", "api_keys"), parsed.sections.map { it.first })
        assertTrue(
            "and neither is still named as an excluded section",
            "profiles" !in BackupDocument.EXCLUDED_SECTIONS &&
                "api_keys" !in BackupDocument.EXCLUDED_SECTIONS
        )
    }

    @Test
    fun `a profile mismatch names both sides, and the same profile is silent`() {
        val parsed = BackupDocument.parse(
            document(
                profile = JSONObject().put("id", "p-kids").put("name", "Willow")
                    .put("kidsMaxAge", 8)
            )
        )
        assertNull(
            "the same profile needs no confirmation",
            BackupDocument.mismatch(parsed, "p-kids", "Willow", true)
        )
        val mismatch = BackupDocument.mismatch(parsed, "p-dad", "Dad", false)
        assertNotNull(mismatch)
        assertTrue(mismatch!!.contains("Willow"))
        assertTrue(mismatch.contains("kids"))
        assertTrue(mismatch.contains("Dad"))
    }

    @Test
    fun `a legacy file with no identity asks first`() {
        val parsed = BackupDocument.parse(document(version = 1))
        val mismatch = BackupDocument.mismatch(parsed, "p-dad", "Dad", false)
        assertNotNull(mismatch)
        assertTrue(mismatch!!.contains("no profile identity"))
        assertTrue(mismatch.contains("Dad"))
    }

    @Test
    fun `the same id with a different kids flag still asks`() {
        val parsed = BackupDocument.parse(
            document(profile = JSONObject().put("id", "p1").put("name", "Sam"))
        )
        assertNotNull(
            "a kids backup into an adult profile (or the reverse) is never silent",
            BackupDocument.mismatch(parsed, "p1", "Sam", true)
        )
    }

    @Test
    fun `a stream url is stripped on export`() {
        val row = JSONObject().put("id", "tt1").put("streamUrl", "https://signed.test/x")
        BackupDocument.stripStreamUrl(row)
        assertTrue(!row.has("streamUrl"))
    }

    @Test
    fun `a newer document is refused with update copy`() {
        try {
            BackupDocument.parse(document(version = 99))
            fail("a newer backup is not half-imported")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("newer version"))
        }
    }
}
