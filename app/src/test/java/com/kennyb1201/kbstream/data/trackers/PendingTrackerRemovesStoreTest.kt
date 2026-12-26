package com.kennyb1201.kbstream.data.trackers

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Diagnostics truth for parked tracker removes. */
@RunWith(AndroidJUnit4::class)
@Config(application = PendingTrackerRemovesStoreTest.NoopApplication::class)
class PendingTrackerRemovesStoreTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val prefs
        get() = Prefs.file(
            context,
            ProfileStorage.prefsName(context, "kbstream_tracker_remove_queue")
        )

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
    }

    private fun entry(showId: String, profileId: String = "profileA") =
        PendingTrackerRemove(
            leg = TrackerRemoveLeg.BINGECAT.name,
            showId = showId,
            season = 1,
            episodes = listOf(3),
            profileId = profileId,
            enqueuedAt = 1_000L
        )

    @Test
    fun `status lines name the last outcome and counts without lifting the mask`() {
        val parked = entry("tt1234567")
        assertTrue(PendingTrackerRemovesStore.enqueue(context, parked))
        PendingTrackerRemovesStore.markUnresolved(
            context,
            parked,
            2_000L,
            "deleted=0 unresolved=1"
        )

        val stored = PendingTrackerRemovesStore.entries(context).single()
        assertEquals(0, stored.attempts)
        assertEquals("unresolved", stored.lastOutcome)
        val lines = PendingTrackerRemovesStore.statusLines(context, 2_000L)
        assertTrue(
            lines.any { it.contains("outcome=unresolved") && it.contains("deleted=0 unresolved=1") }
        )
    }

    @Test
    fun `refused and not-configured outcomes stay parked with their detail`() {
        val refused = entry("tt1111111")
        PendingTrackerRemovesStore.enqueue(context, refused)
        PendingTrackerRemovesStore.holdUntil(
            context,
            refused,
            9_000_000L,
            TrackerRemoveOutcome.REFUSED,
            "http=403"
        )
        val notConfigured = entry("tt2222222")
        PendingTrackerRemovesStore.enqueue(context, notConfigured)
        PendingTrackerRemovesStore.holdUntil(
            context,
            notConfigured,
            9_000_000L,
            TrackerRemoveOutcome.NOT_CONFIGURED
        )

        assertEquals(2, PendingTrackerRemovesStore.entries(context).size)
        val lines = PendingTrackerRemovesStore.statusLines(context, 2_000L)
        assertTrue(lines.any { it.contains("outcome=refused") && it.contains("detail=http=403") })
        assertTrue(lines.any { it.contains("outcome=not-configured") })
    }

    @Test
    fun `the same show under two profiles stays separate for settlement`() {
        val a = entry("tt4444444", profileId = "profileA")
        val b = entry("tt4444444", profileId = "profileB")
        PendingTrackerRemovesStore.enqueue(context, a)
        PendingTrackerRemovesStore.enqueue(context, b)
        assertEquals(2, PendingTrackerRemovesStore.entries(context).size)

        assertTrue(PendingTrackerRemovesStore.removeEntry(context, a))
        assertEquals(listOf("profileB"), PendingTrackerRemovesStore.entries(context).map { it.profileId })
    }

    @Test
    fun `a give-up leaves a diagnostics line and no parked entry`() {
        val spent = entry("tt3333333").copy(
            attempts = PendingTrackerRemoveRules.MAX_ATTEMPTS
        )
        PendingTrackerRemovesStore.enqueue(context, spent)
        PendingTrackerRemovesStore.giveUp(context, spent, 5_000L, "http=500")

        assertTrue(PendingTrackerRemovesStore.entries(context).isEmpty())
        val lines = PendingTrackerRemovesStore.statusLines(context, 5_000L)
        assertTrue(lines.any {
            it.contains("tracker-remove-gaveup") &&
                it.contains("stamp=retained") &&
                it.contains("outcome=failed") &&
                it.contains("detail=http=500")
        })
        assertFalse(lines.any { it.startsWith("tracker-remove:") })
    }
}
