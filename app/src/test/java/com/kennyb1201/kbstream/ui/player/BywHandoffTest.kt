package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The ticket an explicit Because-You-Watched press leaves behind.
 *
 * The failure this exists for: MainActivity is recreated under the player, the
 * result callback never runs, and the stale next-episode ticket recovers as the
 * finished show. This pins the store's one-shot semantics and the defensive
 * decode that keeps a corrupt or unknown ticket from ever routing.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = BywHandoffTest.NoopApplication::class)
class BywHandoffTest {

    class NoopApplication : Application()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        BywHandoff.clear(context)
    }

    private fun ticket(
        action: String = "go_details",
        id: String = "tt1234567"
    ) = BywHandoff.PendingByw(
        action = action,
        type = "series",
        id = id,
        name = "The Show",
        posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w780/backdrop.jpg",
        clearLogoUrl = "https://image.tmdb.org/t/p/w500/logo.png"
    )

    @Test
    fun `a persisted ticket comes back whole`() {
        val pending = ticket()

        BywHandoff.persist(context, pending)

        assertEquals(pending, BywHandoff.consumePersisted(context))
    }

    @Test
    fun `encode and decode round-trip null art fields`() {
        val pending = ticket(action = "play_now").copy(
            posterUrl = null,
            backdropUrl = null,
            clearLogoUrl = null
        )

        assertEquals(pending, BywHandoff.decode(BywHandoff.encode(pending)))
    }

    @Test
    fun `consuming spends the ticket, so a later exit cannot replay it`() {
        BywHandoff.persist(context, ticket())

        assertNotNull(BywHandoff.consumePersisted(context))
        assertNull("a second read must find nothing", BywHandoff.consumePersisted(context))
        assertNull(
            "the startup net must not resurrect what the callback spent",
            BywHandoff.restoreIfDropped(context)
        )
        assertNull(BywHandoff.peekPersisted(context))
    }

    @Test
    fun `the startup net recovers an unread ticket once`() {
        val pending = ticket(action = "play_now")
        BywHandoff.persist(context, pending)

        assertEquals(pending, BywHandoff.restoreIfDropped(context))
        assertNull(BywHandoff.restoreIfDropped(context))
        assertNull(BywHandoff.consumePersisted(context))
    }

    @Test
    fun `peek reads without consuming and persist records a timestamp`() {
        val pending = ticket()
        val before = System.currentTimeMillis()
        BywHandoff.persist(context, pending)

        assertEquals(pending, BywHandoff.peekPersisted(context))
        assertTrue("persist records the handoff time", BywHandoff.pendingAt(context) >= before)
        assertEquals(pending, BywHandoff.consumePersisted(context))
        assertEquals("consuming clears the timestamp", 0L, BywHandoff.pendingAt(context))
    }

    @Test
    fun `clear retires an unread ticket and writes nothing when empty`() {
        BywHandoff.persist(context, ticket())
        BywHandoff.clear(context)

        assertNull(BywHandoff.consumePersisted(context))
        assertNull(BywHandoff.restoreIfDropped(context))

        // A second clear with nothing stored is a no-op and stays one-shot.
        BywHandoff.clear(context)
        assertNull(BywHandoff.peekPersisted(context))
    }

    @Test
    fun `corrupt, blank, blank-id and unknown-action tickets decode as nothing`() {
        assertNull(BywHandoff.decode(null))
        assertNull(BywHandoff.decode(""))
        assertNull(BywHandoff.decode("{\"action\":\"go_details\""))
        assertNull(
            "an unknown action has no destination",
            BywHandoff.decode("{\"action\":\"next_episode\",\"id\":\"tt1\"}")
        )
        assertNull(
            "a blank action has no destination",
            BywHandoff.decode("{\"action\":\"\",\"id\":\"tt1\"}")
        )
        assertNull(
            "a blank id cannot open a title",
            BywHandoff.decode("{\"action\":\"go_details\",\"id\":\" \"}")
        )
    }
}
