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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Batch B2: an authoritative-empty answer is real evidence about a list.
 *
 * One transient empty keeps the hold (empty-feed guard philosophy), while two
 * settled empties in a row clear it so a deleted or emptied list stops drawing
 * ghost rows forever. The streak is stored with the hold, so two launches count
 * as consecutive answers too.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = PinnedRailHoldEmptyAnswerTest.NoopApplication::class)
class PinnedRailHoldEmptyAnswerTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val prefs
        get() = Prefs.file(
            context,
            ProfileStorage.prefsName(context, "kbstream_pinned_rail_holds")
        )

    private val pin = LibraryHomeRailPin(
        source = LibrarySource.TRAKT_LIST.name,
        id = "list-1",
        name = "Stale List"
    )

    private val card = PinnedRailHoldCard(id = "tt1", type = "movie", name = "Seed")

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
    }

    @After
    fun tearDown() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `a transient single empty keeps the hold and the second clears it`() {
        PinnedRailHoldStore.put(context, pin, listOf(card), mappedId = null, nowMs = 1_000L)
        assertNotNull(PinnedRailHoldStore.held(context, pin, mappedId = null))

        assertFalse(
            "the first authoritative empty is transient until a second confirms it",
            PinnedRailHoldStore.noteEmptyAnswer(context, pin, mappedId = null)
        )
        val kept = PinnedRailHoldStore.held(context, pin, mappedId = null)
        assertNotNull("one empty keeps the hold", kept)
        assertEquals("and records the streak with the hold", 1, kept?.emptyAnswers)

        assertTrue(
            "the second consecutive settled empty clears the hold",
            PinnedRailHoldStore.noteEmptyAnswer(context, pin, mappedId = null)
        )
        assertNull(
            "a deleted or emptied list stops drawing ghost rows",
            PinnedRailHoldStore.held(context, pin, mappedId = null)
        )
    }

    @Test
    fun `a fresh non-empty answer restarts the empty streak`() {
        PinnedRailHoldStore.put(context, pin, listOf(card), mappedId = null, nowMs = 1_000L)
        assertFalse(PinnedRailHoldStore.noteEmptyAnswer(context, pin, mappedId = null))
        assertEquals(1, PinnedRailHoldStore.held(context, pin, mappedId = null)?.emptyAnswers)

        PinnedRailHoldStore.put(context, pin, listOf(card), mappedId = null, nowMs = 2_000L)
        assertEquals(
            "a successful read replaces the hold and resets its streak",
            0,
            PinnedRailHoldStore.held(context, pin, mappedId = null)?.emptyAnswers
        )

        assertFalse(
            "one empty after a success is transient again",
            PinnedRailHoldStore.noteEmptyAnswer(context, pin, mappedId = null)
        )
        assertNotNull(PinnedRailHoldStore.held(context, pin, mappedId = null))
    }

    @Test
    fun `an empty answer without a hold is a no-op`() {
        assertFalse(PinnedRailHoldStore.noteEmptyAnswer(context, pin, mappedId = null))
        assertNull(PinnedRailHoldStore.held(context, pin, mappedId = null))
    }
}
