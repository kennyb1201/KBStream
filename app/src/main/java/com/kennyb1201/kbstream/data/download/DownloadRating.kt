package com.kennyb1201.kbstream.data.download

import android.content.Context
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.certificationUsOnly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What one rating lookup found.
 *
 * [checked] separates "the title was read and has no US rating" (rating null,
 * checked true) from "the lookup could not be made" (checked false), so a
 * legacy record stays eligible for its one re-resolution while a genuinely
 * unrated title is not looked up forever.
 */
internal data class DownloadRatingLookup(
    val checked: Boolean,
    val rating: String?
)

/**
 * Resolves a download's US certification through the same enriched-detail
 * cache the kids ceiling already uses (Batch B2).
 *
 * The record keeps the answer so list, badge and play can re-gate offline later
 * without another network call. Both timeouts are bounded because this runs on
 * an enqueue/retry path the viewer is waiting on.
 */
internal object DownloadRating {

    private const val RESOLVE_TIMEOUT_MS = 3_000L
    private const val FETCH_TIMEOUT_MS = 5_000L

    suspend fun resolve(
        context: Context,
        mediaKey: String,
        parentType: String
    ): DownloadRatingLookup {
        val normalized = parentType.trim().lowercase()
        val isSeries = normalized == "series" || normalized == "show" ||
            normalized == "tv" || normalized.startsWith("anime")
        val type = if (isSeries) "series" else "movie"
        val repo = TmdbRepository.getInstance(context.applicationContext)
        val rawId = mediaKey.trim()
        var tmdbId = ImageOverrides.tmdbIdOf(rawId)
        if (tmdbId == null && rawId.startsWith("tt")) {
            tmdbId = try {
                withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { repo.resolveTmdbId(rawId, type) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        if (tmdbId == null) return DownloadRatingLookup(checked = false, rating = null)
        val detail = try {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                repo.fetchEnrichedMetaCached(imdbId = "tmdb:$tmdbId", type = type)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return DownloadRatingLookup(checked = false, rating = null)
        val rating = detail.certificationUsOnly(
            isMovie = !isSeries,
            region = repo.currentRegion()
        )
        return DownloadRatingLookup(checked = true, rating = rating)
    }
}
