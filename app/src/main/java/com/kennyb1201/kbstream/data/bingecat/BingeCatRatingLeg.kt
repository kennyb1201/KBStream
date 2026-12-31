package com.kennyb1201.kbstream.data.bingecat

import android.content.Context
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.library.TasteRatingMapping
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * C3: provenance for BingeCat favorites this app set from a rating or thumb.
 * A favorite set on BingeCat itself is never stripped by a clear-all.
 */
object BingeCatFavoriteProvenance {
    private const val PREFS_BASE = "kbstream_bingecat_favorite_ownership"

    private fun prefs(context: Context) = Prefs.file(
        context.applicationContext,
        ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
    )

    private fun key(mappedProfileId: Long, mediaType: String, imdbId: String?, tmdbId: Int?): String =
        "$mappedProfileId|${BingeCatFavoritesQueueRules.key(mediaType, imdbId, tmdbId)}"

    fun markAppSet(
        context: Context,
        mappedProfileId: Long,
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?
    ) {
        prefs(context).edit()
            .putBoolean(key(mappedProfileId, mediaType, imdbId, tmdbId), true)
            .apply()
    }

    fun isAppSet(
        context: Context,
        mappedProfileId: Long,
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?
    ): Boolean = prefs(context).getBoolean(key(mappedProfileId, mediaType, imdbId, tmdbId), false)

    fun clear(
        context: Context,
        mappedProfileId: Long,
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?
    ) {
        prefs(context).edit().remove(key(mappedProfileId, mediaType, imdbId, tmdbId)).apply()
    }
}

/**
 * C3: the BingeCat numeric leg.
 *
 * Rules: rate >= 7 favorites, <= 3 or clear unfavorites, matching the thumbs.
 * A removal only runs for favorites this app owns (provenance), so a title
 * favorited on BingeCat itself survives a clear-all.
 */
internal object BingeCatRatingLeg {

    fun onRating(
        context: Context,
        mediaType: String?,
        title: String?,
        ids: List<String?>,
        rating: Int?
    ) {
        val identity = identityOf(mediaType, ids) ?: return
        val app = context.applicationContext
        val repository = BingeCatRepository.getInstance(app)
        if (!repository.canFavorite()) return
        val mapped = repository.mappedProfileId() ?: return
        val favorited = repository.favoritesContains(
            identity.mediaType, identity.imdbId, identity.tmdbId
        )
        val appOwned = BingeCatFavoriteProvenance.isAppSet(
            app, mapped, identity.mediaType, identity.imdbId, identity.tmdbId
        )
        val wantsFavorite = rating != null && rating >= 7
        val wantsUnfavorite = rating == null || rating <= 3
        val leg = when {
            wantsFavorite && !favorited -> BingeCatFavoriteRules.Leg.ADD
            wantsUnfavorite && favorited && appOwned -> BingeCatFavoriteRules.Leg.REMOVE
            else -> BingeCatFavoriteRules.Leg.NONE
        }
        if (leg == BingeCatFavoriteRules.Leg.NONE) return
        repository.invalidateFavoritesRead()
        BackgroundWork.launch {
            runCatchingCancellable {
                when (leg) {
                    BingeCatFavoriteRules.Leg.ADD -> {
                        val landed = repository.addToFavorites(
                            isMovie = identity.isMovie,
                            imdbId = identity.imdbId,
                            tmdbId = identity.tmdbId,
                            title = title
                        )
                        if (landed) {
                            BingeCatFavoriteProvenance.markAppSet(
                                app, mapped, identity.mediaType, identity.imdbId, identity.tmdbId
                            )
                        } else {
                            BingeCatFavoritesQueue.enqueue(
                                context = app,
                                mappedProfileId = mapped,
                                direction = BingeCatFavoriteDirection.ADD,
                                mediaType = identity.mediaType,
                                isMovie = identity.isMovie,
                                imdbId = identity.imdbId,
                                tmdbId = identity.tmdbId,
                                title = title
                            )
                            BingeCatFavoriteProvenance.markAppSet(
                                app, mapped, identity.mediaType, identity.imdbId, identity.tmdbId
                            )
                            BingeCatFavoritesQueue.requestDrain(app)
                        }
                    }
                    BingeCatFavoriteRules.Leg.REMOVE -> {
                        val landed = repository.removeFromFavorites(
                            isMovie = identity.isMovie,
                            imdbId = identity.imdbId,
                            tmdbId = identity.tmdbId,
                            title = title
                        )
                        BingeCatFavoriteProvenance.clear(
                            app, mapped, identity.mediaType, identity.imdbId, identity.tmdbId
                        )
                        if (!landed) {
                            BingeCatFavoritesQueue.enqueue(
                                context = app,
                                mappedProfileId = mapped,
                                direction = BingeCatFavoriteDirection.REMOVE,
                                mediaType = identity.mediaType,
                                isMovie = identity.isMovie,
                                imdbId = identity.imdbId,
                                tmdbId = identity.tmdbId,
                                title = title
                            )
                            BingeCatFavoritesQueue.requestDrain(app)
                        }
                    }
                    BingeCatFavoriteRules.Leg.NONE -> Unit
                }
            }
        }
    }

    /** Clear-all: only favorites this app set from a rating/thumb are removed. */
    fun onSignalsCleared(context: Context, removed: List<TasteSignals.Entry>) {
        removed.forEach { entry ->
            val ids = listOfNotNull(
                TasteRatingMapping.imdbIdOf(entry.keys),
                TasteRatingMapping.tmdbIdOf(entry.keys)?.let { "tmdb:$it" }
            )
            onRating(context, entry.mediaType, entry.title, ids, null)
        }
    }

    private data class Identity(
        val mediaType: String,
        val isMovie: Boolean,
        val imdbId: String?,
        val tmdbId: Int?
    )

    private fun identityOf(mediaType: String?, ids: List<String?>): Identity? {
        val type = mediaType?.trim()?.lowercase()
        if (type.isNullOrBlank()) return null
        val imdb = ids.firstNotNullOfOrNull { raw ->
            raw?.trim()?.takeIf { it.startsWith("tt") && it.length > 2 }
        }
        val tmdb = ids.firstNotNullOfOrNull { raw ->
            raw?.trim()
                ?.takeIf { it.startsWith("tmdb:") }
                ?.removePrefix("tmdb:")
                ?.toIntOrNull()
                ?.takeIf { it > 0 }
        }
        if (imdb == null && tmdb == null) return null
        return Identity(
            mediaType = type,
            isMovie = type !in setOf("tv", "series"),
            imdbId = imdb,
            tmdbId = tmdb
        )
    }
}
