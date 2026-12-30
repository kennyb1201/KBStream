package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatSnapshot
import com.kennyb1201.kbstream.data.bingecat.bingecatShelfId
import com.kennyb1201.kbstream.data.bingecat.matches
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibraryMirror
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.library.traktListShelfId
import com.kennyb1201.kbstream.data.library.traktShelfLibraryList
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListEntry
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.trakt.TraktListEntry
import com.kennyb1201.kbstream.data.trakt.TraktListRef
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.customListsUserId
import com.kennyb1201.kbstream.data.simkl.getSimklCustomListItems
import com.kennyb1201.kbstream.data.simkl.getSimklCustomLists
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.TouchPickerRow
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellHold
import com.kennyb1201.kbstream.ui.screensaver.screensaverShellActivity
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBFocusRow
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The title a long-press "Add to list…" entry point hands to the picker
 * dialog. Carries the same id triple every add pipeline uses.
 */
data class LibraryAddTarget(
    val mediaType: String,
    val imdbId: String?,
    val tmdbId: Int?,
    val title: String,
    val year: Int? = null,
    val posterUrl: String? = null
)

/**
 * One row the Add-to-list dialog offers: MY LIST (the profile's default
 * local list) plus one row per local personal list, watchlist and
 * personal list on every connected tracker.
 */
data class LibraryPickerRow(
    /** Local My List row (add goes through the full mirror pipeline). */
    val isMyList: Boolean = false,
    /** MDBList watchlist row (remote-only). */
    val isMdbListWatchlist: Boolean = false,
    /** Trakt watchlist row (remote-only). */
    val isTraktWatchlist: Boolean = false,
    /** Simkl watchlist row (remote-only, saved as `plantowatch`). */
    val isSimklWatchlist: Boolean = false,
    /** BingeCat watchlist row (remote-only, step 3). */
    val isBingeCatWatchlist: Boolean = false,
    /** Any other list: local, MDBList, Trakt or BingeCat. */
    val list: LibraryList? = null
) {
    val label: String
        get() = when {
            isMyList -> "MY LIST"
            isMdbListWatchlist -> "Watchlist · MDBList"
            isTraktWatchlist -> "Watchlist · Trakt"
            isSimklWatchlist -> "Watchlist · Simkl"
            isBingeCatWatchlist -> "Watchlist · BingeCat"
            list?.source == LibrarySource.TRAKT_COLLECTION -> "Collection · Trakt"
            list?.source == LibrarySource.TRAKT_FAVORITES -> "Favorites · Trakt"
            else -> list?.name ?: ""
        }

    val sublabel: String
        get() = when {
            isMyList -> "This profile · mirrors to connected trackers"
            isMdbListWatchlist -> "${list?.itemCount ?: 0} titles · remote"
            isTraktWatchlist -> "${list?.itemCount ?: 0} titles · remote"
            isSimklWatchlist -> "${list?.itemCount ?: 0} titles · remote"
            isBingeCatWatchlist -> "${list?.itemCount ?: 0} titles · remote"
            list != null && list.source.isTraktShelf ->
                "${list.itemCount} titles · remote"
            else -> "${list?.itemCount ?: 0} titles · ${list?.locationLabel ?: "MDBList"}"
        }
}

/**
 * Shared "Add to list…" dialog behind the long-press entry point on every
 * poster surface. Lists the profile's local My List, local personal
 * lists, the MDBList watchlist and MDBList personal lists; a highlighted
 * ✓ marks lists that already contain the title. Selecting a row adds the
 * title there immediately (My List also runs the Simkl/MDBList watchlist
 * mirror) and shows OK ✓ for feedback. A trailing "+ CREATE LIST" row
 * creates a new local personal list; with a key configured, an
 * identically-named MDBList list is matched first so the add mirrors to
 * the account list instead of staying device-only.
 */
@Composable
fun LibraryAddToListDialog(
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?,
    title: String,
    year: Int?,
    posterUrl: String?,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKBFeedback()
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    var rows by remember { mutableStateOf<List<LibraryPickerRow>>(emptyList()) }
    var memberships by remember { mutableStateOf<Set<String>>(emptySet()) }
    var doneLabels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var removedLabels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var failedLabels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showCreateField by remember { mutableStateOf(false) }
    var newListName by remember { mutableStateOf("") }
    var loadingLists by remember { mutableStateOf(true) }

    /**
     * Where the create row's CREATE goes, and which sources it offers.
     *
     * The default is the behaviour this row has always had: an MDBList list
     * when a key is set (reusing an identically-named one so the add mirrors to
     * the account), a local list otherwise. Trakt and BingeCat join it when
     * they are connected, because both now accept a create from the app; Simkl
     * never does, because its API has no custom lists at all.
     */
    var createSources by remember {
        mutableStateOf(listOf(LibrarySource.LOCAL_LIST))
    }
    var createSource by remember { mutableStateOf(LibrarySource.LOCAL_LIST) }
    var createError by remember { mutableStateOf<String?>(null) }

    /**
     * The target every row of this dialog actually adds, with the IMDB id
     * resolved from the TMDB one when the calling screen only knew the latter.
     *
     * This is the whole fix for "I picked my list and my watchlist and nothing
     * showed up": a browse screen (actor, studio/network, genre, decade,
     * collection) knows a TMDB id and nothing else, and every tracker mirror
     * keyed off the pair it was handed rather than resolving the other half.
     * The ticks, the adds and the mirrors all read the same pair from here.
     */
    var target by remember {
        mutableStateOf(
            LibraryAddTarget(
                mediaType = mediaType,
                imdbId = imdbId,
                tmdbId = tmdbId,
                title = title,
                year = year,
                posterUrl = posterUrl
            )
        )
    }

    val normalizedType = when (mediaType.lowercase()) {
        "tv", "series" -> "series"
        else -> "movie"
    }
    val watchedGlyph = "✓"

    // Back on the dialog (no text field focused) dismisses it, matching
    // the app's other long-press menus.
    androidx.activity.compose.BackHandler {
        if (showCreateField) {
            showCreateField = false
            newListName = ""
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        // Resolve before anything below reads an id: the ticks, the adds and
        // the tracker mirrors must all key off the same pair.
        val resolved = LibraryAdds.resolve(context, target)
        target = resolved
        val imdb = resolved.imdbId
        val tmdb = resolved.tmdbId

        // Local rows are instant; remote lists load best-effort in the
        // background so the dialog opens immediately.
        val localLists = LocalLibraryStore.userLists(context)
        val initial = mutableListOf<LibraryPickerRow>(LibraryPickerRow(isMyList = true))
        initial += localLists.map { LibraryPickerRow(list = it) }

        val mdbConnected = LibraryMirror.mdbListConnected(context)
        var remoteRows = emptyList<LibraryPickerRow>()
        if (mdbConnected) {
            remoteRows = withContext(Dispatchers.IO) {
                val watchlistCount = runCatchingCancellable {
                    MdbListClient.getWatchlist(context).orEmpty().size
                }.getOrDefault(0)
                val lists = runCatchingCancellable {
                    MdbListClient.getUserLists(context)
                }.getOrDefault(emptyList())
                val rowsOut = mutableListOf<LibraryPickerRow>()
                // Always offered while connected: the row is a destination, not
                // a directory. An EMPTY watchlist is exactly the state where a
                // viewer needs the row - hiding it made an empty watchlist look
                // like an unconnected account.
                rowsOut += LibraryPickerRow(
                    isMdbListWatchlist = true,
                    list = LibraryList(
                        id = -1,
                        name = "Watchlist",
                        itemCount = watchlistCount,
                        source = LibrarySource.MDBLIST_WATCHLIST
                    )
                )
                rowsOut += lists.map { user ->
                    LibraryPickerRow(
                        list = LibraryList(
                            id = user.id,
                            name = user.name,
                            itemCount = user.itemCount,
                            source = com.kennyb1201.kbstream.data.library.LibrarySource.MDBLIST_LIST
                        )
                    )
                }
                rowsOut
            }
        }

        // Trakt, beside MDBList: its watchlist and personal lists are the same
        // kind of remote destination, and the rows carry the same real ids so
        // a press reports the far end's answer rather than a local guess.
        // The Collection/Favorites reads are kept for the membership ticks
        // below so the picker never issues a second per-title call.
        var traktCollectionEntries: List<TraktListEntry>? = null
        var traktFavoriteEntries: List<TraktListEntry>? = null
        if (LibraryMirror.traktConnected(context)) {
            val trakt = TraktRepository.getInstance(context)
            val traktRows = withContext(Dispatchers.IO) {
                val watchlistCount = runCatchingCancellable {
                    trakt.watchlist().size
                }.getOrDefault(0)
                val lists = runCatchingCancellable {
                    trakt.userLists()
                }.getOrDefault(emptyList())
                val collectionResult = runCatchingCancellable {
                    trakt.collection()
                }.getOrNull()
                val favoriteResult = runCatchingCancellable {
                    trakt.favorites()
                }.getOrNull()
                if (collectionResult?.answered == true) {
                    traktCollectionEntries = collectionResult.entries
                }
                if (favoriteResult?.answered == true) {
                    traktFavoriteEntries = favoriteResult.entries
                }
                val collectionCount = collectionResult
                    ?.takeIf { it.answered }?.entries?.size ?: 0
                val favoriteCount = favoriteResult
                    ?.takeIf { it.answered }?.entries?.size ?: 0
                val rowsOut = mutableListOf<LibraryPickerRow>()
                // Same rule as MDBList's row: offered while connected even at
                // zero titles, because that is the watchlist someone is trying
                // to put their first title on.
                rowsOut += LibraryPickerRow(
                    isTraktWatchlist = true,
                    list = LibraryList(
                        id = -2,
                        name = "Watchlist",
                        itemCount = watchlistCount,
                        source = LibrarySource.TRAKT_WATCHLIST
                    )
                )
                rowsOut += LibraryPickerRow(
                    list = traktShelfLibraryList(
                        LibrarySource.TRAKT_COLLECTION,
                        collectionCount
                    )
                )
                rowsOut += LibraryPickerRow(
                    list = traktShelfLibraryList(
                        LibrarySource.TRAKT_FAVORITES,
                        favoriteCount
                    )
                )
                rowsOut += lists.mapNotNull { user ->
                    val traktId = user.ids?.trakt ?: 0
                    val remoteId = user.ids?.slug
                        ?: traktId.takeIf { it > 0 }?.toString()
                    val name = user.name?.takeIf { it.isNotBlank() }
                    if (remoteId.isNullOrBlank() || name == null) return@mapNotNull null
                    LibraryPickerRow(
                        list = LibraryList(
                            id = traktListShelfId(traktId),
                            name = name,
                            itemCount = user.itemCount ?: 0,
                            source = LibrarySource.TRAKT_LIST,
                            remoteId = remoteId
                        )
                    )
                }
                rowsOut
            }
            remoteRows = remoteRows + traktRows
        }

        // Simkl, beside Trakt and MDBList: its watchlist is a destination row
        // like the other watchlists, and PRO/VIP accounts also get their
        // existing custom lists as destinations (spec 2026-12-16, F3).
        // Free accounts see no list rows and no upsell here.
        var simklCustomLists: List<com.kennyb1201.kbstream.data.simkl.SimklCustomList> = emptyList()
        if (LibraryMirror.simklConnected(context)) {
            val simkl = SimklRepository.getInstance(context)
            val watchlistCount = withContext(Dispatchers.IO) {
                runCatchingCancellable { simkl.getWatchlistItems().size }.getOrDefault(0)
            }
            remoteRows = remoteRows + LibraryPickerRow(
                isSimklWatchlist = true,
                list = LibraryList(
                    id = -4,
                    name = "Watchlist",
                    itemCount = watchlistCount,
                    source = LibrarySource.SIMKL_WATCHLIST
                )
            )
            val userId = withContext(Dispatchers.IO) {
                runCatchingCancellable { simkl.customListsUserId() }.getOrNull()
            }
            if (!userId.isNullOrBlank()) {
                val result = withContext(Dispatchers.IO) {
                    runCatchingCancellable { simkl.getSimklCustomLists(userId) }.getOrNull()
                }
                if (result?.answered == true && !result.premiumOnly) {
                    simklCustomLists = result.lists
                    remoteRows = remoteRows + result.lists.map { list ->
                        LibraryPickerRow(
                            list = LibraryList(
                                id = com.kennyb1201.kbstream.data.library.simklListShelfId(list.id),
                                name = list.name,
                                itemCount = list.itemCount,
                                source = LibrarySource.SIMKL_LIST,
                                remoteId = list.id
                            )
                        )
                    }
                }
            }
        }

        // BingeCat, beside Trakt: the mapped profile's watchlist and its user
        // lists, offered only when a save can actually go out - connected,
        // mapped, and granted lists:write are all one answer (canSave()), so the
        // dialog can never offer a row whose write the server would refuse.
        var bingeCatSnapshot: BingeCatSnapshot? = null
        if (LibraryMirror.bingeCatConnected(context)) {
            val bingeCat = BingeCatRepository.getInstance(context)
            bingeCatSnapshot = withContext(Dispatchers.IO) {
                runCatchingCancellable { bingeCat.snapshot() }.getOrNull()
            }
            val snapshot = bingeCatSnapshot
            if (snapshot != null) {
                val bingeCatRows = mutableListOf<LibraryPickerRow>()
                // Offered while connected even at zero titles, the same rule the
                // MDBList and Trakt rows follow: an empty watchlist is exactly
                // the state where a viewer needs the row.
                bingeCatRows += LibraryPickerRow(
                    isBingeCatWatchlist = true,
                    list = LibraryList(
                        id = -3,
                        name = "Watchlist",
                        itemCount = snapshot.watchlist.size,
                        source = LibrarySource.BINGECAT_WATCHLIST
                    )
                )
                bingeCatRows += snapshot.lists.mapIndexed { index, user ->
                    LibraryPickerRow(
                        list = LibraryList(
                            id = bingecatShelfId(index),
                            name = user.name,
                            itemCount = user.itemCount,
                            source = LibrarySource.BINGECAT_LIST,
                            // The typed ref the lists read returned - what
                            // `/lists/{ref}/items` is addressed by, and never a
                            // name the app made up.
                            remoteId = user.ref
                        )
                    )
                }
                remoteRows = remoteRows + bingeCatRows
            }
        }

        rows = initial + remoteRows
        loadingLists = false
        // The create row's destinations, from what is actually connected: the
        // defaults are unchanged (MDBList when a key is set, local otherwise),
        // and Trakt/BingeCat appear only when their create can land.
        createSources = buildList {
            add(if (mdbConnected) LibrarySource.MDBLIST_LIST else LibrarySource.LOCAL_LIST)
            if (LibraryMirror.traktConnected(context)) add(LibrarySource.TRAKT_LIST)
            if (LibraryMirror.bingeCatConnected(context)) add(LibrarySource.BINGECAT_LIST)
        }
        createSource = createSources.first()

        // Membership check: local My List synchronously; MDBList rows via
        // one items fetch per list (capped, fail-soft).
        val member = mutableSetOf<String>()
        if (LocalLibraryStore.isInMyList(context, normalizedType, imdb, tmdb)) {
            member += "MY_LIST"
        }
        localLists.forEach { list ->
            val has = LocalLibraryStore.listItems(context, list.id)
                .any { LocalLibraryStore.matches(it, normalizedType, imdb, tmdb) }
            if (has) member += "local:${list.id}"
        }
        if (mdbConnected) {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    MdbListClient.getWatchlist(context).orEmpty().any { entry ->
                        matchesEntry(entry, normalizedType, imdb, tmdb)
                    }
                }.getOrDefault(false).let { if (it) member += "MDB_WATCHLIST" }

                runCatchingCancellable { MdbListClient.getUserLists(context) }
                    .getOrDefault(emptyList())
                    .forEach { user ->
                        val has = runCatchingCancellable {
                            MdbListClient.getListItems(context, user.id).orEmpty().any { entry ->
                                matchesEntry(entry, normalizedType, imdb, tmdb)
                            }
                        }.getOrDefault(false)
                        if (has) member += "mdb:${user.id}"
                    }
            }
        }
        if (LibraryMirror.traktConnected(context)) {
            val trakt = TraktRepository.getInstance(context)
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    trakt.watchlist().any { entry ->
                        matchesTraktEntry(entry, normalizedType, imdb, tmdb)
                    }
                }.getOrDefault(false).let { if (it) member += "TRAKT_WATCHLIST" }

                runCatchingCancellable { trakt.userLists() }
                    .getOrDefault(emptyList())
                    .forEach { user ->
                        val remoteId = user.ids?.slug
                            ?: user.ids?.trakt?.takeIf { it > 0 }?.toString()
                            ?: return@forEach
                        val has = runCatchingCancellable {
                            trakt.listItems(
                                TraktListRef(user = "me", listId = remoteId)
                            ).any { entry ->
                                matchesTraktEntry(entry, normalizedType, imdb, tmdb)
                            }
                        }.getOrDefault(false)
                        if (has) member += "trakt:$remoteId"
                    }
                // Membership comes from the same Collection/Favorites reads
                // that built the counts; a failed read leaves no tick.
                traktCollectionEntries?.let { entries ->
                    if (entries.any { entry ->
                            matchesTraktEntry(entry, normalizedType, imdb, tmdb)
                        }
                    ) {
                        member += "TRAKT_COLLECTION"
                    }
                }
                traktFavoriteEntries?.let { entries ->
                    if (entries.any { entry ->
                            matchesTraktEntry(entry, normalizedType, imdb, tmdb)
                        }
                    ) {
                        member += "TRAKT_FAVORITES"
                    }
                }
            }
        }
        // Simkl's tick: matched against its watchlist read, the same read the
        // count above came from. A tick (or its absence) is a claim about the
        // account, so it is taken from the account's own answer rather than
        // from what this dialog just wrote.
        if (LibraryMirror.simklConnected(context)) {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    SimklRepository.getInstance(context).getWatchlistItems()
                }.getOrDefault(emptyList()).any { row ->
                    LocalLibraryStore.matches(
                        row,
                        normalizedType,
                        imdb,
                        tmdb
                    )
                }.let { if (it) member += "SIMKL_WATCHLIST" }
                simklCustomLists.forEach { list ->
                    val has = runCatchingCancellable {
                        SimklRepository.getInstance(context)
                            .getSimklCustomListItems(list.id, list.name)
                            .orEmpty()
                            .any { row ->
                                LocalLibraryStore.matches(row, normalizedType, imdb, tmdb)
                            }
                    }.getOrDefault(false)
                    if (has) member += "simkl-list:${list.id}"
                }
            }
        }

        // BingeCat ticks: the watchlist from the snapshot's own rows (no extra
        // call), and each user list from its items read - the same shape the
        // Trakt block above uses, because a row that claims a membership it has
        // not checked is a row the viewer cannot trust.
        val bingeCat = bingeCatSnapshot
        if (bingeCat != null) {
            withContext(Dispatchers.IO) {
                if (bingeCat.watchlist.any { it.matches(normalizedType, imdb, tmdb) }) {
                    member += "BINGECAT_WATCHLIST"
                }
                bingeCat.lists.forEach { list ->
                    val has = runCatchingCancellable {
                        BingeCatRepository.getInstance(context).listRows(list.ref)
                    }.getOrNull().orEmpty()
                        .any { it.matches(normalizedType, imdb, tmdb) }
                    if (has) member += "bingecat:${list.ref}"
                }
            }
        }

        memberships = member
    }

    // The dialog's first landing, and a VERIFIED one.
    //
    // Two separate faults lived here. `requestFocus()` answers FALSE for a node
    // that is not attached rather than throwing, so `runCatching { requestFocus()
    // }` reported success for a landing that never happened - a dialog that
    // opened with the D-pad nowhere, which on a remote is a dialog the viewer
    // cannot steer - and the fixed 80ms before it was a guess about when the
    // first row composes (the rows are only assigned once the remote list fetch
    // has returned). It is retried across frames instead, on the app's one
    // hand-back rule (see [landFocusOn]).
    //
    // And it lands ONCE per dialog open: the rows arrive in two waves (local
    // instantly, remote after) and [createList] appends another, and re-running
    // the landing on those changes yanked the D-pad back to the top of the list
    // mid-interaction, away from the + CREATE LIST row the viewer had just
    // used. A landing that never succeeded leaves the flag clear, so the next
    // arrival spends another budget instead of stranding the dialog.
    var focusLanded by remember { mutableStateOf(false) }
    LaunchedEffect(rows) {
        if (focusLanded || rows.isEmpty()) return@LaunchedEffect
        focusLanded = landFocusOn(focusRequester)
    }

    fun rowKey(row: LibraryPickerRow): String = when {
        row.isMyList -> "MY_LIST"
        row.isMdbListWatchlist -> "MDB_WATCHLIST"
        row.isTraktWatchlist -> "TRAKT_WATCHLIST"
        row.isSimklWatchlist -> "SIMKL_WATCHLIST"
        row.isBingeCatWatchlist -> "BINGECAT_WATCHLIST"
        row.list?.source == LibrarySource.TRAKT_COLLECTION -> "TRAKT_COLLECTION"
        row.list?.source == LibrarySource.TRAKT_FAVORITES -> "TRAKT_FAVORITES"
        row.list?.source == LibrarySource.LOCAL_LIST -> "local:${row.list.id}"
        row.list?.source == LibrarySource.TRAKT_LIST -> "trakt:${row.list.remoteId}"
        row.list?.source == LibrarySource.SIMKL_LIST -> "simkl-list:${row.list.remoteId}"
        row.list?.source == LibrarySource.BINGECAT_LIST -> "bingecat:${row.list.remoteId}"
        row.list != null -> "mdb:${row.list.id}"
        else -> ""
    }

    fun adjustShelfCount(source: LibrarySource, delta: Int) {
        rows = rows.map { candidate ->
            val list = candidate.list
            if (list != null && list.source == source) {
                candidate.copy(
                    list = list.copy(
                        itemCount = (list.itemCount + delta).coerceAtLeast(0)
                    )
                )
            } else {
                candidate
            }
        }
    }

    fun addRow(row: LibraryPickerRow) {
        val key = rowKey(row)
        val source = row.list?.source
        val system = source?.isTraktShelf == true || source == LibrarySource.SIMKL_LIST
        val removing = system && key in memberships
        // Off the dialog's own scope, not on it: the row can be dismissed (or
        // the Back key pressed) while the add is still resolving an id, and an
        // add that dies with the dialog is the one failure this dialog cannot
        // show — the row it happened on is gone.
        //
        // Every outcome is then reported on the row it came from. A row that
        // neither ticks nor says it failed is the shape this dialog used to
        // have for the most common failure of all - a target with no id the
        // far end accepted - and from the sofa that is indistinguishable from
        // the press not registering at all.
        LibraryAdds.runAdd(
            onResult = { ok ->
                if (ok) {
                    if (system) {
                        if (removing) {
                            memberships = memberships - key
                            removedLabels = removedLabels + key
                            doneLabels = doneLabels - key
                            adjustShelfCount(source!!, -1)
                        } else {
                            memberships = memberships + key
                            doneLabels = doneLabels + key
                            removedLabels = removedLabels - key
                            adjustShelfCount(source!!, 1)
                        }
                        feedback.show(
                            when (source) {
                                LibrarySource.TRAKT_COLLECTION -> if (removing) {
                                    "Removed from Trakt collection"
                                } else {
                                    "Added to Trakt collection"
                                }
                                LibrarySource.TRAKT_FAVORITES -> if (removing) {
                                    "Removed from Trakt favorites"
                                } else {
                                    "Added to Trakt favorites"
                                }
                                LibrarySource.SIMKL_LIST -> if (removing) {
                                    "Removed from Simkl list"
                                } else {
                                    "Added to Simkl list"
                                }
                                else -> ""
                            }
                        )
                    } else {
                        doneLabels = doneLabels + key
                        memberships = memberships + key
                    }
                    failedLabels = failedLabels - key
                } else {
                    failedLabels = failedLabels + key
                    if (system) {
                        feedback.show(
                            when (source) {
                                LibrarySource.TRAKT_COLLECTION -> if (removing) {
                                    "Couldn't remove from Trakt collection"
                                } else {
                                    "Couldn't add to Trakt collection"
                                }
                                LibrarySource.TRAKT_FAVORITES -> if (removing) {
                                    "Couldn't remove from Trakt favorites"
                                } else {
                                    "Couldn't add to Trakt favorites"
                                }
                                LibrarySource.SIMKL_LIST -> if (removing) {
                                    "Couldn't remove from Simkl list"
                                } else {
                                    "Couldn't add to Simkl list"
                                }
                                else -> ""
                            },
                            isError = true
                        )
                    }
                }
            }
        ) {
            if (system && removing) {
                LibraryAdds.removeFromRow(
                    context = context,
                    row = row,
                    target = target
                )
            } else {
                LibraryAdds.addToRow(
                    context = context,
                    row = row,
                    target = target
                )
            }
        }
    }

    fun createList() {
        val name = newListName.trim()
        if (name.isEmpty()) return
        val destination = createSource
        createError = null
        scope.launch {
            val created = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    createDestination(context, destination, name)
                }.getOrNull()
            }
            if (created != null) {
                rows = rows + LibraryPickerRow(list = created)
                newListName = ""
                showCreateField = false
                addRow(LibraryPickerRow(list = created))
            } else {
                // The field stays open with the name in it: the viewer asked
                // for a list that did not get made, and a closed sheet would
                // read as one that did.
                createError = "Couldn't create \"$name\" on " +
                    when (destination) {
                        LibrarySource.TRAKT_LIST -> "Trakt"
                        LibrarySource.BINGECAT_LIST -> "BingeCat"
                        LibrarySource.MDBLIST_LIST -> "MDBList"
                        else -> "this device"
                    } + "."
            }
        }
    }

    // A phone comes here from the touch context sheet, so this panel must fit a
    // hand: the 560dp becomes a cap with a 16dp gutter instead of a fixed width
    // (see docs/mobile_portrait.md). The television keeps its exact panel.
    val mobile = !FormFactor.isTv

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ScreensaverShellHold()
        Column(
            modifier = Modifier
                .screensaverShellActivity()
                .then(
                    if (mobile) {
                        Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    } else {
                        Modifier.width(560.dp)
                    }
                )
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = stringResource(R.string.library_picker_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = KBAccentText
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )

            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    // The television panel is a fixed 320dp; a portrait phone
                    // only has that much to give when the create-list keyboard
                    // is down, so the list is capped rather than fixed.
                    .then(
                        if (mobile) {
                            Modifier.heightIn(max = 320.dp)
                        } else {
                            Modifier.height(320.dp)
                        }
                    )
            ) {
                if (loadingLists && rows.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.library_picker_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = KBTextLo,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }

                itemsIndexed(rows, key = { _, row -> rowKey(row) }) { _, row ->
                    val key = rowKey(row)
                    val member = key in memberships
                    val justDone = key in doneLabels
                    val justRemoved = key in removedLabels
                    val failed = key in failedLabels
                    val systemRow = row.list?.source?.isTraktShelf == true ||
                        row.list?.source == LibrarySource.SIMKL_LIST
                    val trailing = when {
                        failed -> if (systemRow && member) {
                            stringResource(R.string.library_picker_remove_failed)
                        } else {
                            stringResource(R.string.library_picker_add_failed)
                        }
                        justRemoved -> stringResource(R.string.library_picker_removed)
                        justDone -> stringResource(R.string.library_picker_added)
                        member -> watchedGlyph
                        else -> null
                    }
                    if (mobile) {
                        // Same row content, as a tappable plate. The TV row is a
                        // focus surface: a thumb could not pick a list with it.
                        TouchPickerRow(
                            label = row.label,
                            sublabel = row.sublabel,
                            trailing = trailing,
                            trailingAccent = justDone || justRemoved,
                            trailingError = failed,
                            onClick = { addRow(row) }
                        )
                    } else {
                        PickerRow(
                            label = row.label,
                            sublabel = row.sublabel,
                            trailing = trailing,
                            trailingAccent = justDone || justRemoved,
                            trailingError = failed,
                            onClick = { addRow(row) },
                            modifier = if (rows.indexOf(row) == 0) {
                                Modifier.focusRequester(focusRequester)
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (showCreateField) {
                // Which account the new list goes on. Only drawn when there is a
                // choice: a viewer with no Trakt/BingeCat connected sees the
                // same field as before, and the MDBList/default behaviour is
                // unchanged.
                if (createSources.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        createSources.forEach { source ->
                            PickerAction(
                                label = pickerSourceLabel(source),
                                enabled = true,
                                selected = createSource == source
                            ) { createSource = source }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                KBTextField(
                    value = newListName,
                    onValueChange = { newListName = it },
                    placeholder = stringResource(R.string.library_picker_new_list_placeholder),
                    modifier = Modifier.fillMaxWidth(),
                    onDone = { createList() },
                    keepFocusOnDone = true
                )
                createError?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.labelSmall,
                        color = KBAccentText,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PickerAction(
                        label = stringResource(R.string.library_picker_create),
                        enabled = newListName.isNotBlank()
                    ) { createList() }
                    PickerAction(label = stringResource(R.string.action_cancel)) {
                        showCreateField = false
                        newListName = ""
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PickerAction(label = stringResource(R.string.library_picker_create_list)) {
                        showCreateField = true
                    }
                    PickerAction(label = stringResource(R.string.action_close)) { onDismiss() }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    label: String,
    sublabel: String,
    trailing: String?,
    trailingAccent: Boolean,
    trailingError: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = KBShapeCard
    // The row's chrome is constant and it recomposes on every focus move, so
    // the plain builders and the two Border objects are remembered; `shape` and
    // `colors` are @Composable defaults calls and stay inline (perf spec
    // 2026-11-22, item 4).
    val rowScale = remember {
        androidx.tv.material3.ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusRow,
            pressedScale = KBFocusPressed
        )
    }
    val rowBorder = remember(shape) {
        Border(
            border = BorderStroke(1.dp, KBTextLo.copy(alpha = 0.25f)),
            shape = shape
        )
    }
    val rowFocusedBorder = remember(shape, KBAccent) {
        Border(
            border = KBFocusBorder,
            shape = shape
        )
    }
    val rowGlow = androidx.tv.material3.ClickableSurfaceDefaults.glow(
        focusedGlow = rememberSettledGlow(
            focused = focused,
            elevation = KBFocusGlowSmall
        )
    )

    // One TV clickable Surface, not `.focusable().clickable()`: that stack is
    // two focus targets, so the first D-pad press only landed focus and the
    // row had to be pressed a second time to actually pick the list.
    //
    // The focus treatment lives ON the Surface (border, scale, glow) exactly
    // as AddonListCard and the poster context-menu rows do it — same accent
    // ring, same raised fill, same small lift. It used to be a hand-rolled
    // `.clip(shape).border(...)` on the caller's `modifier`, which wraps the
    // whole Surface: that clip swallowed the focus-scale animation at the
    // row's layout bounds, so the bottom half of the two-line body (the
    // description) was sliced off, and the Material default scale was left in
    // charge of the growth, which was far more than any other row's.
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(shape = shape),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = KBSurface,
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBAccentText,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBAccentText
        ),
        // AddonListCard's value. The row keeps its layout height on focus
        // (see the clip note above), so the description cannot be pushed past
        // the list item it lives in.
        scale = rowScale,
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = rowBorder,
            focusedBorder = rowFocusedBorder
        ),
        glow = rowGlow,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) KBAccentText else KBTextHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            trailing?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        trailingError -> KBDanger
                        trailingAccent -> KBAccentText
                        else -> KBTextLo
                    },
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun PickerAction(
    label: String,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    if (!FormFactor.isTv) {
        // The same two buttons, as real Material buttons so a tap lands.
        TouchKBButton(
            label = if (selected) "● $label" else label,
            enabled = enabled,
            onClick = onClick
        )
        return
    }
    if (enabled) {
        KBCard(onClick = onClick, shape = KBShapePill) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(
                        if (selected) KBAccent.copy(alpha = 0.18f) else Color.Transparent,
                        KBShapePill
                    )
                    .border(
                        1.dp,
                        if (selected) KBAccent.copy(alpha = 0.35f) else Color.Transparent,
                        KBShapePill
                    )
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .background(KBAccent, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextHi
                )
            }
        }
    } else {
        // Plain (non-clickable) Surface, the same disabled shape SyncSection's
        // SyncActionButton and the Settings rows use. This was a *clickable*
        // Surface with an empty onClick, which left a dead control in the
        // focus order: the D-pad stopped on something that looked disabled,
        // took focus, and did nothing when pressed. A plain Surface is skipped
        // by focus entirely. It also picks up the card shape the enabled
        // branch gets from KBCard, which the clickable default did not match.
        androidx.tv.material3.Surface(
            shape = KBShapePill,
            colors = androidx.tv.material3.SurfaceDefaults.colors(
                containerColor = KBSurface.copy(alpha = 0.50f),
                contentColor = KBTextLo
            )
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextLo
                )
            }
        }
    }
}

/** Trakt membership test: same id/type pair, from a list or watchlist row. */
private fun matchesTraktEntry(
    entry: TraktListEntry,
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?
): Boolean {
    val entryType = LocalLibraryStore.normalizedType(
        if (entry.isMovie) "movie" else "series"
    )
    if (entryType != mediaType) return false
    val ids = entry.media.ids
    return (imdbId != null && ids?.imdb == imdbId) ||
        (tmdbId != null && ids?.tmdb == tmdbId)
}

/** The picker's chip name for one create destination. */
private fun pickerSourceLabel(source: LibrarySource): String = when (source) {
    LibrarySource.LOCAL_LIST -> "THIS DEVICE"
    LibrarySource.MDBLIST_LIST -> "MDBLIST"
    LibrarySource.TRAKT_LIST -> "TRAKT"
    LibrarySource.BINGECAT_LIST -> "BINGECAT"
    else -> source.label.uppercase()
}

/**
 * Creates one list on [source] for the picker's create row, and answers the
 * rail-shaped list the row then adds the title to.
 *
 * Null is a failed create, and the caller says so instead of closing the field:
 * a remote create is a request, and the sheet already closes on the press, so
 * a silent null is the one outcome this row cannot report any other way.
 *
 * MDBList keeps the row's long-standing behaviour - reuse an identically-named
 * list when the account already has one, so the add mirrors to it - and no
 * longer falls back to a local list when the account refuses: the picker now
 * names MDBList as the destination, so a local list would be a different list
 * than the one the viewer asked for.
 */
private suspend fun createDestination(
    context: android.content.Context,
    source: LibrarySource,
    name: String
): LibraryList? = when (source) {
    LibrarySource.LOCAL_LIST -> LocalLibraryStore.createList(context, name)

    LibrarySource.MDBLIST_LIST -> {
        val existing = runCatchingCancellable {
            MdbListClient.getUserLists(context)
        }.getOrDefault(emptyList())
            .firstOrNull { it.name.equals(name, ignoreCase = true) }
        existing?.let {
            LibraryList(
                id = it.id,
                name = it.name,
                itemCount = it.itemCount,
                source = LibrarySource.MDBLIST_LIST
            )
        } ?: runCatchingCancellable {
            MdbListClient.createList(context, name)
        }.getOrNull()?.let {
            LibraryList(
                id = it.id,
                name = it.name,
                itemCount = 0,
                source = LibrarySource.MDBLIST_LIST
            )
        }
    }

    LibrarySource.TRAKT_LIST -> {
        val trakt = TraktRepository.getInstance(context)
        if (!runCatchingCancellable { trakt.createList(name) }.getOrDefault(false)) {
            null
        } else {
            runCatchingCancellable {
                trakt.userLists()
            }.getOrDefault(emptyList())
                .firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { list ->
                    val traktId = list.ids?.trakt ?: 0
                    val remoteId = list.ids?.slug
                        ?: traktId.takeIf { it > 0 }?.toString()
                    remoteId?.takeIf { it.isNotBlank() }?.let { id ->
                        LibraryList(
                            id = traktListShelfId(traktId),
                            name = list.name ?: name,
                            itemCount = 0,
                            source = LibrarySource.TRAKT_LIST,
                            remoteId = id
                        )
                    }
                }
        }
    }

    LibrarySource.BINGECAT_LIST -> {
        val repository = BingeCatRepository.getInstance(context)
        if (!runCatchingCancellable { repository.createList(name) }.getOrDefault(false)) {
            null
        } else {
            // The created list's own ref is read back from the profile's lists
            // rather than assumed: /lists/{ref}/items is addressed by it. The
            // write dropped the cache, so this is a fresh read.
            runCatchingCancellable { repository.snapshot() }.getOrNull()?.lists.orEmpty()
                .mapIndexedNotNull { index, list ->
                    list.ref?.takeIf { it.isNotBlank() }?.let { ref ->
                        LibraryList(
                            id = bingecatShelfId(index),
                            name = list.name ?: name,
                            itemCount = list.itemCount ?: 0,
                            source = LibrarySource.BINGECAT_LIST,
                            remoteId = ref
                        )
                    }
                }
                .firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
    }

    else -> null
}

/** MDBList membership test shared by the dialog's row badges. */
private fun matchesEntry(
    entry: MdbListEntry,
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?
): Boolean {
    val entryType = when (entry.mediaType.lowercase()) {
        "tv", "series" -> "series"
        else -> "movie"
    }
    val typeMatch = entryType == mediaType
    val idMatch =
        (imdbId != null && entry.imdbId == imdbId) ||
            (tmdbId != null && entry.tmdbId == tmdbId)
    return typeMatch && idMatch
}
