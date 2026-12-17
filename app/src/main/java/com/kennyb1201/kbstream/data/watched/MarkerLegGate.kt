package com.kennyb1201.kbstream.data.watched

import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * The marker cold-start fence (spec 2026-12-16).
 *
 * A leg that did not answer contributes nothing. A clear may persist only
 * when every configured leg that could prove the title answered, and no stale
 * answer is older than the positive proof it would erase. Positives always
 * persist.
 */
internal enum class MarkerLeg(val id: String) {
    SIMKL_MOVIES("simkl"),
    SIMKL_SHOWS("simkl"),
    MDBLIST("mdblist"),
    TRAKT("trakt")
}

internal data class MarkerLegAnswer(
    val leg: MarkerLeg,
    val configured: Boolean,
    val answered: Boolean,
    val stale: Boolean = false,
    val answerAtMs: Long = 0L,
    val reason: String? = null,
    val movieKeys: Int = 0,
    val showKeys: Int = 0,
    val episodeKeys: Int = 0
) {
    companion object {
        fun unconfigured(leg: MarkerLeg): MarkerLegAnswer =
            MarkerLegAnswer(leg = leg, configured = false, answered = false, reason = "unconfigured")

        fun notAnswered(leg: MarkerLeg, reason: String): MarkerLegAnswer =
            MarkerLegAnswer(leg = leg, configured = true, answered = false, reason = reason)

        fun answered(
            leg: MarkerLeg,
            atMs: Long,
            stale: Boolean = false,
            movieKeys: Int = 0,
            showKeys: Int = 0,
            episodeKeys: Int = 0
        ): MarkerLegAnswer =
            MarkerLegAnswer(
                leg = leg,
                configured = true,
                answered = true,
                stale = stale,
                answerAtMs = atMs,
                movieKeys = movieKeys,
                showKeys = showKeys,
                episodeKeys = episodeKeys
            )
    }
}

internal data class MarkerLegSnapshot(
    val legs: List<MarkerLegAnswer>,
    val held: Int = 0,
    val atMs: Long = 0L
)

internal object MarkerLegGate {

    private const val MOVIE_MEDIA = "movie"

    fun applicable(mediaType: String, legs: List<MarkerLegAnswer>): List<MarkerLegAnswer> {
        val movie = mediaType == MOVIE_MEDIA
        return legs.filter { answer ->
            when (answer.leg) {
                MarkerLeg.SIMKL_MOVIES -> movie
                MarkerLeg.SIMKL_SHOWS -> !movie
                MarkerLeg.MDBLIST, MarkerLeg.TRAKT -> true
            }
        }
    }

    /** True when a resolved clear may be written for [mediaType]. */
    fun clearAllowed(
        mediaType: String,
        legs: List<MarkerLegAnswer>,
        existingPositiveAtMs: Long
    ): Boolean {
        val configured = applicable(mediaType, legs).filter { it.configured }
        if (configured.any { !it.answered }) return false
        if (existingPositiveAtMs <= 0L) return true
        // A stale answer (or an answer minted before the proof) may not lower
        // a fresher positive. Explicit unmark does not come through here.
        if (configured.any { it.stale && existingPositiveAtMs >= it.answerAtMs }) return false
        if (configured.any { it.answerAtMs > 0L && it.answerAtMs < existingPositiveAtMs }) return false
        return true
    }

    fun shouldPersist(
        entity: WatchedStatusEntity,
        existingPositiveAtMs: Long,
        legs: List<MarkerLegAnswer>
    ): Boolean {
        val positive = entity.isWatched || entity.isPartiallyWatched
        if (positive) return true
        return clearAllowed(entity.mediaType, legs, existingPositiveAtMs)
    }

    fun isPositive(entity: WatchedStatusEntity): Boolean =
        entity.isWatched || entity.isPartiallyWatched

    fun isPositive(isWatched: Boolean, isPartiallyWatched: Boolean): Boolean =
        isWatched || isPartiallyWatched

    fun formatAge(ageMs: Long): String {
        val minutes = max(0L, ageMs) / 60_000L
        return when {
            minutes < 60L -> "${minutes}m"
            minutes < 48L * 60L -> "${minutes / 60L}h${minutes % 60L}m"
            else -> "${minutes / (24L * 60L)}d${(minutes % (24L * 60L)) / 60L}h"
        }
    }
}

/**
 * In-process last marker-leg outcomes per profile, read by Diagnostics.
 * One snapshot per preload; it contains no titles, ids or tokens.
 */
internal object MarkerLegRegistry {

    private val snapshots = ConcurrentHashMap<String, MarkerLegSnapshot>()

    fun record(profileId: String, snapshot: MarkerLegSnapshot) {
        snapshots[profileId] = snapshot
    }

    fun snapshot(profileId: String): MarkerLegSnapshot? = snapshots[profileId]
}
