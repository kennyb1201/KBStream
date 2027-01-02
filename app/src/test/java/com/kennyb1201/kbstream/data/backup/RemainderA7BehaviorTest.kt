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
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.SyncDeferredDeletes
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.json.JSONArray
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
@Config(application = RemainderA7BehaviorTest.NoopApplication::class, sdk = [35])
class RemainderA7BehaviorTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profilesPrefs get() = Prefs.file(context, ProfileManager.PREFS_NAME)
    private val deferredPrefs get() = Prefs.file(context, "kbstream_sync_deferred_deletes")
    private val snapshotFile
        get() = File(context.noBackupFilesDir, "kbstream_pre_restore_snapshot.json")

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
            .putLong("deleted_profile_at:old-deleted", System.currentTimeMillis())
            .commit()
        PinVault.preload(context)
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.setProfileHash(context, "p1", "old-hash-p1")
        PinVault.setProfileHash(context, "p2", "old-hash-p2")
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        Prefs.preloadBlocking(context, "kbstream_sync_apply_stamps")
        Prefs.preloadBlocking(context, "kbstream_sync_deferred_deletes")
        deferredPrefs.edit().clear().commit()
        Prefs.preloadBlocking(context, "p2.kbstream_a7_seed")
        Prefs.file(context, "p2.kbstream_a7_seed").edit().putString("keep", "p2-data").commit()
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
            sections = listOf(com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_PROFILES to profiles),
            mismatch = null,
            counts = SetupPairingRules.Counts(),
            summary = "test"
        )
    }

    @Before
    fun setUp() {
        // Production attaches the app context in SupabaseSync.init; signed-out
        // delete staging depends on that context, so mirror it for the test.
        SupabaseSync.appContextRef = java.lang.ref.WeakReference(context)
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
        deferredPrefs.edit().clear().commit()
        Prefs.file(context, "p2.kbstream_a7_seed").edit().clear().commit()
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
        SupabaseSync.appContextRef = null
        BackupManager.setRestoreFailureForTest(null)
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.clearProfileHash(context, "p1")
        PinVault.clearProfileHash(context, "p2")
        PinVault.clearProfileHash(context, "p3")
        snapshotFile.delete()
        profilesPrefs.edit().clear().commit()
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        deferredPrefs.edit().clear().commit()
        Prefs.file(context, "p2.kbstream_a7_seed").edit().clear().commit()
        ProfileManager.resetForTest()
        clearHistoryDatabases()
    }

    @Test
    fun `failure before restore commit leaves profile purge tombstones and sync deletes deferred`() = runBlocking {
        seedTwoProfiles()
        SyncDeferredDeletes.rememberAccount(context, "acct-a7")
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
        var stateAtFailure: Triple<Boolean, Boolean, Boolean>? = null
        BackupManager.setRestoreFailureForTest {
            stateAtFailure = Triple(
                "p2" in profilesPrefs.getStringSet("deleted_profile_ids", emptySet()).orEmpty(),
                Prefs.file(context, "p2.kbstream_a7_seed").getString("keep", null) == "p2-data",
                SyncDeferredDeletes.stagedFor(context, "acct-a7").isNotEmpty()
            )
            throw IllegalStateException("injected restore failure")
        }
        var failed = false
        try {
            BackupManager.apply(context, restorePlan())
        } catch (error: IllegalStateException) {
            failed = error.message == "injected restore failure"
        } finally {
            BackupManager.setRestoreFailureForTest(null)
        }
        assertTrue("injected failure aborts restore", failed)
        assertEquals(
            "at failure point: tombstone not recorded, profile not purged, sync delete not staged",
            Triple(false, true, false),
            stateAtFailure
        )
        assertFalse("p2 remains untombstoned after rollback", "p2" in profilesPrefs.getStringSet("deleted_profile_ids", emptySet()).orEmpty())
        assertEquals("p2 profile data survives failed restore", "p2-data", Prefs.file(context, "p2.kbstream_a7_seed").getString("keep", null))
        assertTrue("no history delete staged for failed restore", SyncDeferredDeletes.stagedFor(context, "acct-a7").isEmpty())
        assertEquals("local DB row restored", "local-row", db.watchHistoryDao().getAllRowsPaged(100, 0).first().id)
    }

    @Test
    fun `successful restore runs deferred profile purge tombstones and sync deletes after commit`() = runBlocking {
        seedTwoProfiles()
        SyncDeferredDeletes.rememberAccount(context, "acct-a7")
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
        BackupManager.apply(context, restorePlan())

        val tombstones = profilesPrefs.getStringSet("deleted_profile_ids", emptySet()).orEmpty()
        assertTrue("restored tombstone applies after commit", "p2" in tombstones)
        assertTrue("old tombstone survives", "old-deleted" in tombstones)
        assertNull(
            "deleted profile data is purged after commit",
            Prefs.file(context, "p2.kbstream_a7_seed").getString("keep", null)
        )
        val ids = JSONArray(profilesPrefs.getString("profiles_json", "[]")!!).let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertEquals(setOf("p1", "p3"), ids)
        val staged = SyncDeferredDeletes.stagedFor(context, "acct-a7")
        assertTrue(
            "removed history row is staged as a tombstone after commit: $staged",
            staged.any { it.key.contains("local-row") || it.payloadJson.contains("local-row") }
        )
        assertEquals("imported row is in DB", "import-row", db.watchHistoryDao().getAllRowsPaged(100, 0).first().id)
    }

    @Test
    fun `restore refuses to capture an unloaded identity store before snapshot`() = runBlocking {
        seedTwoProfiles()
        snapshotFile.delete()
        PinVault.setReadyForTest(false)
        var message = ""
        try {
            BackupManager.apply(context, restorePlan())
        } catch (error: IllegalStateException) {
            message = error.message.orEmpty()
        } finally {
            PinVault.setReadyForTest(null)
        }
        assertTrue("refusal names unloaded identity store: $message", message.contains("not loaded"))
        assertFalse("no snapshot captured from unloaded store", snapshotFile.exists())
        val tombstones = profilesPrefs.getStringSet("deleted_profile_ids", emptySet()).orEmpty()
        assertEquals("profile store unchanged", setOf("old-deleted"), tombstones)
        assertTrue(
            "existing profiles unchanged",
            profilesPrefs.getString("profiles_json", "")!!.contains("\"p2\"")
        )
    }

    @Test
    fun `init clears stale profiles on authoritative empty list and switches active with full transition`() {
        seedTwoProfiles()
        val changed = mutableListOf<String?>()
        ProfileManager.activeProfileChangeHookForTest = { changed += it }

        profilesPrefs.edit().putString("active_profile_id", "p2").commit()
        ProfileManager.init(context)
        assertEquals("init switches active to stored p2", "p2", ProfileManager.activeProfile.value?.id)
        assertTrue("init switch runs full active transition: $changed", "p2" in changed)

        changed.clear()
        profilesPrefs.edit()
            .putString("profiles_json", "[]")
            .putString("active_profile_id", "p2")
            .remove("no_active_profile")
            .commit()
        ProfileManager.init(context)
        assertTrue("authoritative empty list clears stale profiles", ProfileManager.profiles.value.isEmpty())
        assertNull("authoritative empty list clears active", ProfileManager.activeProfile.value)
        assertTrue("empty clear runs inactive transition: $changed", null in changed)
    }

    @Test
    fun `restore commits are checked and identity recheck is nonblocking`() {
        val backup = source("data/backup/BackupManager.kt")
        assertTrue("exact prefs commit is checked", backup.contains("if (!editor.commit()) {\n            throw IllegalStateException(\"restore could not commit exact prefs"))
        assertTrue("prefs map commit is checked", backup.contains("if (!editor.commit()) {\n            throw IllegalStateException(\"restore could not commit \$PLAYER_PREFS"))
        assertTrue("watched override commit is checked", backup.contains("if (!committed) {\n            throw IllegalStateException(\"restore could not commit \$WATCHED_OVERRIDES_PREFS"))
        assertTrue("failure injection exists inside transaction", backup.contains("restoreFailureHookForTest?.invoke()"))

        val preload = source("data/sync/IdentityPreload.kt")
        val async = preload.substringAfter("fun recheckLoadedAsync(").substringBefore("@Synchronized")
        assertTrue("async recheck runs on a worker", async.contains("Thread({") && async.contains("runCatching { recheckLoaded(app) }"))
        assertFalse("async recheck never preloads blocking", async.contains("preloadBlocking"))
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue("init schedules nonblocking recheck", manager.contains("IdentityPreload.noteProfilesInit(_profiles.value.size, _activeProfile.value != null)\n        // A7: recover a FAILED latch without blocking the caller.\n        IdentityPreload.recheckLoadedAsync(context)"))
        assertTrue("init clears authoritative empty profiles", manager.contains("_profiles.value = list\n        _loadState.value = IdentityState.READY"))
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
