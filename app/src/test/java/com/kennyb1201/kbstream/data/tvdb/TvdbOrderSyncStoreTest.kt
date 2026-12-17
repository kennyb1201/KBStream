package com.kennyb1201.kbstream.data.tvdb

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * F4 store wiring: pre-sync local choices are adopted, a pull merges per show,
 * tombstones clear, and one profile's choices never touch another's.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TvdbOrderSyncStoreTest.NoopApplication::class)
class TvdbOrderSyncStoreTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun store(profileId: String) =
        Prefs.file(context, ProfileStorage.prefsName(profileId, TvdbOrderStore.PREFS))

    @Before
    fun clearStores() {
        listOf("main", "kids").forEach { id ->
            store(id).edit().clear().commit()
            Prefs.file(
                context,
                ProfileStorage.prefsName(id, "kbstream_player_prefs")
            ).edit().clear().commit()
        }
        Prefs.file(
            context,
            ProfileStorage.prefsName(context, TvdbOrderStore.PREFS)
        ).edit().clear().commit()
        Prefs.file(
            context,
            ProfileStorage.prefsName(context, "kbstream_player_prefs")
        ).edit().clear().commit()
        Prefs.file(context, "kbstream_sync_apply_stamps").edit().clear().commit()
        TvdbOrderStore.resetMemoryForTest()
    }

    @Test
    fun `pre-sync local choices are adopted with a timestamp and survive an older pull`() {
        store("main").edit().putString("order_tt1", "dvd").commit()

        val adopted = TvdbOrderStore.syncedChoicesJson(context, "main", nowMs = 1_000L)
        assertTrue("the local pick is in the payload", adopted!!.contains("\"tt1\""))
        assertTrue("it was stamped", adopted.contains("\"at\":1000"))
        assertEquals(1_000L, store("main").getLong("choice_ts_tt1", 0L))

        val olderRemote =
            """{"v":1,"choices":{"tt1":{"type":"absolute","at":500,"by":"phone"}}}"""
        TvdbOrderStore.mergeSyncedChoices(context, "main", olderRemote, nowMs = 2_000L)

        val merged = TvdbOrderStore.syncedChoicesJson(context, "main", nowMs = 2_000L)!!
        assertTrue("the adopted local pick was not wiped", merged.contains("\"type\":\"dvd\""))
        assertFalse("the older remote choice lost", merged.contains("\"absolute\""))
    }

    @Test
    fun `a pulled tombstone clears the choice and an older choice cannot resurrect it`() {
        store("main").edit()
            .putString("order_tt1", "dvd")
            .putLong("choice_ts_tt1", 100L)
            .putString("choice_by_tt1", "tv")
            .commit()

        val tombstone =
            """{"v":1,"choices":{"tt1":{"type":null,"at":300,"by":"phone"}}}"""
        TvdbOrderStore.mergeSyncedChoices(context, "main", tombstone, nowMs = 400L)

        assertFalse("the order entry is gone", store("main").contains("order_tt1"))
        assertTrue("the tombstone is stored", store("main").getBoolean("choice_tombstone_tt1", false))

        val older = """{"v":1,"choices":{"tt1":{"type":"dvd","at":200,"by":"tv"}}}"""
        TvdbOrderStore.mergeSyncedChoices(context, "main", older, nowMs = 500L)
        assertTrue("the tombstone still stands", store("main").getBoolean("choice_tombstone_tt1", false))
        assertFalse("the stale choice did not come back", store("main").contains("order_tt1"))
    }

    @Test
    fun `profile isolation keeps kids choices out of main`() {
        store("main").edit()
            .putString("order_tt1", "dvd")
            .putLong("choice_ts_tt1", 100L)
            .putString("choice_by_tt1", "tv")
            .commit()

        val kidsRemote =
            """{"v":1,"choices":{"tt1":{"type":"absolute","at":900,"by":"phone"}}}"""
        TvdbOrderStore.mergeSyncedChoices(context, "kids", kidsRemote, nowMs = 1_000L)

        assertEquals("dvd", store("main").getString("order_tt1", null))
        assertEquals("absolute", store("kids").getString("order_tt1", null))
        val mainJson = TvdbOrderStore.syncedChoicesJson(context, "main", nowMs = 1_000L)!!
        val kidsJson = TvdbOrderStore.syncedChoicesJson(context, "kids", nowMs = 1_000L)!!
        assertTrue(mainJson.contains("\"dvd\""))
        assertFalse("main does not carry kids' choice", mainJson.contains("\"absolute\""))
        assertTrue(kidsJson.contains("\"absolute\""))
    }

    @Test
    fun `a display-prefs blob with an unknown key applies cleanly`() {
        val blob = buildJsonObject {
            put("updatedAt", 9_000_000_000L)
            put(
                "episode_order_choices",
                """{"v":1,"choices":{"tt1":{"type":"dvd","at":100,"by":"phone"}}}"""
            )
            put("some_future_key", "ignored")
            putJsonObject("timestamps") {
                put("episode_order_choices", 100L)
                put("some_future_key", 100L)
            }
        }

        runBlocking {
            PrefsPayloadApplier.apply(
                context,
                PrefsPayloadBuilder.KEY_DISPLAY_PREFS,
                blob
            )
        }

        val legacy = Prefs.file(
            context,
            ProfileStorage.prefsName(context, TvdbOrderStore.PREFS)
        )
        assertEquals(
            "the known choice landed in the active profile's store",
            "dvd",
            legacy.getString("order_tt1", null)
        )
    }

    @Test
    fun `diagnostics line is counts only and names the pull age`() {
        Prefs.file(
            context,
            ProfileStorage.prefsName(context, TvdbOrderStore.PREFS)
        ).edit()
            .putString("order_tt1", "dvd")
            .putLong("choice_ts_tt1", 100L)
            .putString("choice_by_tt1", "tv")
            .putBoolean("choice_tombstone_tt2", true)
            .putLong("choice_ts_tt2", 200L)
            .putString("choice_by_tt2", "tv")
            .commit()

        val line = TvdbOrderStore.syncDiagnosticsLine(
            context,
            lastPullAtMs = 1_000_000L,
            nowMs = 1_120_000L
        )
        assertEquals("tvdb.orders synced=1 tombstones=1 lastPull=2m", line)
        assertFalse("no show ids in the line", line.contains("tt1") || line.contains("tt2"))
    }
}
