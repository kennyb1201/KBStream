package com.kennyb1201.kbstream.ui.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
