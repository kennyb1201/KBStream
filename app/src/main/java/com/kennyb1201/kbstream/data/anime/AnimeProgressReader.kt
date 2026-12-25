package com.kennyb1201.kbstream.data.anime

import android.content.Context
import com.kennyb1201.kbstream.data.mal.MalApiClient
import com.kennyb1201.kbstream.data.mal.MalListRead
import com.kennyb1201.kbstream.data.mal.MalWrites

/**
 * Reads the connected anime tracker legs' progress for one resolved season
 * entry so Detail can show ticks and the eye (spec 2026-12-16, F2.5).
 *
 * One [AnimeProgressEvidence.pairs] set covers the current season: the season
 * entry's progress is within-season. A leg that is not configured contributes
 * nothing and is not "answered"; a leg that answered records the progress it
 * holds. Fails soft: a network or parse failure answers no pairs.
 */
internal data class AnimeProgressEvidence(
    val pairs: Set<Pair<Int, Int>>,
    val configured: Boolean,
    val answered: Boolean
)

internal object AnimeProgressReader {

    suspend fun read(
        context: Context,
        identity: AnimeIdentity,
        title: String?,
        season: Int
    ): AnimeProgressEvidence {
        val wantedSeason = season.coerceAtLeast(1)
        var configured = false
        var answered = false
        var bestProgress = 0

        fun pairsFor(progress: Int): Set<Pair<Int, Int>> =
            (1..progress.coerceAtLeast(0)).map { episode -> wantedSeason to episode }.toSet()

        // AniList
        val anilistId = identity.anilistId
        val anilistUser = AnimeLists.aniListUsername(context)
        if (anilistId != null && !anilistUser.isNullOrBlank()) {
            configured = true
            val progress = runCatching {
                AniListClient.mediaListProgress(anilistUser, anilistId)
            }.getOrNull()
            if (progress != null) {
                answered = true
                if (progress > bestProgress) bestProgress = progress
            }
        }

        // Kitsu
        val kitsuId = identity.kitsuId
        val kitsuUser = AnimeLists.kitsuUsername(context)
        if (!kitsuId.isNullOrBlank() && !kitsuUser.isNullOrBlank()) {
            configured = true
            val progress = runCatching {
                val userId = KitsuClient.userIdByName(kitsuUser)
                if (userId == null) null else KitsuClient.libraryProgress(userId, kitsuId)
            }.getOrNull()
            if (progress != null) {
                answered = true
                if (progress > bestProgress) bestProgress = progress
            }
        }

        // MAL
        val malId = identity.malId
        if (malId != null && MalWrites.connected(context)) {
            configured = true
            val read = runCatching { MalApiClient.myAnimeList(context) }.getOrNull()
            if (read is MalListRead.Ok && read.complete) {
                answered = true
                val progress = read.entries.firstOrNull { row ->
                    row.optJSONObject("node")?.optInt("id", 0) == malId
                }?.optJSONObject("list_status")?.optInt("num_watched_episodes", 0) ?: 0
                if (progress > bestProgress) bestProgress = progress
            }
        }

        return AnimeProgressEvidence(
            pairs = pairsFor(bestProgress),
            configured = configured,
            answered = answered || !configured
        )
    }
}
