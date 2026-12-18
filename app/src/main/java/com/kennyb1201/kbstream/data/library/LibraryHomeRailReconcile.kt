package com.kennyb1201.kbstream.data.library

import android.content.Context
import android.os.SystemClock
import com.kennyb1201.kbstream.data.anime.AnimeLists
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.bingecat.bingecatShelfId
import com.kennyb1201.kbstream.data.simkl.customListsUserId
import com.kennyb1201.kbstream.data.simkl.getSimklCustomLists
import com.kennyb1201.kbstream.data.simkl.getSimklStatusShelf
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListUserList
import com.kennyb1201.kbstream.data.publiclists.PublicListCard
import com.kennyb1201.kbstream.data.publiclists.PublicListsAnswer
import com.kennyb1201.kbstream.data.reporting.RailReconcileTrace
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.ui.components.walkQuiet
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withPermit

/**
 * The pinned Library lists, checked against the services at launch.
 *
 * A list deleted on Trakt's, MDBList's or BingeCat's own site has no event
 * behind it - there is nothing to subscribe to and nothing pushed - so the only
 * signal is the list's ABSENCE from a read. The Library reconciles that when it
 * refreshes (see LibraryViewModel.refresh); this does the same at launch, so a
 * Home rail pinned to a list that no longer exists does not wait for the viewer
 * to open the Library before it disappears.
 *
 * It costs a prefs read and nothing else on a profile with no pinned remote
 * list, which is most of them: [runOnce] returns before the delay, and the
 * network work only happens for a source that actually holds a pin. When there
 * is work, it is a handful of GETs on the Application's IO scope - never on the
 * launch path - and it waits [STARTUP_DELAY_MS] first so the first frame, the
 * Home rails and the catalog warm have the connection to themselves.
 *
 * The settle is not the whole story, because the walk usually starts after it:
 * the 0.9.425 cold-launch paste put the first Home step a second in
 * (`firstFrame=976ms`) and this pass finishing at `homeRailReconcile=5213ms` -
 * 2.5 s of settle and then 2.7 s of reads landing exactly under the first walk
 * (`frame: home-walk p50=33ms`, `image: decode duringFrame=380` of 589). So every
 * source waits the walk out before it reads (see [yieldToWalk]). Nothing here is
 * urgent enough to buy its own latency with the viewer's frames: a pin that
 * vanished at a website is a rail that should disappear, not one that has to
 * disappear this second.
 *
 * Everything here is best-effort: a failed or unconfigured source is left out
 * of [liveListIds] and prunes nothing (see [withoutVanishedPins]), because an
 * outage reported as "these lists are gone" would delete a working rail on this
 * device and publish that mistake to the account.
 *
 * What is "live" is the Library rail's own answer, saved community lists
 * included: a pin can name a list the viewer liked rather than one they own,
 * and only the source's full set can say whether that list still exists.
 */
object LibraryHomeRailReconcile {

    /** Housekeeping, not launch work: let the app settle before asking anyone. */
    const val STARTUP_DELAY_MS = 2_500L

    /**
     * One yield step: how long to wait before asking again whether a walk is on.
     *
     * The same 60 ms the catalog filter's behind-the-row pass sleeps, so the two
     * background legs concede on the same cadence instead of inventing one each.
     */
    private const val WALK_YIELD_STEP_MS = 60L

    /**
     * The longest one source will stand aside for a walk before it goes anyway.
     *
     * A bound rather than a pure wait, because the walk's own meter ends 350 ms
     * after its last step and a session that never closed would otherwise keep
     * every pin on this device unreconciled for the life of the process. Twenty
     * seconds is longer than any Home walk a viewer makes and shorter than a
     * launch, so the common case is "waited for the walk, then read", and the
     * stuck one is "read late" rather than "never read".
     */
    private const val WALK_YIELD_MAX_MS = 20_000L

    /** How many sources may be read at once (spec 2026-12-11, F5). */
    private const val SOURCE_FANOUT = 3

    /** The sources a pin can name whose lists live at a service. */
    private val REMOTE_LIST_SOURCES = setOf(
        LibrarySource.TRAKT_LIST.name,
        LibrarySource.TRAKT_COLLECTION.name,
        LibrarySource.TRAKT_FAVORITES.name,
        LibrarySource.MDBLIST_LIST.name,
        LibrarySource.BINGECAT_LIST.name,
        // The anime trackers' lists live at their services too (spec F1): a list
        // deleted or renamed there is only visible as an absence, so a pinned
        // anime rail has to be checked with the rest at launch.
        LibrarySource.ANILIST_LIST.name,
        LibrarySource.KITSU_LIST.name,
        LibrarySource.MAL_LIST.name,
        // Simkl's hold/dropped shelves and PRO/VIP custom lists (spec
        // 2026-12-16, F2 + F3): only an answered read may prune a pin.
        LibrarySource.SIMKL_ON_HOLD.name,
        LibrarySource.SIMKL_DROPPED.name,
        LibrarySource.SIMKL_LIST.name
    )

    /**
     * One pass over the pins, at most. Returns whether any pin was dropped.
     *
     * The pins are read twice on purpose: once before the delay, because the
     * common answer ("nothing pinned but a local list") must cost no wait at
     * all, and once after it, because a profile switch or a new pin in those
     * few seconds is what should be reconciled, not the older snapshot.
     *
     * The two services this pass reads arrive as parameters rather than being
     * fetched from their `getInstance` accessors (spec 2026-11-22, item 3). The
     * only caller is the Application, which is an injection point: handing the
     * instances in keeps the one-instance invariant while taking this object off
     * the accessor list. A test that wants a specific answer passes its own.
     */
    suspend fun runOnce(
        context: Context,
        traktRepository: TraktRepository,
        bingecatRepository: BingeCatRepository
    ): Boolean {
        val appContext = context.applicationContext
        val pinsBefore = LibraryHomeRails.pins(appContext)
        val wanted = pinsBefore
            .map { it.source }
            .filterTo(mutableSetOf()) { it in REMOTE_LIST_SOURCES }
        if (wanted.isEmpty()) return false
        // A pass over pins nothing has changed, inside the TTL of the last
        // CLEAN one, is a pass that cannot find a deletion (spec 2026-12-11,
        // F5). Skipped before the settle, so it costs no delay either - the
        // thing it is compared against is the pin set the last pass checked.
        if (RailReconcileCache.shouldSkip(
                appContext,
                railPinsSignature(pinsBefore),
                System.currentTimeMillis()
            )
        ) {
            RailReconcileTrace.record(
                RailReconcileTrace.of(
                    settleMs = 0L,
                    stoodAsideMs = 0L,
                    totalMs = 0L,
                    sources = wanted.size,
                    pruned = false,
                    skipped = true
                )
            )
            return false
        }
        val startedMs = SystemClock.elapsedRealtime()
        delay(STARTUP_DELAY_MS)
        val wantedNow = remoteSourcesPinned(appContext)
        if (wantedNow.isEmpty()) return false
        RailReconcileTrace.beginSources()
        val read = liveListIds(appContext, wantedNow, traktRepository, bingecatRepository)
        val pruned = LibraryHomeRails.reconcilePins(appContext, read.bySource)
        // A pass that pruned nothing set the marker the next one skips by; a
        // pass that PRUNED is a change and must be re-read next time.
        if (!pruned) {
            RailReconcileCache.markClean(
                appContext,
                railPinsSignature(LibraryHomeRails.pins(appContext)),
                System.currentTimeMillis()
            )
        }
        // Same pass, split into what it waited for and what it did (see
        // RailReconcileTrace). `startup.homeRailReconcile` in the launch
        // breakdown is the total of all three, and a viewer's paste that reads
        // "8 s reconciling" is the reason the parts are printed beside it.
        RailReconcileTrace.record(
            RailReconcileTrace.of(
                settleMs = STARTUP_DELAY_MS,
                stoodAsideMs = read.stoodAsideMs,
                totalMs = SystemClock.elapsedRealtime() - startedMs,
                sources = wantedNow.size,
                pruned = pruned
            )
        )
        return pruned
    }

    /**
     * Stands aside while a metered walk is on screen.
     *
     * The walk is the viewer's own work and this pass is housekeeping, so the
     * contention has one correct direction: these reads are what should wait.
     * On the 0.9.425 launch paste the pass ran 2.7 s of reads beside a walk at
     * `p50=33ms` with `decode duringFrame=380` of 589 decodes and a slowest
     * decode of 2026 ms for a 640x360 out of the disk cache - a decode that is
     * waiting on the disk and the CPU, not on the decoder. Six GETs and their
     * JSON parses are exactly that kind of neighbour.
     *
     * Read through [UiFrameTrace.inWalkWindow], the same question the catalog
     * filter asks, so "the walk" means one thing in the whole app: a metered
     * gesture open, or closed within its 350 ms tail. The tail matters here for
     * the same reason it does there - the art a step asked for finishes after
     * the last step.
     */
    private suspend fun yieldToWalk(): Long {
        var waited = 0L
        while (waited < WALK_YIELD_MAX_MS && UiFrameTrace.inWalkWindow()) {
            delay(WALK_YIELD_STEP_MS)
            waited += WALK_YIELD_STEP_MS
        }
        // Counted by the one gate, as well as returned (2026-12-10, F3).
        //
        // The window asked here stays the trace's - this pass reads six remote
        // lists and its own tail is deliberate (see above) - but the WAIT is
        // the same fact the other passes record, so it goes to the same counter:
        // `walkQuiet: yields` is what the paste reads to tell "nothing stood
        // aside" from "nothing asked", and a pass that stood aside for 8 s
        // while reporting zero makes that line a lie.
        if (waited > 0L) walkQuiet.noteYield(waited)
        // Returned, not dropped: this wait is most of what a slow-looking
        // `homeRailReconcile` figure is made of, and the report beside it has
        // to be able to say so (see RailReconcileTrace).
        return waited
    }

    /** The remote sources this profile has a pin for. */
    private fun remoteSourcesPinned(context: Context): Set<String> =
        LibraryHomeRails.pins(context)
            .map { it.source }
            .filterTo(mutableSetOf()) { it in REMOTE_LIST_SOURCES }

    /**
     * The live list of each of [wanted]. A source that did not answer - not
     * configured, no token, a failed read - is ABSENT rather than empty: its
     * pins are then left alone.
     *
     * Each row contributes EVERY spelling a pin for it may carry, beside the id
     * this build writes today (see [libraryHomeRailLiveList]) - not just the
     * current one. A pin written before the current form is not a deleted list,
     * and the prune used to read it as one, delete it and publish the deletion.
     * The row's own builder supplies both, so a list cannot be known by one name
     * here and another at the rail.
     *
     * A remote source answers with BOTH of its reads or with neither: a saved
     * community list is a Library row on the same rail as an own list (the
     * Library's full refresh reads them together for the same reason), so an
     * own-lists answer with the liked read failed would read every pinned saved
     * list as gone.
     */
    private suspend fun liveListIds(
        context: Context,
        wanted: Set<String>,
        traktRepository: TraktRepository,
        bingecatRepository: BingeCatRepository
    ): LiveLists {
        // F5 (spec 2026-12-11): the sources read in PARALLEL, three at a time.
        //
        // The 6898 paste is a sequence: `work=4841ms` for three sources one
        // after another, each preceded by its own walk yield. Nothing about the
        // sources requires that order - they answer different questions about
        // different services - and the pass's only reader is a reconcile at the
        // end. So each source is its own job, bounded by [SOURCE_FANOUT] so the
        // box is not asked for six connections at once, and each one asks the
        // hero lane and the walk gate before it starts (F2). A source this
        // process has already read inside [RAIL_RECONCILE_TTL_MS] answers from
        // that read instead of the network, which is what makes a launch beside
        // the Library's own refresh cost one pass, not two.
        val live = java.util.concurrent.ConcurrentHashMap<String, List<LibraryHomeRailLiveList>>()
        val stoodAsideMs = java.util.concurrent.atomic.AtomicLong(0L)

        val animeWanted = wanted.mapNotNull { name ->
            runCatching { LibrarySource.valueOf(name) }.getOrNull()?.takeIf { it.isAnimeList }
        }
        class SourceJob(
            val targets: List<String>,
            val run: suspend () -> Unit
        )

        fun job(targets: List<String>, read: suspend () -> Map<String, List<LibraryHomeRailLiveList>>?) =
            SourceJob(targets) {
                readOneSource(
                    targets = targets,
                    stoodAsideMs = stoodAsideMs,
                    live = live,
                    read = read
                )
            }

        val jobs = mutableListOf<SourceJob>()
        if (LibrarySource.TRAKT_LIST.name in wanted) {
            jobs += job(listOf(LibrarySource.TRAKT_LIST.name)) { readTraktLive(traktRepository) }
        }
        if (LibrarySource.TRAKT_COLLECTION.name in wanted) {
            jobs += job(listOf(LibrarySource.TRAKT_COLLECTION.name)) {
                readTraktShelfLive(traktRepository, LibrarySource.TRAKT_COLLECTION)
            }
        }
        if (LibrarySource.TRAKT_FAVORITES.name in wanted) {
            jobs += job(listOf(LibrarySource.TRAKT_FAVORITES.name)) {
                readTraktShelfLive(traktRepository, LibrarySource.TRAKT_FAVORITES)
            }
        }
        if (LibrarySource.MDBLIST_LIST.name in wanted) {
            jobs += job(listOf(LibrarySource.MDBLIST_LIST.name)) { readMdbListLive(context) }
        }
        if (LibrarySource.BINGECAT_LIST.name in wanted) {
            jobs += job(listOf(LibrarySource.BINGECAT_LIST.name)) { readBingeCatLive(bingecatRepository) }
        }
        val simklWanted = wanted.filter {
            it == LibrarySource.SIMKL_ON_HOLD.name ||
                it == LibrarySource.SIMKL_DROPPED.name ||
                it == LibrarySource.SIMKL_LIST.name
        }
        if (simklWanted.isNotEmpty()) {
            jobs += job(simklWanted) { readSimklLive(context, simklWanted) }
        }
        if (animeWanted.isNotEmpty()) {
            // One read answers every anime source this profile pinned, so its
            // targets are all of them - each is cached and reported by name.
            jobs += job(animeWanted.map { it.name }) { readAnimeLive(context, animeWanted) }
        }
        coroutineScope {
            val fan = kotlinx.coroutines.sync.Semaphore(SOURCE_FANOUT)
            jobs.map { sourceJob ->
                async {
                    fan.withPermit { sourceJob.run() }
                }
            }.awaitAll()
        }

        return LiveLists(live.toMap(), stoodAsideMs.get())
    }

    /**
     * One source's read, cache-first, named in the trace.
     *
     * [targets] is every source name this read answers. A cached answer for all
     * of them is the answer - mode `hit` - and the read is not made. Otherwise
     * the hero lane and the walk gate are asked (F2) and [read] runs; whatever
     * it returns is filed for the rest of the process. A null answer is this
     * file's "the source did not answer" and prunes nothing, exactly as before.
     */
    private suspend fun readOneSource(
        targets: List<String>,
        stoodAsideMs: java.util.concurrent.atomic.AtomicLong,
        live: MutableMap<String, List<LibraryHomeRailLiveList>>,
        read: suspend () -> Map<String, List<LibraryHomeRailLiveList>>?
    ) {
        val nowMs = System.currentTimeMillis()
        val cached = targets.map { name -> name to RailReconcileCache.cached(name, nowMs) }
        if (cached.all { (_, rows) -> rows != null }) {
            cached.forEach { (name, rows) ->
                if (rows != null) live[name] = rows
                RailReconcileTrace.recordSource(name, 0L, "hit")
            }
            return
        }
        val started = SystemClock.elapsedRealtime()
        // The hero's switch is the one thing on screen: this pass is housekeeping
        // and stands aside for it, and for a metered walk (F2).
        val heroWaited = coroutineScope {
            val began = SystemClock.elapsedRealtime()
            com.kennyb1201.kbstream.ui.home.HeroLane.awaitIdleFor("reconcile")
            SystemClock.elapsedRealtime() - began
        }
        val walkWaited = yieldToWalk()
        stoodAsideMs.addAndGet(heroWaited + walkWaited)
        val answer = read()
        val took = SystemClock.elapsedRealtime() - started
        targets.forEach { name ->
            val rows = answer?.get(name)
            if (rows != null) {
                live[name] = rows
                RailReconcileCache.put(name, rows, System.currentTimeMillis())
            }
            RailReconcileTrace.recordSource(name, took, if (rows == null) "skip" else "net")
        }
    }

    /** The Trakt leg: own and liked read together, both required to answer. */
    private suspend fun readTraktLive(
        traktRepository: TraktRepository
    ): Map<String, List<LibraryHomeRailLiveList>>? {
        val trakt = traktRepository
        if (!trakt.isConfigured() || !trakt.hasToken()) return null
        return coroutineScope {
            val ownDeferred = async {
                runCatchingCancellable { trakt.userLists() }.getOrNull()
            }
            val likedDeferred = async {
                runCatchingCancellable { trakt.likedPublicLists() }.getOrNull()
                    ?.let { answer -> (answer as? PublicListsAnswer.Loaded)?.value }
            }
            val own = ownDeferred.await()
            val liked = likedDeferred.await()
            if (own == null || liked == null) return@coroutineScope null
            val ownRows = own.mapNotNull { list ->
                val traktId = list.ids?.trakt ?: 0
                val remoteId = list.ids?.slug
                    ?: traktId.takeIf { it > 0 }?.toString()
                    ?: return@mapNotNull null
                LibraryList(
                    id = traktListShelfId(traktId),
                    name = list.name.orEmpty(),
                    itemCount = list.itemCount ?: 0,
                    source = LibrarySource.TRAKT_LIST,
                    remoteId = remoteId
                )
            }
            // A saved community list is a row on the same rail, so its pin has
            // to be counted as live or every launch would prune it. The row
            // comes from the Library's own builder, which is what makes its
            // `id:<band>` spelling the one the rail and the pin both use -
            // deriving that id here a second way is how a live pin was read as
            // a gone list before.
            val likedRows = liked.map { card ->
                likedListRow(LibrarySource.TRAKT_LIST, card)
            }
            mapOf(
                LibrarySource.TRAKT_LIST.name to
                    (ownRows + likedRows).map { libraryHomeRailLiveList(it) }
            )
        }
    }

    /** One Trakt system shelf's live row, only when its read answered. */
    private suspend fun readTraktShelfLive(
        traktRepository: TraktRepository,
        source: LibrarySource
    ): Map<String, List<LibraryHomeRailLiveList>>? {
        val trakt = traktRepository
        if (!trakt.isConfigured() || !trakt.hasToken()) return null
        val result = runCatchingCancellable {
            if (source == LibrarySource.TRAKT_COLLECTION) {
                trakt.collection()
            } else {
                trakt.favorites()
            }
        }.getOrNull()
        if (result == null || !result.answered) return null
        val row = traktShelfLibraryList(source, result.entries.size)
        return mapOf(source.name to listOf(libraryHomeRailLiveList(row)))
    }

    /**
     * Simkl's hold/dropped shelves and PRO/VIP custom lists (spec 2026-12-16).
     * Only answered reads contribute; a failed/offline read leaves pins alone.
     */
    private suspend fun readSimklLive(
        context: Context,
        wanted: List<String>
    ): Map<String, List<LibraryHomeRailLiveList>>? {
        val repo = com.kennyb1201.kbstream.data.simkl.SimklRepository.getInstance(context)
        if (!repo.isConfigured() || !repo.hasToken()) return null
        val out = mutableMapOf<String, List<LibraryHomeRailLiveList>>()
        if (wanted.contains(LibrarySource.SIMKL_ON_HOLD.name)) {
            val read = runCatchingCancellable {
                repo.getSimklStatusShelf(com.kennyb1201.kbstream.data.simkl.SimklStatusRules.HOLD)
            }.getOrNull()
            if (read?.answered == true) {
                val row = simklShelfLibraryList(LibrarySource.SIMKL_ON_HOLD, read.items.size)
                out[LibrarySource.SIMKL_ON_HOLD.name] = listOf(libraryHomeRailLiveList(row))
            }
        }
        if (wanted.contains(LibrarySource.SIMKL_DROPPED.name)) {
            val read = runCatchingCancellable {
                repo.getSimklStatusShelf(com.kennyb1201.kbstream.data.simkl.SimklStatusRules.DROPPED)
            }.getOrNull()
            if (read?.answered == true) {
                val row = simklShelfLibraryList(LibrarySource.SIMKL_DROPPED, read.items.size)
                out[LibrarySource.SIMKL_DROPPED.name] = listOf(libraryHomeRailLiveList(row))
            }
        }
        if (wanted.contains(LibrarySource.SIMKL_LIST.name)) {
            val userId = runCatchingCancellable {
                repo.customListsUserId()
            }.getOrNull()
            if (!userId.isNullOrBlank()) {
                val read = runCatchingCancellable {
                    repo.getSimklCustomLists(userId)
                }.getOrNull()
                if (read?.answered == true) {
                    val rows = if (read.premiumOnly) {
                        listOf(
                            LibraryList(
                                id = simklListShelfId(
                                    com.kennyb1201.kbstream.data.simkl.SimklShelfReadRules.PREMIUM_REMOTE_ID
                                ),
                                name = com.kennyb1201.kbstream.data.simkl.SimklShelfReadRules.PREMIUM_ROW_TITLE,
                                itemCount = 0,
                                source = LibrarySource.SIMKL_LIST,
                                remoteId = com.kennyb1201.kbstream.data.simkl.SimklShelfReadRules.PREMIUM_REMOTE_ID
                            )
                        )
                    } else {
                        read.lists.map { list ->
                            LibraryList(
                                id = simklListShelfId(list.id),
                                name = list.name,
                                itemCount = list.itemCount,
                                source = LibrarySource.SIMKL_LIST,
                                remoteId = list.id
                            )
                        }
                    }
                    out[LibrarySource.SIMKL_LIST.name] = rows.map { libraryHomeRailLiveList(it) }
                }
            }
        }
        return out.ifEmpty { null }
    }

    /** The MDBList leg: own and liked read together, both required to answer. */
    private suspend fun readMdbListLive(
        context: Context
    ): Map<String, List<LibraryHomeRailLiveList>>? {
        if (!MdbListClient.isConfigured(context)) return null
        return coroutineScope {
            val ownDeferred = async {
                // OrNull: a failed MDBList read answers empty from the plain
                // call, and an empty answer here would be read as "every list is
                // gone".
                runCatchingCancellable { MdbListClient.getUserListsOrNull(context) }.getOrNull()
            }
            val likedDeferred = async {
                // Only a Loaded answer is a statement about which lists exist:
                // NotConnected / Failed / Blocked mean this source did not
                // answer, and the map then leaves its pins alone.
                runCatchingCancellable { MdbListClient.likedPublicLists(context) }.getOrNull()
                    ?.let { answer -> (answer as? PublicListsAnswer.Loaded)?.value }
            }
            val own = ownDeferred.await()
            val liked = likedDeferred.await()
            mdbListLiveListIds(own, liked)?.let { ids ->
                mapOf(LibrarySource.MDBLIST_LIST.name to ids)
            }
        }
    }

    /**
     * The BingeCat leg.
     *
     * The in-process snapshot is reused when its LISTS leg is complete and
     * inside [RAIL_RECONCILE_TTL_MS] (spec 2026-12-11, F5): a launch beside the
     * Library's own refresh used to force a second full snapshot even though
     * the first one had just answered this exact question. A snapshot this pass
     * did not fetch may still prune, because it is still the account's own
     * complete answer - and the collapse guard (F1 of the pinned rails spec),
     * not the freshness of this read, is what stops a bad one from deleting
     * rails.
     */
    private suspend fun readBingeCatLive(
        bingecatRepository: BingeCatRepository
    ): Map<String, List<LibraryHomeRailLiveList>>? {
        val bingecat = bingecatRepository
        if (!bingecat.isReady()) return null
        val readAt = System.currentTimeMillis()
        val cachedSnapshot = runCatchingCancellable { bingecat.cachedSnapshot() }.getOrNull()
        val reusable = cachedSnapshot != null &&
            cachedSnapshot.listsComplete &&
            railSourceMode(cachedSnapshot.refreshedAtMs, readAt) == "hit"
        val snapshot = if (reusable) {
            cachedSnapshot
        } else {
            runCatchingCancellable { bingecat.snapshot() }.getOrNull()
        }
        // Stale-while-revalidate, and it keeps its cache after a FAILED
        // revalidation. And only when the LISTS leg answered: a refresh stamps
        // the snapshot even when half of it failed, and this is the caller that
        // WRITES what it decides - `reconcilePins` persists the pruned set and
        // enqueues it to the account, so one failed lists read here would delete
        // every BingeCat rail on every device.
        if (snapshot == null || !snapshot.listsComplete) return null
        if (!reusable && snapshot.refreshedAtMs < readAt) return null
        val raw = snapshot.lists
        val rows = raw.mapIndexedNotNull { index, list ->
            val name = list.name.takeIf { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            libraryHomeRailLiveList(
                LibraryList(
                    id = bingecatShelfId(index),
                    name = name,
                    itemCount = list.itemCount,
                    source = LibrarySource.BINGECAT_LIST,
                    remoteId = list.ref
                )
            )
        }
            // A pin is addressed by its ref (spec F2), so a list the service
            // answered without one cannot name a healthy pin.
            .filter { row -> row.spellings.isNotEmpty() }
        // Filtering must not manufacture an empty account (spec F1 of the
        // pinned rails spec): an answer whose every list was dropped is
        // unanswered, and unanswered prunes nothing. A real empty answer still
        // contributes, so the guard can hold it once and prune it on a
        // confirmed second read.
        if (rows.isEmpty() && raw.isNotEmpty()) return null
        return mapOf(LibrarySource.BINGECAT_LIST.name to rows)
    }

    /** The anime leg: one read answers every anime source this profile pinned. */
    private suspend fun readAnimeLive(
        context: Context,
        animeWanted: List<LibrarySource>
    ): Map<String, List<LibraryHomeRailLiveList>>? {
        // Every anime source reads together, once: one object owns the three
        // services' reads (AniList/Kitsu by username, MAL by connection), and a
        // source that did not answer is ABSENT from `answered` - so its pins are
        // left alone rather than pruned. Only a real answer contributes, exactly
        // as the Library's own refresh builds this map.
        val own = runCatchingCancellable { AnimeLists.own(context) }.getOrNull()
            ?: return null
        val out = mutableMapOf<String, List<LibraryHomeRailLiveList>>()
        own.answered.forEach { source ->
            if (source in animeWanted) {
                out[source.name] = own.lists
                    .filter { it.source == source }
                    .map { row ->
                        libraryHomeRailLiveList(
                            LibraryList(
                                id = animeListShelfId(row.source, row.ref),
                                name = row.name,
                                itemCount = row.itemCount,
                                source = row.source,
                                remoteId = row.ref
                            )
                        )
                    }
            }
        }
        return out
    }


    /**
     * What one pass read, and how long it stood aside to read it.
     *
     * The wait travels back with the answer rather than being timed by the
     * caller, because only this function knows which of its yields actually
     * waited: a source that answered outside a walk contributes nothing, and a
     * caller-side stopwatch around a whole source would count the reads too.
     */
    private data class LiveLists(
        val bySource: Map<String, List<LibraryHomeRailLiveList>>,
        val stoodAsideMs: Long
    )

    /**
     * The MDBList source's live lists, or null when that source did not answer.
     *
     * Both reads behind the source must have answered before either
     * contributes: an own-lists answer with the liked read failed would
     * otherwise read every pinned saved list as gone (same rule as the Library
     * refresh's live-set build). A successful read with a genuinely empty set
     * is a real answer, so it still publishes.
     *
     * Own lists are rows whose `remoteId` is absent, so the identity this build
     * writes is `"id:<n>"` and an older pin carrying the bare `"<n>"` is the
     * same list (see [libraryHomeRailLiveSpellings]). A LIKED (saved public)
     * list is a row built by [likedListRow] - the Library's own builder - whose
     * `remoteId` is the card's ref, so the pin's current spelling is that bare
     * ref and its `id:<band>` form is the other one. Contributing only the bare
     * ref is what pruned every pin written under the band at launch.
     */
    internal fun mdbListLiveListIds(
        own: List<MdbListUserList>?,
        liked: List<PublicListCard>?
    ): List<LibraryHomeRailLiveList>? {
        if (own == null || liked == null) return null
        val rows = own.map { list ->
            LibraryList(
                id = list.id,
                name = list.name,
                itemCount = list.itemCount,
                source = LibrarySource.MDBLIST_LIST
            )
        } + liked.map { card ->
            likedListRow(LibrarySource.MDBLIST_LIST, card)
        }
        return rows.map { libraryHomeRailLiveList(it) }
    }
}
