package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.history.TitleProfileOwnership
import com.kennyb1201.kbstream.data.history.titleIdentityName
import com.kennyb1201.kbstream.data.history.titleOwnedByAnotherProfile
import com.kennyb1201.kbstream.data.history.titleProfileKey
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibraryMirror
import com.kennyb1201.kbstream.data.library.LibraryOrigin
import com.kennyb1201.kbstream.data.library.LibraryTombstones
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileSession
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchTitleResult
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Mirrors the viewer's TorBox cloud into their KBStream Library.
 *
 * With a TorBox API key entered and the "Add TorBox Cloud to Library" toggle
 * on, every torrent in the account's TorBox library is resolved against TMDB
 * and added to My List — the same place "Add to Library" from any other screen
 * puts a title, so it also mirrors to any connected tracker. Off (the default)
 * and without a key this does nothing at all.
 *
 * It is best-effort by design. A release name is not metadata, so a torrent
 * whose name cannot be parsed, or that names no title TMDB matches confidently,
 * is skipped rather than guessed; [TorBoxCloudStore] records it so the next
 * round does not look it up again. A title already in My List is a no-op (the
 * store's own de-dupe), so re-running is safe.
 *
 * Nothing here is silent any more. Every exit — including the gates — files a
 * [Report] with the store and writes one log line naming the outcome, what the
 * round saw and how much of it was already handled, because "nothing appeared in
 * the Library" used to be the same absence whether the round was off, keyless,
 * empty, all-handled, or simply not matching anything.
 */
internal object TorBoxLibrarySync {

    private const val TAG = "TORBOX_LIBRARY"
    // C1/C3: above the ~7,477-item field scale, so one round catches up a
    // normal account; larger accounts continue through the capped next round.
    private const val MAX_ROUND_ITEMS = 10_000
    private const val SYNC_SEARCH_CONCURRENCY = 4

    private data class SearchGroup(
        val key: String,
        val name: String,
        val parsed: TorBoxCloudRules.ParsedName
    )

    private data class SearchOutcome(val candidates: List<TorBoxCloudRules.Candidate>?)

    /**
     * How a round ended.
     *
     * The gates are outcomes too: a device with the switch off and a device with
     * no key both ran a round that could not do anything, and that is the fact
     * the Settings line has to be able to state instead of showing the previous
     * round's counts as if they were current.
     */
    enum class Outcome {
        DISABLED,
        NO_KEY,

        /**
         * The round ran with no profile LIVE in a session (see
         * [ProfileSession]): it may scan and report, but it writes nothing to
         * anyone's Library and marks nothing.
         */
        DEFERRED,
        CLOUD_EMPTY,
        COMPLETED,

        /** The cloud read failed or was truncated; never reported as empty. */
        FAILED,

        /** The profile or key changed mid-round; the round stopped cleanly. */
        ABORTED
    }

    /**
     * What one round did: how many torrents were seen, how many were added, how
     * many were skipped because an earlier round had already handled them, how
     * many leftover rows the one-time cleanup took out of this profile's list,
     * and how it ended.
     *
     * [removed] is carried because it was the half of a round nobody could see:
     * "the cleanup ran" and "the cleanup removed nothing" were the same two
     * numbers on the Settings line, which is how a cleanup that attributed
     * nothing looked like one that had nothing to do.
     */
    data class Report(
        val scanned: Int,
        val added: Int,
        val handledSkips: Int = 0,
        /**
         * Titles this round would have added but for a My List removal record —
         * a title removed on purpose here or on another device. Counted so the
         * round's own log says why a cloud full of torrents added nothing.
         */
        val tombstoneSkips: Int = 0,
        val removed: Int = 0,
        /**
         * Rows left in this profile's list that no rule could attribute (see
         * [torboxUnattributableRows]), filed as the review queue. Only a
         * completed round fills it: the gates file a report too, and a gate
         * must not read as "the queue is empty".
         */
        val candidates: Int = 0,
        /** Whether ANY sibling profile on this device had a My List row. */
        val siblingEvidence: Boolean = false,
        /** Titles skipped by the active profile's kids ceiling. */
        val ceilingSkips: Int = 0,
        /** Torrents actually searched this round (duplicates counted once). */
        val searched: Int = 0,
        /** Items left for the next continuation round. */
        val remaining: Int = 0,
        /** True when one leg failed or a page cap truncated the answer. */
        val partial: Boolean = false,
        /** Named failed leg/reason, when partial or failed. */
        val failure: String? = null,
        val outcome: Outcome = Outcome.COMPLETED
    )

    /**
     * One sync round. Returns the report it filed — the gate exits included, and
     * without any network work when the toggle is off or no key is set, which is
     * the common case.
     */
    suspend fun sync(
        context: Context,
        workerIdentity: TorBoxWriteIdentity? = null
    ): Report {
        if (!AppPreferences.getTorboxLibrarySync(context)) {
            return file(TorBoxCloudStore(context), Report(0, 0, outcome = Outcome.DISABLED))
        }
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) {
            return file(TorBoxCloudStore(context), Report(0, 0, outcome = Outcome.NO_KEY))
        }

        // Batch A2: pin the profile and key at start. A worker carries the
        // identity in its input; an in-process round captures the live session.
        val identity = workerIdentity ?: run {
            val live = ProfileSession.liveProfileId(context)
            if (live == null) {
                Log.i(
                    TAG,
                    "TorBox library sync deferred: no profile is live in a session; " +
                        "nothing written, nothing marked"
                )
                return file(TorBoxCloudStore(context), Report(0, 0, outcome = Outcome.DEFERRED))
            }
            TorBoxWriteIdentity(live, torboxKeyFingerprint(apiKey))
        }
        val liveProfileId = identity.profileId
        val store = TorBoxCloudStore(context, liveProfileId)
        val keyFingerprint = torboxKeyFingerprint(apiKey)
        fun identityStillValid(): Boolean {
            if (identity.keyFingerprint != keyFingerprint) return false
            if (TorBoxWriteIdentity.currentKeyFingerprint(context) != keyFingerprint) return false
            if (workerIdentity == null && ProfileSession.liveProfileId(context) != liveProfileId) return false
            return liveProfileId == null || ProfileManager.profileFor(context, liveProfileId) != null
        }
        if (liveProfileId == null || !identityStillValid()) {
            return file(store, Report(0, 0, outcome = Outcome.ABORTED))
        }

        // Marks written before the count fix are indistinguishable from good
        // ones, and one bad pre-fix round could have marked a whole cloud as
        // handled with nothing in the app able to revisit it. Cleared once per
        // profile per device, before anything is read, so nothing has to be
        // found by hand to recover from a bug that is already fixed.
        if (store.forgetPreCountingFixMarksOnce()) {
            Log.i(TAG, "one-time mark reset for this build: every cloud torrent is re-checked once")
        }

        // Batch B6: a failed read seeds nothing and never files CLOUD_EMPTY.
        val torrentPage = TorBoxClient.cloudTorrentsPage(context)
        if (torrentPage == null) {
            Log.w(TAG, "TorBox library sync failed: torrent list unavailable")
            return file(
                store,
                Report(
                    scanned = 0,
                    added = 0,
                    partial = true,
                    failure = "torrent-list",
                    outcome = Outcome.FAILED
                )
            )
        }
        val torrents = torrentPage.items
        // The picker's cloud-file cache is fed from this read (spec F1d): the
        // round has just paid for the same `mylist`, so the next picker does not
        // ask again. Seeded even on an EMPTY cloud - "nothing here" is an answer
        // worth holding for the TTL, unlike a failed request.
        TorBoxCloudCache.seed(torrents, apiKey, truncated = torrentPage.truncated)
        // Web downloads sync under the same toggle and ownership rules (spec F2).
        // Negative ids keep them distinct from torrent ids in the processed-mark set.
        val webPage = TorBoxClient.cloudWebDownloadsPage(context)
        val webFailed = webPage == null
        val webDownloads = webPage?.items.orEmpty()
        if (webPage != null) {
            TorBoxCloudCache.seedWebDownloads(webDownloads, apiKey, truncated = webPage.truncated)
        }
        val partial = torrentPage.truncated || webPage?.truncated == true || webFailed
        val failure = when {
            webFailed -> "webdl-list"
            torrentPage.truncated && webPage?.truncated == true -> "both-pages-cap"
            torrentPage.truncated -> "torrent-pages-cap"
            webPage?.truncated == true -> "webdl-pages-cap"
            else -> null
        }
        val syncTorrents = torrents + webDownloads.map {
            TorBoxClient.CloudTorrent(
                id = -it.id,
                name = it.name,
                complete = it.complete,
                progress = it.progress,
                files = it.files,
                size = it.size,
                state = it.state,
                createdAtMs = it.createdAtMs
            )
        }
        if (syncTorrents.isEmpty()) {
            val outcome = if (partial) Outcome.FAILED else Outcome.CLOUD_EMPTY
            return file(
                store,
                Report(
                    scanned = 0,
                    added = 0,
                    partial = partial,
                    failure = failure,
                    outcome = outcome
                )
            )
        }

        // The shared cloud's title set and the siblings' lists: arm B's evidence,
        // and the review queue's other input. Read once for the whole round and
        // passed down, so the cleanup and the queue cannot disagree about what
        // the cloud holds or what a sibling lists.
        val cloudTitles = syncTorrents
            .mapNotNull { TorBoxCloudRules.parseName(it.name)?.title }
            .mapNotNull { titleIdentityName(it) }
            .toSet()
        val siblingTitles = siblingLibraryTitles(context, liveProfileId)

        // The one-time cleanup of an older build's cross-profile adds, before
        // this round adds anything of its own. Its removals are part of the
        // round's report, so the Settings line can say they happened.
        val removed = remediateOwnership(
            context = context,
            store = store,
            liveProfileId = liveProfileId,
            cloudTitles = cloudTitles,
            siblingTitles = siblingTitles,
            completeList = !partial
        )

        // Read AFTER the cleanup, on purpose: the rows it just removed are
        // tombstoned as it removes them, and this round's add pass must not put
        // them straight back. That is the field's "removed 81, offered 81
        // again", and it is also how a Resync (which resets every processed
        // mark) can re-walk the whole cloud without re-imposing what another
        // device decided to remove.
        val tombstones = LocalLibraryStore.tombstones(context)

        val handled = store.processed()
        // One snapshot for the whole round: the ownership map only grows when
        // this device watches something, and a round is a second of work.
        val owners = TitleProfileOwnership.snapshot(context)
        val repository = TmdbRepository.getInstance(context)
        var added = 0
        var skips = 0
        var tombstoneSkips = 0
        var ceilingSkips = 0
        var searched = 0
        var aborted = false
        val pendingMarks = mutableListOf<Long>()

        // C1/C3/C4: already-handled items cost nothing, and an incomplete,
        // failed or expired item is never searched or added as a Library title.
        // It stays unmarked so a later completed item can still sync.
        val unhandled = syncTorrents.filter {
            it.id !in handled && torboxLibraryItemReady(it.complete, it.state)
        }
        val notReady = syncTorrents.count {
            it.id !in handled && !torboxLibraryItemReady(it.complete, it.state)
        }
        skips += syncTorrents.size - unhandled.size - notReady
        val roundItems = unhandled.take(MAX_ROUND_ITEMS)
        val remainingBeforeTimeout = unhandled.size - roundItems.size
        val parsedByTorrent = HashMap<Long, TorBoxCloudRules.ParsedName?>()
        roundItems.forEach { parsedByTorrent[it.id] = TorBoxCloudRules.parseName(it.name) }
        // Parse failures are deterministic and marked on sight (existing rule).
        roundItems.filter { parsedByTorrent[it.id] == null }.forEach { pendingMarks += it.id }

        // C3: dedupe identical titles and run bounded-concurrency searches.
        val groups = LinkedHashMap<String, SearchGroup>()
        roundItems.forEach { torrent ->
            val parsed = parsedByTorrent[torrent.id] ?: return@forEach
            val key = "${TorBoxCloudRules.normalizedTitle(parsed.title)}|${parsed.year ?: "-"}" +
                "|${TorBoxCloudRules.looksLikeSeries(torrent.name)}"
            groups.putIfAbsent(key, SearchGroup(key, torrent.name, parsed))
        }
        val searchResults = ConcurrentHashMap<String, SearchOutcome>()
        val searchStartedAt = System.currentTimeMillis()
        try {
            // C3: deduped searches are bounded and cancellable before the add loop.
            coroutineScope {
                val permits = Semaphore(SYNC_SEARCH_CONCURRENCY)
                groups.values.map { group ->
                    async(Dispatchers.IO) {
                        permits.withPermit {
                            val result = searchCandidates(repository, group.name, group.parsed)
                            searchResults[group.key] = SearchOutcome(result)
                        }
                    }
                }.awaitAll()
            }
            searched = groups.size
            Log.i(
                TAG,
                "TorBox sync search wave: ${groups.size} unique titles from " +
                    "${roundItems.size} items in ${System.currentTimeMillis() - searchStartedAt} ms"
            )

            for (torrent in roundItems) {
                if (!identityStillValid()) {
                    aborted = true
                    break
                }
                // Already dealt with in an earlier round: skip before spending a
                // TMDB search on it (handled list was read before the cap).
                if (torrent.id in handled) {
                    skips++
                    continue
                }

                val parsed = parsedByTorrent[torrent.id]
                if (parsed == null) {
                    // Marked on SIGHT, not after retries, and deliberately: the
                    // input is immutable and the parser deterministic, so the next
                    // round would decide exactly the same thing. Its revisit path is
                    // the Settings "Resync TorBox cloud" row, which is what makes
                    // this asymmetry a choice - if the parser ever learns a shape it
                    // refused here, a Resync looks at the name again.
                    if (torrent.id !in pendingMarks) pendingMarks += torrent.id
                    continue
                }

                val lookupKey = "${TorBoxCloudRules.normalizedTitle(parsed.title)}|" +
                    "${parsed.year ?: "-"}|${TorBoxCloudRules.looksLikeSeries(torrent.name)}"
                val candidates = searchResults[lookupKey]?.candidates
                if (candidates == null) {
                    // A FAILED search, not an empty one. Leave the item
                    // unprocessed so a later round retries it.
                    Log.w(TAG, "TMDB search failed; leaving this item for the next round")
                    continue
                }
                if (candidates.isEmpty()) {
                    // A genuine no-match, retried for the existing budget.
                    val attempts = store.noteEmptySearch(torrent.id)
                    if (!TorBoxCloudRules.retriesEmptySearch(attempts)) {
                        Log.i(TAG, "giving up on a title after $attempts empty searches")
                        pendingMarks += torrent.id
                    }
                    continue
                }
                // The name resolves, so any earlier empty-search streak is over.
                store.clearEmptySearch(torrent.id)

                val match = TorBoxCloudRules.bestMatch(parsed, candidates)
                if (match == null) {
                    val attempts = store.noteNoMatch(torrent.id)
                    if (!TorBoxCloudRules.retriesNoMatch(attempts)) {
                        Log.i(TAG, "giving up on a title after $attempts rounds with no confident match")
                        pendingMarks += torrent.id
                    }
                    continue
                }
                // It matched a real title, so every retry streak is over.
                store.clearNoMatch(torrent.id)

                // The one shared household account holds every profile's titles,
                // and this round may only write the ones that are this profile's.
                if (titleOwnedByAnotherProfile(owners, match.mediaType, match.title, liveProfileId)) {
                    Log.i(TAG, "not adding a title owned by another profile")
                    pendingMarks += torrent.id
                    continue
                }

                // Batch A3: kids ceiling applies to shared-account adds too.
                val kidsMaxAge = liveProfileId?.let {
                    ProfileManager.profileFor(context, it)?.kidsMaxAge
                }
                if (kidsMaxAge != null) {
                    val cert = runCatchingCancellable {
                        repository.usCertification(match.tmdbId, match.mediaType)
                    }.getOrNull()
                    if (!KidsMode.allowed(kidsMaxAge, cert)) {
                        ceilingSkips++
                        pendingMarks += torrent.id
                        Log.i(TAG, "not adding a title above the active kids ceiling")
                        continue
                    }
                }

                val imdbId = runCatchingCancellable {
                    repository.resolveImdbId(match.tmdbId, match.mediaType)
                }.getOrNull()

                // Removed on purpose, here or on another device: a sync round never
                // puts it back, whatever the processed marks say.
                if (LibraryTombstones.isRemoved(tombstones, match.mediaType, imdbId, match.tmdbId)) {
                    tombstoneSkips++
                    Log.i(TAG, "not adding a title removed from My List on purpose")
                    continue
                }

                if (!identityStillValid()) {
                    aborted = true
                    break
                }
                val wasAdded = runCatchingCancellable {
                    LibraryMirror.addToLibrary(
                        context = context,
                        mediaType = match.mediaType,
                        imdbId = imdbId,
                        tmdbId = match.tmdbId,
                        title = match.title,
                        year = match.year,
                        posterUrl = match.posterPath?.let { TmdbRepository.POSTER_BASE + it },
                        // The marker that lets the untoggle question count this row
                        // and the cleanup below name it (see LibraryOrigin).
                        origin = LibraryOrigin.TORBOX_SYNC,
                        profileId = liveProfileId
                    )
                }.onFailure { Log.w(TAG, "add failed: ${it.javaClass.simpleName}") }
                    .getOrDefault(false)

                // Batch C4: mark only when the add actually landed. A failed add
                // stays unprocessed and retries next round without a Resync.
                if (wasAdded) {
                    added++
                    pendingMarks += torrent.id
                }
            }
        } catch (cancelled: CancellationException) {
            // C3: a WorkManager timeout files a partial report and keeps the
            // marks already earned so the next round resumes instead of restarting.
            withContext(NonCancellable) {
                if (pendingMarks.isNotEmpty()) store.markProcessed(pendingMarks)
                // Processed marks include parse failures and every terminal skip;
                // tombstoned items were skipped but deliberately not marked.
                val done = (pendingMarks.size + tombstoneSkips)
                    .coerceAtMost(roundItems.size)
                val partialReport = Report(
                    scanned = syncTorrents.size,
                    added = added,
                    handledSkips = skips,
                    tombstoneSkips = tombstoneSkips,
                    removed = removed,
                    ceilingSkips = ceilingSkips,
                    searched = maxOf(searched, searchResults.size),
                    remaining = remainingBeforeTimeout + (roundItems.size - done),
                    partial = true,
                    failure = "timeout",
                    outcome = Outcome.ABORTED
                )
                store.recordRound(partialReport)
                Log.i(
                    TAG,
                    "TorBox library sync interrupted: outcome=ABORTED, " +
                        "${pendingMarks.size} marked before stop, " +
                        "${partialReport.remaining} remaining"
                )
            }
            throw cancelled
        }
        if (pendingMarks.isNotEmpty()) store.markProcessed(pendingMarks)
        if (aborted) {
            return file(
                store,
                Report(
                    scanned = syncTorrents.size,
                    added = added,
                    handledSkips = skips,
                    tombstoneSkips = tombstoneSkips,
                    removed = removed,
                    ceilingSkips = ceilingSkips,
                    searched = searched,
                    remaining = syncTorrents.size - added - skips,
                    partial = true,
                    failure = "identity-changed",
                    outcome = Outcome.ABORTED
                )
            )
        }

        // The rows the two arms could not decide, filed for the viewer's eye.
        // Read AFTER the adds on purpose: this round's own writes (the add-time
        // filter admits titles no profile owns) are exactly the rows that will
        // never have an owner, so a round that produced them has to queue them
        // in the same breath instead of leaving them to a second press.
        val candidates = torboxUnattributableRows(
            ownerByTitleKey = owners,
            entries = liveProfileId?.let { LocalLibraryStore.myListForProfile(context, it) }
                ?: LocalLibraryStore.myList(context),
            cloudTitles = cloudTitles,
            siblingTitles = siblingTitles,
            liveProfileId = liveProfileId
        )
        store.recordReviewCandidates(candidates.map { LocalLibraryStore.dedupeKey(it) }.toSet())

        val remaining = remainingBeforeTimeout
        return file(
            store,
            Report(
                scanned = syncTorrents.size,
                added = added,
                handledSkips = skips,
                tombstoneSkips = tombstoneSkips,
                removed = removed,
                candidates = candidates.size,
                siblingEvidence = siblingTitles.isNotEmpty(),
                ceilingSkips = ceilingSkips,
                searched = searched,
                remaining = remaining,
                partial = partial || remaining > 0,
                failure = failure ?: if (remaining > 0) "round-cap" else null,
                outcome = Outcome.COMPLETED
            )
        )
    }

    /**
     * Drops library-sync rows for a TorBox item that was just deleted (spec F1),
     * unless another remaining account item names the same title. Only rows the
     * sync itself stamped are removed; a manual add stays. Tombstoning happens
     * through [LocalLibraryStore.removeMyListEntries], so a later pull cannot
     * put the title back.
     */
    fun forgetDeleted(
        context: Context,
        removedName: String,
        remainingNames: List<String>?,
        removedKind: String? = null,
        removedYear: Int? = null
    ): Int {
        // D4: an unknown remaining list never means "nothing remains"; skip
        // cleanup so a same-title sibling is never removed on a guess.
        if (remainingNames == null) return 0
        val parsed = TorBoxCloudRules.parseName(removedName) ?: return 0
        val identity = titleIdentityName(parsed.title) ?: return 0
        val year = removedYear ?: parsed.year
        val mediaType = if (TorBoxCloudRules.looksLikeSeries(removedName)) "series" else "movie"
        // A remaining item only protects the same year + media type: Dune 2021
        // never keeps Dune 1984 (or a series of the same name) alive.
        val stillInCloud = remainingNames.any { other ->
            val otherParsed = TorBoxCloudRules.parseName(other) ?: return@any false
            val otherType = if (TorBoxCloudRules.looksLikeSeries(other)) "series" else "movie"
            if (otherType != mediaType) return@any false
            if (year != null && otherParsed.year != null && year != otherParsed.year) {
                return@any false
            }
            titleIdentityName(otherParsed.title) == identity
        }
        if (stillInCloud) return 0
        // Batch D4: remove matching sync rows from EVERY profile, not only the
        // ambient one. Missing/absent snapshot never means "nothing remains":
        // the account delete already supplies an authoritative remaining list.
        val profiles = ProfileManager.profileIds(context).distinct()
        var removed = 0
        profiles.forEach { profileId ->
            val entries = LocalLibraryStore.myListForProfile(context, profileId).filter { entry ->
                entry.origin == LibraryOrigin.TORBOX_SYNC &&
                    LocalLibraryStore.normalizedType(entry.mediaType) == mediaType &&
                    (year == null || entry.year == null || entry.year == year) &&
                    titleIdentityName(entry.title) == identity
            }
            if (entries.isNotEmpty()) {
                removed += LocalLibraryStore.removeMyListEntriesForProfile(
                    context,
                    profileId,
                    entries
                )
            }
        }
        return removed
    }

    /**
     * The one-time cleanup of the contamination this sync caused before it
     * stepped outside the account it was reading.
     *
     * Runs on the first round that has a live profile, once per profile per
     * device (its own version flag in [TorBoxCloudStore]), and only ever removes
     * rows from THE CURRENT PROFILE's list. [torboxRowLeakedFromAnotherProfile]
     * is the rule; this method only assembles its evidence and does the one
     * write.
     *
     * Everything the rule does not name is untouched, whatever it is: manual
     * rows for titles the cloud does not hold, this profile's own cloud titles,
     * titles no profile owns and no sibling lists, and any title this profile has
     * watched stay exactly where they are.
     *
     * Returns how many rows it removed, for the round's report.
     */
    private fun remediateOwnership(
        context: Context,
        store: TorBoxCloudStore,
        liveProfileId: String,
        cloudTitles: Set<String>,
        siblingTitles: Set<String>,
        completeList: Boolean
    ): Int {
        if (!store.ownershipRemediationPending()) return 0

        val owners = TitleProfileOwnership.snapshot(context)

        val doomed = LocalLibraryStore.myListForProfile(context, liveProfileId).filter { entry ->
            torboxRowLeakedFromAnotherProfile(
                ownerByTitleKey = owners,
                entry = entry,
                cloudTitles = cloudTitles,
                siblingTitles = siblingTitles,
                liveProfileId = liveProfileId
            )
        }

        val removed = runCatching {
            LocalLibraryStore.removeMyListEntriesForProfile(
                context,
                liveProfileId,
                doomed
            )
        }.onFailure {
            Log.w(TAG, "ownership cleanup removal failed: ${it.javaClass.simpleName}")
        }.getOrDefault(0)
        // C5: spend the one-time flag only against a COMPLETE list and only
        // when every planned removal actually landed; otherwise the next round
        // retries instead of claiming success.
        val remediated = completeList && removed == doomed.size
        if (remediated) store.markOwnershipRemediated()
        Log.i(
            TAG,
            "one-time ownership cleanup: removed $removed of ${doomed.size} " +
                "title(s); remediation " + if (remediated) "complete" else "retryable"
        )
        return removed
    }

    /**
     * Every title identity in some OTHER profile's My List on this device.
     *
     * The evidence arm B needs, and the reason the cleanup can attribute a row
     * no profile has ever WATCHED: the pre-fix sync wrote the shared cloud into
     * every profile it ran under, so a leaked title has a copy in the sibling's
     * list, while a title only this profile ever listed has none. Read by title
     * identity, not by id, because the copied row's ids are whatever that
     * profile's TMDB search produced.
     */
    private fun siblingLibraryTitles(context: Context, liveProfileId: String): Set<String> =
        ProfileManager.profileIds(context)
            .asSequence()
            .filter { it.isNotBlank() && it != liveProfileId }
            .flatMap { sibling ->
                LocalLibraryStore.myListForProfile(context, sibling)
                    .asSequence()
                    .mapNotNull { titleIdentityName(it.title) }
            }
            .toSet()

    /**
     * Files [report] as this device's last round and writes the line the field
     * can read back. The single exit of every path in [sync], so no outcome can
     * be reported to the caller and lost on the way to the store.
     */
    private fun file(store: TorBoxCloudStore, report: Report): Report {
        store.recordRound(report)
        Log.i(
            TAG,
            "TorBox library sync: outcome=${report.outcome}, ${report.scanned} seen, " +
                "${report.added} added, ${report.handledSkips} already handled, " +
                "${report.ceilingSkips} skipped by ceiling, ${report.searched} searched, " +
                "${report.remaining} remaining, ${report.tombstoneSkips} removed on purpose elsewhere, " +
                "${report.removed} removed as another profile's, " +
                "${report.candidates} awaiting review" +
                (if (report.failure != null) " failure=${report.failure}" else "") +
                (if (report.siblingEvidence) "" else " (no sibling list on this device)")
        )
        return report
    }

    /**
     * TMDB search results for [parsed], mapped into [TorBoxCloudRules.Candidate],
     * or NULL when a search could not be made at all.
     *
     * The null is the whole point: "nothing matched" may be given up on, "the
     * request failed" may not. It used to be inferred from a call-site
     * `runCatching` around the repository's list-shaped search methods - which
     * was structurally unable to deliver it, because those collapse every
     * failure into `emptyList()` and never throw, so a TMDB outage still spent
     * the give-up budget and permanently marked the torrent handled (sweep 7
     * M2). The distinction now comes from the seam: [TmdbRepository.searchTvOrNull]
     * and [TmdbRepository.searchMoviesOrNull] answer null for a failed request
     * and an ordinary list (possibly empty) for an answered one.
     *
     * A name with a season/episode marker is a series, so only the TV search
     * runs; anything else is searched as both a movie and a show, because a
     * release name alone cannot tell the two apart.
     */
    private suspend fun searchCandidates(
        repository: TmdbRepository,
        rawName: String,
        parsed: TorBoxCloudRules.ParsedName
    ): List<TorBoxCloudRules.Candidate>? {
        val query = parsed.title

        if (TorBoxCloudRules.looksLikeSeries(rawName)) {
            val shows = repository.searchTvOrNull(query) ?: return null
            return shows.map { it.toCandidate("series") }
        }

        val movies = repository.searchMoviesOrNull(query) ?: return null
        val shows = repository.searchTvOrNull(query) ?: return null
        return movies.map { it.toCandidate("movie") } + shows.map { it.toCandidate("series") }
    }

    private fun TmdbSearchTitleResult.toCandidate(mediaType: String): TorBoxCloudRules.Candidate =
        TorBoxCloudRules.Candidate(
            mediaType = mediaType,
            tmdbId = id,
            title = title ?: name ?: "",
            year = (releaseDate ?: firstAirDate)?.substringBefore('-')?.toIntOrNull(),
            posterPath = posterPath,
            voteAverage = voteAverage
        )
}

/**
 * Batch C4: only a finished, non-failed, non-expired cloud item is a Library
 * title. Missing completion state counts as incomplete, matching the cloud
 * picker's rule that silence is never completeness.
 */
internal fun torboxLibraryItemReady(complete: Boolean, state: String): Boolean {
    val word = state.trim().lowercase()
    if (word.contains("fail") || word.contains("error") || word.contains("expir") ||
        word.contains("missing") || word.contains("stall") || word.contains("delet")
    ) {
        return false
    }
    return complete
}

/**
 * Whether one row of the LIVE profile's My List is a leftover of the pre-fix
 * cross-profile sync and may be removed.
 *
 * The cleanup used to ask a watch-shaped question - "is this title owned by
 * another profile?" - of a cloud-shaped leak. [TitleProfileOwnership] learns an
 * owner only when a profile WATCHES a title on this device, and the leaked rows
 * came from a shared TorBox cloud: a kids' title that was downloaded but never
 * played here has no recorded owner, so the filter called it unattributed and
 * kept it. That is most of the field's contamination, and the reason the first
 * cleanup pass removed nothing.
 *
 * Two arms, one veto:
 *
 *  - VETO: the ownership map names THIS profile. Whatever else is true, it is
 *    this profile's, and it stays.
 *  - ARM A (positive attribution, unchanged): owned by another profile AND
 *    (marked [LibraryOrigin.TORBOX_SYNC], or its title is in the shared cloud).
 *  - ARM B (cloud-shaped evidence): title in the shared cloud AND the title
 *    also sits in at least one sibling profile's My List - WHATEVER the mark
 *    says. Sibling presence is the evidence; the mark only ever said which
 *    build wrote the row, and the add-time filter admits titles no profile
 *    owns, so every post-fix round still stamps unowned rows. Gating this arm
 *    on `!marked` therefore left exactly the field's rows - stamped, owned by
 *    nobody, copied into a sibling list by the pre-fix sync - unreachable.
 *
 * The residual ambiguity is real and stated rather than hidden: a title the
 * viewer hand-added here, that ALSO sits in a sibling's list and in the cloud, is
 * indistinguishable from a leak in the stored data. Arm B treats it as leakage;
 * the harm is bounded to a My List row that is re-addable in one tap, and the
 * round now reports its removals by count instead of doing it silently.
 *
 * A row owned by NOBODY, in no sibling list, is kept whatever it is - including
 * this profile's own cloud titles, which is the state the add-time filter leaves
 * every new row in. Those rows are indistinguishable from this profile's own
 * unwatched cloud titles in the stored data, so no rule here touches them; they
 * go to the review queue instead (see [torboxUnattributableRows]), which is the
 * honest place for a question only the viewer can answer.
 */
internal fun torboxRowLeakedFromAnotherProfile(
    ownerByTitleKey: Map<String, Set<String>>,
    entry: LibraryItem,
    cloudTitles: Set<String>,
    siblingTitles: Set<String>,
    liveProfileId: String
): Boolean {
    val identity = titleIdentityName(entry.title) ?: return false
    val owners = titleProfileKey(entry.mediaType, entry.title)?.let { ownerByTitleKey[it] }
        ?.takeIf { it.isNotEmpty() }

    // The veto: this profile's own title, by the one evidence that is positive.
    // Multi-owner: watched by this profile as well, so it is ours too.
    if (owners != null && liveProfileId in owners) return false

    val inCloud = identity in cloudTitles
    val marked = entry.origin == LibraryOrigin.TORBOX_SYNC

    if (owners != null) {
        return marked || inCloud
    }

    // Mark-agnostic on purpose: see the arm B note above. The mark said which
    // build wrote the row, never that the row was this profile's.
    return inCloud && identity in siblingTitles
}

/**
 * The rows of [entries] that NO rule can attribute, i.e. exactly what
 * [torboxRowLeakedFromAnotherProfile] refuses to touch because the stored data
 * does not say whose they are: present in the shared cloud, no recorded owner,
 * and no copy in any sibling profile's list.
 *
 * This is the field case stated plainly. The kids' titles sat in Profile 1's
 * list, stamped by the sync, with the kids' list empty on this device - so arm B
 * had no sibling copy to compare against and arm A had no owner to name. That is
 * not a hole in a rule that can be closed by a better rule: an unowned cloud
 * title with no sibling copy is byte-for-byte the same as one of the viewer's own
 * unwatched cloud titles. It is a question, so it goes to the viewer.
 *
 * Owned titles are excluded whatever the owner: another profile's rows are arm
 * A's business, and this profile's own are the veto's.
 */
internal fun torboxUnattributableRows(
    ownerByTitleKey: Map<String, Set<String>>,
    entries: List<LibraryItem>,
    cloudTitles: Set<String>,
    siblingTitles: Set<String>,
    liveProfileId: String
): List<LibraryItem> = entries.filter { entry ->
    val identity = titleIdentityName(entry.title) ?: return@filter false
    // An EMPTY owner set is the same answer as no entry: nobody here owns it.
    val owners = titleProfileKey(entry.mediaType, entry.title)?.let { ownerByTitleKey[it] }
    if (!owners.isNullOrEmpty()) return@filter false
    identity in cloudTitles && identity !in siblingTitles
}
