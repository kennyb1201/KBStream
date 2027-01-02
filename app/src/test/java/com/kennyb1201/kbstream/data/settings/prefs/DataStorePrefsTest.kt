package com.kennyb1201.kbstream.data.settings.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The shim is only worth its weight if every promise `SharedPreferences` makes
 * still holds through it, because a thousand call sites depend on those
 * promises rather than on DataStore's.
 *
 * These cases are the contract: the old XML file is adopted on first open, a
 * write is durable in the DataStore format and readable immediately, `remove`
 * and `clear` behave, a string set round-trips, listeners fire on the key that
 * changed, two stores stay apart, and a deleted store comes back empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataStorePrefsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun store(name: String): SharedPreferences = Prefs.file(context, name)

    private fun legacy(name: String): SharedPreferences =
        context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun datastoreFile(name: String): File =
        File(File(context.filesDir, "datastore"), "$name.preferences_pb")

    @Test
    fun `an existing xml store is adopted when the datastore first opens`() {
        legacy("kbstream_shim_adopt").edit()
            .putString("viewer", "kenny")
            .putInt("volume", 7)
            .putBoolean("kid_mode", true)
            .putLong("since", 42L)
            .putFloat("speed", 1.5f)
            .commit()

        val shim = store("kbstream_shim_adopt")
        // Main-Looper first touches never block now (the Robolectric exemption
        // is closed); the identity gate joins stores before composition.
        assertTrue(Prefs.instance(context, "kbstream_shim_adopt").preloadBlocking())

        assertEquals("string", "kenny", shim.getString("viewer", null))
        assertEquals("int", 7, shim.getInt("volume", 0))
        assertTrue("boolean", shim.getBoolean("kid_mode", false))
        assertEquals("long", 42L, shim.getLong("since", 0L))
        assertEquals("float", 1.5f, shim.getFloat("speed", 0f), 0f)
    }

    @Test
    fun `a commit writes the datastore file, not an xml one`() {
        val name = "kbstream_shim_write"

        assertTrue(store(name).edit().putString("token", "abc").commit())

        val file = datastoreFile(name)
        assertTrue("the write lands in the DataStore file", file.isFile)
        assertTrue("and it is not empty", file.length() > 0)
    }

    @Test
    fun `an applied write is visible to the next read`() {
        val shim = store("kbstream_shim_apply")
        assertTrue(shim.edit().putString("seed", "1").commit())

        shim.edit().putString("pane", "playback").apply()

        assertEquals("playback", shim.getString("pane", null))
    }

    @Test
    fun `remove drops one key and clear drops the rest`() {
        val shim = store("kbstream_shim_clear")
        shim.edit().putString("a", "1").putString("b", "2").commit()

        shim.edit().remove("a").commit()
        assertFalse("removed key", shim.contains("a"))
        assertTrue("other key", shim.contains("b"))

        shim.edit().clear().commit()
        assertFalse("cleared key", shim.contains("b"))
        assertTrue("nothing left", shim.all.isEmpty())
    }

    @Test
    fun `a string set round-trips and comes back detached`() {
        val shim = store("kbstream_shim_set")
        shim.edit().putStringSet("leagues", mutableSetOf("nfl", "nba")).commit()

        val read = shim.getStringSet("leagues", emptySet())
        assertEquals(setOf("nfl", "nba"), read)

        read?.add("mlb")
        assertEquals(
            "mutating the returned set must not edit the store behind its back",
            setOf("nfl", "nba"),
            shim.getStringSet("leagues", emptySet())
        )
    }

    @Test
    fun `a listener hears the key that changed`() {
        val shim = store("kbstream_shim_listener")
        val heard = mutableListOf<String>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != null) heard.add(key)
        }

        assertTrue(shim.edit().putBoolean("seed", true).commit())
        shim.registerOnSharedPreferenceChangeListener(listener)
        shim.edit().putBoolean("kids", true).apply()
        shim.unregisterOnSharedPreferenceChangeListener(listener)
        shim.edit().putBoolean("kids", false).apply()

        assertEquals(listOf("kids"), heard)
    }

    @Test
    fun `two stores do not see each other`() {
        store("kbstream_shim_one").edit().putString("k", "one").commit()
        store("kbstream_shim_two").edit().putString("k", "two").commit()

        assertEquals("one", store("kbstream_shim_one").getString("k", null))
        assertEquals("two", store("kbstream_shim_two").getString("k", null))
        assertSame(
            "one store per name per process",
            store("kbstream_shim_one"),
            store("kbstream_shim_one")
        )
    }

    @Test
    fun `a typed read of the wrong type throws, like the platform`() {
        // A sync pull writes the value as a bare JSON number, so it lands as a
        // Long where the device wrote an Int. AppPreferences.getAccentIndex
        // catches exactly this and re-reads as a Long, so a shim that answered
        // with the default instead would silently lose the synced value.
        val shim = store("kbstream_shim_types")
        shim.edit().putLong("accent_index", 7L).commit()

        assertThrows(ClassCastException::class.java) { shim.getInt("accent_index", 0) }
        assertEquals(7L, shim.getLong("accent_index", 0L))
    }

    @Test
    fun `a write replaces the value even when its type changes`() {
        val shim = store("kbstream_shim_retype")
        shim.edit().putLong("accent_index", 7L).commit()
        shim.edit().putInt("accent_index", 3).commit()

        assertEquals(3, shim.getInt("accent_index", 0))
        assertEquals("one value per key, not one per type", 1, shim.all.size)
    }

    @Test
    fun `a commit on a closed store fails instead of waiting`() {
        val name = "kbstream_shim_closed"
        val shim = store(name)
        shim.edit().putString("k", "v").commit()
        assertTrue(Prefs.delete(context, name))

        // Deleting a profile closes its stores. A caller still holding one must
        // get a failure, not a commit that waits for a writer that is gone.
        assertFalse(shim.edit().putString("k", "2").commit())
    }

    @Test
    fun `the name list covers both formats`() {
        // A store the shim has never opened is still XML on disk; the one below
        // it has already migrated. Deleting a profile must find both.
        legacy("kbstream_shim_xml_only").edit().putString("k", "v").commit()
        store("kbstream_shim_migrated").edit().putString("k", "v").commit()

        val names = Prefs.names(context)

        assertTrue("not yet migrated", names.contains("kbstream_shim_xml_only"))
        assertTrue("already migrated", names.contains("kbstream_shim_migrated"))
    }

    @Test
    fun `a deleted store comes back empty`() {
        val name = "kbstream_shim_delete"
        store(name).edit().putString("k", "v").commit()
        assertTrue(Prefs.names(context).contains(name))

        assertTrue(Prefs.delete(context, name))

        assertFalse("the file is gone", datastoreFile(name).exists())
        assertFalse("and so is the name", Prefs.names(context).contains(name))
        assertNull("a recreated store starts empty", store(name).getString("k", null))
    }

    @Test
    fun `coalescing preserves later-wins and clear ordering`() {
        val merged = PreferenceWriteMerge.coalesce(
            listOf(
                QueuedWriteBatch(mapOf("a" to 1, "b" to "old"), clear = false),
                QueuedWriteBatch(mapOf("b" to "new", "c" to null), clear = false),
                QueuedWriteBatch(mapOf("a" to 9), clear = true),
                QueuedWriteBatch(mapOf("d" to true), clear = false)
            )
        )
        assertTrue("a clear in the burst clears the merged edit", merged.clear)
        assertEquals(
            "a clear discards everything before it and later values still win",
            mapOf("a" to 9, "d" to true),
            merged.values
        )

        val noClear = PreferenceWriteMerge.coalesce(
            listOf(
                QueuedWriteBatch(mapOf("x" to 1, "y" to 2), clear = false),
                QueuedWriteBatch(mapOf("y" to null, "z" to 3), clear = false),
                QueuedWriteBatch(mapOf("x" to 4), clear = false)
            )
        )
        assertFalse(noClear.clear)
        assertEquals(mapOf("x" to 4, "y" to null, "z" to 3), noClear.values)
    }

    @Test
    fun `a burst of queued applies collapses into one rewrite instead of N`() {
        val name = "kbstream_shim_burst"
        val shim = Prefs.instance(context, name)
        assertTrue(shim.edit().putString("seed", "v").commit())
        val before = shim.diskEditCount

        repeat(200) { i -> shim.edit().putInt("burst", i).apply() }
        // The commit is a barrier queued behind the burst: it returns only once
        // the merged edit that contains it is on disk.
        assertTrue(shim.edit().putString("done", "yes").commit())

        val edits = shim.diskEditCount - before
        assertTrue("200 applies should coalesce into a handful of edits, not 200 (got $edits)", edits in 1 until 50)
        assertEquals(199, shim.getInt("burst", -1))
        assertEquals("yes", shim.getString("done", null))
    }

    @Test
    fun `a clear inside a burst discards earlier values and keeps later ones`() {
        val shim = store("kbstream_shim_clear_burst")
        shim.edit().putString("keep", "old").putString("drop", "old").commit()

        repeat(50) { i -> shim.edit().putString("burst$i", "v$i").apply() }
        shim.edit().clear().putString("after", "yes").apply()
        repeat(50) { i -> shim.edit().putString("late$i", "v$i").apply() }
        assertTrue(shim.edit().putString("done", "yes").commit())

        assertNull("pre-clear value is gone", shim.getString("keep", null))
        assertNull("pre-clear burst key is gone", shim.getString("burst49", null))
        assertEquals("yes", shim.getString("after", null))
        assertEquals("v49", shim.getString("late49", null))
        assertEquals("yes", shim.getString("done", null))
    }

    @Test
    fun `cold applies queue behind each other and a later commit lands after them`() {
        val name = "kbstream_shim_cold_order"
        val shim = Prefs.instance(context, name)
        // Store is unloaded: every apply is a cold apply queued for the drain.
        repeat(25) { i -> shim.edit().putString("value", "v$i").apply() }
        shim.edit().clear().putString("value", "cleared").apply()
        assertTrue("the ordering commit lands after every queued cold apply",
            shim.edit().putString("tail", "commit").commit())
        assertTrue(shim.preloadBlocking())
        shim.drainColdApplies()

        assertEquals("the newest cold write must win", "cleared", shim.getString("value", null))
        assertEquals("commit", shim.getString("tail", null))
        assertFalse("the cold clear was not replayed after the commit", shim.getString("tail", null) == null)
    }

    @Test
    fun `a loaded write joins behind pending cold applies instead of jumping them`() {
        val name = "kbstream_shim_loaded_join"
        val shim = Prefs.instance(context, name)
        shim.edit().putString("key", "cold-newest").apply()
        // Decode without draining: the queued cold write is still pending.
        assertTrue(shim.preloadBlocking())
        // A write that arrives while loaded must queue behind the older cold
        // write, not submit over it.
        shim.edit().putString("key", "loaded-later").apply()
        shim.drainColdApplies()
        assertEquals("loaded-later", shim.getString("key", null))
    }

    @Test
    fun `a commit inside a burst is durable when it returns`() {
        val name = "kbstream_shim_durable_burst"
        val shim = Prefs.instance(context, name)
        repeat(50) { i -> shim.edit().putInt("early", i).apply() }
        assertTrue(shim.edit().putString("token", "committed").commit())
        repeat(50) { i -> shim.edit().putInt("after", i).apply() }
        assertTrue(shim.edit().putString("tail", "yes").commit())

        // Simulated process death: close the shim (waits for the writer to
        // release the file) and read the same DataStore file through a fresh
        // instance with no memory of the old snapshot.
        val file = datastoreFile(name)
        shim.close()
        val reopened = DataStorePrefs(
            name = name,
            parent = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        ) { child ->
            PreferenceDataStoreFactory.create(scope = child, produceFile = { file })
        }
        try {
            assertTrue(reopened.preloadBlocking())
            assertEquals("committed", reopened.getString("token", null))
            assertEquals("yes", reopened.getString("tail", null))
            assertEquals(49, reopened.getInt("after", -1))
        } finally {
            reopened.close()
        }
    }
}
