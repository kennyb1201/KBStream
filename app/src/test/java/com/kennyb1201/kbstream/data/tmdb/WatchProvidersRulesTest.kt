package com.kennyb1201.kbstream.data.tmdb

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchProvidersRulesTest {

    private fun entry(id: Int, name: String, priority: Int) = TmdbWatchProviderEntry(
        providerId = id,
        providerName = name,
        logoPath = "/$id.png",
        displayPriority = priority
    )

    private fun response(vararg countries: Pair<String, TmdbWatchProviderRegion>) =
        TmdbWatchProvidersResponse(results = countries.toMap())

    @Test
    fun `trims the multi-country blob to the chosen region and link`() {
        val blob = response(
            "US" to TmdbWatchProviderRegion(
                link = "https://www.themoviedb.org/movie/1/watch?locale=US",
                flatrate = listOf(entry(8, "Netflix", 2)),
                rent = listOf(entry(2, "Apple TV", 1))
            ),
            "DE" to TmdbWatchProviderRegion(
                link = "https://www.themoviedb.org/movie/1/watch?locale=DE",
                flatrate = listOf(entry(9, "Prime Video", 1)),
                buy = listOf(entry(10, "Google Play", 3))
            )
        )
        val de = trimWatchProviders(blob, "de")
        assertEquals("DE", de.region)
        assertEquals("https://www.themoviedb.org/movie/1/watch?locale=DE", de.link)
        assertEquals(listOf("Prime Video"), de.stream.map { it.providerName })
        assertEquals(listOf("Google Play"), de.buy.map { it.providerName })
        assertTrue(de.rent.isEmpty())
    }

    @Test
    fun `falls back to US and labels the region actually shown`() {
        val blob = response(
            "US" to TmdbWatchProviderRegion(
                link = "https://www.themoviedb.org/movie/1/watch?locale=US",
                flatrate = listOf(entry(8, "Netflix", 1))
            )
        )
        val fallback = trimWatchProviders(blob, "JP")
        assertEquals("US", fallback.region)
        assertEquals("https://www.themoviedb.org/movie/1/watch?locale=US", fallback.link)
        assertEquals(1, fallback.stream.size)
        assertEquals(
            "Streaming data provided by JustWatch · US",
            watchProvidersAttribution(fallback.region)
        )
    }

    @Test
    fun `empty requested entry falls back to US too`() {
        val blob = response(
            "US" to TmdbWatchProviderRegion(
                flatrate = listOf(entry(8, "Netflix", 1))
            ),
            "GB" to TmdbWatchProviderRegion(flatrate = emptyList())
        )
        val fallback = trimWatchProviders(blob, "GB")
        assertEquals("US", fallback.region)
        assertEquals(1, fallback.stream.size)
    }

    @Test
    fun `no providers anywhere returns an empty result for the requested region`() {
        val empty = trimWatchProviders(
            response("US" to TmdbWatchProviderRegion(link = "https://example.test")),
            "US"
        )
        assertTrue(empty.isEmpty())
        assertFalse(empty.hasProviders())
        assertEquals("US", empty.region)
    }

    @Test
    fun `dedupes across categories in higher-category order and sorts by priority`() {
        val region = TmdbWatchProviderRegion(
            flatrate = listOf(
                entry(9, "Prime Video", 4),
                entry(8, "Netflix", 2)
            ),
            free = listOf(entry(8, "Netflix", 1), entry(300, "Pluto TV", 1)),
            ads = listOf(entry(301, "Tubi", 3)),
            rent = listOf(entry(2, "Apple TV", 1), entry(8, "Netflix", 0)),
            buy = listOf(entry(2, "Apple TV", 1), entry(3, "Google Play", 2))
        )
        val result = trimWatchProviders(response("US" to region), "US")
        assertEquals(
            listOf("Pluto TV", "Netflix", "Tubi", "Prime Video"),
            result.stream.map { it.providerName }
        )
        assertEquals(listOf("Apple TV"), result.rent.map { it.providerName })
        assertEquals(listOf("Google Play"), result.buy.map { it.providerName })
    }

    @Test
    fun `caps each group at eight logos and counts the tail`() {
        val entries = (1..11).map { entry(it, "Service $it", it) }
        val group = watchProviderLogoGroup(entries)
        assertEquals(8, group.logos.size)
        assertEquals(3, group.more)
        assertEquals(WATCH_PROVIDERS_MAX_LOGOS, group.logos.size)
    }

    @Test
    fun `malformed and empty categories are skipped without throwing`() {
        val region = TmdbWatchProviderRegion(
            flatrate = listOf(null, TmdbWatchProviderEntry(), entry(8, "Netflix", 1)),
            free = null,
            rent = listOf(TmdbWatchProviderEntry(providerId = 4, providerName = " "))
        )
        val result = trimWatchProviders(response("US" to region), "US")
        assertEquals(listOf("Netflix"), result.stream.map { it.providerName })
        assertTrue(result.rent.isEmpty())
        assertTrue(trimWatchProviders(null, "US").isEmpty())
    }

    @Test
    fun `kids removes rent and buy but keeps stream`() {
        val region = TmdbWatchProviderRegion(
            flatrate = listOf(entry(8, "Netflix", 1)),
            rent = listOf(entry(2, "Apple TV", 1)),
            buy = listOf(entry(3, "Google Play", 1))
        )
        val result = trimWatchProviders(response("US" to region), "US").forKids()
        assertEquals(1, result.stream.size)
        assertTrue(result.rent.isEmpty())
        assertTrue(result.buy.isEmpty())
        assertTrue(result.hasProviders())
    }

    @Test
    fun `region normalization and locale fallback`() {
        assertEquals("US", normalizeWatchRegion(null))
        assertEquals("US", normalizeWatchRegion(""))
        assertEquals("US", normalizeWatchRegion("USA"))
        assertEquals("GB", normalizeWatchRegion(" gb "))
        assertEquals("US", deviceWatchRegion(Locale("", "")))
        assertEquals("DE", deviceWatchRegion(Locale("de", "DE")))
        assertEquals(
            "Streaming data provided by JustWatch · DE",
            watchProvidersAttribution("de")
        )
    }

    @Test
    fun `cache freshness is seven days positive and twenty four hours empty`() {
        val now = 1_000_000_000_000L
        assertTrue(isWatchProvidersCacheFresh(now - 6 * 24 * 3600_000L, now, empty = false))
        assertFalse(isWatchProvidersCacheFresh(now - 8 * 24 * 3600_000L, now, empty = false))
        assertTrue(isWatchProvidersCacheFresh(now - 23 * 3600_000L, now, empty = true))
        assertFalse(isWatchProvidersCacheFresh(now - 25 * 3600_000L, now, empty = true))
        assertTrue(
            isWatchProvidersCacheFresh(
                now - 90 * 24 * 3600_000L,
                now,
                empty = false,
                parked = true
            )
        )
    }

    @Test
    fun `telemetry prints counts only and the off and none states`() {
        val result = WatchProviders(
            region = "US",
            stream = listOf(entry(8, "Netflix", 1), entry(9, "Prime", 2)),
            rent = listOf(entry(2, "Apple TV", 1)),
            buy = listOf(entry(3, "Google Play", 1))
        )
        WatchProvidersTelemetry.noteResult(result, cached = true)
        assertEquals(
            "providers region=US stream=2 rent=1 buy=1 cached=1",
            WatchProvidersTelemetry.line()
        )
        WatchProvidersTelemetry.noteNone("GB")
        assertEquals("providers none region=GB", WatchProvidersTelemetry.line())
        WatchProvidersTelemetry.noteOff()
        assertEquals("providers off", WatchProvidersTelemetry.line())
    }
}
