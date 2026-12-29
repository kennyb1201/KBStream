package com.kennyb1201.kbstream.ui.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Resume-peek and consume-source behavior for [NextEpisodeResult].
 */
@RunWith(AndroidJUnit4::class)
@Config(application = ActorHandoffTest.NoopApplication::class)
class NextEpisodeResultResumeContractTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        NextEpisodeResult.clear(context)
    }

    private fun pending() = NextEpisodeResult.PendingNext(
        season = 1,
        episode = 12,
        title = "Garfield E12",
        streamId = "tt40476444:1:12"
    )

    @Test
    fun `peek does not consume and restoreIfDropped is one-shot`() {
        val ticket = pending()
        NextEpisodeResult.persist(context, ticket)

        assertEquals(ticket, NextEpisodeResult.peekPersisted(context))
        assertEquals("peek leaves the handoff in place", ticket, NextEpisodeResult.peekPersisted(context))
        assertEquals(ticket, NextEpisodeResult.restoreIfDropped(context))
        assertNull("the routed handoff cannot fire again", NextEpisodeResult.peekPersisted(context))
        assertNull(NextEpisodeResult.restoreIfDropped(context))
    }

    @Test
    fun `consumeIfStillPending claims once and refuses a mismatched or already-spent ticket`() {
        val ticket = pending()
        NextEpisodeResult.persist(context, ticket)
        assertNull(
            "a wrong expected ticket cannot spend the pending advance",
            NextEpisodeResult.peekPersisted(context)?.copy(episode = 99)
        )
        assertEquals(
            false,
            NextEpisodeResult.consumeIfStillPending(context, ticket.copy(episode = 99))
        )
        assertEquals(ticket, NextEpisodeResult.peekPersisted(context))
        assertEquals(true, NextEpisodeResult.consumeIfStillPending(context, ticket))
        assertNull(NextEpisodeResult.peekPersisted(context))
        assertEquals(false, NextEpisodeResult.consumeIfStillPending(context, ticket))
    }

    @Test
    fun `recovery marker suppresses only the same routed stream id`() {
        val ticket = pending()
        NextEpisodeResult.persist(context, ticket)
        assertFalse(NextEpisodeResult.wasRecoveryRouted(ticket.streamId))
        NextEpisodeResult.markRecoveryRouted(ticket.streamId)
        assertTrue(NextEpisodeResult.wasRecoveryRouted(ticket.streamId))
        assertFalse(NextEpisodeResult.wasRecoveryRouted("tt40476444:1:13"))
    }

    @Test
    fun `consumePersisted reports memory then prefs`() {
        val ticket = pending()
        NextEpisodeResult.persist(context, ticket)
        val memory = NextEpisodeResult.consumePersisted(context)
        assertNotNull(memory)
        assertEquals("memory", memory?.source)
        assertEquals(ticket, memory?.pending)

        NextEpisodeResult.persist(context, ticket)
        NextEpisodeResult.pendingNextEpisode = null
        val prefs = NextEpisodeResult.consumePersisted(context)
        assertNotNull(prefs)
        assertEquals("prefs", prefs?.source)
        assertEquals(ticket, prefs?.pending)
        assertNull(NextEpisodeResult.consumePersisted(context))
    }
}
