package com.kennyb1201.kbstream.data.backup

import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Settings Batch A (backup safety) and the search budget unit pin from Batch C1.
 *
 * The JVM half pins the validation gates that must reject crafted files before
 * any write; the source half pins the UI/data joins the JVM cannot run without
 * an Android device.
 */
class BackupSafetyImprovementsTest {

    private val root = "com/kennyb1201/kbstream"
    private val backup by lazy { read("$root/data/backup/BackupManager.kt") }
    private val document by lazy { read("$root/data/backup/BackupDocument.kt") }
    private val encryption by lazy { read("$root/data/backup/BackupEncryption.kt") }
    private val dialogs by lazy { read("$root/ui/settings/BackupDialogs.kt") }
    private val tv by lazy { read("$root/ui/settings/SettingsScreen.kt") }
    private val mobile by lazy { read("$root/ui/mobile/SettingsScreenMobile.kt") }
    private val search by lazy { read("$root/ui/settings/SettingsSearch.kt") }
    private val diagnostics by lazy { read("$root/data/reporting/Diagnostics.kt") }

    private fun document(
        sections: JSONArray? = null,
        prefs: JSONObject? = null
    ): String = JSONObject().apply {
        put("app", "kbstream")
        put("version", 2)
        put("watchHistory", JSONArray())
        put("watchedStatus", JSONArray())
        if (sections != null) put("sections", sections)
        if (prefs != null) put("prefs", prefs)
    }.toString()

    @Test
    fun `a crafted iteration count is rejected before the kdf runs`() {
        val sealed = BackupEncryption.encrypt("{\"app\":\"kbstream\"}", "correct horse")
        val lines = sealed.lines()
        val header = JSONObject(String(Base64.getDecoder().decode(lines[1]), Charsets.UTF_8))
        header.put("iterations", 99_000_000)
        val tamperedHeader = Base64.getEncoder()
            .encodeToString(header.toString().toByteArray(Charsets.UTF_8))
        val tampered = "${lines[0]}\n$tamperedHeader\n${lines[2]}\n"
        val started = System.nanoTime()
        try {
            BackupEncryption.decrypt(tampered, "correct horse")
            fail("an absurd PBKDF2 count must be refused")
        } catch (malformed: BackupEncryption.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("unreadable"))
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("rejection must be fast, took ${elapsedMs}ms", elapsedMs < 1_000)
        assertEquals("the ceiling is declared", 1_000_000, BackupEncryption.MAX_ITERATIONS)
    }

    @Test
    fun `an unknown section is reported and refused`() {
        val sections = JSONArray().apply {
            put(JSONObject().put("key", "mystery_section").put("payload", JSONObject()))
        }
        try {
            BackupDocument.parse(document(sections = sections))
            fail("an unknown section must not be silently dropped")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("unknown settings section"))
        }
    }

    @Test
    fun `player prefs are allowlisted and type checked`() {
        val unknown = JSONObject().put("player", JSONObject().put("injected_key", "x"))
        try {
            BackupDocument.parse(document(prefs = unknown))
            fail("an unknown player pref must be refused")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("unknown player setting"))
        }
        val wrongType = JSONObject().put(
            "player",
            JSONObject().put("app_language", JSONObject().put("nested", "x"))
        )
        try {
            BackupDocument.parse(document(prefs = wrongType))
            fail("a nested player pref value must be refused")
        } catch (malformed: BackupDocument.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("wrong type"))
        }
        val valid = BackupDocument.parse(
            document(
                prefs = JSONObject().put(
                    "player",
                    JSONObject().put("app_language", "es").put("auto_play_next", true)
                        .put("auto_play_wait_sec", 5)
                )
            )
        )
        assertEquals("es", valid.playerPrefs?.getString("app_language"))
    }

    @Test
    fun `encrypted export never falls back to plaintext on either surface`() {
        listOf("TV" to tv, "phone" to mobile).forEach { (surface, source) ->
            assertFalse(
                "$surface still has the old plaintext fallback branch",
                source.contains("if (plain || secret == null)")
            )
            assertTrue(
                "$surface aborts encrypted intent when the passphrase is missing",
                source.contains("secret.isNullOrEmpty() ->") &&
                    source.contains("R.string.settings_export_cancelled_passphrase_lost")
            )
        }
        assertTrue(
            "the snapshot is written before apply and rolled back on failure",
            backup.contains("PRE_RESTORE_SNAPSHOT") &&
                backup.contains("restoreSnapshot(context, recovery)") &&
                backup.contains("recoverInterruptedRestore")
        )
        assertTrue(
            "the summary names merge scope and household profiles",
            backup.contains("Restore merges settings by section") &&
                backup.contains("sanitizeHouseholdSection") &&
                backup.contains("describeChanges")
        )
        assertTrue(
            "export and restore filter through the allowlist",
            document.contains("ALLOWED_SECTIONS") &&
                document.contains("ALLOWED_PLAYER_PREFS") &&
                backup.contains("key in BackupDocument.ALLOWED_SECTIONS")
        )
    }

    @Test
    fun `passphrases are masked with explicit reveal and busy guard`() {
        assertTrue(dialogs.contains("PasswordVisualTransformation()"))
        assertTrue(dialogs.contains("settings_show") && dialogs.contains("guide_hide"))
        assertTrue(dialogs.contains("busy: Boolean = false"))
        assertTrue(dialogs.contains("passphrase = \"\""))
        assertTrue(encryption.contains("MAX_ITERATIONS"))
    }

    @Test
    fun `search scroll budget compares nanoseconds with nanoseconds`() {
        assertFalse(
            "the raw millisecond budget must never be compared to a frame clock",
            tv.contains("withFrameNanos { it } - startedAt >= SETTINGS_SEARCH_SCROLL_BUDGET_MS")
        )
        assertTrue(
            tv.contains("withFrameNanos { it } - startedAt >= SETTINGS_SEARCH_SCROLL_BUDGET_NS")
        )
        assertTrue(
            search.contains("SETTINGS_SEARCH_SCROLL_BUDGET_NS =\n    SETTINGS_SEARCH_SCROLL_BUDGET_MS * 1_000_000L")
        )
        assertTrue(
            "the phone uses the same nanosecond budget",
            mobile.contains("withFrameNanos { it } - startedAt < SETTINGS_SEARCH_SCROLL_BUDGET_NS")
        )
    }

    @Test
    fun `diagnostics press moves work off main and marks clipboard sensitive`() {
        assertTrue(diagnostics.contains("suspend fun press(context: Context): String = withContext(Dispatchers.IO)"))
        assertTrue(diagnostics.contains("ClipDescription.EXTRA_IS_SENSITIVE"))
        assertTrue(diagnostics.contains("withContext(Dispatchers.Main)"))
        assertTrue(
            "one TOKEN STORE row on the TV sync-health section",
            Regex("SyncStatRow\\(\\s*stringResource\\(R\\.string\\.settings_sync_token_store\\)").findAll(tv).count() == 1
        )
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val main = File(dir, "src/main/java")
            if (main.isDirectory) return main
            val underApp = File(dir, "app/src/main/java")
            if (underApp.isDirectory) return underApp
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
