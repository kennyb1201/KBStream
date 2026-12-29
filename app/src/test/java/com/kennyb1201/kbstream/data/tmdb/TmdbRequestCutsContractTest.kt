package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TMDB request cuts (spec 2026-11-30, F0-F2), pinned at the source.
 *
 * TMDB is the app's biggest request source and was the only rate-limited leg
 * with no park: the 19:56 paste reads `tmdb=2765` of `total=3591`, and every
 * call site discards a 429 with `.getOrNull()`, so the next build re-pays it.
 * The rules that fix that are sequences - what is consulted before a request,
 * what a park serves, which legs are counted, which rails deepen how far - and
 * this repository cannot run on the JVM (Room, Retrofit, Android prefs). So,
 * like the other contract suites, the sequence is pinned here.
 *
 * The park's own arithmetic and the leg attribution are unit-tested beside this
 * file ([TmdbReadParkTest], [TmdbLegMeterTest]); this file is the WIRING.
 */
class TmdbRequestCutsContractTest {

    private val repositorySource: String by lazy { read("data/tmdb/TmdbRepository.kt") }
    private val heroSource: String by lazy { read("data/tmdb/TmdbHeroArtworkRepository.kt") }
    private val httpClientSource: String by lazy { read("data/tmdb/TmdbHttpClient.kt") }
    private val gateSource: String by lazy { read("data/tmdb/TmdbReadGate.kt") }
    private val parkSource: String by lazy { read("data/tmdb/TmdbReadPark.kt") }
    private val installSource: String by lazy { read("data/network/RateLimitParkInstall.kt") }
    private val diagnosticsSource: String by lazy { read("data/reporting/Diagnostics.kt") }
    private val homeSource: String by lazy { read("ui/home/HomeViewModel.kt") }

    private val repository = normalized(repositorySource)
    private val hero = normalized(heroSource)

    // ── F1.1: one guard, two call paths ───────────────────────────────────

    @Test
    fun `the park is one process-wide guard with a persisted key of its own`() {
        assertTrue(
            "F1.4: TMDB gets its own key in the shared park file - one key per " +
                "leg, which is that file's own rule",
            normalized(installSource).contains("KEY_TMDB_READ = \"tmdb_read_until\"") &&
                normalized(installSource).contains(
                    "tmdbReadGuard.attachParkStore(prefsParkUntilStore(prefs, KEY_TMDB_READ))"
                )
        )
        assertTrue(
            "installed by the one app-start routine that installs every other leg, " +
                "so a restart honours it like theirs",
            normalized(installSource).contains("tmdbReadGuard.attachParkStore") &&
                normalized(installSource).contains("bingeCatReadGuard.attachParkStore")
        )
        assertTrue(
            "the guard is process-wide, so a repository constructed per screen " +
                "cannot reset the park",
            normalized(parkSource).contains("internal val tmdbReadGuard = TmdbReadGuard()")
        )
        assertTrue(
            "and it is restored from the store rather than only written to",
            normalized(parkSource).contains("parkedUntilMs = parkStore.readParkUntilMs()") &&
                normalized(parkSource).contains(
                    "parkedUntilMs = maxOf(parkedUntilMs, parkStore.readParkUntilMs())"
                )
        )
    }

    @Test
    fun `the hero path and the repository path share the one guard`() {
        assertTrue(
            "the Retrofit service is built with the gated factory, so every one of " +
                "its reads consults the park before spending a request",
            repository.contains(".callFactory(tmdbCallFactory)")
        )
        assertTrue(
            "and the hero's raw `/images` fetch goes through the SAME factory - it " +
                "bypasses Retrofit, which is exactly why it must not bypass the gate",
            hero.contains("private val gatedCallFactory get() = tmdbCallFactory") &&
                hero.contains("gatedCallFactory.newCall(request).execute()")
        )
        assertFalse(
            "the raw path must not have kept its own unguarded client call",
            hero.contains("client.newCall(request)")
        )
    }

    // ── F1.1/F1.2: detection and the gate ─────────────────────────────────

    @Test
    fun `a 429 parks from the interceptor and the gate refuses the next read`() {
        assertTrue(
            "only the TMDB client installs it, so it sees every TMDB response and " +
                "nothing else",
            normalized(httpClientSource).contains(".addInterceptor(tmdbRateLimitInterceptor())")
        )
        assertTrue(
            "the interceptor turns a 429 with its Retry-After into a park",
            normalized(gateSource).contains(
                "noteTmdbResponse(response.code, response.header(\"Retry-After\"))"
            )
        )
        assertTrue(
            "the gate refuses to BUILD a call while parked - not an interceptor, " +
                "because the call meter runs first and would count a parked read",
            normalized(gateSource).contains("if (tmdbReadParked()) throw tmdbParkedFailure()")
        )
        assertTrue(
            "and the refusal is an IOException, not a synthetic 429: a synthetic " +
                "response would be seen by the interceptor and re-park on every read",
            normalized(gateSource).contains("IOException(TMDB_PARKED_MESSAGE)")
        )
        assertTrue(
            "a request that IS made is counted, and only then",
            normalized(gateSource).indexOf("if (tmdbReadParked()) throw tmdbParkedFailure()") <
                normalized(gateSource).indexOf("TmdbLegMeter.recordRequest(")
        )
    }

    // ── F1.2: a parked read answers its cache ─────────────────────────────

    @Test
    fun `discover and rail pages serve their stored row while parked`() {
        assertTrue(
            "F1.2: a discover page inside a park answers even past its ten-minute " +
                "TTL, and a page with no stored row answers null",
            repository.contains("if (parked || now - storedAt < discoverPageTtlMs) return items") &&
                repository.contains("if (parked) return null")
        )
        assertTrue(
            "the kids rails read up to 8 discover pages a build, so this is the " +
                "leg whose park behaviour matters most",
            repository.contains("if (parked || now - storedAt < railPageTtlMs) return items")
        )
        assertTrue(
            "and the guard is read once per call, not per page",
            repository.contains("val parked = tmdbReadParked(now)")
        )
    }

    @Test
    fun `detail, season and hero answer their caches while parked`() {
        listOf(
            "(parked || now - cached.first < detailCacheTtlMs)",
            "(parked || now - entry.first < detailCacheTtlMs)",
            "(parked || now - railCached.first < detailCacheTtlMs)",
            "(parked || now - diskCached.updatedAt < detailCacheDiskTtlMs)",
            "(parked || now - railDiskCached.updatedAt < detailCacheDiskTtlMs)"
        ).forEach { condition ->
            assertTrue(
                "a parked detail read must serve this cache however old it is: $condition",
                repository.contains(condition)
            )
        }
        assertTrue(
            "a FORCED read answers from the cache while parked - F1.3: a refresh " +
                "during a park is the re-pay loop with a finger on it",
            repository.split("if (!forceRefresh || parked)").size >= 3 &&
                repository.contains("if (forceRefresh && !parked)")
        )
        assertTrue(
            "the season walk serves its memory and disk rows while parked",
            // `cachedIsFinal` (spec 2026-12-08, F3): a season whose episodes
            // have all aired cannot change, so its memory row is served past
            // the TTL as well - the 12h re-ask of a finished season was one of
            // the 5,645 season calls in that paste.
            repository.contains(
                "(parked || cachedIsFinal || now - cached.first < seasonEpisodesCacheTtlMs)"
            ) &&
                repository.contains("(parked || now - diskCached.updatedAt < seasonEpisodesDiskTtlMs)")
        )
        assertTrue(
            "and a season it does not have answers the typed empty read-park shape, not a throw",
            repository.contains("if (parked) {") &&
                repository.contains("SeasonEpisodesShape.READ_PARKED")
        )
        assertTrue(
            "the hero serves its memory, seeded and disk rows while parked",
            hero.contains("if (parked || now - fetchedAt < MEMORY_CACHE_TTL_MS)") &&
                hero.contains("if (parked || now - seededAt < MEMORY_CACHE_TTL_MS)") &&
                hero.contains("if (parked || ageMs < ttl)")
        )
    }

    // ── F0: the instrument ────────────────────────────────────────────────

    @Test
    fun `the leg line renders next to calls, and the legs are the audit's own`() {
        assertTrue(
            "F0.2: the leg line sits beside the per-service total it explains",
            diagnosticsSource.indexOf("ApiCallMeter.line()") <
                diagnosticsSource.indexOf("TmdbLegMeter.line()")
        )
        listOf(
            "const val DETAIL = \"detail\"",
            "const val SEASON = \"season\"",
            "const val DISCOVER = \"discover\"",
            "const val HERO_IMAGES = \"heroImages\"",
            "const val TRENDING = \"trending\"",
            "const val SEARCH = \"search\"",
            "const val FIND = \"find\"",
            "const val OTHER = \"other\""
        ).forEach { leg ->
            assertTrue("the meter is missing $leg", normalized(read("data/tmdb/TmdbLegMeter.kt")).contains(leg))
        }
        assertTrue(
            "every leg is in the rendered line, zero included",
            normalized(read("data/tmdb/TmdbLegMeter.kt"))
                .contains("LEGS.joinToString(\" \") { leg -> \"\$leg=\${countOf(leg)}\" }")
        )
        assertTrue(
            "the attribution is by URL path, so a leg is counted even when it is " +
                "not the one the caller expected",
            normalized(read("data/tmdb/TmdbLegMeter.kt")).contains("fun recordRequest(path: String)")
        )
    }

    // ── F2: the kids deepening cap ────────────────────────────────────────

    @Test
    fun `the kids rails deepen to eight pages, not twelve`() {
        val normalizedHome = normalized(homeSource)
        assertTrue(
            "F2.1: the kids budget is the shared eight-page default",
            normalizedHome.contains("private const val KIDS_RAIL_MAX_PAGE = 8")
        )
        assertTrue(
            "the shared default it now matches is still eight",
            normalizedHome.contains("private const val PINNED_RAIL_MAX_PAGE = 8")
        )
        assertTrue(
            "and the kids rails still pass their own budget into the deepen loop",
            normalizedHome.contains("maxPage = KIDS_RAIL_MAX_PAGE")
        )
        assertTrue(
            "the loop still stops at maxPage - no logic change, one constant",
            normalizedHome.contains("while (page <= maxPage && kept.size < target)")
        )
        assertFalse(
            "the old twelve-page budget must be gone",
            normalizedHome.contains("KIDS_RAIL_MAX_PAGE = 12")
        )
    }

    // ── nobody else's leg grew a read or a budget ─────────────────────────

    @Test
    fun `no budget or throttle was invented to go with the park`() {
        listOf(
            "tmdb_daily_budget",
            "TMDB_DAILY_BUDGET",
            "requestsPerDay"
        ).forEach { forbidden ->
            assertFalse(
                "the spec is explicit: no documented TMDB limit exists, so no " +
                    "guessed budget may throttle the app ($forbidden)",
                repository.contains(forbidden)
            )
        }
        assertFalse(
            "and no plain-failure backoff was smuggled in: only a 429 parks, so a " +
                "timeout still re-asks as it always did",
            repository.contains("TMDB_FAILURE_BACKOFF") ||
                repository.contains("tmdbFailedRecently")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/$relative"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()
}
