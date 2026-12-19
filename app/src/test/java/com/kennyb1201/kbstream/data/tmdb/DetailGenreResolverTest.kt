package com.kennyb1201.kbstream.data.tmdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailGenreResolverTest {

    private val vocabulary = listOf(
        TmdbGenre(id = 28, name = "Action"),
        TmdbGenre(id = 12, name = "Adventure"),
        TmdbGenre(id = 18, name = "Drama"),
        TmdbGenre(id = 10765, name = "Sci-Fi & Fantasy")
    )

    @Test
    fun `names resolve by exact normalized match to positive TMDB ids`() {
        val tags = DetailGenreResolver.resolveNames(
            listOf("  action ", "Drama", "SCI-FI   & FANTASY"),
            vocabulary
        )
        assertEquals(
            listOf(
                DetailGenreTag(28, "action"),
                DetailGenreTag(18, "Drama"),
                DetailGenreTag(10765, "SCI-FI & FANTASY")
            ),
            tags
        )
        assertTrue(tags.all { it.navigable && it.id > 0 })
    }

    @Test
    fun `unknown names are honest non-navigating chips`() {
        val tags = DetailGenreResolver.resolveNames(
            listOf("Addon Invented", "Action"),
            vocabulary
        )
        assertEquals(2, tags.size)
        assertEquals(0, tags[0].id)
        assertFalse(tags[0].navigable)
        assertTrue(tags[1].navigable)
        assertTrue(tags[0].key.startsWith("genre:unresolved:"))
        assertTrue(tags[1].key == "genre:28")
    }

    @Test
    fun `duplicate names dedupe case-insensitively and keep first order`() {
        val tags = DetailGenreResolver.resolveNames(
            listOf("Action", " action ", "ACTION"),
            vocabulary
        )
        assertEquals(listOf(DetailGenreTag(28, "Action")), tags)
    }

    @Test
    fun `TVDB negative ids resolve through the same name union or stay unresolved`() {
        val resolution = DetailGenreResolver.resolve(
            detailGenres = listOf(
                TmdbGenre(id = -1, name = "Action"),
                TmdbGenre(id = -2, name = "Not A TMDB Genre")
            ),
            metaGenres = emptyList(),
            vocabulary = vocabulary
        )
        assertEquals("tvdb", resolution.source)
        assertEquals(2, resolution.tags.size)
        assertEquals(28, resolution.tags[0].id)
        assertEquals(0, resolution.tags[1].id)
        assertFalse(resolution.tags[1].navigable)
    }

    @Test
    fun `positive TMDB genres stay clickable without needing the vocabulary`() {
        val resolution = DetailGenreResolver.resolve(
            detailGenres = listOf(TmdbGenre(878, "Science Fiction")),
            metaGenres = listOf("Drama"),
            vocabulary = emptyList()
        )
        assertEquals("tmdb", resolution.source)
        assertEquals(listOf(DetailGenreTag(878, "Science Fiction")), resolution.tags)
    }

    @Test
    fun `meta names are the fallback when detail has none`() {
        val resolution = DetailGenreResolver.resolve(
            detailGenres = emptyList(),
            metaGenres = listOf("Action", "Mystery"),
            vocabulary = vocabulary
        )
        assertEquals("meta", resolution.source)
        assertEquals(28, resolution.tags[0].id)
        assertEquals(0, resolution.tags[1].id)
    }

    @Test
    fun `no names gives an empty none answer`() {
        val resolution = DetailGenreResolver.resolve(
            detailGenres = emptyList(),
            metaGenres = emptyList(),
            vocabulary = vocabulary
        )
        assertEquals("none", resolution.source)
        assertTrue(resolution.tags.isEmpty())
    }

    @Test
    fun `immediate resolution paints positive ids clickable and names unresolved`() {
        val positive = DetailGenreResolver.immediateResolution(
            detailGenres = listOf(TmdbGenre(878, "Science Fiction")),
            metaGenres = listOf("Drama")
        )
        assertEquals("tmdb", positive.source)
        assertEquals(listOf(DetailGenreTag(878, "Science Fiction")), positive.tags)
        assertTrue(positive.tags.all { it.navigable })

        val names = DetailGenreResolver.immediateResolution(
            detailGenres = emptyList(),
            metaGenres = listOf("Action", "Drama")
        )
        assertEquals("meta", names.source)
        assertEquals(2, names.tags.size)
        assertTrue(names.tags.none { it.navigable })

        val empty = DetailGenreResolver.immediateResolution(emptyList(), emptyList())
        assertEquals("none", empty.source)
        assertTrue(empty.tags.isEmpty())
    }

    @Test
    fun `monotonic publish upgrades in place and never downgrades`() {
        val unresolved = DetailGenreResolver.immediateResolution(
            detailGenres = emptyList(),
            metaGenres = listOf("Action")
        )
        assertEquals(listOf(DetailGenreTag(0, "Action")), unresolved.tags)

        val resolved = DetailGenreResolution(
            listOf(DetailGenreTag(28, "Action")),
            "meta"
        )
        val upgraded = DetailGenreResolver.monotonicPublish(
            unresolved.tags,
            unresolved.source,
            resolved
        )
        assertEquals(listOf(DetailGenreTag(28, "Action")), upgraded?.tags)
        assertEquals("meta", upgraded?.source)

        val poorer = DetailGenreResolver.immediateResolution(
            detailGenres = emptyList(),
            metaGenres = listOf("Action", "Drama")
        )
        val kept = DetailGenreResolver.monotonicPublish(
            resolved.tags,
            "tmdb",
            poorer
        )
        assertEquals(null, kept)

        val downgrade = DetailGenreResolution(
            listOf(DetailGenreTag(0, "Action")),
            "meta"
        )
        assertEquals(
            null,
            DetailGenreResolver.monotonicPublish(
                listOf(DetailGenreTag(28, "Action")),
                "tmdb",
                downgrade
            )
        )
    }

    @Test
    fun `monotonic publish keeps every existing chip when a later list shrinks`() {
        val current = listOf(
            DetailGenreTag(28, "Action"),
            DetailGenreTag(0, "Drama")
        )
        val fewer = DetailGenreResolution(
            listOf(DetailGenreTag(28, "Action")),
            "tmdb"
        )
        val merged = DetailGenreResolver.monotonicPublish(current, "tmdb", fewer)
        assertEquals(2, merged?.tags?.size)
        assertEquals(current, merged?.tags)
    }
}
