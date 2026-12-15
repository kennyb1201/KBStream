package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.reporting.TvdbTrace
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/**
 * Ties the TVDB client to the store: what the picker may offer, what is chosen,
 * and the built catalogue the read paths resolve through (spec 2026-11-13).
 *
 * Every call here is on demand - the picker asks, the viewer picks, and the join
 * is built then. Nothing sweeps the library, nothing runs in the background, and
 * a show that never opens its Detail screen is never mentioned to TVDB.
 *
 * Fail-soft is the shape of the whole object: no key, no tvdb id, a refused
 * login, a transport failure or an empty answer all end in "no orders" or
 * "nothing changed", and the app behaves exactly as it did before this feature
 * (F4). The one thing a failure never does is overwrite a good catalogue, so an
 * outage degrades to the numbers that were already on screen rather than to
 * aired order silently.
 */
internal object TvdbOrderRepository {

    private const val TAG = "TvdbOrders"

    /**
     * The orders the picker may show for this show, aired order first.
     *
     * Empty means "no picker": the build has no key, the show has no TVDB id, the
     * series lists no alternate order, or TVDB could not be asked. All four are
     * the same to the viewer on purpose (F4).
     */
    suspend fun options(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?
    ): List<TvdbOrderOption> = lookup(context, stableShowId, tvdbId).options

    /**
     * [options] plus the reason it answered what it did, and one diagnostics line
     * per call (spec 2026-12-14, F0).
     *
     * The line is the point. Fail-soft made "no key", "no tvdb id", "login
     * refused", "parked", "parked by a recent failure" and "this show has one
     * order" one indistinguishable nothing, so the picker could be dead for a
     * month with no evidence in a paste. It names the leg and never a value.
     */
    suspend fun lookup(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        background: Boolean = false
    ): OrdersLookup {
        val configured = TvdbConfig.isConfigured(context)
        val leg = if (TvdbConfig.credentials(context).isUser) "user" else "builtin"
        val id = tvdbId?.takeIf { it > 0 }
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() }

        val result = when {
            !configured -> OrdersLookup(emptyList(), false, "no-key")
            id == null || key == null -> OrdersLookup(emptyList(), true, "no-id")
            else -> read(context, key, id, background)
        }
        val line = "tvdb.orders configured=${if (result.configured) "yes" else "no"} " +
            "key=$leg tvdbId=${id ?: "none"} options=${result.options.size} " +
            "reason=${result.reason}"
        Log.i(TAG, line)
        // The same line into the ring COPY DIAGNOSTICS reads: logcat is not in a
        // paste and the TV has no adb behind it (F0, follow-up 3).
        TvdbTrace.note(line)
        return result
    }

    /**
     * The read behind [lookup], with the failure legs kept apart.
     *
     * A park is NOT recorded as a failure: it is rate limiting, and remembering
     * it would keep the show hidden past the window it is waiting for.
     */
    private suspend fun read(
        context: Context,
        key: String,
        id: Int,
        background: Boolean = false
    ): OrdersLookup {
        TvdbOrderStore.putTvdbId(context, key, id)
        val cached = TvdbOrderStore.seasonTypes(context, key)
        val types: List<TvdbSeasonType> = if (cached != null) {
            cached
        } else {
            if (TvdbOrderStore.recentlyFailed(context, key)) {
                return OrdersLookup(emptyList(), true, "recently-failed")
            }
            val answer = if (background) {
                TvdbApiClient.seasonTypesRead(context, id, background = true)
            } else {
                TvdbApiClient.seasonTypesRead(context, id)
            }
            when (answer) {
                is TvdbApiClient.SeasonTypesRead.Ok -> {
                    TvdbOrderStore.clearFailed(context, key)
                    TvdbOrderStore.putSeasonTypes(context, key, answer.types)
                    answer.types
                }
                is TvdbApiClient.SeasonTypesRead.LoginFailed -> {
                    TvdbOrderStore.markFailed(context, key)
                    return OrdersLookup(emptyList(), true, "login-failed-http-${answer.code}")
                }
                TvdbApiClient.SeasonTypesRead.Parked ->
                    return OrdersLookup(emptyList(), true, "parked")
                TvdbApiClient.SeasonTypesRead.Yielded ->
                    return OrdersLookup(emptyList(), true, "yielded")
                is TvdbApiClient.SeasonTypesRead.Http -> {
                    TvdbOrderStore.markFailed(context, key)
                    return OrdersLookup(emptyList(), true, "http-${answer.code}")
                }
            }
        }

        val options = TvdbOrders.options(types)
        // One row - the aired order - is not a choice. A show with no alternate
        // order gets NO picker (S2), not a menu with one item.
        return if (options.size > 1) {
            OrdersLookup(options, true, "ok")
        } else {
            OrdersLookup(emptyList(), true, "single-order")
        }
    }

    /** The chosen season type for this show, or null for the aired order. */
    fun chosen(context: Context?, stableShowId: String?): String? =
        TvdbOrderStore.chosen(context, stableShowId)

    /**
     * Stores [seasonType] for this show and rebuilds the join.
     *
     * Returns true when the choice is in effect. A null/blank type means the
     * aired order, which always succeeds; an alternate order only takes effect
     * once its episodes have arrived AND joined to at least one TMDB episode -
     * a response that could not be joined would renumber nothing, and storing it
     * would leave the picker claiming a choice the screens do not reflect.
     */
    suspend fun select(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        tmdbId: Int?,
        seasons: List<Int>,
        seasonType: String?
    ): Boolean {
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val normalised = TvdbOrders.normalise(seasonType)
        if (normalised == null) {
            TvdbOrderStore.setChosen(context, key, null)
            return true
        }
        val id = tvdbId?.takeIf { it > 0 } ?: return false

        val catalogue = build(context, key, id, tmdbId, seasons, normalised) ?: return false
        if (!catalogue.mapsAnything) {
            Log.i(TAG, "order '$normalised' joined nothing to TMDB; keeping the aired order")
            return false
        }

        TvdbOrderStore.setChosen(context, key, normalised)
        TvdbOrderStore.putCatalogue(context, key, catalogue)
        TvdbOrderStore.putTvdbId(context, key, id)
        TvdbOrderStore.clearFailed(context, key)
        return true
    }

    /**
     * Makes sure a chosen order still has a usable join, rebuilding it when the
     * cache has aged out.
     *
     * Called when a Detail screen opens a show that already has a choice: the
     * screens must not depend on the viewer re-picking the order for a week-old
     * cache to refresh. A failure here leaves whatever was cached in place.
     */
    suspend fun ensureCatalogue(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        tmdbId: Int?,
        seasons: List<Int>,
        background: Boolean = false
    ) {
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val chosen = TvdbOrderStore.chosen(context, key) ?: return
        if (TvdbOrderStore.catalogue(context, key) != null) return
        val id = tvdbId?.takeIf { it > 0 } ?: return
        build(context, key, id, tmdbId, seasons, chosen, background)?.let { catalogue ->
            if (catalogue.mapsAnything) TvdbOrderStore.putCatalogue(context, key, catalogue)
            if (catalogue.mapsAnything) TvdbOrderStore.putTvdbId(context, key, id)
        }
    }

    /**
     * Background prefetch for one Continue Watching show (spec 2026-12-14, F6).
     *
     * Warms seasonTypes and, where an order is chosen, its catalogue so Detail
     * opens with the order already applied. Called only by the verified-user-key
     * prefetch; the API client's gate makes it yield to any foreground call.
     */
    suspend fun prefetch(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        tmdbId: Int?,
        seasons: List<Int>,
        background: Boolean = true
    ): Boolean {
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val id = tvdbId?.takeIf { it > 0 } ?: return false
        if (!TvdbConfig.isConfigured(context) || TvdbConfig.credentials(context).leg != TvdbKeyLeg.USER) {
            return false
        }
        val types = TvdbOrderStore.seasonTypes(context, key) ?: run {
            val result = lookup(context, key, id, background)
            if (result.reason == "yielded") return false
            TvdbOrderStore.seasonTypes(context, key)
        }
        if (types == null) return false
        val chosen = TvdbOrderStore.chosen(context, key) ?: return true
        if (TvdbOrderStore.catalogue(context, key) != null) return true
        build(context, key, id, tmdbId, seasons, chosen, background)?.let { catalogue ->
            if (catalogue.mapsAnything) {
                TvdbOrderStore.putCatalogue(context, key, catalogue)
                TvdbOrderStore.putTvdbId(context, key, id)
            }
        }
        return true
    }

    // ── Building ──────────────────────────────────────────────────────────

    /**
     * Fetch one order's episodes and join them to this show's TMDB episodes.
     *
     * The TMDB side is read through [TmdbRepository.lookupSeasonEpisodes] - the
     * plain, uncached season read - rather than the app's season reader, because
     * that reader is the thing this join is FOR: asking it here would hand back
     * rows already carrying the previous order's display numbers.
     */
    private suspend fun build(
        context: Context,
        key: String,
        tvdbId: Int,
        tmdbId: Int?,
        seasons: List<Int>,
        seasonType: String,
        background: Boolean = false
    ): TvdbCatalogue? {
        if (seasons.isEmpty()) return null

        val read = if (background) {
            TvdbApiClient.seriesEpisodes(context, tvdbId, seasonType, background = true)
        } else {
            TvdbApiClient.seriesEpisodes(context, tvdbId, seasonType)
        }
        when (read) {
            is TvdbEpisodesRead.Ok -> Unit
            TvdbEpisodesRead.Empty -> {
                // The invalid-type trap: an empty 200 is not "this order has no
                // episodes", and it must not renumber, hide or delete anything.
                Log.i(TAG, "TVDB answered no episodes for '$seasonType'; refusing to renumber")
                return null
            }
            TvdbEpisodesRead.Parked -> return null
            TvdbEpisodesRead.Yielded -> return null
            TvdbEpisodesRead.NotConfigured -> return null
            is TvdbEpisodesRead.Failed -> {
                Log.w(TAG, "TVDB episodes failed: ${read.reason}")
                return null
            }
        }
        val orderEpisodes = (read as TvdbEpisodesRead.Ok).episodes
        if (orderEpisodes.isEmpty()) return null

        val id = tmdbId?.takeIf { it > 0 } ?: return null
        val tmdb = TmdbRepository.getInstance(context)
        val tmdbEpisodes = ArrayList<TvdbTmdbEpisode>()
        seasons.filter { it >= 0 }.distinct().forEach { season ->
            val episodes = tmdb.lookupSeasonEpisodes(id, season) ?: return@forEach
            episodes.forEach { episode ->
                val number = episode.episodeNumber
                if (number <= 0) return@forEach
                tmdbEpisodes += TvdbTmdbEpisode(
                    season = season,
                    episode = number,
                    airDate = episode.airDate
                )
            }
        }
        if (tmdbEpisodes.isEmpty()) return null

        return TvdbOrders.catalogue(
            seasonType = seasonType,
            orderEpisodes = orderEpisodes,
            tmdbEpisodes = tmdbEpisodes
        )
    }
}

/**
 * What one picker lookup found, and why (spec 2026-12-14, F0).
 *
 * [reason] is the diagnostics word, one of `ok`, `no-key`, `no-id`,
 * `login-failed-http-<code>`, `http-<code>`, `parked`, `recently-failed` or
 * `single-order`. It never carries a key, a PIN or a URL.
 */
internal data class OrdersLookup(
    val options: List<TvdbOrderOption>,
    val configured: Boolean,
    val reason: String
)
