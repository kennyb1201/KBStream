package com.kennyb1201.kbstream.data.backup

import com.kennyb1201.kbstream.data.backup.setup.SetupPairingRules
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the backup path must be wired to (release blocker spec 2026-12-11,
 * F3/F4/F5).
 *
 * The parsing rules have their own JVM tests in [BackupDocumentTest] and
 * [BackupEncryptionTest]; this file pins the joins: validation before any
 * write, tombstones before survivor enqueues, the credential sections kept out,
 * the stream URL stripped, and the plaintext export reachable only through the
 * explicit warning on BOTH settings surfaces.
 */
class BackupManagerWiringContractTest {

    private val root = "com/kennyb1201/kbstream"
    private val backup by lazy { read("$root/data/backup/BackupManager.kt") }
    private val document by lazy { read("$root/data/backup/BackupDocument.kt") }
    private val sync by lazy { read("$root/data/sync/SupabaseSync.kt") }
    private val prefs by lazy { read("$root/data/sync/SyncPrefsPayload.kt") }
    private val dialogs by lazy { read("$root/ui/settings/BackupDialogs.kt") }
    private val strings by lazy {
        File(findSourceRoot().parentFile, "res/values/strings.xml").readText()
    }
    private val tv by lazy { read("$root/ui/settings/SettingsScreen.kt") }
    private val mobile by lazy { read("$root/ui/mobile/SettingsScreenMobile.kt") }

    @Test
    fun `the document is version 2 and carries the profile`() {
        assertEquals("the document version is 2", 2, BackupDocument.VERSION)
        assertTrue(
            "the export names the profile it belongs to",
            backup.contains("put(\"profile\", JSONObject()")
        )
        assertTrue(
            "and its scope, so a profile export cannot claim to be complete",
            backup.contains("put(\"scope\", BackupDocument.SCOPE_PROFILE)")
        )
        assertTrue(
            "complete is only earned by a household scope",
            backup.contains("household = parsed.scope == BackupDocument.SCOPE_HOUSEHOLD") &&
                SetupPairingRules.summary(
                    SetupPairingRules.Counts(),
                    owed = emptyList()
                ).startsWith("Profile setup")
        )
    }

    @Test
    fun `credentials are excluded by name, never carried`() {
        BackupDocument.EXCLUDED_SECTIONS.forEach { key ->
            assertTrue(
                "$key must never enter a backup",
                document.contains("\"$key\"")
            )
        }
        assertTrue(
            "the export filters them out of the sync builders",
            backup.contains("key !in BackupDocument.EXCLUDED_SECTIONS")
        )
        assertTrue(
            "the tracker grants are the only credentials left out, and the summary " +
                "says what did come with the file",
            backup.contains("Your API keys and profiles came with it") &&
                backup.contains("This backup carries no API keys or profile list")
        )
        val reconnects = setupReconnects()
        listOf("Supabase", "Trakt", "Simkl", "BingeCat", "MDBList", "TorBox").forEach { need ->
            assertTrue("$need is named as still to connect", reconnects.contains(need))
        }
    }

    @Test
    fun `the restore validates everything before it writes anything`() {
        val importBody = backup.substringAfter("private suspend fun importDocument(")
        assertTrue(
            "the plan (which parses and validates) comes before the apply",
            importBody.indexOf("plan(context, text)") in 0 until importBody.indexOf("apply(context, plan)")
        )
        val planBlock = backup.substringAfter("suspend fun plan(")
            .substringBefore("private fun importSummary(")
        assertTrue(
            "plan parses the document before mapping rows",
            planBlock.contains("BackupDocument.parse(text)")
        )
        assertFalse(
            "plan itself never writes",
            planBlock.contains("restorePrefsMap(") || planBlock.contains("clearAll()")
        )
        assertTrue(
            "the file importer can detect the encrypted envelope without writing",
            backup.contains("BackupEncryption.isEncrypted(text)")
        )
    }

    @Test
    fun `removed rows are tombstoned before survivors are enqueued`() {
        val apply = backup.substringAfter("suspend fun apply(")
        val tombstone = apply.indexOf("SupabaseSync.deleteHistoryRows(removedIds")
        val markers = apply.indexOf("SupabaseSync.supersedeWatchedMarkers(removedKeys")
        val survivors = apply.indexOf("plan.history.forEach { SupabaseSync.enqueueHistory")
        assertTrue("history tombstones exist", tombstone >= 0)
        assertTrue("watched retractions exist", markers >= 0)
        assertTrue("survivors are enqueued last", survivors >= 0)
        assertTrue("the ordering is tombstones, then survivors", tombstone < survivors)
        assertTrue("and both before the survivors", markers < survivors)
        assertTrue(
            "the retraction handles a signed-out device by staging it",
            sync.contains("fun supersedeWatchedMarkers(") &&
                sync.contains("stageSignedOutDelete(ids, profileId)")
        )
    }

    @Test
    fun `a stream url is never written and never imported`() {
        assertFalse(
            "the export's row mapper has no streamUrl field",
            backup.substringAfter("private fun WatchHistoryEntity.toJson()")
                .substringBefore("private fun JSONObject.toWatchHistoryEntity()")
                .contains("put(\"streamUrl\"")
        )
        assertTrue(
            "the export strips it even from a row that had one",
            backup.contains("row.remove(\"streamUrl\")")
        )
        assertTrue(
            "and the import sets it null",
            backup.contains(".copy(streamUrl = null)")
        )
    }

    @Test
    fun `a kids profile still refuses add-ons from a restore`() {
        val restore = backup.substringAfter("private fun restoreAddons(")
            .substringBefore("private fun restoreWatchedOverrides(")
        assertTrue(
            "the restore guard still refuses add-ons on a kids profile",
            restore.contains("AddonsGuard.isKids(") &&
                restore.indexOf("AddonsGuard.isKids(") <
                restore.indexOf("restoreAddonsFromBackup(")
        )
        assertTrue(
            "and the summary says so instead of silently skipping",
            backup.contains("Add-ons were not installed on a kids profile.")
        )
    }

    @Test
    fun `an empty history is present and empty, not absent`() {
        assertTrue(
            "an absent array is refused",
            document.contains("missing its watch history")
        )
        assertTrue(
            "the >50% refusal only runs when rows exist",
            document.contains("if (parsedRows.isNotEmpty())")
        )
        assertTrue(
            "and an empty restored library reports 0 titles honestly",
            backup.contains("titles = history.size")
        )
    }

    @Test
    fun `plaintext export needs the explicit warning on both surfaces`() {
        assertTrue(
            "the warning names the add-on URL risk",
            strings.contains("add-on URLs") && strings.contains("Treat it") &&
                dialogs.contains("R.string.backup_plaintext_warning")
        )
        assertTrue(
            "the encrypted path is the default button",
            dialogs.contains("R.string.backup_save_encrypted") &&
                dialogs.contains("R.string.backup_export_unencrypted") &&
                strings.contains("<string name=\"backup_save_encrypted\">SAVE ENCRYPTED</string>") &&
                strings.contains(
                    "<string name=\"backup_export_unencrypted\">EXPORT UNENCRYPTED</string>"
                )
        )
        assertTrue(
            "the TV surface can only reach plaintext through the dialog",
            tv.contains("BackupExportDialog(") &&
                tv.contains("BackupManager.exportPlaintext(") &&
                tv.contains("BackupManager.export(context, uri, secret)")
        )
        assertTrue(
            "and so can the phone",
            mobile.contains("BackupExportDialog(") &&
                mobile.contains("BackupManager.exportPlaintext(") &&
                mobile.contains("BackupManager.export(context, uri, secret)")
        )
        assertFalse(
            "no surface exports plaintext straight from the launcher",
            tv.contains("CreateDocument(\"application/json\")") ||
                mobile.contains("CreateDocument(\"application/json\")")
        )
    }

    @Test
    fun `an encrypted import asks for the passphrase on both surfaces`() {
        assertTrue(
            "the wrong-passphrase retry is a named path",
            backup.contains("NeedsPassphrase") &&
                backup.contains("BackupEncryption.WrongPassphrase")
        )
        assertTrue(
            "both surfaces draw the prompt",
            tv.contains("BackupImportPassphraseDialog(") &&
                mobile.contains("BackupImportPassphraseDialog(")
        )
        assertTrue(
            "and the profile conflict is asked, not assumed",
            tv.contains("BackupProfileConflictDialog(") &&
                mobile.contains("BackupProfileConflictDialog(") &&
                backup.contains("throw ProfileConflict(mismatch)")
        )
    }

    @Test
    fun `sections are applied through the sync builders, not a second serializer`() {
        assertTrue(
            "the restore reuses the cloud appliers",
            prefs.contains("suspend fun applyRestore(") &&
                prefs.contains("applyForKey(context, profileId, prefKey, payload, live = true)")
        )
        assertTrue(
            "and the export builds them with the same builders",
            backup.contains("PrefsPayloadBuilder.buildAll(context)")
        )
    }

    // ── 2026-12-12: profiles and API keys travel with the file ─────────────

    @Test
    fun `the profiles and the api keys are carried, and the profiles land first`() {
        assertFalse(
            "a device restore needs the profile list: it is no longer excluded",
            "profiles" in BackupDocument.EXCLUDED_SECTIONS
        )
        assertFalse(
            "and the API keys are masked in Settings, so the file must carry them",
            "api_keys" in BackupDocument.EXCLUDED_SECTIONS
        )
        assertTrue(
            "the document no longer claims to leave the API keys and PINs behind",
            !backup.contains("put(\"API keys\")") &&
                !backup.contains("put(\"profile PINs\")")
        )
        val restore = prefs.substringAfter("suspend fun applyRestore(")
            .substringBefore("_revision.value += 1")
        assertTrue(
            "the restore sorts the profiles section to the front",
            restore.contains("if (it.first == PrefsPayloadBuilder.KEY_PROFILES) 0 else 1")
        )
        assertTrue(
            "and reads the active profile only after that section is applied",
            restore.indexOf("profilesSection") in
                0 until restore.indexOf("val profileId = ProfileStorage.activeProfileId")
        )
    }

    private fun setupReconnects(): String = SetupPairingRules.summary(
        SetupPairingRules.Counts(),
        owed = SetupPairingRules.PER_DEVICE_RECONNECTS
    )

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
