package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.home.PinnedTopToday
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two built-in "Top ... Today" rails publish the feed as sent (spec
 * 2026-12-08).
 *
 * Field report: "the built in top 10 rails keep showing less than 10 items",
 * with the clarification that it is not a kids profile and no backfill is
 * wanted. These rows are a RANKING: three filters (hide-upcoming, the
 * digital-availability verdict, the kids ceiling) each removed titles after the
 * feed answered, and the snapshot was written from the filtered answer, so the
 * next cold start painted the short row again.
 *
 * The halves that fail differently are pinned apart: [PinnedTopToday] decides
 * what the feed sends (pure, with real lists), and the wiring - which filter is
 * gone from THIS row and which ones still guard every other surface - is read
 * from source, because the risk here is not a wrong decision but an exemption
 * that leaks to the add-on catalogs, the kids rails or the snapshot.
 */
class PinnedTopTodayTest {

    private fun item(id: String, releaseInfo: String? = "2026") = MetaPreview(
        id = id,
        type = "movie",
        name = "Title $id",
        poster = "https://img/$id.jpg",
        releaseInfo = releaseInfo
    )

    // ── 1. ten in, ten out, in the order the feed ranked them ──────────────

    @Test
    fun `a future-dated title is part of the ranking and stays`() {
        val feed = (1..10).map { day ->
            val info = if (day == 4) "2027-06-01" else "2026-12-0$day"
            item("tmdb:$day", info)
        }
        val published = PinnedTopToday.publish(feed)
        assertEquals(
            "the row is the ten the feed ranked - Hide Upcoming is not its filter",
            10,
            published.items.size
        )
        assertEquals(
            "and the ranking's order is the feed's order",
            (1..10).map { "tmdb:$it" },
            published.items.map { it.id }
        )
        assertTrue(
            "the future-dated title is still card 4",
            published.items[3].releaseInfo == "2027-06-01"
        )
        assertTrue("nothing was a repeat", published.repeated.isEmpty())
    }

    @Test
    fun `the loader applies no content filter to these two rows`() {
        val loader = bodyOf("private suspend fun loadPinnedTopTodayRails(")
        listOf(
            "filterUpcoming(",
            "withCatalogVerdicts(",
            "kidsFilterMetas(",
            "applyDigitalAvailabilityFilter(",
            "verdictsBehind += PinnedVerdictsBehind("
        ).forEach { filter ->
            assertFalse(
                "the Top Today row must not run $filter (the field report: a " +
                    "rail that shows fewer than the ten the feed ranked)",
                loader.contains(filter)
            )
        }
        assertTrue(
            "it publishes the feed through the one decision that remains",
            loader.contains("PinnedTopToday.publish(metas)")
        )
    }

    // ── 2. a verdict has nothing to veto here ─────────────────────────────

    @Test
    fun `no verdict job is registered for the rail, so nothing can hide it later`() {
        val loader = bodyOf("private suspend fun loadPinnedTopTodayRails(")
        assertFalse(
            "an owed verdict is what the behind pass filters, and then what the " +
                "snapshot is written from",
            loader.contains("PinnedVerdictsBehind(")
        )
        assertTrue(
            "the behind pass keeps its one caller shape for the rows that still " +
                "owe verdicts (the kids rails): the batch hands it the owed list",
            home.contains("deferPinnedVerdicts(")
        )
    }

    // ── 3. the snapshot repaints what the row published ───────────────────

    @Test
    fun `a saved rail repaints with all ten`() {
        val rail = Rail(
            addonName = "TMDB Top Today",
            catalogName = "Top Movies Today",
            type = "movie",
            items = (1..10).map { item("tmdb:$it") },
            catalogId = "top_movies_today",
            baseUrl = "https://toptoday.llamayu.com",
            ranked = true
        )
        val decoded = HomePinnedSnapshot.decode(HomePinnedSnapshot.encode(listOf(rail)))
        assertEquals(1, decoded.size)
        assertEquals(
            "every card the row published survives the blob, in rank order",
            (1..10).map { "tmdb:$it" },
            decoded[0].items.map { it.id }
        )
        assertTrue("and it stays a ranking", decoded[0].ranked)
    }

    @Test
    fun `a short snapshot written under the old rules cannot paint again`() {
        val scope = HomePinnedSnapshot.scopeOf("profile-1", kidsCeiling = false)
        assertTrue(
            "the blob's level is part of the key, so level 1's filtered rows are " +
                "never read: $scope",
            scope.endsWith("|v2")
        )
        assertTrue(
            "the profile and ceiling still separate the blobs",
            scope.startsWith("profile-1|kids=false")
        )
    }

    // ── 4. the exemption does not leak ────────────────────────────────────

    @Test
    fun `every other surface keeps its filters`() {
        val behindPass = bodyOf("private suspend fun filterCatalogRowBehind(")
        assertTrue(
            "the add-on catalog rows still pay hide-upcoming",
            behindPass.contains("filterUpcoming(metas)")
        )
        assertTrue(
            "and the digital-availability verdict",
            behindPass.contains("applyDigitalAvailabilityFilter(")
        )
        assertTrue(
            "and the kids ceiling",
            behindPass.contains("tmdbRepository.kidsFilterMetas(")
        )
        assertTrue(
            "the catalog leg still owes its verdicts, so the behind pass still runs",
            home.contains("verdictsBehind += PinnedVerdictsBehind(")
        )
        assertTrue(
            "the kids rails keep the pass they were built with",
            home.contains("loadPinnedKidsRails(")
        )
    }

    // ── 5. a repeated id is the one acceptable short row, and it is said ──

    @Test
    fun `a repeated id publishes once and is reported`() {
        val feed = listOf(
            item("tmdb:1"),
            item("tmdb:2"),
            item("tmdb:1"),
            item("tmdb:3")
        )
        val published = PinnedTopToday.publish(feed)
        assertEquals(
            "LazyRow keys must not repeat, so the first occurrence wins",
            listOf("tmdb:1", "tmdb:2", "tmdb:3"),
            published.items.map { it.id }
        )
        assertEquals(
            "and the repeat is reported, so a 3-card rail is attributable",
            listOf("tmdb:1"),
            published.repeated
        )
        val loader = bodyOf("private suspend fun loadPinnedTopTodayRails(")
        assertTrue(
            "the loader logs the repeats it dropped",
            loader.contains("published.repeated.isNotEmpty()") &&
                loader.contains("repeated ids")
        )
        assertTrue(
            "and the feed-vs-published counts, per row",
            loader.contains("feed=") && loader.contains("published=")
        )
    }

    @Test
    fun `a ranking has no page two`() {
        val loader = bodyOf("private suspend fun loadPinnedTopTodayRails(")
        assertTrue(
            "scrolling past the ten must not fetch #11+ - the ranking is what the " +
                "feed sent, and page two would run the filters this row no longer has",
            loader.contains("exhaustedRails.add(railKeyOf(rail))")
        )
        assertTrue(
            "every other rail still paginates: the mark is this row's, not the " +
                "scroll's",
            home.contains("railKey in exhaustedRails")
        )
    }

    // ── 6. rail visibility is not item filtering ──────────────────────────

    @Test
    fun `a hidden row is still skipped before it is fetched`() {
        val loader = bodyOf("private suspend fun loadPinnedTopTodayRails(")
        val skip = loader.indexOf("skipped.add(key)")
        val fetch = loader.indexOf("fetchCatalogThrottled(")
        assertTrue("a hidden row is skipped", skip >= 0)
        assertTrue(
            "and skipped before the request, so hiding a rail still saves it",
            skip in 0 until fetch
        )
    }

    // ── source helpers ────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    /** `HomeViewModel`, whitespace-collapsed so a wrapped call still matches. */
    private val home by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
            .replace(Regex("\\s+"), " ")
    }

    /** [signature]'s body: from the declaration to the next `private ... fun`. */
    private fun bodyOf(signature: String): String {
        val start = home.indexOf(signature)
        assertTrue("$signature must exist", start >= 0)
        val end = home.indexOf(" private suspend fun ", start + signature.length)
            .let { next -> if (next < 0) home.indexOf(" private fun ", start + signature.length) else next }
        assertTrue("$signature must be bounded by the next function", end > start)
        return home.substring(start, end)
    }
}
