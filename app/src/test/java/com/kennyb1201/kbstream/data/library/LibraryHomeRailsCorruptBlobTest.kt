package com.kennyb1201.kbstream.data.library

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A corrupt pins blob is not "no pins" (spec 2026-11-30, audit L1).
 *
 * The bug these pin, against real preferences: `pins()` answered an empty list
 * for a blob it could not parse, every edit path started from that answer, and
 * `write()` then published the edit as the whole pin set - so one pin toggle
 * after a corrupt blob deleted every other pin on the device and on every
 * sibling that pulled the row.
 *
 * The refusal is silent to the viewer and writes NOTHING: the blob bytes, the
 * sync stamp and therefore the published row are exactly as they were, which is
 * what leaves the account copy intact for the next pull to restore. A device
 * that never pinned anything must still take its first pin, and a readable blob
 * must still edit and publish.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = LibraryHomeRailsCorruptBlobTest.NoopApplication::class)
class LibraryHomeRailsCorruptBlobTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val store
        get() =
            Prefs.file(
                context,
                ProfileStorage.prefsName(context, LibraryHomeRails.SYNC_STORE)
            )

    private val pin = LibraryHomeRailPin(source = "trakt", id = "watchlist", name = "Watchlist")
    private val other = LibraryHomeRailPin(source = "mdblist", id = "favs", name = "Favourites")

    /** Every shape `pins()` used to swallow: garbage, truncated, right JSON/wrong type. */
    private val corruptBlobs =
        listOf(
            "garbage",
            "{\"rails\": [",
            "{\"rails\": \"not an array\"}"
        )

    @Before
    fun setUp() {
        store.edit().clear().commit()
    }

    @After
    fun tearDown() {
        store.edit().clear().commit()
    }

    private fun corrupt(blob: String) {
        store.edit()
            .putString(LibraryHomeRails.SYNC_BLOB_KEY, blob)
            // A device that HAS edited: the stamp is what makes its next write
            // publish, so a refusal that moved it would erase the account row.
            .putLong(LibraryHomeRails.SYNCED_AT_KEY, 4242L)
            .commit()
    }

    private fun assertUntouched(blob: String) {
        assertEquals(
            "the refused write must not overwrite the blob",
            blob,
            store.getString(LibraryHomeRails.SYNC_BLOB_KEY, null)
        )
        assertEquals(
            "nor stamp it as synced, which is what would publish the empty set",
            4242L,
            store.getLong(LibraryHomeRails.SYNCED_AT_KEY, 0L)
        )
    }

    @Test
    fun `a corrupt blob refuses a pin and an unpin`() {
        corruptBlobs.forEach { blob ->
            corrupt(blob)
            LibraryHomeRails.setPinned(context, pin, true)
            assertUntouched(blob)
            assertEquals(
                "the read stays a display read: an empty list, so Home still draws",
                emptyList<LibraryHomeRailPin>(),
                LibraryHomeRails.pins(context)
            )

            corrupt(blob)
            LibraryHomeRails.setPinned(context, other, false)
            assertUntouched(blob)
        }
    }

    @Test
    fun `a corrupt blob refuses every other pin edit`() {
        corrupt("garbage")
        assertFalse(
            "a rename must not re-point pins it cannot read",
            LibraryHomeRails.repinAfterRename(context, pin, setOf("old-id"))
        )
        assertUntouched("garbage")

        corrupt("garbage")
        assertFalse(LibraryHomeRails.removePins(context, listOf(pin)))
        assertUntouched("garbage")

        corrupt("garbage")
        assertFalse(LibraryHomeRails.dropLocalPins(context, setOf(1)))
        assertUntouched("garbage")

        corrupt("garbage")
        assertFalse(LibraryHomeRails.renamePinned(context, pin, "Renamed"))
        assertUntouched("garbage")

        corrupt("garbage")
        assertFalse(
            "a reconcile must not publish the pins it could not see",
            LibraryHomeRails.reconcilePins(
                context,
                mapOf(
                    "trakt" to
                        listOf(LibraryHomeRailLiveList(id = "watchlist", spellings = setOf("watchlist")))
                )
            )
        )
        assertUntouched("garbage")
    }

    @Test
    fun `a device that never pinned still takes its first pin`() {
        LibraryHomeRails.setPinned(context, pin, true)

        assertEquals(listOf(pin), LibraryHomeRails.pins(context))
        assertTrue("and that edit is what publishes", LibraryHomeRails.shouldPublish(context))
    }

    @Test
    fun `a readable blob still edits, in place`() {
        LibraryHomeRails.setPinned(context, pin, true)
        LibraryHomeRails.setPinned(context, other, true)
        LibraryHomeRails.setPinned(context, pin.copy(name = "Renamed"), true)

        assertEquals(
            "the rename keeps the slot, and both pins survive the second edit",
            listOf(pin.copy(name = "Renamed"), other),
            LibraryHomeRails.pins(context)
        )
        assertTrue(LibraryHomeRails.removePins(context, listOf(other)))
        assertEquals(listOf(pin.copy(name = "Renamed")), LibraryHomeRails.pins(context))
    }
}
