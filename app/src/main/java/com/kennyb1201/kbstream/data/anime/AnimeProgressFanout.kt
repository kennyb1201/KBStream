package com.kennyb1201.kbstream.data.anime

import android.content.Context
import com.kennyb1201.kbstream.data.kitsu.KitsuWrites
import com.kennyb1201.kbstream.data.mal.MalWrites

/**
 * Manual mark/unmark fan-out to AniList, Kitsu and MAL (spec 2026-12-16, F2.4).
 *
 * Playback-only writes used to be the only path; these three writes go through
 * the same durable progress queue as playback, so a manual Detail or picker mark
 * and a finished episode agree on the same entry and season.
 */
internal object AnimeProgressFanout {

    suspend fun recordEpisodes(
        context: Context,
        showTitle: String,
        season: Int,
        episodes: List<Int>,
        isAnime: Boolean,
        sessionProfileId: String? = null
    ) {
        if (!isAnime) return
        val title = showTitle.trim()
        if (title.isEmpty() || season < 1) return
        val progress = episodes.filter { it > 0 }.maxOrNull() ?: return
        runCatching {
            AniListWrites.markEpisodeWatched(
                context = context,
                showTitle = title,
                episode = progress,
                sessionProfileId = sessionProfileId,
                season = season
            )
        }
        runCatching {
            KitsuWrites.markEpisodeWatched(
                context = context,
                showTitle = title,
                episode = progress,
                sessionProfileId = sessionProfileId,
                season = season
            )
        }
        runCatching {
            MalWrites.markEpisodeWatched(
                context = context,
                showTitle = title,
                episode = progress,
                sessionProfileId = sessionProfileId,
                season = season
            )
        }
    }

    suspend fun removeEpisodes(
        context: Context,
        showTitle: String,
        season: Int,
        remainingProgress: Int,
        isAnime: Boolean,
        sessionProfileId: String? = null
    ) {
        if (!isAnime) return
        val title = showTitle.trim()
        if (title.isEmpty() || season < 1) return
        val remaining = remainingProgress.coerceAtLeast(0)
        runCatching {
            AniListWrites.markProgressRemoved(
                context = context,
                showTitle = title,
                season = season,
                remainingProgress = remaining,
                sessionProfileId = sessionProfileId
            )
        }
        runCatching {
            KitsuWrites.markProgressRemoved(
                context = context,
                showTitle = title,
                season = season,
                remainingProgress = remaining,
                sessionProfileId = sessionProfileId
            )
        }
        runCatching {
            MalWrites.markProgressRemoved(
                context = context,
                showTitle = title,
                season = season,
                remainingProgress = remaining,
                sessionProfileId = sessionProfileId
            )
        }
    }
}
