package com.kennyb1201.kbstream.data.bingecat

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The durable favorites queue: `bingecat_favorites_queue_v1`, per profile, on
 * disk (spec 2026-11-29, audit G11).
 *
 * Why it exists: the thumbs' BingeCat leg fired and threw its Boolean away, so a
 * failed add died with the process and a failed remove left the account holding
 * a favorites row the viewer had already taken back - silently, since the thumb
 * paints the LOCAL signal and never asked the tracker's opinion.
 *
 * Storage is the house shape ([com.kennyb1201.kbstream.data.library.TasteRatingQueue],
 * [com.kennyb1201.kbstream.data.simkl.SimklCompletionQueue]): a JSON blob in a
 * profile-namespaced SharedPreferences file, with the same corrupt-blob
 * discipline - a blob that will not parse is served from the last copy that did,
 * and every read-modify-write REFUSES rather than persisting that emptiness. It
 * matters here for the same reason it matters there: a queue that read as
 * "nothing pending" would silently drop the viewer's thumbs.
 *
 * Profile-scoped by construction ([ProfileStorage.prefsName]), and entries also
 * carry the `mappedProfileId` they were written for, so a device whose BingeCat
 * mapping moved drops the old entries rather than filing them against whoever is
 * mapped now (see [BingeCatFavoritesQueueRules.usable]).
 *
 * The entry's shape and the arithmetic live in
 * [BingeCatFavoritesQueueRules], which has no Android in it.
 */
object BingeCatFavoritesQueue {

    private const val TAG = "BINGECAT_FAVORITES_QUEUE"

    private const val PREFS_BASE = "kbstream_bingecat_favorites_queue"

    /** The one blob this build reads and writes. */
    private const val KEY_QUEUE = "bingecat_favorites_queue_v1"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** The last blob that parsed, per profile store. */
    private val lastGood = ConcurrentHashMap<String, Store>()

    /**
     * The newest failure a drain recorded, for COPY DIAGNOSTICS.
     *
     * Kept outside the entries because the entry is deleted at exactly the moment
     * this is written: without it a paste could say the queue was empty and never
     * that the leg gave up - or why.
     */
    @Serializable
    internal data class Failure(
        val at: Long = 0L,
        val message: String = "",
        val cause: String = ""
    )

    @Serializable
    internal data class Store(
        val pending: List<BingeCatPendingFavorite> = emptyList(),
        val failure: Failure? = null
    )

    /** Every pending entry, oldest first (the blob's own order). */
    fun entries(context: Context): List<BingeCatPendingFavorite> = read(context).pending

    /** How many writes are waiting. Printed by the diagnostics line. */
    fun depth(context: Context): Int = entries(context).size

    /** The newest drain failure, or null. */
    internal fun failure(context: Context): Failure? = read(context).failure

    /**
     * What this profile may replay now, oldest first, with another mapping's
     * entries dropped from the blob rather than skipped (see
     * [BingeCatFavoritesQueueRules.usable]).
     */
    @Synchronized
    fun usable(context: Context, mappedProfileId: Long): List<BingeCatPendingFavorite> {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return emptyList()
        val usable = BingeCatFavoritesQueueRules.usable(
            current.pending,
            mappedProfileId,
            System.currentTimeMillis()
        )
        if (usable.size != current.pending.size) write(app, current.copy(pending = usable))
        return usable
    }

    /**
     * Queues one favorites write, coalescing with anything already pending for
     * the same title and profile.
     *
     * Returns false when the write was refused: no resolved key, or a stored blob
     * this build cannot parse (writing over an unreadable one would lose it).
     */
    @Synchronized
    fun enqueue(
        context: Context,
        mappedProfileId: Long,
        direction: BingeCatFavoriteDirection,
        mediaType: String,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        title: String?,
        atMs: Long = System.currentTimeMillis()
    ): Boolean {
        val app = context.applicationContext
        if (mappedProfileId <= 0L) return false
        if (imdbId.isNullOrBlank() && (tmdbId == null || tmdbId <= 0)) return false
        val current = readOrNull(app) ?: return false

        val entry = BingeCatPendingFavorite(
            mappedProfileId = mappedProfileId,
            key = BingeCatFavoritesQueueRules.key(mediaType, imdbId, tmdbId),
            direction = direction.name,
            mediaType = mediaType,
            isMovie = isMovie,
            imdbId = imdbId?.trim()?.takeIf { it.isNotBlank() },
            tmdbId = tmdbId?.takeIf { it > 0 },
            title = title.orEmpty(),
            queuedAtMs = atMs
        )
        val updated = BingeCatFavoritesQueueRules.coalesce(current.pending, entry, atMs)
        write(app, current.copy(pending = updated))
        Log.i(
            TAG,
            "queued ${direction.name} for ${entry.title.ifBlank { entry.key }} " +
                "(${updated.size} pending)"
        )
        return true
    }

    /** Drops one entry. True when it was there to drop. */
    @Synchronized
    fun removeEntry(context: Context, entry: BingeCatPendingFavorite): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val kept = current.pending.filterNot { BingeCatFavoritesQueueRules.sameTarget(it, entry) }
        if (kept.size == current.pending.size) return false
        write(app, current.copy(pending = kept))
        return true
    }

    /**
     * Records a failed attempt: one more attempt, a later due time, and the
     * error text. True when the entry may be retried; FALSE when the cap has
     * been reached and the entry has been dropped instead - with its cause left
     * behind for diagnostics, because that is the only moment the error exists.
     */
    @Synchronized
    fun markAttempt(
        context: Context,
        entry: BingeCatPendingFavorite,
        atMs: Long,
        message: String?
    ): Boolean {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return false
        val updated = BingeCatFavoritesQueueRules.afterFailure(entry, atMs, message)
        if (updated == null) {
            write(
                app,
                current.copy(
                    pending = current.pending.filterNot {
                        BingeCatFavoritesQueueRules.sameTarget(it, entry)
                    },
                    failure = Failure(atMs, "gave up after ${entry.attempts} attempts", message.orEmpty())
                )
            )
            return false
        }
        write(
            app,
            current.copy(
                pending = current.pending.map {
                    if (BingeCatFavoritesQueueRules.sameTarget(it, entry)) updated else it
                }
            )
        )
        return true
    }

    /**
     * Drops an entry that will not be replayed and records why - a title the
     * grant can no longer write, or a body this build cannot read.
     */
    @Synchronized
    fun dropEntry(
        context: Context,
        entry: BingeCatPendingFavorite,
        atMs: Long,
        message: String,
        cause: String = ""
    ) {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return
        write(
            app,
            current.copy(
                pending = current.pending.filterNot {
                    BingeCatFavoritesQueueRules.sameTarget(it, entry)
                },
                failure = Failure(atMs, message, cause)
            )
        )
    }

    /**
     * Drops the whole queue and returns how many went.
     *
     * Disconnect is the one caller: the grant is gone, so a queued write must not
     * fire into whatever grant a later re-link produces. BingeCat is not a
     * `TasteRatingTracker`, so `TasteRatingSubmission.onTrackerDisconnected`
     * never fires for it - and the queue is single-tracker, so clearing all of it
     * IS the whole operation.
     */
    @Synchronized
    fun clearAll(context: Context): Int {
        val app = context.applicationContext
        val current = readOrNull(app) ?: return 0
        val dropped = current.pending.size
        if (dropped > 0) {
            write(app, current.copy(pending = emptyList()))
            Log.i(TAG, "queue cleared on disconnect: $dropped write(s) dropped")
        }
        return dropped
    }

    /**
     * Asks for a drain, off the caller's path.
     *
     * The press that queued the write calls this, so an offline thumb is retried
     * as soon as the network is back rather than waiting for the next app start.
     * Cheap when the queue is empty: one status read.
     */
    fun requestDrain(context: Context) {
        val app = context.applicationContext
        if (depth(app) == 0) return
        BackgroundWork.launch {
            runCatchingCancellable {
                BingeCatRepository.getInstance(app).flushPendingFavorites()
            }
        }
    }

    /**
     * The one line COPY DIAGNOSTICS prints for this queue: the leg's park, how
     * many writes are waiting, and the last failure after a give-up.
     */
    fun statusLine(context: Context): String {
        val app = context.applicationContext
        val parkedMs = bingeCatWriteParkMs()
        val park = if (parkedMs > 0L) {
            "parked ${(parkedMs / 60_000L).coerceAtLeast(0L)}min"
        } else {
            "free"
        }
        val tail = failure(app)
            ?.takeIf { it.message.isNotBlank() }
            ?.let {
                val cause = it.cause.takeIf { cause -> cause.isNotBlank() }?.let { cause ->
                    " ($cause)"
                }.orEmpty()
                " · last drain error ${it.message}$cause"
            }
            .orEmpty()
        return "bingecat favorites: $park · queued=${depth(app)}$tail"
    }

    /** The blob for a READ, falling back to the last copy that parsed. */
    private fun read(context: Context): Store =
        readOrNull(context) ?: lastGood[cacheKey(context)] ?: Store()

    /** The blob for a READ-MODIFY-WRITE: null when it exists and will not parse. */
    private fun readOrNull(context: Context): Store? {
        val raw = prefs(context).getString(KEY_QUEUE, null)
        if (raw == null) return Store()
        val parsed = runCatching {
            json.decodeFromString(Store.serializer(), raw)
        }.getOrNull()
        if (parsed == null) {
            Log.w(
                TAG,
                "queue blob will not parse; serving the last good copy and refusing to write " +
                    "over it"
            )
            return null
        }
        lastGood[cacheKey(context)] = parsed
        return parsed
    }

    private fun write(context: Context, store: Store) {
        prefs(context).edit()
            .putString(KEY_QUEUE, json.encodeToString(Store.serializer(), store))
            .apply()
        lastGood[cacheKey(context)] = store
    }

    private fun cacheKey(context: Context): String =
        ProfileStorage.prefsName(context, PREFS_BASE)

    private fun prefs(context: Context) =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
        )

    /** Test hook: forgets the parsed-copy cache and the recorded failure. */
    internal fun resetCacheForTest() {
        lastGood.clear()
    }
}
