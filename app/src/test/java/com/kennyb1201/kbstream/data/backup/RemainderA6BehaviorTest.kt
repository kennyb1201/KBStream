package com.kennyb1201.kbstream.data.backup

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.backup.setup.SetupPairingRules
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.security.PinVault
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.PrefsApplyStamps
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = RemainderA6BehaviorTest.NoopApplication::class, sdk = [35])
class RemainderA6BehaviorTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profilesPrefs get() = Prefs.file(context, ProfileManager.PREFS_NAME)
    private val snapshotFile
        get() = File(context.noBackupFilesDir, "kbstream_pre_restore_snapshot.json")

    private fun profileJson(
        id: String,
        name: String,
        kidsMaxAge: Int? = null
    ): String = Json.encodeToString(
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
            .putLong("profile_edit_at:p1", 501L)
            .putLong("profile_edit_at:p2", 502L)
            .commit()
        PinVault.preload(context)
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.setProfileHash(context, "p1", "old-hash-p1")
        PinVault.setProfileHash(context, "p2", "old-hash-p2")
        PinVault.clearProfileHash(context, "p3")
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        Prefs.preloadBlocking(context, "kbstream_sync_apply_stamps")
        ProfileManager.resetForTest()
        ProfileManager.init(context)
    }

    private fun restorePlan(): BackupManager.Plan {
        val now = System.currentTimeMillis()
        val profiles = buildJsonObject {
            put("updatedAt", now)
            putJsonArray("profiles") {
                add(buildJsonObject {
                    put("id", "p1")
                    put("name", "Adult")
                    put("createdAt", 1L)
                    put("updatedAtMs", now)
                    put("pinHash", "new-hash-p1")
                })
                add(buildJsonObject {
                    put("id", "p3")
                    put("name", "New Profile")
                    put("createdAt", 3L)
                    put("updatedAtMs", now)
                    put("pinHash", "new-hash-p3")
                })
            }
            putJsonArray("deletedProfiles") { add(kotlinx.serialization.json.JsonPrimitive("p2")) }
        }
        val parsed = BackupDocument.Parsed(
            version = BackupDocument.VERSION,
            scope = BackupDocument.SCOPE_PROFILE,
            profile = BackupDocument.ProfileInfo("p1", "Adult", kids = false),
            historyRows = emptyList(),
            watchedRows = emptyList(),
            sections = emptyList(),
            playerPrefs = null,
            addonsJson = null,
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
            sections = listOf(PrefsPayloadBuilder.KEY_PROFILES to profiles),
            mismatch = null,
            counts = SetupPairingRules.Counts(),
            summary = "test"
        )
    }

    private suspend fun failRestoreWithInjection(plan: BackupManager.Plan) {
        BackupManager.setRestoreFailureForTest {
            throw IllegalStateException("injected restore failure")
        }
        var failed = false
        try {
            BackupManager.apply(context, plan)
        } catch (error: IllegalStateException) {
            failed = error.message == "injected restore failure"
        } finally {
            BackupManager.setRestoreFailureForTest(null)
        }
        assertTrue("injected failure must abort the restore", failed)
    }

    @Before
    fun setUp() {
        BackupManager.setRestoreFailureForTest(null)
        PinVault.preload(context)
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.clearProfileHash(context, "p1")
        PinVault.clearProfileHash(context, "p2")
        PinVault.clearProfileHash(context, "p3")
        snapshotFile.delete()
        profilesPrefs.edit().clear().commit()
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.preloadBlocking(context, "kbstream_sync_apply_stamps")
        ProfileManager.resetForTest()
        runBlocking {
            val db = WatchHistoryDatabase.getInstanceScoped(context)
            db.watchHistoryDao().clearAll()
            db.watchedStatusDao().clearAll()
        }
    }

    @After
    fun tearDown() {
        BackupManager.setRestoreFailureForTest(null)
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.clearProfileHash(context, "p1")
        PinVault.clearProfileHash(context, "p2")
        PinVault.clearProfileHash(context, "p3")
        snapshotFile.delete()
        profilesPrefs.edit().clear().commit()
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        ProfileManager.resetForTest()
        runBlocking {
            val db = WatchHistoryDatabase.getInstanceScoped(context)
            db.watchHistoryDao().clearAll()
            db.watchedStatusDao().clearAll()
        }
    }

    @Test
    fun `failed restore rolls back exact multi-profile pins tombstones stamps and snapshot`() = runBlocking {
        seedTwoProfiles()
        val oldStamp = System.currentTimeMillis() - 60_000L
        PrefsApplyStamps.recordApplied(context, "global", PrefsPayloadBuilder.KEY_PROFILES, oldStamp)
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

        failRestoreWithInjection(restorePlan())

        val raw = profilesPrefs.getString("profiles_json", null) ?: ""
        val ids = JSONArray(raw).let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertEquals("failed restore's new profile must be gone", setOf("p1", "p2"), ids)
        val tombstones = profilesPrefs.getStringSet("deleted_profile_ids", emptySet()).orEmpty()
        assertTrue("old tombstone restored", "old-deleted" in tombstones)
        assertTrue("tombstone recorded by failed restore removed", "p2" !in tombstones)
        assertTrue("tombstone timestamp restored", profilesPrefs.contains("deleted_profile_at:old-deleted"))
        assertEquals(501L, profilesPrefs.getLong("profile_edit_at:p1", 0L))
        assertEquals(502L, profilesPrefs.getLong("profile_edit_at:p2", 0L))
        assertEquals(
            "failed restore must not advance the profiles apply stamp",
            oldStamp,
            PrefsApplyStamps.applied(context, "global", PrefsPayloadBuilder.KEY_PROFILES)
        )
        assertEquals("old-hash-p1", PinVault.profileHash(context, "p1"))
        assertEquals("old-hash-p2", PinVault.profileHash(context, "p2"))
        assertNull("failed restore's new vault PIN cleared", PinVault.profileHash(context, "p3"))
        assertEquals("local DB row restored", 1, db.watchHistoryDao().getAllRowsPaged(100, 0).size)
        assertEquals("local-row", db.watchHistoryDao().getAllRowsPaged(100, 0).first().id)
        assertTrue("successful rollback removes the snapshot", !snapshotFile.exists())
    }

    @Test
    fun `failed restore keeps snapshot when rollback cannot clear new pin`() = runBlocking {
        seedTwoProfiles()
        PinVault.setProfileClearFailureForTest("p3")
        failRestoreWithInjection(restorePlan())
        assertTrue("snapshot is retained when rollback fails", snapshotFile.exists())
        assertNotNull("snapshot still carries rollback state", snapshotFile.readText().let {
            JSONObject(it).optJSONObject("_rollback")
        })
    }

    @Test
    fun `no active marker beats stale in-memory active profile`() {
        seedTwoProfiles()
        assertEquals("p1", ProfileManager.activeProfile.value?.id)
        profilesPrefs.edit()
            .remove("active_profile_id")
            .putBoolean("no_active_profile", true)
            .commit()
        assertNull("resolver must not hand back stale adult", ProfileStorage.activeProfileId(context))
        ProfileManager.init(context)
        assertNull("init must clear stale active profile", ProfileManager.activeProfile.value)
    }
}
