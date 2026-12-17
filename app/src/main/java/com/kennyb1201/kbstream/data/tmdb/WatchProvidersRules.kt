package com.kennyb1201.kbstream.data.tmdb

import com.squareup.moshi.JsonClass
import java.util.Locale
import kotlin.jvm.Volatile

/** The trimmed, display-ready watch availability for one title and region. */
@JsonClass(generateAdapter = true)
data class WatchProviders(
    val region: String = WATCH_PROVIDERS_DEFAULT_REGION,
    val link: String? = null,
    val stream: List<TmdbWatchProviderEntry> = emptyList(),
    val rent: List<TmdbWatchProviderEntry> = emptyList(),
    val buy: List<TmdbWatchProviderEntry> = emptyList()
) {
    /** No category has a provider: there is no cluster to paint. */
    fun isEmpty(): Boolean = stream.isEmpty() && rent.isEmpty() && buy.isEmpty()

    fun hasProviders(): Boolean = !isEmpty()
}

/** One logo row after the cluster cap, with the number hidden behind +N. */
data class WatchProviderLogoGroup(
    val logos: List<TmdbWatchProviderEntry>,
    val more: Int
)

internal const val WATCH_PROVIDERS_DEFAULT_REGION = "US"
internal const val WATCH_PROVIDERS_TV_MAX_LOGOS = 6
internal const val WATCH_PROVIDERS_PHONE_MAX_LOGOS = 4
internal const val WATCH_PROVIDERS_TTL_MS = 7L * 24L * 60L * 60L * 1000L
internal const val WATCH_PROVIDERS_EMPTY_TTL_MS = 24L * 60L * 60L * 1000L

/** Exact attribution copy. The region is the region the cluster actually shows. */
internal fun watchProvidersAttribution(region: String): String =
    "Streaming data provided by JustWatch · ${normalizeWatchRegion(region)}"

/** Normalizes a locale/API region to an upper-case ISO country code, fallback US. */
internal fun normalizeWatchRegion(raw: String?): String {
    val code = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
    return if (code.length == 2 && code.all { it in 'A'..'Z' }) {
        code
    } else {
        WATCH_PROVIDERS_DEFAULT_REGION
    }
}

/** The device locale's country, fallback US. No region picker this round. */
internal fun deviceWatchRegion(locale: Locale = Locale.getDefault()): String =
    normalizeWatchRegion(locale.country)

/**
 * Trims TMDB's all-countries watch-providers blob to [requestedRegion].
 *
 * If the requested country has no providers, falls back to the US entry and
 * returns `region = "US"` so the attribution names what is actually shown.
 * Only the chosen country's categories survive; malformed/empty entries are
 * skipped without throwing.
 */
internal fun trimWatchProviders(
    response: TmdbWatchProvidersResponse?,
    requestedRegion: String
): WatchProviders {
    val requested = normalizeWatchRegion(requestedRegion)
    val results = response?.results.orEmpty()
    fun entryFor(code: String): Pair<String, TmdbWatchProviderRegion>? {
        val exact = results.entries.firstOrNull { it.key.equals(code, ignoreCase = true) }
            ?: return null
        val value = exact.value ?: return null
        return exact.key.uppercase(Locale.ROOT) to value
    }
    val chosen = entryFor(requested)
        ?.let { (code, entry) -> trimRegion(entry, code) }
        ?.takeIf { it.hasProviders() }
        ?: if (requested != WATCH_PROVIDERS_DEFAULT_REGION) {
            entryFor(WATCH_PROVIDERS_DEFAULT_REGION)
                ?.let { (code, entry) -> trimRegion(entry, code) }
                ?.takeIf { it.hasProviders() }
        } else {
            null
        }
    return chosen ?: WatchProviders(region = requested)
}

/** Alias used by callers/tests that describe the parse step. */
internal fun parseWatchProviders(
    response: TmdbWatchProvidersResponse?,
    requestedRegion: String
): WatchProviders = trimWatchProviders(response, requestedRegion)

private fun trimRegion(entry: TmdbWatchProviderRegion, region: String): WatchProviders {
    val usedIds = HashSet<Int>()
    val stream = pickProviders(
        listOf(entry.flatrate.orEmpty(), entry.free.orEmpty(), entry.ads.orEmpty()).flatten(),
        usedIds
    )
    val rent = pickProviders(entry.rent.orEmpty(), usedIds)
    val buy = pickProviders(entry.buy.orEmpty(), usedIds)
    return WatchProviders(
        region = region,
        link = entry.link?.trim()?.takeIf { it.isNotBlank() },
        stream = stream,
        rent = rent,
        buy = buy
    )
}

private fun pickProviders(
    entries: List<TmdbWatchProviderEntry?>,
    usedIds: MutableSet<Int>
): List<TmdbWatchProviderEntry> {
    val picked = LinkedHashMap<Int, TmdbWatchProviderEntry>()
    entries.forEach { entry ->
        if (entry == null) return@forEach
        val id = entry.providerId
        val name = entry.providerName?.trim().orEmpty()
        if (id <= 0 || name.isBlank()) return@forEach
        if (id in usedIds || picked.containsKey(id)) return@forEach
        picked[id] = entry.copy(providerName = name)
    }
    usedIds.addAll(picked.keys)
    return picked.values.sortedWith(
        compareBy<TmdbWatchProviderEntry> { it.displayPriority }
            .thenBy { it.providerName.orEmpty().lowercase(Locale.ROOT) }
    )
}

/** Kids profiles keep Stream only: no Rent/Buy purchase prompts. */
internal fun WatchProviders.forKids(): WatchProviders =
    copy(rent = emptyList(), buy = emptyList())

/**
 * Merged logo order for the top-right cluster (spec 2026-12-17, F1): stream
 * providers first, then rent-only, then buy-only. Trim already removes a
 * provider that appears in more than one category; the distinctBy keeps that
 * invariant for any caller that constructs [WatchProviders] directly.
 */
internal fun WatchProviders.mergedLogoEntries(): List<TmdbWatchProviderEntry> =
    (stream + rent + buy).distinctBy { it.providerId }

/** Caps one logo list at [limit] logos and reports how many were hidden. */
internal fun watchProviderLogoGroup(
    entries: List<TmdbWatchProviderEntry>,
    limit: Int = WATCH_PROVIDERS_TV_MAX_LOGOS
): WatchProviderLogoGroup {
    if (limit <= 0) return WatchProviderLogoGroup(emptyList(), entries.size)
    return WatchProviderLogoGroup(
        logos = entries.take(limit),
        more = (entries.size - limit).coerceAtLeast(0)
    )
}

/** The merged cluster cap: 6 logos on TV, 4 on phone. */
internal fun watchProviderClusterGroup(
    providers: WatchProviders,
    limit: Int
): WatchProviderLogoGroup = watchProviderLogoGroup(providers.mergedLogoEntries(), limit)

/**
 * Cache freshness rule shared by the memory and disk rows.
 *
 * Availability changes slowly: a positive answer is good for 7 days, an empty
 * answer for 24 hours. While TMDB's read bucket is parked, any stored row is
 * served regardless of age (stale is better than a blank row).
 */
internal fun isWatchProvidersCacheFresh(
    storedAtMs: Long,
    nowMs: Long,
    empty: Boolean,
    parked: Boolean = false
): Boolean {
    if (parked) return true
    val ttl = if (empty) WATCH_PROVIDERS_EMPTY_TTL_MS else WATCH_PROVIDERS_TTL_MS
    return nowMs - storedAtMs in 0L until ttl
}

/** Counts-only diagnostics for the watch-provider cluster (no ids, URLs or keys). */
internal object WatchProvidersTelemetry {
    @Volatile
    private var last: String? = null

    fun noteOff() {
        last = "providers off"
    }

    fun noteNone(region: String) {
        last = "providers none region=${normalizeWatchRegion(region)}"
    }

    fun noteResult(result: WatchProviders?, cached: Boolean) {
        if (result == null || result.isEmpty()) {
            noteNone(result?.region ?: WATCH_PROVIDERS_DEFAULT_REGION)
            return
        }
        last = "providers region=${result.region} stream=${result.stream.size} " +
            "rent=${result.rent.size} buy=${result.buy.size} cached=${if (cached) 1 else 0}"
    }

    fun line(): String = last ?: "providers none region=${deviceWatchRegion()}"

    /**
     * Current-profile diagnostics line. The toggle can flip without a Detail
     * open, so callers that have the live profile pass the enabled flag and
     * never report an old off/on answer.
     */
    fun line(enabled: Boolean): String {
        if (!enabled) return "providers off"
        val current = last
        if (current != null && current != "providers off") return current
        return "providers none region=${deviceWatchRegion()}"
    }
}
