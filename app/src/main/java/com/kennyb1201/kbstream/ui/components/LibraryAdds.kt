package com.kennyb1201.kbstream.ui.components

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.library.LibraryMirror
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListEntry
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.mutateCustomList
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The library actions of a long-press menu, spelled once.
 *
 * Every surface that renders a title has the same menu, and the rows in it are
 * the same two: save the title to My List, or pick a personal list or watchlist
 * for it. What differs between screens is only what the screen happens to know
 * about the title it was long-pressed on — the Home rails and Search carry a
 * full id pair, the browse screens (actor, studio/network, genre, decade,
 * collection) carry a TMDB id and look the IMDB one up for their watched
 * badges, and the KB folder rows carry whatever their add-on sent.
 *
 * That difference used to decide whether an add worked. A target built with a
 * TMDB id and a null IMDB id added to My List but reached no tracker: Simkl and
 * MDBList both key their watchlists off whichever ids they are given, and the
 * one they were given here was the id the *other* half of the app's own
 * lookups does not use. Nothing said so — the row simply did nothing visible.
 *
 * So the IMDB id is resolved here, once, for every entry point, every add goes
 * through the same pipeline, and every add reports its outcome. [resolve] is
 * the only place that knows a TMDB id can be turned into an IMDB one, and it is
 * deliberately best-effort: an offline device adds to My List with the id it
 * has rather than refusing.
 *
 * All of it runs on [scope], never on the caller's. A menu is dismissed the
 * instant one of these is pressed, so anything started on the menu's own
 * composition scope is canceled before it can resolve an id or reach a
 * tracker — which is exactly how an add could tick, close, and change nothing.
 */
internal object LibraryAdds {

    /**
     * Process-lifetime, like [LibraryMirror]'s mirror scope and for the same
     * reason: the thing that started the work is gone a frame later. The
     * [SupervisorJob] keeps one add's failure from canceling the next one.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Bumped after every add or removal that has finished running.
     *
     * A surface that PAINTS the title's membership needs it: the detail page's
     * Library button draws "+" or "−" from the store, and the menu that saves
     * the title is gone by the time the write lands (the add resolves an IMDB
     * id first), so there is no callback left on screen to flip the mark. Keying
     * a `LaunchedEffect` on this re-reads the store when the answer is actually
     * final - and again if the picker's My List row changed it a moment later.
     *
     * Bumped for a FAILED attempt too: the store is the truth either way, and a
     * caller that assumed its own press worked is exactly the bug this closes.
     * Written on the main thread (see [runAdd]).
     */
    var revision by mutableIntStateOf(0)
        private set

    /** True when [target] is already on this profile's My List. */
    fun inMyList(context: Context, target: LibraryAddTarget): Boolean =
        LocalLibraryStore.isInMyList(
            context,
            target.mediaType,
            target.imdbId,
            target.tmdbId
        )

    /**
     * The ", Simkl, MDBList, Trakt and BingeCat" tail of the add row's
     * description, from what is actually connected — so the row promises exactly
     * the mirrors it has.
     *
     * BingeCat is listed only when a save can go out (see
     * [LibraryMirror.bingeCatConnected]): a connected-but-unmapped profile or a
     * grant without `lists:write` is not a mirror this row can promise.
     */
    fun mirrorSuffix(context: Context): String {
        val connected = buildList {
            if (LibraryMirror.simklConnected(context)) add("Simkl")
            if (LibraryMirror.mdbListConnected(context)) add("MDBList")
            if (LibraryMirror.traktConnected(context)) add("Trakt")
            // Only when a BingeCat save can actually go out: connected, mapped,
            // and granted lists:write. The tail is a promise about the mirrors
            // behind the row, so it must match the legs that will fire.
            if (LibraryMirror.bingeCatConnected(context)) add("BingeCat")
        }
        return when (connected.size) {
            0 -> ""
            1 -> ", ${connected.first()}"
            else -> ", " + connected.dropLast(1).joinToString(", ") +
                " and " + connected.last()
        }
    }

    /**
     * Adds [target] to My List and mirrors it to every connected tracker,
     * handing the outcome to [onResult] on the main thread.
     *
     * Fire-and-forget on purpose: the menu that called this is being dismissed
     * as it returns, and the alternative — a suspended call on the caller's
     * scope — is the bug this whole object exists to close.
     */
    fun add(
        context: Context,
        target: LibraryAddTarget,
        onResult: (Boolean) -> Unit = {}
    ) {
        runAdd(onResult) { addNow(context, target) }
    }

    /**
     * The detail page's one Library button: saves [target] when it is not on My
     * List and takes it back off when it is, answering the membership it left
     * behind.
     *
     * The answer is read from the store after the write rather than assumed
     * from which branch ran: an add can be refused (an unreadable blob) and a
     * removal can match nothing, and a button painted from its own intent would
     * then claim a state the library does not have.
     *
     * The removal half goes through [LibraryMirror.removeFromLibrary], the same
     * path the Library tab's own remove takes, so every connected tracker drops
     * its watchlist copy as well. A local-only delete would be re-merged back a
     * moment later.
     */
    fun toggle(
        context: Context,
        target: LibraryAddTarget,
        onResult: (Boolean) -> Unit = {}
    ) {
        runAdd(onResult) { toggleNow(context, target) }
    }

    /** [toggle] without the launch, for callers already inside a coroutine. */
    suspend fun toggleNow(context: Context, target: LibraryAddTarget): Boolean {
        if (inMyList(context, target)) {
            LibraryMirror.removeFromLibrary(
                context = context,
                mediaType = target.mediaType,
                imdbId = target.imdbId,
                tmdbId = target.tmdbId
            )
        } else {
            addNow(context, target)
        }
        return inMyList(context, target)
    }

    /**
     * [add] without the launch, for callers already inside a coroutine that
     * wants the result inline (the picker, whose dialog stays open so the row
     * it pressed can report itself).
     */
    suspend fun addNow(context: Context, target: LibraryAddTarget): Boolean {
        val resolved = resolve(context, target)
        return LibraryMirror.addToLibrary(
            context = context,
            mediaType = resolved.mediaType,
            imdbId = resolved.imdbId,
            tmdbId = resolved.tmdbId,
            title = resolved.title,
            year = resolved.year,
            posterUrl = resolved.posterUrl
        )
    }

    /**
     * Runs one add on [scope] and reports whether it landed. The body never
     * sees a cancellation from the UI, so [onResult] is the only place a
     * caller learns the outcome — on the main thread, where Compose state
     * (a picker row's tick) can be written directly.
     */
    fun runAdd(onResult: (Boolean) -> Unit, body: suspend () -> Boolean) {
        scope.launch {
            val ok = runCatchingCancellable { body() }.getOrDefault(false)
            withContext(Dispatchers.Main.immediate) {
                // The write has landed (or failed) by now: this is the moment
                // any surface drawing the title's membership is out of date.
                revision += 1
                onResult(ok)
            }
        }
    }

    /**
     * Adds [target] to whatever destination [row] names, with the row's own
     * outcome (not merely "a list was connected") as the answer.
     *
     * The routing lives in [libraryAddRoute] because that is the part that can
     * be wrong in silence: a row whose destination resolves to nothing used to
     * fall through to `false`, which the old dialog rendered as *no feedback at
     * all* — indistinguishable, from the sofa, from the press not registering.
     */
    suspend fun addToRow(
        context: Context,
        row: LibraryPickerRow,
        target: LibraryAddTarget
    ): Boolean = when (val route = libraryAddRoute(row)) {
        LibraryAddRoute.MyList -> addNow(context, target)

        LibraryAddRoute.MdbListWatchlist -> addToMdbListWatchlist(context, target)

        LibraryAddRoute.TraktWatchlist -> addToTraktWatchlist(context, target)

        LibraryAddRoute.TraktCollection -> addToTraktCollection(context, target)

        LibraryAddRoute.TraktFavorites -> addToTraktFavorites(context, target)

        LibraryAddRoute.SimklWatchlist -> addToSimklWatchlist(context, target)

        is LibraryAddRoute.SimklList -> addToSimklList(context, route.listId, target)

        is LibraryAddRoute.TraktList -> addToTraktList(context, route.remoteId, target)

        LibraryAddRoute.BingeCatWatchlist -> addToBingeCatWatchlist(context, target)

        is LibraryAddRoute.BingeCatList -> addToBingeCatList(context, route.ref, target)

        is LibraryAddRoute.MdbListList -> LibraryMirror.addToList(
            context = context,
            listId = route.id,
            mediaType = target.mediaType,
            imdbId = target.imdbId,
            tmdbId = target.tmdbId,
            title = target.title,
            year = target.year,
            posterUrl = target.posterUrl
        )

        is LibraryAddRoute.LocalList -> LocalLibraryStore.addToLocalList(
            context = context,
            listId = route.id,
            mediaType = target.mediaType,
            imdbId = target.imdbId,
            tmdbId = target.tmdbId,
            title = target.title,
            year = target.year,
            posterUrl = target.posterUrl
        )

        LibraryAddRoute.Unroutable -> false
    }

    /** The MDBList watchlist row: remote-only, and reports the real POST. */
    private suspend fun addToMdbListWatchlist(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.mdbListConnected(context)) return false
        return runCatchingCancellable {
            MdbListClient.addToWatchlist(
                context,
                listOf(
                    MdbListEntry(
                        title = target.title,
                        mediaType = LocalLibraryStore.normalizedType(target.mediaType),
                        year = target.year,
                        poster = target.posterUrl,
                        imdbId = target.imdbId?.takeIf { it.startsWith("tt") },
                        tmdbId = target.tmdbId
                    )
                )
            )
        }.getOrDefault(false)
    }

    /**
     * Removes [target] from a system shelf row (Collection/Favorites); other
     * rows are add-only and answer false rather than guessing an inverse.
     */
    suspend fun removeFromRow(
        context: Context,
        row: LibraryPickerRow,
        target: LibraryAddTarget
    ): Boolean = when (val route = libraryAddRoute(row)) {
        LibraryAddRoute.TraktCollection -> removeFromTraktCollection(context, target)
        LibraryAddRoute.TraktFavorites -> removeFromTraktFavorites(context, target)
        is LibraryAddRoute.SimklList -> removeFromSimklList(context, route.listId, target)
        else -> false
    }

    /** The Trakt collection row: remote-only, reports the real POST. */
    private suspend fun addToTraktCollection(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.traktConnected(context)) return false
        return runCatchingCancellable {
            TraktRepository.getInstance(context).addToCollection(
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId
            )
        }.getOrDefault(false)
    }

    /** The Trakt collection row's remove write. */
    private suspend fun removeFromTraktCollection(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.traktConnected(context)) return false
        return runCatchingCancellable {
            TraktRepository.getInstance(context).removeFromCollection(
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId
            )
        }.getOrDefault(false)
    }

    /** The Trakt favorites row: remote-only, reports the real POST. */
    private suspend fun addToTraktFavorites(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.traktConnected(context)) return false
        return runCatchingCancellable {
            TraktRepository.getInstance(context).addToFavorites(
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId
            )
        }.getOrDefault(false)
    }

    /** The Trakt favorites row's remove write. */
    private suspend fun removeFromTraktFavorites(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.traktConnected(context)) return false
        return runCatchingCancellable {
            TraktRepository.getInstance(context).removeFromFavorites(
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId
            )
        }.getOrDefault(false)
    }

    /** The Trakt watchlist row: remote-only, and reports the real POST. */
    private suspend fun addToTraktWatchlist(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.traktConnected(context)) return false
        return runCatchingCancellable {
            TraktRepository.getInstance(context).addToWatchlist(
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                title = target.title,
                year = target.year
            )
        }.getOrDefault(false)
    }

    /**
     * The Simkl watchlist row: remote-only, and it reports the watchlist
     * write's own answer.
     *
     * `plantowatch` is the only status this row sends. It is a save, not a
     * status editor: a movie Simkl will not accept as `watching` or `hold` is
     * exactly the title someone is saving to watch later.
     */
    private suspend fun addToSimklWatchlist(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.simklConnected(context)) return false
        return runCatchingCancellable {
            SimklRepository.getInstance(context).addToWatchlist(
                mediaType = LocalLibraryStore.normalizedType(target.mediaType),
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                simklId = null,
                title = target.title,
                year = target.year
            )
        }.getOrDefault(false)
    }

    /** One Simkl PRO/VIP custom list: queued/parked write through the list API. */
    private suspend fun addToSimklList(
        context: Context,
        listId: String,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.simklConnected(context)) return false
        return runCatchingCancellable {
            SimklRepository.getInstance(context).mutateCustomList(
                listId = listId,
                add = true,
                mediaType = LocalLibraryStore.normalizedType(target.mediaType),
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                simklId = null,
                title = target.title,
                year = target.year
            )
        }.getOrDefault(false)
    }

    /** One Simkl custom-list removal; 403 premium_only reports failure so the tick reverts. */
    private suspend fun removeFromSimklList(
        context: Context,
        listId: String,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.simklConnected(context)) return false
        return runCatchingCancellable {
            SimklRepository.getInstance(context).mutateCustomList(
                listId = listId,
                add = false,
                mediaType = LocalLibraryStore.normalizedType(target.mediaType),
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                simklId = null,
                title = target.title,
                year = target.year
            )
        }.getOrDefault(false)
    }

    /**
     * One Trakt personal list: remote-only. The list is addressed by its
     * slug/id, which the picker row carries from the list read, so this is the
     * same real-outcome path as the MDBList personal-list row.
     */
    private suspend fun addToTraktList(
        context: Context,
        remoteId: String,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.traktConnected(context)) return false
        return runCatchingCancellable {
            TraktRepository.getInstance(context).addToList(
                listId = remoteId,
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                title = target.title,
                year = target.year
            )
        }.getOrDefault(false)
    }

    /**
     * The BingeCat watchlist row: remote-only, and it reports the watchlist
     * write's own answer (not "BingeCat is connected").
     *
     * `canSave()` is re-checked here rather than trusted from the row that
     * built the picker: a disconnect, an unmapped profile or a grant that lost
     * the scope can all happen while the dialog is open, and the row must then
     * fail visibly instead of silently writing nowhere.
     */
    private suspend fun addToBingeCatWatchlist(
        context: Context,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.bingeCatConnected(context)) return false
        return runCatchingCancellable {
            BingeCatRepository.getInstance(context).addToWatchlist(
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                title = target.title
            )
        }.getOrDefault(false)
    }

    /**
     * One BingeCat user list: addressed by the typed `ref` its own read
     * returned, never by a name, and answered by the list write's boolean.
     */
    private suspend fun addToBingeCatList(
        context: Context,
        ref: String,
        target: LibraryAddTarget
    ): Boolean {
        if (!LibraryMirror.bingeCatConnected(context)) return false
        return runCatchingCancellable {
            BingeCatRepository.getInstance(context).addToList(
                ref = ref,
                isMovie = LocalLibraryStore.normalizedType(target.mediaType) == "movie",
                imdbId = target.imdbId,
                tmdbId = target.tmdbId,
                title = target.title
            )
        }.getOrDefault(false)
    }

    /**
     * [target] with the two facts an add needs that the screen may not have
     * had: the IMDB id when it only knew the TMDB one, and the release year
     * when the catalog sent none.
     *
     * The year matters for the same reason the id does. A catalog is not
     * obliged to send one — the pinned "Top Today" rails send none at all — and
     * a title saved without one had no year under its poster in the Library
     * while every other row had one, and reached the tracker mirrors without it.
     * The Library tab's own enrichment pass can backfill the poster, but a
     * tracker that was never told cannot be fixed later.
     *
     * Skipped outright when both are already known, which is every TMDB-sourced
     * rail, and the lookup is the cached TMDB detail those rails' own artwork
     * and the Kids Mode ceiling already read — normally a memory hit rather than
     * a request. Best-effort throughout: an offline device adds with the ids it
     * has rather than refusing, and a title TMDB has no IMDB id for (unreleased,
     * or TMDB-only) keeps the TMDB one.
     */
    suspend fun resolve(context: Context, target: LibraryAddTarget): LibraryAddTarget {
        if (target.imdbId != null && target.year != null) return target

        val repository = TmdbRepository.getInstance(context)
        val mediaType = LocalLibraryStore.normalizedType(target.mediaType)
        var resolved = target

        if (resolved.imdbId == null) {
            val tmdbId = resolved.tmdbId ?: return resolved
            resolved = runCatchingCancellable {
                repository.resolveImdbId(tmdbId, mediaType)
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?.let { resolved.copy(imdbId = it) }
                ?: resolved
        }

        if (resolved.year != null) return resolved

        val rawId = resolved.imdbId?.takeIf { it.isNotBlank() }
            ?: resolved.tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
            ?: return resolved

        val detail = runCatchingCancellable {
            repository.fetchEnrichedMetaCached(rawId, mediaType)
        }.getOrNull() ?: return resolved

        return resolved.copy(year = detail.releaseYear()?.toIntOrNull())
    }
}

/**
 * Where one Add-to-list row's press actually goes.
 *
 * A row is built from a list the app found — the built-in My List, a local
 * personal list, the MDBList watchlist, an MDBList personal list — and each of
 * those has its own store behind it. Spelling that out as a value instead of a
 * `when` inside the click handler is what makes the mapping testable, and
 * [LibraryAddRoute.Unroutable] is the row that used to fail in silence.
 */
internal sealed interface LibraryAddRoute {
    /** The profile's local My List, mirrors to every connected tracker. */
    data object MyList : LibraryAddRoute

    /** The account's MDBList watchlist (remote only). */
    data object MdbListWatchlist : LibraryAddRoute

    /** The account's Trakt watchlist (remote only). */
    data object TraktWatchlist : LibraryAddRoute

    /** The account's Trakt collection system shelf. */
    data object TraktCollection : LibraryAddRoute

    /** The account's Trakt favorites system shelf. */
    data object TraktFavorites : LibraryAddRoute

    /** The account's Simkl watchlist: saved as `plantowatch` (remote only). */
    data object SimklWatchlist : LibraryAddRoute

    /** One Simkl PRO/VIP custom list, addressed by its list id. */
    data class SimklList(val listId: String) : LibraryAddRoute

    /** One MDBList personal list. */
    data class MdbListList(val id: Int) : LibraryAddRoute

    /** One Trakt personal list, addressed by its slug/id. */
    data class TraktList(val remoteId: String) : LibraryAddRoute

    /** The mapped BingeCat profile's watchlist (remote only). */
    data object BingeCatWatchlist : LibraryAddRoute

    /** One BingeCat user list, addressed by its typed `ref`. */
    data class BingeCatList(val ref: String) : LibraryAddRoute

    /** One local personal list. */
    data class LocalList(val id: Int) : LibraryAddRoute

    /** A row naming no destination at all: nothing to press, nothing to do. */
    data object Unroutable : LibraryAddRoute
}

/**
 * The destination [row] names.
 *
 * A list's SOURCE is the test, not its shelf id's sign: local ids are negative,
 * MDBList ids positive, and Trakt's reserved shelf ids are negative too. An id
 * that does not exist (zero) is [LibraryAddRoute.Unroutable] rather than a list
 * that cannot be addressed.
 */
internal fun libraryAddRoute(row: LibraryPickerRow): LibraryAddRoute {
    val list = row.list
    return when {
        row.isMyList -> LibraryAddRoute.MyList
        row.isMdbListWatchlist -> LibraryAddRoute.MdbListWatchlist
        row.isTraktWatchlist -> LibraryAddRoute.TraktWatchlist
        row.isSimklWatchlist -> LibraryAddRoute.SimklWatchlist
        row.isBingeCatWatchlist -> LibraryAddRoute.BingeCatWatchlist
        list?.source == LibrarySource.TRAKT_COLLECTION -> LibraryAddRoute.TraktCollection
        list?.source == LibrarySource.TRAKT_FAVORITES -> LibraryAddRoute.TraktFavorites
        list == null || list.id == 0 -> LibraryAddRoute.Unroutable
        // A list's SOURCE decides where it lives, not its shelf id's sign:
        // Trakt's and BingeCat's shelf ids are negative like a local list's,
        // and MDBList's are positive. The id only has to exist.
        list.source == LibrarySource.TRAKT_LIST -> list.remoteId
            ?.takeIf { it.isNotBlank() }
            ?.let { LibraryAddRoute.TraktList(it) }
            ?: LibraryAddRoute.Unroutable
        // Explicit Simkl route: never fall through to MDBList for a Simkl list.
        list.source == LibrarySource.SIMKL_LIST -> list.remoteId
            ?.takeIf {
                it.isNotBlank() &&
                    it != com.kennyb1201.kbstream.data.simkl.SimklShelfReadRules.PREMIUM_REMOTE_ID
            }
            ?.let { LibraryAddRoute.SimklList(it) }
            ?: LibraryAddRoute.Unroutable
        // BingeCat lists are addressed by the typed ref their read returned
        // (`internal:12`), which is also what `/lists/{ref}/items` wants.
        list.source == LibrarySource.BINGECAT_LIST -> list.remoteId
            ?.takeIf { it.isNotBlank() }
            ?.let { LibraryAddRoute.BingeCatList(it) }
            ?: LibraryAddRoute.Unroutable
        list.source == LibrarySource.LOCAL_LIST -> LibraryAddRoute.LocalList(list.id)
        list.id > 0 -> LibraryAddRoute.MdbListList(list.id)
        else -> LibraryAddRoute.Unroutable
    }
}
