package com.kennyb1201.kbstream.data.library

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
import com.kennyb1201.kbstream.data.anime.AniListLibrary
import com.kennyb1201.kbstream.data.anime.AniListWrites
import com.kennyb1201.kbstream.data.kitsu.KitsuLibrary
import com.kennyb1201.kbstream.data.kitsu.KitsuWrites
import com.kennyb1201.kbstream.data.mal.MalApiClient
import com.kennyb1201.kbstream.data.mal.MalStatusRead
import com.kennyb1201.kbstream.data.mal.MalWrites
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.time.Instant
import kotlinx.coroutines.runBlocking

/** One tracker's answer for a title's score (C5). */
data class RemoteRating(
    val score: Int?,
    val updatedAtMs: Long? = null
)

/** The outcome of reconciling local and tracker ratings by stamp. */
sealed interface RatingReconcile {
    data object KeepLocal : RatingReconcile
    data class RemoteWins(val score: Int?, val stampMs: Long) : RatingReconcile
    data object TombstoneWins : RatingReconcile
}

/**
 * C5: conflicts resolve by STAMP, never arrival order, and a local clear
 * tombstone (A1) wins over both sides when it is at least as new.
 */
internal object RatingReconcileRules {
    fun reconcile(
        localScore: Int?,
        localStampMs: Long,
        remote: RemoteRating?,
        tombstoneStampMs: Long
    ): RatingReconcile {
        val remoteStamp = remote?.updatedAtMs ?: return RatingReconcile.KeepLocal
        val newestEntry = maxOf(localStampMs, remoteStamp)
        if (tombstoneStampMs > 0L && tombstoneStampMs >= newestEntry) {
            return RatingReconcile.TombstoneWins
        }
        return if (remoteStamp > localStampMs) {
            RatingReconcile.RemoteWins(remote.score, remoteStamp)
        } else {
            RatingReconcile.KeepLocal
        }
    }
}

/** Bounded, cached storage for read-back answers (C5). */
internal object TrackerRatingReadBackCache {
    private const val PREFS_BASE = "kbstream_tracker_rating_readback"
    private const val MAX_ENTRIES = 200
    private const val TTL_MS = 10L * 60L * 1_000L

    private fun prefs(context: Context) = Prefs.file(
        context.applicationContext,
        ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
    )

    fun cached(context: Context, key: String, nowMs: Long = System.currentTimeMillis()): RemoteRating? {
        val raw = prefs(context).getString(key, null) ?: return null
        val parts = raw.split("|")
        if (parts.size < 3) return null
        val readAt = parts[2].toLongOrNull() ?: return null
        if (nowMs - readAt > TTL_MS) return null
        val score = parts[0].toIntOrNull()
        val stamp = parts[1].toLongOrNull()
        return RemoteRating(score, stamp)
    }

    fun remember(context: Context, key: String, rating: RemoteRating, nowMs: Long = System.currentTimeMillis()) {
        val prefs = prefs(context)
        val all = prefs.all.keys.filter { it != key }
        if (all.size >= MAX_ENTRIES) {
            prefs.edit().remove(all.first()).apply()
        }
        prefs.edit()
            .putString(key, "${rating.score ?: ""}|${rating.updatedAtMs ?: 0L}|$nowMs")
            .apply()
    }
}

/**
 * C5: bounded, cached read-back reconciliation.
 *
 * On connect and on Detail open this reads the title's score from connected
 * legs, then applies [RatingReconcileRules] so a newer tracker stamp wins over a
 * stale local one while local tombstones still win both.
 */
internal object TrackerRatingReadBack {
    private const val TAG = "RATING_READBACK"
    private const val CONNECT_BOUND = 10

    fun reconcileOnConnect(context: Context, tracker: TasteRatingTracker) {
        val app = context.applicationContext
        val profileId = ProfileStorage.activeProfileId(app)
        if (!TrackerBackfillStore.allowsDrain(app, tracker, profileId)) return
        val recent = TasteSignals.entries.value.take(CONNECT_BOUND)
        if (recent.isEmpty()) return
        BackgroundWork.launch {
            runCatching {
                recent.forEach { entry ->
                    if (isAnimeTracker(tracker) && !entry.isAnime) return@forEach
                    reconcileEntry(
                        context = app,
                        tracker = tracker,
                        title = entry.title,
                        mediaType = entry.mediaType,
                        year = entry.year,
                        ids = entry.keys,
                        isAnime = entry.isAnime
                    )
                }
            }.onFailure { error ->
                Log.w(TAG, "connect read-back failed: ${error.javaClass.simpleName}")
            }
        }
    }

    suspend fun reconcileTitle(
        context: Context,
        title: String,
        mediaType: String,
        year: Int?,
        ids: List<String>,
        isAnime: Boolean
    ) {
        val app = context.applicationContext
        val profileId = ProfileStorage.activeProfileId(app)
        TasteRatingTracker.entries.forEach { tracker ->
            if (isAnimeTracker(tracker) && !isAnime) return@forEach
            if (!TrackerBackfillStore.allowsDrain(app, tracker, profileId)) return@forEach
            reconcileEntry(app, tracker, title, mediaType, year, ids, isAnime)
        }
    }

    private fun isAnimeTracker(tracker: TasteRatingTracker): Boolean =
        tracker == TasteRatingTracker.KITSU ||
            tracker == TasteRatingTracker.ANILIST ||
            tracker == TasteRatingTracker.MAL

    private suspend fun reconcileEntry(
        context: Context,
        tracker: TasteRatingTracker,
        title: String,
        mediaType: String,
        year: Int?,
        ids: List<String>,
        isAnime: Boolean
    ) {
        val key = "${tracker.name}|$mediaType|${title.lowercase()}|${year ?: ""}"
        val cached = TrackerRatingReadBackCache.cached(context, key)
        val remote = cached ?: readRemote(context, tracker, title, mediaType, year) ?: return
        if (cached == null) TrackerRatingReadBackCache.remember(context, key, remote)
        TasteSignals.applyReconciledRating(
            context = context,
            mediaType = mediaType,
            title = title,
            year = year,
            ids = ids,
            remote = remote
        )
    }

    private suspend fun readRemote(
        context: Context,
        tracker: TasteRatingTracker,
        title: String,
        mediaType: String,
        year: Int?
    ): RemoteRating? {
        return when (tracker) {
            TasteRatingTracker.ANILIST -> {
                if (!AniListWrites.connected(context)) return null
                val mediaId = AnimeIdHub.resolve(title, mediaType = mediaType, year = year).anilistId ?: return null
                AniListLibrary.readRating(context, mediaId)
            }
            TasteRatingTracker.KITSU -> {
                if (!KitsuWrites.connected(context)) return null
                val kitsuId = AnimeIdHub.resolve(title, mediaType = mediaType, year = year).kitsuId ?: return null
                KitsuLibrary.readRating(context, kitsuId)
            }
            TasteRatingTracker.MAL -> {
                if (!MalWrites.connected(context)) return null
                val malId = AnimeIdHub.resolve(title, mediaType = mediaType, year = year).malId ?: return null
                when (val status = MalApiClient.listStatus(context, malId)) {
                    is MalStatusRead.Found -> RemoteRating(
                        score = status.score?.coerceIn(1, 10),
                        updatedAtMs = status.updatedAt?.let { parseIsoMs(it) }
                    )
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun parseIsoMs(raw: String): Long? = runCatching {
        Instant.parse(raw).toEpochMilli()
    }.getOrNull() ?: runCatching {
        java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
    }.getOrNull()
}
