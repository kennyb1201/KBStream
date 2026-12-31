package com.kennyb1201.kbstream.data.library

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.kennyb1201.kbstream.data.sync.HiddenTitlesRules
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Thumbs up / thumbs down, one signal per title, per profile.
 *
 * The signal is recorded here and nowhere else: v1 is deliberately LOCAL-ONLY,
 * because neither tracker API this app talks to exposes a rating write
 * (Simkl's service has no rating endpoint, Trakt's has no `sync/ratings` POST,
 * and MDBList is read-only) — so a thumb press never claims a tracker action it
 * did not take - and the same holds for the numeric rating, which is local-only
 * until a submission spec lands (see [submissionValue] for the shape that spec
 * would use). Sync is a separate follow-up as well: the sync payload carries
 * named blobs only, and inventing a carrier for this one is not part of the
 * taste work. What the two surfaces buy today is a real signal the
 * recommendation blend consumes (see [Snapshot]) plus a mark the viewer can see.
 *
 * Identity follows the hidden-titles rule, because it is the same problem: a
 * title arrives as `tmdb:603` from a TMDB rail and as `tt0133093` from an
 * add-on rail, and the bridge between the two needs a network lookup. An entry
 * therefore keeps EVERY spelling the signalling surface knew (see
 * [HiddenTitles.keysFor]) plus a derived name key, and matching asks with every
 * spelling the reading surface knows, falling back to the name (with the year,
 * so "The Office" (US) never answers for "The Office" (UK)). One title, one
 * row: liking a film from a TMDB rail and then finding it in an add-on rail
 * reads back as liked, and never as two signals.
 *
 * Storage is the HiddenTitles shape (a JSON blob under a profile-namespaced
 * SharedPreferences file, a StateFlow plus a version so screens repaint) with
 * the LocalLibraryStore corrupt-blob discipline on top: a blob that will not
 * parse is served from the last copy that did, and every read-modify-write
 * REFUSES to write over it. Without that, one unreadable blob would read as
 * "nothing is rated" and the next thumb press would persist that emptiness.
 */
object TasteSignals {

    /** Thumbs up. */
    const val LIKE = "LIKE"

    /** Thumbs down. */
    const val DISLIKE = "DISLIKE"

    /** Neither: a mid-range numeric rating (4-6), or an entry with no signal. */
    const val NONE = "NONE"

    /** The numeric scale is 1-10, the scale the trackers a submission would write to use. */
    const val RATING_MIN = 1
    const val RATING_MAX = 10

    /**
     * Where a numeric rating stops being neutral and becomes a verdict.
     *
     * Pinned in exactly this one place: a rating of [RATING_LIKE_FLOOR] and above
     * IS a like, a rating of [RATING_DISLIKE_CEIL] and below IS a dislike, and
     * 4-6 is neither - a genuine mid-range rating that is stored, displayed and
     * submitted like any other, but steers nothing.
     */
    const val RATING_LIKE_FLOOR = 7
    const val RATING_DISLIKE_CEIL = 3

    /**
     * [clearAll]'s answer when the stored blob will not parse: NOTHING changed.
     *
     * A real return value rather than throwing, because the manager's only
     * possible reactions are "report what went" and "report the refusal" - and
     * a cleared-everything answer would be indistinguishable from success.
     */
    const val CLEAR_ALL_REFUSED = -1

    private const val TAG = "TASTE_SIGNALS"

    private const val PREFS_BASE = "kbstream_taste_signals"

    /** The blob this build writes. */
    private const val KEY_ENTRIES = "entries_v2"

    /**
     * Removal tombstones, same file as the entries (Batch A1). A clear has no
     * row to carry its timestamp, so without this record a sibling's older
     * rating would be merged straight back in. Mirrors HiddenTitles.KEY_REMOVED.
     */
    private const val KEY_REMOVED = "removed_v1"

    /** The blob the thumbs-only build wrote; read once, then migrated on write. */
    private const val KEY_ENTRIES_V1 = "entries_v1"

    /** Prefix of a derived name key (never matched alone, see [keysFor]). */
    private const val TITLE_KEY_PREFIX = "title::"

    /** Stands in for a year the signalling surface did not know. */
    private const val ANY_YEAR = "*"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * One signalled title.
     *
     * [keys] is every identity spelling (see [keysFor]); [title] and [posterUrl]
     * are carried for diagnostics and for a future manager surface only — v1 has
 * no list UI and no Settings row. The numeric 1-10 rating lives here too, as a
 * second field of the same entry and never as a rival opinion: when a number is
 * present the signal is DERIVED from it (see [deriveSignal]), and a thumb
 * pressed over a number edits that one entry through the truth table in
 * [setSignal]. A stored rating always means the viewer picked a number - no
 * thumb press writes one.
     */
    @Serializable
    data class Entry(
        val keys: List<String> = emptyList(),
        val title: String = "",
        val mediaType: String = "",
        val posterUrl: String? = null,
        /**
         * [LIKE], [DISLIKE] or [NONE] - and when [rating] is present it is
         * DERIVED from it ([deriveSignal]), never independent. There is no
         * state in which a title holds a thumb and a rating that disagree: the
         * thumb controls and the rating dialog are two editors of this one
         * entry, and every writer keeps the invariant.
         */
        val signal: String = LIKE,
        /**
         * The viewer's own 1-10 rating, or null when they never picked a
         * number. A thumb press never writes one (no "LIKE means 8"): a stored
         * rating always means the viewer chose it.
         */
        val rating: Int? = null,
        val updatedAt: Long = 0L,
        /** C1: AnimeDetect's verdict for this title, persisted for fan-out. */
        val isAnime: Boolean = false,
        /** C1: release year carried into tracker identity resolution. */
        val year: Int? = null
    )

    /**
     * The signal a rating implies. The whole of the thumbs/rating link.
     *
     * A rating of 4-6 derives [NONE]: it is a real rating, and for every
     * consumer it behaves exactly like no signal at all - it neither seeds, nor
     * boosts, nor drops. Nothing else in the app re-derives this.
     */
    fun deriveSignal(rating: Int?): String = when {
        rating == null -> NONE
        rating >= RATING_LIKE_FLOOR -> LIKE
        rating <= RATING_DISLIKE_CEIL -> DISLIKE
        else -> NONE
    }

    /**
     * What this entry MEANS, which is what every consumer reads: the rating's
     * own verdict when there is one, the thumb otherwise.
     */
    fun effectiveSignal(entry: Entry): String =
        if (entry.rating != null) deriveSignal(entry.rating) else entry.signal

    /**
     * The value a tracker submission would write, when the submission spec
     * lands: the viewer's own number when they picked one - 4-6 included, it is
     * a real rating - and the thumb fallback otherwise. Null means there is
     * nothing to submit. Local-only until then; nothing in the app calls this
     * against a tracker today.
     */
    fun submissionValue(signal: String, rating: Int?): Int? = rating
        ?: when (signal) {
            LIKE -> 8
            DISLIKE -> 2
            else -> null
        }

    @Serializable
    private data class Store(
        val entries: List<Entry> = emptyList()
    )

    /** One clear, as it travels to another device (Batch A1). */
    @Serializable
    private data class Removed(
        val keys: List<String> = emptyList(),
        val title: String = "",
        val mediaType: String = "",
        val at: Long = 0L
    )

    @Serializable
    private data class RemovedStore(
        val removed: List<Removed> = emptyList()
    )

    /**
     * The store without Android: what a consumer (the recommendation blend)
     * reads. Both sides are key SETS, because a signal is matched by whichever
     * spelling the reading surface has in hand.
     */
    data class Snapshot(
        val liked: Set<String> = emptySet(),
        val disliked: Set<String> = emptySet(),
        val likedTitles: List<Entry> = emptyList(),
        /**
         * Both-flavor keys to 1-10 ratings, for the entries that carry one - the
         * strength the blend's seed order and the affinity profile read. A
         * title absent here has no numeric rating, however it is signalled.
         */
        val ratingsByKey: Map<String, Int> = emptyMap()
    ) {
        val isEmpty: Boolean get() = liked.isEmpty() && disliked.isEmpty()

        /** The rating for one title, asked with the keys a reading surface knows. */
        fun ratingFor(keys: Set<String>): Int? = keys.firstNotNullOfOrNull { ratingsByKey[it] }
    }

    /**
     * The last copy of the blob that PARSED, per profile store - the
     * LocalLibraryStore discipline. A blob that will not parse is served from
     * here rather than as "nothing is rated", and [readOrNull] returning null is
     * what makes a read-modify-write refuse.
     */
    private val lastGood = java.util.concurrent.ConcurrentHashMap<String, List<Entry>>()

    /**
     * The raw blob [lastGood] was decoded from, per profile store. Snapshot
     * rebuilding runs on every enrichment publish/sort/filter and used to
     * re-decode the whole JSON blob each time even when the store had not
     * changed; comparing the raw string makes the decode zero-cost on repeat
     * reads and still self-invalidating on any write.
     */
    private val lastRaw = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())

    /** Newest first. */
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    /** Bumped on every change so screens re-read [signalFor]. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** The profile whose set is currently published, so a switch re-reads. */
    private var loadedFor: String? = null

    /**
     * The keys one title is STORED under: the id spellings the surface knew (both
     * flavors, [HiddenTitles.keysFor]), plus the derived name key that bridges the
     * two id namespaces without a lookup - the year form when the surface knew the
     * year, the `*` form only when it did not.
     *
     * Write keys and match keys are deliberately two functions (see [matchKeys]),
     * because the same name key must mean opposite things in the two directions:
     * a STORED entry may say "this year, or no year at all", while a READING
     * surface asking with a year must also accept an entry that never recorded
     * one. Writing both forms at once - the obvious shortcut - registers the entry
     * as year-less and loses the guard entirely (a 2005 "Fight Club" answering for
     * the 1999 one), which is exactly the collision the year is there to prevent.
     */
    fun keysFor(
        mediaType: String?,
        ids: List<String?>,
        title: String?,
        year: Int?
    ): Set<String> = LinkedHashSet<String>().apply {
        addAll(HiddenTitles.keysFor(mediaType, ids))
        nameKey(mediaType, title, year)?.let { add(it) }
    }

    /**
     * The keys a READING surface tests with: the same id spellings, plus both name
     * forms - its own year, and the year-less one an entry stored from a surface
     * without a year carries. Nothing here can match a different year, which is
     * what keeps two titles that share a name apart.
     */
    fun matchKeys(
        mediaType: String?,
        ids: List<String?>,
        title: String?,
        year: Int?
    ): Set<String> = LinkedHashSet<String>().apply {
        addAll(HiddenTitles.keysFor(mediaType, ids))
        addAll(nameMatchKeys(mediaType, title, year))
    }

    /**
     * The signal this title carries, or null when it carries none.
     *
     * [ids] are the spellings the reading surface knows, in the caller's
     * preferred order (the resolved IMDB id first, the raw TMDB id second, the
     * watched-key rule). Matching is the hidden-titles rule: any id spelling
     * first, then the name with the year.
     */
    fun signalFor(
        context: Context,
        mediaType: String?,
        title: String?,
        year: Int?,
        ids: List<String?>
    ): String? {
        val app = context.applicationContext
        ensureLoaded(app)
        val keys = matchKeys(mediaType, ids, title, year)
        if (keys.isEmpty()) return null
        return matching(read(app), keys, mediaType, title, year)
            ?.let(::effectiveSignal)
            ?.takeIf { it == LIKE || it == DISLIKE }
    }

    /**
     * The numeric rating this title carries, or null when it carries none.
     *
     * Asked with the same key rule as [signalFor], so a rating set from a TMDB
     * rail reads back from an add-on rail's `tt...` copy - the rating is a
     * property of the title, not of the surface that recorded it.
     */
    fun ratingFor(
        context: Context,
        mediaType: String?,
        title: String?,
        year: Int?,
        ids: List<String?>
    ): Int? {
        val app = context.applicationContext
        ensureLoaded(app)
        val keys = matchKeys(mediaType, ids, title, year)
        if (keys.isEmpty()) return null
        return matching(read(app), keys, mediaType, title, year)?.rating
    }

    /**
     * Records [rating] for one title, as a numeric edit of the SAME entry the
     * thumbs write.
     *
     * Out of range is a refusal, not a clamp: 0, 11 and anything else outside
     * 1-10 never persist and report failure through the caller's feedback (the
     * dialog's own rule - a rating is never claimed that did not persist).
     */
    @Synchronized
    fun setRating(
        context: Context,
        mediaType: String?,
        title: String?,
        posterUrl: String?,
        year: Int?,
        ids: List<String?>,
        rating: Int,
        isAnime: Boolean? = null
    ): Boolean {
        if (rating !in RATING_MIN..RATING_MAX) return false
        val app = context.applicationContext
        ensureLoaded(app)

        val keys = keysFor(mediaType, ids, title, year)
        if (keys.isEmpty()) return false
        val matchOn = matchKeys(mediaType, ids, title, year)
        val current = readOrNull(app) ?: return false
        val matches = current.filter { entry ->
            matchesSurface(entry, matchOn, mediaType, title, year)
        }
        val existing = matches.maxByOrNull { it.updatedAt }
        val kept = current.filterNot { entry -> matches.any { it === entry } }
        val stamp = nextWriteStamp(app, matches, matchOn, mediaType, title, year)
        val merged = Entry(
            keys = (keys + matches.flatMap { it.keys }).distinct(),
            title = title?.trim()?.takeIf { it.isNotBlank() }
                ?: existing?.title?.takeIf { it.isNotBlank() }
                ?: matches.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }
                ?: "",
            mediaType = HiddenTitles.normalizedType(mediaType),
            posterUrl = posterUrl?.takeIf { it.isNotBlank() }
                ?: existing?.posterUrl
                ?: matches.firstNotNullOfOrNull { it.posterUrl },
            signal = deriveSignal(rating),
            rating = rating,
            updatedAt = stamp,
            isAnime = isAnime ?: existing?.isAnime ?: matches.any { it.isAnime },
            year = year ?: existing?.year ?: matches.firstNotNullOfOrNull { it.year }
        )
        pruneSupersededRemoved(app, merged)
        publish(app, Store(kept + merged))
        TasteProfileStore.markDirty(app)
        Log.i(TAG, "rating $rating (${merged.signal}): ${merged.title}")
        // The tracker write rides along, local-first as always: the number the
        // viewer picked IS the submitted value (4-6 included, it is a real
        // rating), and the local write is already done whatever happens next.
        enqueueSubmission(
            app = app,
            keys = merged.keys,
            mediaType = merged.mediaType,
            title = merged.title,
            rating = rating,
            lastRating = null,
            signal = merged.signal,
            isAnime = merged.isAnime,
            year = merged.year
        )
        // C3: the numeric rating drives the BingeCat favorites leg (>=7 fav,
        // <=3 unfav) with the same provenance rule the thumbs use.
        com.kennyb1201.kbstream.data.bingecat.BingeCatRatingLeg.onRating(
            context = app,
            mediaType = mediaType,
            title = merged.title,
            ids = ids,
            rating = rating
        )
        return true
    }

    /**
     * Records [signal] for one title, merging every spelling into the one row
     * it already has (a title signalled under two spellings is ONE signal, never
     * two rows). Returns false when the write was refused: no usable key, or a
     * stored blob that will not parse.
     */
    @Synchronized
    fun setSignal(
        context: Context,
        mediaType: String?,
        title: String?,
        posterUrl: String?,
        year: Int?,
        ids: List<String?>,
        signal: String,
        isAnime: Boolean? = null
    ): Boolean {
        if (signal != LIKE && signal != DISLIKE) return false
        val app = context.applicationContext
        ensureLoaded(app)

        val keys = keysFor(mediaType, ids, title, year)
        if (keys.isEmpty()) return false

        // The row this press is FOR is found with the reading rule (it has to
        // catch the entry as it was written, under its own spellings), and the
        // keys it is stored with are the writing rule's.
        val matchOn = matchKeys(mediaType, ids, title, year)

        // A blob this build cannot read is not an empty set to add to.
        val current = readOrNull(app) ?: return false
        val matches = current.filter { entry ->
            matchesSurface(entry, matchOn, mediaType, title, year)
        }
        val existing = matches.maxByOrNull { it.updatedAt }
        val kept = current.filterNot { entry -> matches.any { it === entry } }

        // A rating and a thumb are one signal (the entry's own truth table).
        // With a number present the press edits it:
        //  - pressing the thumb the number already earned clears the whole
        //    signal, number included (the active-thumb rule, applied to the
        //    derived state);
        //  - pressing the other thumb drops the number and sets the thumb, so
        //    "liked AND rated 2" is not a state this store can hold.
        val existingRating = existing?.rating
        if (existingRating != null && existing != null) {
            if (deriveSignal(existingRating) == signal) {
                clearEntries(app, matches, kept)
                Log.i(TAG, "signal cleared with its rating: ${existing.title}")
                return true
            }
            val stamp = nextWriteStamp(app, matches, matchOn, mediaType, title, year)
            val merged = Entry(
                keys = (keys + matches.flatMap { it.keys }).distinct(),
                title = title?.trim()?.takeIf { it.isNotBlank() } ?: existing.title,
                mediaType = HiddenTitles.normalizedType(mediaType),
                posterUrl = posterUrl?.takeIf { it.isNotBlank() }
                    ?: existing.posterUrl
                    ?: matches.firstNotNullOfOrNull { it.posterUrl },
                signal = signal,
                rating = null,
                updatedAt = stamp,
                isAnime = isAnime ?: existing.isAnime,
                year = year ?: existing.year
            )
            pruneSupersededRemoved(app, merged)
            publish(app, Store(kept + merged))
            TasteProfileStore.markDirty(app)
            Log.i(TAG, "signal $signal drops the rating: ${merged.title}")
            enqueueSubmission(
                app = app,
                keys = merged.keys,
                mediaType = merged.mediaType,
                title = merged.title,
                rating = TasteRatingMapping.thumbToRating(signal),
                lastRating = existingRating,
                signal = signal,
                isAnime = merged.isAnime,
                year = merged.year
            )
            return true
        }

        // Thumb-only: the v1 rule - the active thumb clears, the other flips.
        val next = nextSignal(effectiveSignalOrNull(existing), signal)
        if (next == null) {
            clearEntries(app, matches, kept)
            Log.i(TAG, "signal cleared: ${existing?.title}")
            return true
        }
        val stamp = nextWriteStamp(app, matches, matchOn, mediaType, title, year)
        val merged = Entry(
            keys = (keys + matches.flatMap { it.keys }).distinct(),
            title = title?.trim()?.takeIf { it.isNotBlank() }
                ?: existing?.title?.takeIf { it.isNotBlank() }
                ?: matches.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }
                ?: "",
            mediaType = HiddenTitles.normalizedType(mediaType),
            posterUrl = posterUrl?.takeIf { it.isNotBlank() }
                ?: existing?.posterUrl
                ?: matches.firstNotNullOfOrNull { it.posterUrl },
            signal = next,
            updatedAt = stamp,
            isAnime = isAnime ?: existing?.isAnime ?: matches.any { it.isAnime },
            year = year ?: existing?.year ?: matches.firstNotNullOfOrNull { it.year }
        )
        pruneSupersededRemoved(app, merged)
        publish(app, Store(kept + merged))
        // The affinity profile is built from these signals, so a press makes it
        // stale. Marked here rather than detected later: a flip keeps the count
        // the same, and only the stamp proves it changed.
        TasteProfileStore.markDirty(app)
        Log.i(TAG, "signal $signal: ${merged.title} (${merged.keys.size} keys)")
        // Thumb-only: the mapping is the submitted number (LIKE 8 / DISLIKE 2),
        // and it is applied HERE rather than stored - no thumb press ever writes
        // a rating into the entry.
        enqueueSubmission(
            app = app,
            keys = merged.keys,
            mediaType = merged.mediaType,
            title = merged.title,
            rating = TasteRatingMapping.thumbToRating(next),
            lastRating = null,
            signal = next,
            isAnime = merged.isAnime,
            year = merged.year
        )
        return true
    }

    /**
     * Clears the title's signal. True when the store now holds no signal for
     * this title - which includes the case where it held none already, because
     * the press asked for exactly that. False only when the write was refused.
     */
    @Synchronized
    fun clearSignal(
        context: Context,
        mediaType: String?,
        title: String?,
        year: Int?,
        ids: List<String?>
    ): Boolean {
        val app = context.applicationContext
        ensureLoaded(app)
        val keys = matchKeys(mediaType, ids, title, year)
        if (keys.isEmpty()) return false

        val current = readOrNull(app) ?: return false
        val removed = current.filter { entry ->
            entry.keys.any { it in keys } ||
                matchesSurface(entry, keys, mediaType, title, year)
        }
        if (removed.isNotEmpty()) {
            val kept = current.filterNot { entry -> removed.any { it === entry } }
            clearEntries(app, removed, kept)
        }
        return true
    }

    /**
     * Removes exactly the entry [keys] name - the Rated Titles pane's per-row
     * press, where the pressed row IS the entry and its published key set is its
     * identity.
     *
     * NO name fallback, deliberately, and that is the whole reason this is not
     * the five-argument [clearSignal]: a press on one row must never take a
     * same-named title beside it, and here it cannot - the entry's key set
     * already carries every spelling it was written under (both id flavors, plus
     * its derived name key), so an overlap IS this title. The other overload
     * exists for the surfaces that hold an identity rather than an entry, and
     * matches permissively on purpose because the viewer explicitly pressed a
     * thumb there.
     *
     * True when the store no longer holds that entry - including the case where
     * it held none, because the press asked for exactly that. False only when the
     * stored blob will not parse, so nothing changed.
     */
    @Synchronized
    fun clearSignal(context: Context, keys: List<String>): Boolean {
        val app = context.applicationContext
        ensureLoaded(app)
        val on = keys.filter { key -> key.isNotBlank() }.toSet()
        if (on.isEmpty()) return false
        val current = readOrNull(app) ?: return false
        val removed = current.filter { entry -> entry.keys.any { it in on } }
        if (removed.isEmpty()) return true
        val kept = current.filterNot { entry -> removed.any { it === entry } }
        clearEntries(app, removed, kept)
        return true
    }

    /**
     * Clears EVERY signal this profile holds, and reports how many rows went.
     *
     * The Rated Titles pane's clear-all: one blob write and one version bump,
     * through the same [publish] path every other write takes, so the manager's
     * own list and every other taste surface repaint from the same bump.
     *
     * ONE PROFILE, ONE DEVICE. Another profile's signals are another file and
     * are untouched, and nothing here reaches the network directly - each
     * removed entry is handed to the tracker queue exactly as a single clear is
     * (see [enqueueSubmission], a no-op while no tracker leg is open).
     *
     * A blob this build cannot read is a REFUSAL ([CLEAR_ALL_REFUSED]), never a
     * reset to empty. This is where it deliberately does NOT copy
     * [HiddenTitles.unhideAll]: for hiding, resetting an unreadable blob fails
     * OPEN (nothing stays hidden), but for signals the same reset would silently
     * delete the viewer's whole taste - and the manager, the one surface built
     * to show it, would read as "nothing was ever rated".
     */
    @Synchronized
    fun clearAll(context: Context): Int {
        val app = context.applicationContext
        ensureLoaded(app)
        val current = readOrNull(app) ?: return CLEAR_ALL_REFUSED
        if (current.isEmpty()) return 0
        val stamp = clearStamp(current)
        recordRemoved(app, current, stamp)
        publish(app, Store(emptyList()))
        TasteProfileStore.markDirty(app)
        // Each title is a clear of its own, so every tracker identity held is
        // told the same thing a per-title clear tells it. Duplicate rows for
        // one title are grouped so their spellings travel together.
        val groups = mutableListOf<MutableList<Entry>>()
        current.forEach { entry ->
            val group = groups.firstOrNull { existing ->
                existing.any { sameTitle(it, entry) }
            }
            if (group != null) group.add(entry) else groups.add(mutableListOf(entry))
        }
        groups.forEach { group -> enqueueClears(app, group) }
        return current.size
    }

    // H1: off-main press wrappers. The UI press stays immediate; the full-blob
    // encode, queue rewrites and clear-all fan-out run on IO and hand the
    // outcome back on the main thread. The synchronous writers above stay the
    // single source of truth for consistency (A1-A3).
    private val pressIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun setRatingAsync(
        context: Context,
        mediaType: String?,
        title: String?,
        posterUrl: String?,
        year: Int?,
        ids: List<String?>,
        rating: Int,
        isAnime: Boolean? = null,
        onDone: (Boolean) -> Unit = {}
    ) {
        val app = context.applicationContext
        pressIoScope.launch {
            val result = runCatching {
                setRating(
                    context = app,
                    mediaType = mediaType,
                    title = title,
                    posterUrl = posterUrl,
                    year = year,
                    ids = ids,
                    rating = rating,
                    isAnime = isAnime
                )
            }.getOrDefault(false)
            mainHandler.post { onDone(result) }
        }
    }

    fun clearSignalAsync(
        context: Context,
        mediaType: String?,
        title: String?,
        year: Int?,
        ids: List<String?>,
        onDone: (Boolean) -> Unit = {}
    ) {
        val app = context.applicationContext
        pressIoScope.launch {
            val result = runCatching {
                clearSignal(
                    context = app,
                    mediaType = mediaType,
                    title = title,
                    year = year,
                    ids = ids
                )
            }.getOrDefault(false)
            mainHandler.post { onDone(result) }
        }
    }

    fun clearSignalAsync(
        context: Context,
        keys: List<String>,
        onDone: (Boolean) -> Unit = {}
    ) {
        val app = context.applicationContext
        val snapshot = keys.toList()
        pressIoScope.launch {
            val result = runCatching { clearSignal(app, snapshot) }.getOrDefault(false)
            mainHandler.post { onDone(result) }
        }
    }

    /**
     * Off-main overload that keeps the shared `TasteSignals.clearAll(context)`
     * call shape for settings surfaces.
     */
    fun clearAll(
        context: Context,
        onDone: (Int) -> Unit
    ) {
        clearAllAsync(context, onDone)
    }

    fun clearAllAsync(
        context: Context,
        onDone: (Int) -> Unit = {}
    ) {
        val app = context.applicationContext
        pressIoScope.launch {
            val result = runCatching { clearAll(app) }
                .getOrDefault(CLEAR_ALL_REFUSED)
            mainHandler.post { onDone(result) }
        }
    }

    /** The active profile's signals, without Android in the way (the blend's view). */
    fun snapshot(context: Context): Snapshot {
        val app = context.applicationContext
        ensureLoaded(app)
        val all = read(app)
        val ratings = LinkedHashMap<String, Int>()
        all.forEach { entry ->
            entry.rating?.let { rating -> entry.keys.forEach { ratings[it] = rating } }
        }
        return Snapshot(
            // The EFFECTIVE signal everywhere: a 9-rating is a like and a
            // 4-rating is nothing, whatever the stored thumb says (and the
            // writer keeps the stored thumb in step with the number anyway).
            liked = all.filter { effectiveSignal(it) == LIKE }
                .flatMapTo(LinkedHashSet()) { it.keys },
            disliked = all.filter { effectiveSignal(it) == DISLIKE }
                .flatMapTo(LinkedHashSet()) { it.keys },
            likedTitles = all.filter { effectiveSignal(it) == LIKE }
                .sortedByDescending { it.updatedAt },
            ratingsByKey = ratings
        )
    }

    /** The effective signal of an entry, or null when it carries none. */
    private fun effectiveSignalOrNull(entry: Entry?): String? =
        entry?.let(::effectiveSignal)?.takeIf { it == LIKE || it == DISLIKE }

    // ── Cross-device sync ───────────────────────────────────────────
    //
    // The signals were device-local until this pair of functions existed: the
    // thumbs and ratings a viewer gave on the television were invisible to the
    // phone, because nothing in the sync payload carried them (audit: "taste
    // signals sync - zero KEY_TASTE_SIGNALS refs"). The store is the right
    // thing to carry whole: an entry is a title, its verdict and the timestamp
    // that verdict was made, which is exactly the unit a merge needs.
    //
    // The blob travels as the store's own encoded text rather than as a
    // re-shaped payload, so this file stays the single owner of the schema and
    // a future field on [Entry] syncs without a second serialization to keep
    // in step.

    /**
     * ONE profile's signals, encoded, for the sync blob - or null when there is
     * nothing to say.
     *
     * A store this build cannot parse answers null: publishing a repair of a
     * damaged blob would push that repair over a good copy on every other
     * device (the same refusal [readOrNull] makes for local writes).
     */
    fun encodedForSync(context: Context, profileId: String? = null): String? {
        val store = storeFor(context.applicationContext, profileId)
        val raw = store.getString(KEY_ENTRIES, null)
        if (raw.isNullOrBlank()) return null
        val parses = parseEntriesOrNull(raw) != null
        return if (parses) raw else null
    }

    /**
     * ONE profile's clearing tombstones, encoded, for the sync blob - or null
     * when there are none. A damaged blob answers null, never a repair (A1).
     */
    internal fun removedEncodedForSync(context: Context, profileId: String? = null): String? {
        val store = storeFor(context.applicationContext, profileId)
        val raw = store.getString(KEY_REMOVED, null)
        if (raw.isNullOrBlank()) return null
        return if (parseRemovedOrNull(raw) != null) raw else null
    }

    /** True when this profile has a rating to share OR a clear tombstone to share. */
    fun hasTasteSignalsToPublish(context: Context, profileId: String? = null): Boolean {
        val store = storeFor(context.applicationContext, profileId)
        val entries = parseEntriesOrNull(store.getString(KEY_ENTRIES, null)).orEmpty().size
        val removals = parseRemovedOrNull(store.getString(KEY_REMOVED, null)).orEmpty().size
        return HiddenTitlesRules.shouldPublish(entries, removals)
    }

    /**
     * Merges another device's blob into ONE profile's store, and returns how
     * many entries it changed (0 means the account had nothing new).
     *
     * The merge rule is per TITLE, newest wins, keys united:
     *
     *  - two entries are the same title when any identity key is shared, or
     *    when their normalized names and types agree - a thumb given on a
     *    device that only knew `tt...` and one given on a device that only knew
     *    the TMDB id are the same opinion, not two;
     *  - the newer [Entry.updatedAt] wins the verdict, so a dislike on the phone
     *    replaces an older like from the television rather than being averaged
     *    with it;
     *  - the key SETS are united either way, so after a merge every surface can
     *    find the title however it spells it.
     *
     * Nothing is enqueued for tracker submission here: a signal that came FROM
     * the cloud was already submitted by the device that made it, and
     * re-submitting it would write the same rating again. A corrupt local store
     * refuses the whole merge (see [readOrNull]) - the incoming blob is
     * recoverable from the account, the local one is not.
     */
    fun mergeFromSync(
        context: Context,
        raw: String,
        removedRaw: String = "",
        profileId: String? = null
    ): Int {
        val app = context.applicationContext
        val remote = parseEntriesOrNull(raw)
        val remoteRemoved = parseRemovedOrNull(removedRaw)
        if (remote == null || remoteRemoved == null) {
            Log.w(TAG, "sync blob will not parse; nothing merged")
            return 0
        }
        if (remote.isEmpty() && remoteRemoved.isEmpty()) {
            Log.w(TAG, "sync blob carries no entries and no tombstones; nothing merged")
            return 0
        }
        val storeKey = storeName(app, profileId)
        val store = storeFor(app, profileId)
        val local = readOrNull(store, storeKey) ?: return 0
        val localRemoved = readRemovedOrNull(store) ?: return 0
        val localBefore = local
        val merged = local.toMutableList()
        var changed = 0
        val newRemoteCandidates = mutableListOf<Entry>()
        remote.forEach { incoming ->
            val matches = merged.withIndex().filter { sameTitle(it.value, incoming) }
            val newToDevice = localBefore.none { sameTitle(it, incoming) }
            if (matches.isEmpty()) {
                merged.add(incoming)
                changed += 1
                if (newToDevice) newRemoteCandidates.add(incoming)
                return@forEach
            }
            val base = matches.map { it.value }.maxByOrNull { it.updatedAt } ?: incoming
            val winner = if (incoming.updatedAt > base.updatedAt) incoming else base
            val all = matches.map { it.value } + incoming
            val next = winner.copy(
                keys = all.flatMap { it.keys }.distinct(),
                title = winner.title.takeIf { it.isNotBlank() }
                    ?: all.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }
                    ?: "",
                mediaType = winner.mediaType.ifBlank {
                    HiddenTitles.normalizedType(winner.mediaType)
                },
                posterUrl = winner.posterUrl ?: all.firstNotNullOfOrNull { it.posterUrl }
            )
            val firstIndex = matches.first().index
            matches.map { it.value }.forEach { matched ->
                val at = merged.indexOfFirst { it === matched }
                if (at >= 0) merged.removeAt(at)
            }
            merged.add(firstIndex.coerceIn(0, merged.size), next)
            if (matches.size != 1 || matches.first().value != next) changed += 1
        }

        val removed = localRemoved.toMutableList()
        remoteRemoved.forEach { incoming ->
            val matches = removed.withIndex().filter { sameTitle(it.value, incoming) }
            if (matches.isEmpty()) {
                removed.add(incoming)
                changed += 1
                return@forEach
            }
            val base = matches.map { it.value }.maxByOrNull { it.at } ?: incoming
            val winner = if (incoming.at > base.at) incoming else base
            val all = matches.map { it.value } + incoming
            val next = winner.copy(
                keys = all.flatMap { it.keys }.distinct(),
                title = winner.title.takeIf { it.isNotBlank() }
                    ?: all.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }
                    ?: "",
                mediaType = winner.mediaType.ifBlank {
                    HiddenTitles.normalizedType(winner.mediaType)
                }
            )
            val firstIndex = matches.first().index
            matches.map { it.value }.forEach { matched ->
                val at = removed.indexOfFirst { it === matched }
                if (at >= 0) removed.removeAt(at)
            }
            removed.add(firstIndex.coerceIn(0, removed.size), next)
            if (matches.size != 1 || matches.first().value != next) changed += 1
        }

        // A1: a clear at or after a rating takes the rating out, whichever
        // device wrote it.
        val kept = merged.filterNot { entry ->
            removed.any { tomb ->
                sameTitle(entry, tomb) && HiddenTitlesRules.tombstoneWins(entry.updatedAt, tomb.at)
            }
        }
        changed += merged.size - kept.size
        // A rating newer than its tombstone supersedes it, so it is pruned.
        val liveRemoved = removed.filterNot { tomb ->
            kept.any { entry ->
                sameTitle(entry, tomb) &&
                    HiddenTitlesRules.hideSupersedesTombstone(entry.updatedAt, tomb.at)
            }
        }
        val finalEntries = kept.sortedByDescending { it.updatedAt }
        val finalRemoved = pruneRemoved(liveRemoved)
        val encodedEntries = json.encodeToString(Store.serializer(), Store(finalEntries))
        val encodedRemoved = json.encodeToString(RemovedStore.serializer(), RemovedStore(finalRemoved))
        if (changed == 0 ||
            (encodedEntries == store.getString(KEY_ENTRIES, null) &&
                encodedRemoved == store.getString(KEY_REMOVED, null))
        ) {
            return 0
        }
        store.edit()
            .putString(KEY_ENTRIES, encodedEntries)
            .putString(KEY_REMOVED, encodedRemoved)
            .apply()
        lastRaw.remove(storeKey)
        // The flows serve the ACTIVE profile. A merge into a sibling's file is
        // written and left there for that profile's next switch.
        val active = storeKey == ProfileStorage.prefsName(app, PREFS_BASE)
        if (active) {
            loadedFor = storeKey
            _entries.value = finalEntries
            _version.value = _version.value + 1
            TasteProfileStore.markDirty(app)
        }
        // A4: signals new to this device are handed to this profile's connected
        // legs, tombstone-aware and behind the backfill choice. A clear that
        // arrived from a sibling takes the local rating back from those legs.
        if (active && ProfileManager.activeProfile.value?.kidsMaxAge == null) {
            newRemoteCandidates.mapNotNull { incoming ->
                finalEntries.firstOrNull { sameTitle(it, incoming) }
            }.distinctBy { it.mediaType + "|" + it.title.lowercase() }
                .forEach { live ->
                    TasteRatingSubmission.onSyncMergedSignal(
                        context = app,
                        keys = live.keys,
                        mediaType = live.mediaType,
                        title = live.title,
                        rating = submissionValue(effectiveSignal(live), live.rating),
                        lastRating = live.rating,
                        signal = effectiveSignal(live),
                        isAnime = live.isAnime,
                        year = live.year
                    )
                }
            localBefore.filter { entry ->
                remoteRemoved.any { tomb ->
                    sameTitle(entry, tomb) &&
                        HiddenTitlesRules.tombstoneWins(entry.updatedAt, tomb.at)
                } && finalEntries.none { sameTitle(it, entry) }
            }.distinctBy { it.mediaType + "|" + it.title.lowercase() }
                .forEach { cleared ->
                    TasteRatingSubmission.onSyncMergedSignal(
                        context = app,
                        keys = cleared.keys,
                        mediaType = cleared.mediaType,
                        title = cleared.title,
                        rating = null,
                        lastRating = cleared.rating,
                        signal = effectiveSignal(cleared),
                        isAnime = cleared.isAnime,
                        year = cleared.year
                    )
                }
        }
        return changed
    }

    /**
     * C5: applies one tracker read-back answer to the local store by STAMP.
     *
     * A newer tracker stamp wins over a stale local row; a newer local row and
     * every A1 tombstone stand. Nothing here enqueues a fan-out: reconciliation
     * is pulling the local store into line, not a press.
     */
    @Synchronized
    internal fun applyReconciledRating(
        context: Context,
        mediaType: String,
        title: String,
        year: Int?,
        ids: List<String>,
        remote: RemoteRating
    ): Boolean {
        val app = context.applicationContext
        ensureLoaded(app)
        val current = readOrNull(app) ?: return false
        val matchOn = if (ids.isNotEmpty()) ids.toSet() else matchKeys(mediaType, emptyList(), title, year)
        val matches = current.filter { entry ->
            entry.keys.any { it in matchOn } ||
                matchesSurface(entry, matchOn, mediaType, title, year)
        }
        val local = matches.maxByOrNull { it.updatedAt }
        val tombstones = readRemovedOrNull(prefs(app)).orEmpty()
        val tombstoneStamp = tombstones.filter { tomb ->
            matches.any { sameTitle(it, tomb) } ||
                tombstoneMatchesSurface(tomb, matchOn, mediaType, title, year)
        }.maxOfOrNull { it.at } ?: 0L
        return when (
            RatingReconcileRules.reconcile(
                localScore = local?.rating,
                localStampMs = local?.updatedAt ?: 0L,
                remote = remote,
                tombstoneStampMs = tombstoneStamp
            )
        ) {
            RatingReconcile.KeepLocal -> false
            RatingReconcile.TombstoneWins -> {
                if (local == null) return false
                val kept = current.filterNot { entry -> matches.any { it === entry } }
                publish(app, Store(kept))
                true
            }
            is RatingReconcile.RemoteWins -> {
                val remoteStamp = remote.updatedAtMs ?: return false
                val kept = current.filterNot { entry -> matches.any { it === entry } }
                if (remote.score == null) {
                    recordRemoved(app, matches, maxOf(remoteStamp, (local?.updatedAt ?: 0L) + 1L))
                    publish(app, Store(kept))
                    true
                } else {
                    val merged = Entry(
                        keys = (matchOn + matches.flatMap { it.keys } +
                            keysFor(mediaType, ids, title, year)).distinct(),
                        title = local?.title?.takeIf { it.isNotBlank() } ?: title,
                        mediaType = HiddenTitles.normalizedType(mediaType),
                        posterUrl = local?.posterUrl,
                        signal = deriveSignal(remote.score),
                        rating = remote.score,
                        updatedAt = remoteStamp,
                        isAnime = local?.isAnime ?: false,
                        year = year ?: local?.year
                    )
                    publish(app, Store(kept + merged))
                    true
                }
            }
        }
    }

    private fun sameTitle(
        keysA: List<String>,
        titleA: String,
        typeA: String,
        keysB: List<String>,
        titleB: String,
        typeB: String
    ): Boolean {
        if (keysA.any { it in keysB }) return true
        val nameA = HiddenTitles.normalizeTitle(titleA) ?: return false
        val nameB = HiddenTitles.normalizeTitle(titleB) ?: return false
        if (nameA != nameB) return false
        val normalizedA = HiddenTitles.normalizedType(typeA)
        val normalizedB = HiddenTitles.normalizedType(typeB)
        if (normalizedA != normalizedB) return false
        val yearsA = knownNameYears(keysA, normalizedA, nameA)
        val yearsB = knownNameYears(keysB, normalizedB, nameB)
        return yearsA.isEmpty() || yearsB.isEmpty() || yearsA.any { it in yearsB }
    }

    private fun knownNameYears(keys: List<String>, normalizedType: String, name: String): Set<String> {
        val prefix = "$TITLE_KEY_PREFIX$normalizedType::$name::"
        return keys.filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }
            .filter { it != ANY_YEAR }
            .toSet()
    }

    /** Two entries describe the same title (see [mergeFromSync]). */
    private fun sameTitle(a: Entry, b: Entry): Boolean =
        sameTitle(a.keys, a.title, a.mediaType, b.keys, b.title, b.mediaType)

    private fun sameTitle(a: Entry, b: Removed): Boolean =
        sameTitle(a.keys, a.title, a.mediaType, b.keys, b.title, b.mediaType)

    private fun sameTitle(a: Removed, b: Removed): Boolean =
        sameTitle(a.keys, a.title, a.mediaType, b.keys, b.title, b.mediaType)

    private fun storeName(context: Context, profileId: String?): String =
        if (profileId == null) {
            ProfileStorage.prefsName(context, PREFS_BASE)
        } else {
            ProfileStorage.prefsName(profileId, PREFS_BASE)
        }

    private fun storeFor(context: Context, profileId: String?) = Prefs.file(context, storeName(context, profileId))

    /**
     * Publishes the active profile's set. Cheap and idempotent, so any screen may
     * call it; the prefs name is compared first so a profile switch is picked up
     * without re-reading on every frame (the HiddenTitles rule).
     */
    fun ensureLoaded(context: Context) {
        val app = context.applicationContext
        val name = ProfileStorage.prefsName(app, PREFS_BASE)
        if (loadedFor == name) return
        loadedFor = name
        _entries.value = read(app).sortedByDescending { it.updatedAt }
    }

    /**
     * What a press on [pressed] means, given the signal the button is showing:
     * pressing the active thumb CLEARS it, pressing the other FLIPS it. Never a
     * third state, never both.
     */
    fun nextSignal(current: String?, pressed: String): String? =
        if (current == pressed) null else pressed

    /**
     * Hands a just-written signal to the tracker-submission queue.
     *
     * This store is the ONLY thing that enqueues (see [TasteRatingSubmission]):
     * no thumbs row, menu, dialog or ViewModel talks to a tracker about taste, so
     * a surface added later gets submission for free by writing through here, and
     * the local write has already happened whatever the tracker does next.
     *
     * The ENTRY's own key set travels, never the calling surface's: it holds
     * every spelling the store knows for this title, which is what lets a clear
     * from an add-on rail supersede a submit from a TMDB rail for the same title
     * (see TasteRatingQueueRules.coalesce). A blank set is refused by the queue
     * itself, and the whole call is a no-op while no leg is open.
     */
    private fun enqueueSubmission(
        app: Context,
        keys: List<String>,
        mediaType: String?,
        title: String?,
        rating: Int?,
        lastRating: Int?,
        signal: String,
        isAnime: Boolean = false,
        year: Int? = null
    ) {
        TasteRatingSubmission.onSignalWritten(
            context = app,
            keys = keys,
            mediaType = HiddenTitles.normalizedType(mediaType),
            title = title.orEmpty(),
            rating = rating,
            lastRating = lastRating,
            signal = signal,
            isAnime = isAnime,
            year = year
        )
    }

    /** True when [entry] is one of the rows a press on the surface describes. */
    private fun matchesSurface(
        entry: Entry,
        keys: Set<String>,
        mediaType: String?,
        title: String?,
        year: Int?
    ): Boolean {
        if (entry.keys.any { it in keys }) return true
        val name = HiddenTitles.normalizeTitle(title) ?: return false
        val prefix = "$TITLE_KEY_PREFIX${HiddenTitles.normalizedType(mediaType)}::$name::"
        val exact = nameMatchKeys(mediaType, title, year)
        if (entry.keys.any { it in exact }) return true
        return year == null && entry.keys.any { it.startsWith(prefix) }
    }

    private fun tombstoneMatchesSurface(
        tomb: Removed,
        matchOn: Set<String>,
        mediaType: String?,
        title: String?,
        year: Int?
    ): Boolean {
        if (tomb.keys.any { it in matchOn }) return true
        val name = HiddenTitles.normalizeTitle(title) ?: return false
        val prefix = "$TITLE_KEY_PREFIX${HiddenTitles.normalizedType(mediaType)}::$name::"
        val exact = nameMatchKeys(mediaType, title, year)
        if (tomb.keys.any { it in exact }) return true
        return year == null && tomb.keys.any { it.startsWith(prefix) }
    }

    /** A new write must be strictly newer than any clear it supersedes. */
    private fun nextWriteStamp(
        app: Context,
        matches: List<Entry>,
        matchOn: Set<String>,
        mediaType: String?,
        title: String?,
        year: Int?
    ): Long {
        val tombMax = readRemovedOrNull(prefs(app)).orEmpty()
            .filter { tomb ->
                matches.any { sameTitle(it, tomb) } ||
                    tombstoneMatchesSurface(tomb, matchOn, mediaType, title, year)
            }
            .maxOfOrNull { it.at } ?: 0L
        val entryMax = matches.maxOfOrNull { it.updatedAt } ?: 0L
        return maxOf(System.currentTimeMillis(), entryMax, tombMax + 1)
    }

    /** A clear beats every row it removes, even against clock skew. */
    private fun clearStamp(removed: List<Entry>): Long =
        maxOf(
            System.currentTimeMillis(),
            (removed.maxOfOrNull { it.updatedAt } ?: 0L) + 1
        )

    /** Records tombstones, publishes the surviving rows and tells the legs. */
    private fun clearEntries(app: Context, removed: List<Entry>, kept: List<Entry>) {
        if (removed.isEmpty()) return
        val stamp = clearStamp(removed)
        recordRemoved(app, removed, stamp)
        publish(app, Store(kept))
        TasteProfileStore.markDirty(app)
        enqueueClears(app, removed)
        // C3: clear unfavorites only the favorites this app set (provenance).
        com.kennyb1201.kbstream.data.bingecat.BingeCatRatingLeg.onSignalsCleared(app, removed)
    }

    /** One removal per title, carrying every identity spelling it held. */
    private fun enqueueClears(app: Context, removed: List<Entry>) {
        if (removed.isEmpty()) return
        val representative = removed.maxByOrNull { it.updatedAt } ?: removed.first()
        val keys = removed.flatMap { it.keys }.distinct()
        val lastRating = representative.rating
            ?: removed.firstNotNullOfOrNull { it.rating }
        enqueueSubmission(
            app = app,
            keys = keys,
            mediaType = representative.mediaType,
            title = representative.title,
            rating = null,
            lastRating = lastRating,
            signal = effectiveSignal(representative),
            isAnime = removed.any { it.isAnime },
            year = representative.year ?: removed.firstNotNullOfOrNull { it.year }
        )
    }

    private fun recordRemoved(context: Context, gone: List<Entry>, at: Long) {
        if (gone.isEmpty()) return
        val prefs = prefs(context)
        val current = readRemovedOrNull(prefs) ?: emptyList()
        val next = pruneRemoved(
            current + gone.map { entry ->
                Removed(
                    keys = entry.keys,
                    title = entry.title,
                    mediaType = entry.mediaType,
                    at = at
                )
            }
        )
        prefs.edit()
            .putString(KEY_REMOVED, json.encodeToString(RemovedStore.serializer(), RemovedStore(next)))
            .apply()
    }

    private fun pruneSupersededRemoved(context: Context, entry: Entry) {
        val prefs = prefs(context)
        val parsed = readRemovedOrNull(prefs)
        val current = parsed ?: emptyList()
        val kept = current.filterNot { tomb ->
            sameTitle(entry, tomb) &&
                HiddenTitlesRules.hideSupersedesTombstone(entry.updatedAt, tomb.at)
        }
        if (parsed != null && kept.size == current.size) return
        prefs.edit()
            .putString(KEY_REMOVED, json.encodeToString(RemovedStore.serializer(), RemovedStore(kept)))
            .apply()
    }

    private fun pruneRemoved(removed: List<Removed>): List<Removed> =
        removed.sortedByDescending { it.at }.take(HiddenTitlesRules.MAX_REMOVED)

    private fun readRemovedOrNull(prefs: android.content.SharedPreferences): List<Removed>? =
        parseRemovedOrNull(prefs.getString(KEY_REMOVED, null))

    private fun parseEntriesOrNull(raw: String?): List<Entry>? {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(Store.serializer(), raw).entries }.getOrNull()
    }

    private fun parseRemovedOrNull(raw: String?): List<Removed>? {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(RemovedStore.serializer(), raw).removed
        }.getOrNull()
    }

    /** The name key a surface STORES: its year, or the `*` form when it had none. */
    private fun nameKey(mediaType: String?, title: String?, year: Int?): String? {
        val name = HiddenTitles.normalizeTitle(title) ?: return null
        val prefix = "$TITLE_KEY_PREFIX${HiddenTitles.normalizedType(mediaType)}::$name::"
        return "$prefix${year ?: ANY_YEAR}"
    }

    /**
     * The name keys a surface asks WITH: its own year, and the year-less form - so
     * an entry recorded by a surface that had no year still answers, while an
     * entry recorded with a different year does not.
     */
    private fun nameMatchKeys(mediaType: String?, title: String?, year: Int?): List<String> {
        val name = HiddenTitles.normalizeTitle(title) ?: return emptyList()
        val prefix = "$TITLE_KEY_PREFIX${HiddenTitles.normalizedType(mediaType)}::$name::"
        return if (year != null) listOf("$prefix$year", "$prefix$ANY_YEAR") else emptyList()
    }

    /**
     * The one entry [keys] names, or null.
     *
     * Id spellings first (precise), then the name keys, then - only when the
     * surface had no year to give - any entry with this name and type.
     */
    private fun matching(
        entries: List<Entry>,
        keys: Set<String>,
        mediaType: String?,
        title: String?,
        year: Int?
    ): Entry? {
        if (keys.isNotEmpty()) {
            entries.firstOrNull { entry -> entry.keys.any { it in keys } }?.let { return it }
        }
        val name = HiddenTitles.normalizeTitle(title) ?: return null
        val prefix = "$TITLE_KEY_PREFIX${HiddenTitles.normalizedType(mediaType)}::$name::"
        val exact = nameMatchKeys(mediaType, title, year)
        entries.firstOrNull { entry -> entry.keys.any { it in exact } }?.let { return it }
        // No year to compare with: any entry with this name and type matches
        // (permissive on purpose - the viewer explicitly pressed the thumb).
        return if (year == null) {
            entries.firstOrNull { entry -> entry.keys.any { it.startsWith(prefix) } }
        } else {
            null
        }
    }

    /** The parsed blob, or the last copy that parsed - never an empty set for a corrupt one. */
    private fun read(context: Context): List<Entry> =
        readOrNull(context) ?: lastGood[cacheKey(context)].orEmpty()

    /**
     * The blob for a READ-MODIFY-WRITE: null when it exists and will not parse,
     * which is a refusal to write rather than an empty set to add to.
     */
    private fun readOrNull(context: Context): List<Entry>? {
        val app = context.applicationContext
        return readOrNull(prefs(app), cacheKey(app))
    }

    /**
     * [readOrNull] for one named store, so a merge into a SIBLING profile's file
     * reads (and refuses) that file rather than the active profile's. [key] is
     * the last-good entry to file it under, which is the store's own name.
     */
    private fun readOrNull(store: android.content.SharedPreferences, key: String): List<Entry>? {
        val raw = store.getString(KEY_ENTRIES, null)
        if (raw != null) {
            if (raw == lastRaw[key]) lastGood[key]?.let { return it }
            val parsed = runCatching {
                json.decodeFromString(Store.serializer(), raw).entries
            }.getOrNull()
            if (parsed == null) {
                Log.w(
                    TAG,
                    "taste blob will not parse; serving the last good copy and refusing to " +
                        "write over it"
                )
                return null
            }
            lastGood[key] = parsed
            lastRaw[key] = raw
            return parsed
        }

        // Migration from the thumbs-only blob: read once, serve it with no
        // ratings, and persist v2 lazily on the first successful write (which
        // removes v1 only after the v2 blob is written). A v1 blob that will
        // not parse is NOT "migrated" into an empty v2 blob - it refuses, so the
        // last readable copy survives for a build that can read it.
        val legacy = store.getString(KEY_ENTRIES_V1, null) ?: return emptyList()
        val migrated = runCatching {
            json.decodeFromString(Store.serializer(), legacy).entries
        }.getOrNull()
        if (migrated == null) {
            Log.w(
                TAG,
                "thumbs-only taste blob will not parse; serving the last good copy and " +
                    "refusing to write over it"
            )
            return null
        }
        lastGood[key] = migrated
        return migrated
    }

    private fun publish(context: Context, store: Store) {
        val encoded = json.encodeToString(Store.serializer(), store)
        val key = cacheKey(context)
        lastGood[key] = store.entries
        lastRaw[key] = encoded
        prefs(context).edit()
            .putString(KEY_ENTRIES, encoded)
            // The migration's second half: the thumbs-only blob goes only after
            // a readable v2 blob is on disk, so no crash between the two can
            // leave the store with neither.
            .remove(KEY_ENTRIES_V1)
            .apply()
        loadedFor = ProfileStorage.prefsName(context, PREFS_BASE)
        _entries.value = store.entries.sortedByDescending { it.updatedAt }
        _version.value = _version.value + 1
        publishToAccount(context, store)
    }

    /**
     * Hands a local write to the account, so a thumb pressed here reaches the
     * other devices without waiting for the next full sync.
     *
     * Only a NON-EMPTY store publishes: an empty one is "this profile has no
     * signals", which the push path skips anyway, and publishing it would land
     * as nothing to merge on every sibling. A sync failure never reaches the
     * caller - the local write has already happened and is what the viewer
     * pressed; the next full sync carries the same state.
     */
    private fun publishToAccount(context: Context, store: Store) {
        if (store.entries.isEmpty() &&
            readRemovedOrNull(prefs(context)).orEmpty().isEmpty()
        ) {
            return
        }
        runCatching {
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                context,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_TASTE_SIGNALS,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildTasteSignals(context)
            )
        }.onFailure { Log.w(TAG, "could not queue the signals for sync: ${it.message}") }
    }

    private fun cacheKey(context: Context): String =
        ProfileStorage.prefsName(context, PREFS_BASE)

    private fun prefs(context: Context) =
        Prefs.file(context.applicationContext, ProfileStorage.prefsName(context.applicationContext, PREFS_BASE))
}

/**
 * True when this snapshot has a DISLIKE for the title [tmdbId] / [imdbId] /
 * [title] describe.
 *
 * The blend's one taste drop: a title the viewer thumbed down is not
 * recommended back to them. Asked through the SAME key rule the store writes
 * with ([TasteSignals.keysFor]), so a title disliked from an add-on rail - which
 * only knew `tt...` - still drops the TMDB candidate that shares its name and
 * year, and a dislike recorded under the TMDB flavor drops the add-on-flavored
 * copy. Both id flavors plus the name keys, no lookup.
 */
internal fun TasteSignals.Snapshot.isDisliked(
    mediaType: String?,
    title: String?,
    year: Int?,
    tmdbId: Int?,
    imdbId: String? = null
): Boolean {
    if (disliked.isEmpty()) return false
    val keys = TasteSignals.matchKeys(
        mediaType = mediaType,
        ids = listOfNotNull(tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }, imdbId),
        title = title,
        year = year
    )
    return keys.any { it in disliked }
}

/**
 * Where the viewer's taste puts one title, for the consumers OUTSIDE the blend
 * - search's merged order and the Library's LIKED sort: liked first, everything
 * un-signalled in the middle, disliked last.
 *
 * Declared as an enum in sort order rather than as a 0/1/2 rank, so a consumer
 * says what it means ([TastePlacement.LIKED]) instead of carrying magic numbers
 * around, and `compareBy` / `sortedBy` order a group without a lookup table.
 */
enum class TastePlacement { LIKED, NONE, DISLIKED }

/**
 * The [TastePlacement] of one title, asked with the ID spellings the reading
 * surface knows - and NOTHING else. No name fallback: a surface holding no id
 * reads as [TastePlacement.NONE] rather than borrowing another title's signal
 * off a shared name.
 *
 * The spellings are the store's own key rule ([HiddenTitles.keysFor]), which is
 * NOT the watched-badge rule: a TMDB id is stored typed (`"movie::tmdb:603"`,
 * because movie 603 and series 603 are different titles) while an add-on's
 * `"tt0133093"` is stored untyped (`"id::tt0133093"`). Asking with
 * `type::tt...` would miss every signal recorded from an add-on rail, which is
 * why the raw id spellings are handed over here and the key rule is applied in
 * one place instead of at each consumer.
 */
fun TasteSignals.Snapshot.placementOf(
    mediaType: String?,
    ids: List<String?>
): TastePlacement {
    val keys = HiddenTitles.keysFor(mediaType, ids)
    return when {
        keys.any { it in liked } -> TastePlacement.LIKED
        keys.any { it in disliked } -> TastePlacement.DISLIKED
        else -> TastePlacement.NONE
    }
}
