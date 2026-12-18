package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 6898 churn (spec 2026-12-11, F3): three feeds answering in one frame used
 * to publish three times, each publish re-running the marker pass and the art
 * warm for a rail that was one arrival further on.
 *
 * The rule, pinned here: arrivals inside one window fold into ONE publish with
 * the combined contents, and every feed's cards are still in it. The seed write
 * happens for every answer, including one whose publish a sibling folded in.
 */
class CwFeedCoalescingTest {

    private fun card(source: ResumeSource, id: String) = UpNextItem(
        id = "$source:$id".lowercase(),
        title = "Show $id",
        poster = null,
        badge = UpNextBadge.CONTINUE_WATCHING,
        showTitle = "Show $id",
        parentId = id,
        resumeSource = source
    )

    private fun arrivals(
        published: MutableList<List<UpNextItem>>,
        sources: MutableList<String>,
        saved: MutableMap<TrackerFeed, List<UpNextItem>>,
        windowMs: Long
    ) = ContinueWatchingArrivals(
        localCards = emptyList(),
        resumeAuthority = ResumeAuthority.DEFAULT,
        previousTrackerCards = emptyList(),
        locallyFinished = { items -> items },
        dismiss = { items -> items },
        publish = { items, source ->
            published += items
            sources += source
        },
        saveFeed = { feed, items -> saved[feed] = items },
        coalesceMs = windowMs
    )

    @Test
    fun `three feeds in one window cause one publish with all three`() = runBlocking {
        val published = mutableListOf<List<UpNextItem>>()
        val sources = mutableListOf<String>()
        val saved = mutableMapOf<TrackerFeed, List<UpNextItem>>()
        val publisher = arrivals(published, sources, saved, windowMs = 80L)

        val simkl = listOf(card(ResumeSource.SIMKL, "a"))
        val trakt = listOf(card(ResumeSource.TRAKT, "b"))
        val bingecat = listOf(card(ResumeSource.BINGECAT, "c"))

        val jobs = listOf(
            launch { publisher.arrive(TrackerFeed.SIMKL, simkl) },
            launch { publisher.arrive(TrackerFeed.TRAKT, trakt) },
            launch { publisher.arrive(TrackerFeed.BINGECAT, bingecat) }
        )
        jobs.joinAll()

        assertEquals("one publish, not three", 1, published.size)
        val titles = published.single().map { it.title }.toSet()
        assertEquals(
            "and it carries every feed's cards - no arrival is dropped",
            setOf("Show a", "Show b", "Show c"),
            titles
        )
        assertEquals("one publish line", 1, sources.size)
        assertTrue(
            "and it names a feed, not the local half",
            sources.single().startsWith("feed:")
        )
        assertEquals("every answer still wrote its own seed", 3, saved.size)
        assertTrue(saved.containsKey(TrackerFeed.TRAKT))
    }

    @Test
    fun `a single arrival publishes on its own`() = runBlocking {
        val published = mutableListOf<List<UpNextItem>>()
        val sources = mutableListOf<String>()
        val saved = mutableMapOf<TrackerFeed, List<UpNextItem>>()
        val publisher = arrivals(published, sources, saved, windowMs = 20L)

        publisher.publishLocal()
        publisher.arrive(TrackerFeed.TRAKT, listOf(card(ResumeSource.TRAKT, "x")))

        assertEquals("the local paint, then the arrival", 2, published.size)
        assertEquals(listOf("local", "feed:TRAKT"), sources)
    }

    @Test
    fun `local enrich publishes coalesce on one window and the trailing edge fires`() = runBlocking {
        val published = mutableListOf<List<UpNextItem>>()
        val sources = mutableListOf<String>()
        val saved = mutableMapOf<TrackerFeed, List<UpNextItem>>()
        val publisher = arrivals(published, sources, saved, windowMs = 80L)

        val first = launch { publisher.publishLocalCards(listOf(card(ResumeSource.LOCAL, "a"))) }
        val second = launch {
            kotlinx.coroutines.delay(10L)
            publisher.publishLocalCards(listOf(card(ResumeSource.LOCAL, "b")))
        }
        first.join()
        second.join()

        assertEquals("a burst of local enriched rows is one publish", 1, published.size)
        assertEquals(listOf("local"), sources)
        assertEquals(
            "the trailing edge publishes the newest card set - never dropped",
            listOf("Show b"),
            published.single().map { it.title }
        )
    }

    @Test
    fun `a seeded cold pass publishes the feed cards before any feed answers`() = runBlocking {
        val published = mutableListOf<List<UpNextItem>>()
        val sources = mutableListOf<String>()
        val publisher = ContinueWatchingArrivals(
            localCards = listOf(card(ResumeSource.LOCAL, "local")),
            resumeAuthority = ResumeAuthority.DEFAULT,
            previousTrackerCards = emptyList(),
            locallyFinished = { items -> items },
            dismiss = { items -> items },
            publish = { items, source ->
                published += items
                sources += source
            },
            feedSeeds = mapOf(
                TrackerFeed.TRAKT to listOf(card(ResumeSource.TRAKT, "seeded"))
            ),
            coalesceMs = 0L
        )

        publisher.publishLocal()

        assertEquals(1, published.size)
        val titles = published.single().map { it.title }
        assertTrue(
            "the last process's Trakt cards are on the first paint (F3: near-final seed)",
            titles.contains("Show seeded")
        )
    }
}
