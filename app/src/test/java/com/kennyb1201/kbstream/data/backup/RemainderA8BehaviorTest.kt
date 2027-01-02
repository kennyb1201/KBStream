package com.kennyb1201.kbstream.data.backup

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.backup.setup.SetupPairingRules
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.security.PinVault
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileManager
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = RemainderA8BehaviorTest.NoopApplication::class, sdk = [35])
class RemainderA8BehaviorTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profilesPrefs get() = Prefs.file(context, ProfileManager.PREFS_NAME)
    private val snapshotFile
        get() = File(context.noBackupFilesDir, "kbstream_pre_restore_snapshot.json")
    private val addonJson =
        "[{\"manifestUrl\":\"https://example.com/stremio/v1\",\"id\":\"x\",\"name\":\"X\",\"resources\":[\"stream\"],\"catalogs\":[]}]"

    private fun profileJson(id: String, name: String, kidsMaxAge: Int? = null): String =
        Json.encodeToString(
            ProfileManager.Profile.serializer(),
            ProfileManager.Profile(
                id = id,
                name = name,
                kidsMaxAge = kidsMaxAge,
                createdAt = if (id == "p2") 2L else 1L
            )
        )

    private fun seedTwoProfiles() {
        profilesPrefs.edit()
            .putString("profiles_json", "[${profileJson("p1", "Adult")},${profileJson("p2", "Kid", 7)}]")
            .putString("active_profile_id", "p1")
            .remove("no_active_profile")
            .putStringSet("deleted_profile_ids", setOf("old-deleted"))
            .putLong("deleted_profile_at:old-deleted", 123L)
            .commit()
        PinVault.preload(context)
        PinVault.setReadyForTest(true)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.setProfileHash(context, "p1", "old-hash-p1")
        PinVault.setProfileHash(context, "p2", "old-hash-p2")
        Prefs.file(context, "p1.kbstream_addons").edit().clear().commit()
        Prefs.file(context, "p2.kbstream_addons").edit().clear().commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        Prefs.preloadBlocking(context, "kbstream_sync_apply_stamps")
        Prefs.preloadBlocking(context, "kbstream_sync_deferred_deletes")
        Prefs.file(context, "kbstream_sync_deferred_deletes").edit().clear().commit()
        ProfileManager.resetForTest()
        ProfileManager.init(context)
        assertEquals("seeded active profile", "p1", ProfileManager.activeProfile.value?.id)
    }

    private fun profileSection(clearP1Pin: Boolean): kotlinx.serialization.json.JsonObject {
        val now = System.currentTimeMillis()
        return buildJsonObject {
            put("updatedAt", now)
            putJsonArray("profiles") {
                add(buildJsonObject {
                    put("id", "p1")
                    put("name", "Adult")
                    put("createdAt", 1L)
                    put("updatedAtMs", now)
                    if (!clearP1Pin) put("pinHash", "new-hash-p1")
                })
                add(buildJsonObject {
                    put("id", "p3")
                    put("name", "New Profile")
                    put("createdAt", 3L)
                    put("updatedAtMs", now)
                    put("pinHash", "new-hash-p3")
                })
            }
            putJsonArray("deletedProfiles") { add(JsonPrimitive("p2")) }
        }
    }

    private fun restorePlan(
        clearP1Pin: Boolean = false,
        addonsJson: String? = null
    ): BackupManager.Plan {
        val now = System.currentTimeMillis()
        val parsed = BackupDocument.Parsed(
            version = BackupDocument.VERSION,
            scope = BackupDocument.SCOPE_PROFILE,
            profile = BackupDocument.ProfileInfo("p1", "Adult", kids = false),
            historyRows = emptyList(),
            watchedRows = emptyList(),
            sections = emptyList(),
            playerPrefs = null,
            addonsJson = addonsJson,
            watchedOverrides = emptyList(),
            droppedHistory = 0,
            droppedWatched = 0,
            exportedAt = now
        )
        val imported = WatchHistoryEntity(
            id = "import-row",
            parentId = "title-1",
            type = "movie",
            name = "Imported",
            poster = null,
            streamUrl = null,
            positionMs = 10L,
            durationMs = 100L,
            updatedAt = now
        )
        return BackupManager.Plan(
            parsed = parsed,
            history = listOf(imported),
            watched = emptyList(),
            sections = listOf(
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_PROFILES to
                    profileSection(clearP1Pin)
            ),
            mismatch = null,
            counts = SetupPairingRules.Counts(),
            summary = "test"
        )
    }

    @Before
    fun setUp() {
        BackupManager.setRestoreFailureForTest(null)
        BackupManager.setPostCommitFailureForTest(null)
        ProfileManager.activeProfileChangeHookForTest = null
        PinVault.preload(context)
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.clearProfileHash(context, "p1")
        PinVault.clearProfileHash(context, "p2")
        PinVault.clearProfileHash(context, "p3")
        snapshotFile.delete()
        profilesPrefs.edit().clear().commit()
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        Prefs.file(context, "kbstream_sync_deferred_deletes").edit().clear().commit()
        Prefs.file(context, "p1.kbstream_addons").edit().clear().commit()
        Prefs.file(context, "p2.kbstream_addons").edit().clear().commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.preloadBlocking(context, "kbstream_sync_apply_stamps")
        Prefs.preloadBlocking(context, "kbstream_sync_deferred_deletes")
        ProfileManager.resetForTest()
        clearHistoryDatabases()
    }

    private fun clearHistoryDatabases() = runBlocking {
        val legacy = WatchHistoryDatabase.getInstance(context)
        legacy.watchHistoryDao().clearAll()
        legacy.watchedStatusDao().clearAll()
        listOf("p1", "p2", "p3").forEach { profileId ->
            val db = WatchHistoryDatabase.getInstanceScoped(context, profileId)
            db.watchHistoryDao().clearAll()
            db.watchedStatusDao().clearAll()
        }
    }

    @After
    fun tearDown() {
        BackupManager.setRestoreFailureForTest(null)
        BackupManager.setPostCommitFailureForTest(null)
        ProfileManager.activeProfileChangeHookForTest = null
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.clearProfileHash(context, "p1")
        PinVault.clearProfileHash(context, "p2")
        PinVault.clearProfileHash(context, "p3")
        snapshotFile.delete()
        profilesPrefs.edit().clear().commit()
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        Prefs.file(context, "kbstream_sync_deferred_deletes").edit().clear().commit()
        Prefs.file(context, "p1.kbstream_addons").edit().clear().commit()
        Prefs.file(context, "p2.kbstream_addons").edit().clear().commit()
        ProfileManager.resetForTest()
        clearHistoryDatabases()
    }

    @Test
    fun `init drops old active before emitting both switch and empty branches`() {
        seedTwoProfiles()
        val seenAtDrop = mutableListOf<String?>()
        ProfileManager.activeProfileChangeHookForTest = {
            seenAtDrop += ProfileManager.activeProfile.value?.id
        }

        val wroteP2 = profilesPrefs.edit().putString("active_profile_id", "p2").commit()
        val rawActive = profilesPrefs.getString("active_profile_id", null)
        val vaultReady = PinVault.isReady(context)
        val prefsLoaded = Prefs.isLoaded(context, ProfileManager.PREFS_NAME)
        ProfileManager.init(context)
        assertEquals(
            "init switch emits p2 (wrote=$wroteP2 rawActive=$rawActive vaultReady=$vaultReady " +
                "prefsLoaded=$prefsLoaded loadedState=${ProfileManager.loadState.value} " +
                "profiles=${ProfileManager.profiles.value.map { it.id }})",
            "p2",
            ProfileManager.activeProfile.value?.id
        )
        assertEquals("switch drop sees previous p1", listOf<String?>("p1"), seenAtDrop)

        seenAtDrop.clear()
        profilesPrefs.edit()
            .putString("profiles_json", "[]")
            .putString("active_profile_id", "p2")
            .remove("no_active_profile")
            .commit()
        ProfileManager.init(context)
        assertNull("empty init clears active", ProfileManager.activeProfile.value)
        assertEquals("empty drop sees previous p2 before emit", listOf<String?>("p2"), seenAtDrop)
    }

    @Test
    fun `async active-removed drop sees old active before emitting null`() {
        seedTwoProfiles()
        val seenAtDrop = mutableListOf<String?>()
        ProfileManager.activeProfileChangeHookForTest = {
            seenAtDrop += ProfileManager.activeProfile.value?.id
        }
        val now = System.currentTimeMillis()
        val payload = buildJsonObject {
            put("updatedAt", now)
            putJsonArray("profiles") { }
            // Remove the active p1 while p2 survives the last-profile guard.
            putJsonArray("deletedProfiles") {
                add(JsonPrimitive("p1"))
            }
        }
        val result = ProfileManager.applyProfilesPayload(context, payload)
        assertFalse("active-removed payload is applied: $result", result.startsWith("refused"))
        assertEquals("drop hook sees old p1 before emit", listOf<String?>("p1"), seenAtDrop)
        assertNull("active becomes null after drop", ProfileManager.activeProfile.value)
    }

    @Test
    fun `failed restore never clears PIN or publishes addons precommit`() = runBlocking {
        seedTwoProfiles()
        val addons = AddonManager.getInstance(context)
        addons.refreshAddons("p1")
        var pinAtFailure: String? = "unset"
        var addonIdsAtFailure: Set<String> = setOf("unset")
        BackupManager.setRestoreFailureForTest {
            pinAtFailure = PinVault.profileHash(context, "p1")
            addonIdsAtFailure = addons.installedAddons.value.map { it.id }.toSet()
            throw IllegalStateException("injected restore failure")
        }
        var failed = false
        try {
            BackupManager.apply(context, restorePlan(clearP1Pin = true, addonsJson = addonJson))
        } catch (error: IllegalStateException) {
            failed = error.message == "injected restore failure"
        } finally {
            BackupManager.setRestoreFailureForTest(null)
        }
        assertTrue("injected failure aborts restore", failed)
        assertEquals("PIN not cleared at precommit failure point", "old-hash-p1", pinAtFailure)
        assertFalse("addons not published at precommit failure point", "x" in addonIdsAtFailure)
        assertEquals("rollback keeps old PIN", "old-hash-p1", PinVault.profileHash(context, "p1"))

        BackupManager.apply(context, restorePlan(clearP1Pin = true, addonsJson = addonJson))
        assertNull("PIN cleared after commit", PinVault.profileHash(context, "p1"))
        assertTrue(
            "addons published after commit",
            addons.installedAddons.value.any { it.id == "x" }
        )
    }

    @Test
    fun `post-commit failure surfaces retains snapshot and recovery restores pre-restore state`() = runBlocking {
        seedTwoProfiles()
        val capturedDbName = WatchHistoryDatabase.activeFileName(context)
        val db = WatchHistoryDatabase.getInstanceScoped(context)
        db.watchHistoryDao().upsertAllRaw(
            listOf(
                WatchHistoryEntity(
                    id = "local-row",
                    parentId = "local-title",
                    type = "movie",
                    name = "Local",
                    poster = null,
                    streamUrl = null,
                    positionMs = 20L,
                    durationMs = 200L,
                    updatedAt = 10L
                )
            )
        )
        BackupManager.setPostCommitFailureForTest {
            throw IllegalStateException("postcommit failure")
        }
        var failed = false
        try {
            BackupManager.apply(context, restorePlan())
        } catch (error: IllegalStateException) {
            failed = error.message == "postcommit failure"
        } finally {
            BackupManager.setPostCommitFailureForTest(null)
        }
        assertTrue("post-commit failure surfaces", failed)
        assertTrue("snapshot retained for recovery", snapshotFile.isFile)
        assertEquals(
            "DB transaction committed before deferred failure",
            "import-row",
            db.watchHistoryDao().getAllRowsPaged(100, 0).first().id
        )
        val snapshotJson = JSONObject(snapshotFile.readText())
        val snapshotProfile = snapshotJson.optJSONObject("profile")?.optString("id")
        val snapshotDb = snapshotJson.optJSONObject("_rollback")?.optString("historyDb")
        assertTrue("recovery restores snapshot", BackupManager.recoverInterruptedRestore(context))
        assertFalse("snapshot removed after recovery", snapshotFile.exists())
        val activeDb = WatchHistoryDatabase.getInstanceScoped(context)
        val activeRows = activeDb.watchHistoryDao().getAllRowsPaged(100, 0).map { it.id }
        val oldRows = db.watchHistoryDao().getAllRowsPaged(100, 0).map { it.id }
        assertEquals(
            "local row restored from snapshot (profile=$snapshotProfile snapshotDb=$snapshotDb " +
                "captured=$capturedDbName activeNow=${WatchHistoryDatabase.activeFileName(context)} " +
                "oldRows=$oldRows activeRows=$activeRows)",
            listOf("local-row"),
            activeRows
        )
        assertTrue(
            "recovery reaches MainActivity caller",
            source("MainActivity.kt").contains("BackupManager\n                            .recoverInterruptedRestore")
        )
    }

    @Test
    fun `post-commit PIN clear failure surfaces and retains snapshot`() = runBlocking {
        seedTwoProfiles()
        PinVault.setProfileClearFailureForTest("p1")
        var message = ""
        try {
            BackupManager.apply(context, restorePlan(clearP1Pin = true))
        } catch (error: IllegalStateException) {
            message = error.message.orEmpty()
        } finally {
            PinVault.setProfileClearFailureForTest(null)
        }
        assertTrue("deferred PIN clear failure surfaces: $message", message.contains("clear PIN"))
        assertTrue("snapshot retained after deferred PIN failure", snapshotFile.isFile)
        assertTrue("recovery succeeds after failure cleared", BackupManager.recoverInterruptedRestore(context))
        assertEquals("old PIN restored by recovery", "old-hash-p1", PinVault.profileHash(context, "p1"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
