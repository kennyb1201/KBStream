package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.controlSummary
import com.kennyb1201.kbstream.data.library.libraryListEmptyText
import com.kennyb1201.kbstream.data.library.libraryListsWithTraktShelves
import com.kennyb1201.kbstream.data.library.sameListAs
import com.kennyb1201.kbstream.data.library.traktListShelfId
import com.kennyb1201.kbstream.data.library.traktShelfId
import com.kennyb1201.kbstream.data.library.traktShelfLibraryList
import com.kennyb1201.kbstream.data.library.watchlistShelfId
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktCollectionFavoritesContractTest {

    private fun mainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun main(relative: String): String = File(mainRoot(), relative).readText()

    private fun between(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing `$start`", from >= 0)
        val to = source.indexOf(end, from + start.length)
        assertTrue("missing `$end` after `$start`", to > from)
        return source.substring(from, to)
    }

    @Test
    fun `collection and favorites are read-only Trakt shelves outside the watchlist merge`() {
        listOf(LibrarySource.TRAKT_COLLECTION, LibrarySource.TRAKT_FAVORITES).forEach {
            assertTrue("${it.name} is a Trakt shelf", it.isTraktShelf)
            assertFalse("${it.name} is not a watchlist source", it.isWatchlistSource)
            assertFalse("${it.name} cannot be renamed or deleted", it.canManageList)
            assertFalse("${it.name} is not a local list", it.isLocalList)
        }

        val collection = traktShelfLibraryList(LibrarySource.TRAKT_COLLECTION, 3)
        assertEquals("Collection", collection.name)
        assertEquals("collection", collection.remoteId)
        assertEquals("Trakt", collection.locationLabel)
        assertEquals("3 titles · Trakt", collection.controlSummary)
        assertEquals("Trakt collection", LibrarySource.TRAKT_COLLECTION.label)

        val favorites = traktShelfLibraryList(LibrarySource.TRAKT_FAVORITES, 0)
        assertEquals("Favorites", favorites.name)
        assertEquals("favorites", favorites.remoteId)
        assertEquals("No Trakt favorites yet.", libraryListEmptyText(favorites))
        assertEquals(
            "Nothing in your Trakt collection yet.",
            libraryListEmptyText(collection)
        )
        assertNotEquals(
            watchlistShelfId(LibrarySource.TRAKT_WATCHLIST),
            traktShelfId(LibrarySource.TRAKT_COLLECTION)
        )
        assertNotEquals(
            watchlistShelfId(LibrarySource.TRAKT_WATCHLIST),
            traktShelfId(LibrarySource.TRAKT_FAVORITES)
        )
        assertNotEquals(
            traktListShelfId(1),
            traktShelfId(LibrarySource.TRAKT_COLLECTION)
        )
        assertTrue(collection.sameListAs(collection.copy(id = 999)))
        assertFalse(
            collection.sameListAs(collection.copy(source = LibrarySource.TRAKT_FAVORITES))
        )
    }

    @Test
    fun `rail puts Collection then Favorites first and keeps a user list named Collection`() {
        val shelves = listOf(
            traktShelfLibraryList(LibrarySource.TRAKT_COLLECTION, 2),
            traktShelfLibraryList(LibrarySource.TRAKT_FAVORITES, 1)
        )
        val local = LibraryList(
            id = -7,
            name = "Local",
            itemCount = 1,
            source = LibrarySource.LOCAL_LIST
        )
        val namedCollection = LibraryList(
            id = traktListShelfId(5),
            name = "Collection",
            itemCount = 4,
            source = LibrarySource.TRAKT_LIST,
            remoteId = "my-collection"
        )
        val rows = libraryListsWithTraktShelves(
            shelves = shelves,
            lists = listOf(local, namedCollection)
        )

        assertEquals(
            listOf(
                LibrarySource.TRAKT_COLLECTION,
                LibrarySource.TRAKT_FAVORITES,
                LibrarySource.LOCAL_LIST,
                LibrarySource.TRAKT_LIST
            ),
            rows.map { it.source }
        )
        assertEquals(4, rows.size)

        val disconnected = libraryListsWithTraktShelves(
            shelves = emptyList(),
            lists = listOf(local, namedCollection)
        )
        assertEquals(listOf(local, namedCollection), disconnected)
    }

    @Test
    fun `API service carries collection and favorites reads and writes`() {
        val api = main("com/kennyb1201/kbstream/data/trakt/TraktApiService.kt")
        listOf(
            "sync/collection/movies",
            "sync/collection/shows",
            "sync/collection",
            "sync/collection/remove",
            "sync/favorites/{type}/rank/asc",
            "sync/favorites",
            "sync/favorites/remove"
        ).forEach { endpoint ->
            assertTrue("missing endpoint $endpoint", api.contains("\"$endpoint\""))
        }
        assertTrue("reads ask for full,images", api.contains("\"full,images\""))
        assertFalse("collection metadata is never requested", api.contains("\"metadata\""))
    }

    @Test
    fun `repository merges halves, keeps partial guarded pages and writes ids only`() {
        val repo = main("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")
        val shelfRules = main("com/kennyb1201/kbstream/data/trakt/TraktShelfRead.kt")

        assertTrue(repo.contains("readShelfHalf("))
        assertTrue(repo.contains("X-Pagination-Page-Count"))
        assertTrue(repo.contains("combineTraktShelfHalves("))
        assertTrue(repo.contains("mergeTraktCollectionEntries("))
        assertTrue(repo.contains("orderTraktFavoriteEntries("))
        assertTrue(repo.contains("api.collectionMovies("))
        assertTrue(repo.contains("api.collectionShows("))
        assertTrue(repo.contains("api.favoritesByRank("))

        val collection = between(repo, "suspend fun collection()", "suspend fun favorites()")
        assertTrue(collection.contains("api.collectionMovies("))
        assertTrue(collection.contains("api.collectionShows("))
        assertTrue(repo.contains("api.favoritesByRank(\"Bearer \$token\", \"movies\""))
        assertTrue(repo.contains("api.favoritesByRank(\"Bearer \$token\", \"shows\""))

        val addCollection = between(
            repo,
            "suspend fun addToCollection(",
            "suspend fun removeFromCollection("
        )
        assertTrue(addCollection.contains("traktShelfWriteBody("))
        assertTrue(addCollection.contains("api.addToCollection("))
        assertTrue(addCollection.contains("guard.tryAcquire()"))
        assertTrue(addCollection.contains("noteRetryAfter(response)"))
        assertTrue(addCollection.contains("return response.isSuccessful"))

        val removeCollection = between(
            repo,
            "suspend fun removeFromCollection(",
            "suspend fun addToFavorites("
        )
        assertTrue(removeCollection.contains("traktShelfWriteBody("))
        assertTrue(removeCollection.contains("api.removeFromCollection("))
        assertTrue(removeCollection.contains("noteRetryAfter(response)"))
        assertTrue(removeCollection.contains("return response.isSuccessful"))

        val addFavorites = between(
            repo,
            "suspend fun addToFavorites(",
            "suspend fun removeFromFavorites("
        )
        assertTrue(addFavorites.contains("traktShelfWriteBody("))
        assertTrue(addFavorites.contains("api.addToFavorites("))
        assertTrue(addFavorites.contains("noteRetryAfter(response)"))
        assertTrue(addFavorites.contains("return response.isSuccessful"))

        val removeFavorites = between(
            repo,
            "suspend fun removeFromFavorites(",
            "/**\n     * Adds one title to a personal list"
        )
        assertTrue(removeFavorites.contains("traktShelfWriteBody("))
        assertTrue(removeFavorites.contains("api.removeFromFavorites("))
        assertTrue(removeFavorites.contains("noteRetryAfter(response)"))
        assertTrue(removeFavorites.contains("return response.isSuccessful"))

        val writeBody = between(
            shelfRules,
            "internal fun traktShelfWriteBody(",
            "/**\n * Merges the favorites"
        )
        assertTrue(writeBody.contains("TraktMediaEntry(ids = ids)"))
        assertTrue(writeBody.contains("TraktShowHistoryEntry(ids = ids)"))
        assertFalse(writeBody.contains("title ="))
        assertFalse(writeBody.contains("year ="))

        val showModel = between(
            main("com/kennyb1201/kbstream/data/trakt/TraktModels.kt"),
            "@JsonClass(generateAdapter = true)\ndata class TraktCollectionShow(",
            "/** One row of `GET /users"
        )
        assertFalse(
            "nested seasons are ignored",
            showModel.contains("@Json(name = \"seasons\")")
        )
    }

    @Test
    fun `view model pins top shelves, removes honestly and keeps profile counts isolated`() {
        val vm = main("com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt")

        assertTrue(vm.contains("traktRepository.collection()"))
        assertTrue(vm.contains("traktRepository.favorites()"))
        assertTrue(vm.contains("traktShelfLibraryList(LibrarySource.TRAKT_COLLECTION"))
        assertTrue(vm.contains("traktShelfLibraryList(LibrarySource.TRAKT_FAVORITES"))
        assertTrue(vm.contains("libraryListsWithSimklShelves("))
        assertTrue(vm.contains("traktCollectionLastCount = null"))
        assertTrue(vm.contains("traktFavoritesLastCount = null"))
        assertTrue(vm.contains("lists = state.lists.filterNot { it.source.isTraktShelf }"))
        assertTrue(vm.contains("traktRepository.removeFromCollection("))
        assertTrue(vm.contains("traktRepository.removeFromFavorites("))
        assertTrue(vm.contains("if (list.source.isTraktShelf)"))
        assertTrue(vm.contains("TraktShelfDiagnostics.record("))
        assertTrue(vm.contains("if (traktCollectionAnswered && traktCollectionRow != null)"))
        assertTrue(vm.contains("if (traktFavoritesAnswered && traktFavoritesRow != null)"))
        assertFalse(
            "shelves never enter the ALL/watchlist merge",
            between(
                vm,
                "val watchlistMerged = kidsFiltered(",
                "canonicalWatchlist = watchlistMerged"
            ).contains("TRAKT_COLLECTION")
        )
    }

    @Test
    fun `picker offers both rows at zero, ticks only on proven reads and toggles both ways`() {
        val picker = main("com/kennyb1201/kbstream/ui/components/LibraryPicker.kt")
        val adds = main("com/kennyb1201/kbstream/ui/components/LibraryAdds.kt")

        assertTrue(picker.contains("trakt.collection()"))
        assertTrue(picker.contains("trakt.favorites()"))
        assertTrue(picker.contains("traktShelfLibraryList("))
        assertTrue(picker.contains("LibrarySource.TRAKT_COLLECTION"))
        assertTrue(picker.contains("LibrarySource.TRAKT_FAVORITES"))
        assertTrue(picker.contains("\"Collection · Trakt\""))
        assertTrue(picker.contains("\"Favorites · Trakt\""))
        assertTrue(picker.contains("titles · remote"))
        assertTrue(picker.contains("if (collectionResult?.answered == true)"))
        assertTrue(picker.contains("if (favoriteResult?.answered == true)"))
        assertTrue(picker.contains("member += \"TRAKT_COLLECTION\""))
        assertTrue(picker.contains("member += \"TRAKT_FAVORITES\""))
        assertTrue(picker.contains("LibraryAdds.removeFromRow("))
        assertTrue(picker.contains("LibraryAdds.addToRow("))
        assertTrue(picker.contains("adjustShelfCount("))
        listOf(
            "Added to Trakt collection",
            "Removed from Trakt collection",
            "Added to Trakt favorites",
            "Removed from Trakt favorites",
            "Couldn't add to Trakt collection",
            "Couldn't remove from Trakt collection",
            "Couldn't add to Trakt favorites",
            "Couldn't remove from Trakt favorites"
        ).forEach { copy ->
            assertTrue("missing feedback `$copy`", picker.contains(copy))
        }

        assertTrue(adds.contains("LibraryAddRoute.TraktCollection"))
        assertTrue(adds.contains("LibraryAddRoute.TraktFavorites"))
        assertTrue(adds.contains("addToCollection("))
        assertTrue(adds.contains("removeFromCollection("))
        assertTrue(adds.contains("addToFavorites("))
        assertTrue(adds.contains("removeFromFavorites("))
    }

    @Test
    fun `both layouts offer shelf removal and empty copy, and diagnostics and pins are wired`() {
        val tv = main("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
        val phone = main("com/kennyb1201/kbstream/ui/mobile/LibraryScreenMobile.kt")
        listOf(tv, phone).forEach { surface ->
            assertTrue(surface.contains("TRAKT_COLLECTION"))
            assertTrue(surface.contains("TRAKT_FAVORITES"))
            assertTrue(
                surface.contains("libraryListEmptyText(") ||
                    surface.contains("libraryListEmptyTextLocalized(")
            )
        }

        val rails = main("com/kennyb1201/kbstream/data/library/LibraryHomeRails.kt")
        assertTrue(rails.contains("LibrarySource.TRAKT_COLLECTION,"))
        assertTrue(rails.contains("LibrarySource.TRAKT_FAVORITES ->"))
        val reconcile =
            main("com/kennyb1201/kbstream/data/library/LibraryHomeRailReconcile.kt")
        assertTrue(reconcile.contains("LibrarySource.TRAKT_COLLECTION.name"))
        assertTrue(reconcile.contains("LibrarySource.TRAKT_FAVORITES.name"))
        assertTrue(reconcile.contains("readTraktShelfLive("))

        val diagnostics = main("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("TraktShelfDiagnostics.line()"))
        val shelfDiag = main("com/kennyb1201/kbstream/data/trakt/TraktShelfDiagnostics.kt")
        assertTrue(
            shelfDiag.contains(
                "trakt.shelves collection=\$collection favorites=\$favorites read=\$status"
            )
        )
    }
}
