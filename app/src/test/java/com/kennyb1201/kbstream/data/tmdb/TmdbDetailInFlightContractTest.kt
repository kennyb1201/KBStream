package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A title being fetched must be fetched ONCE.
 *
 * Home's enrichment pass and a focus-driven hero resolve routinely ask for the
 * same detail at the same moment. Both miss the memory/disk TTL caches (the
 * first has not filled them yet) and, before this, both fired a request — pure
 * waste on a TV's link and a jitter source for the on-screen resolve. The
 * caller now awaits a shared in-flight deferred (see TmdbHeroArtworkRepository
 * for the pattern). A dropped dedup fails nothing at compile time and is
 * invisible in a JVM test that cannot reach TMDB, so the wiring is read from
 * the source.
 */
class TmdbDetailInFlightContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val repository: String
        get() {
            val file = File(
                sourceRoot,
                "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
            )
            assertTrue("source missing: $file", file.isFile)
            return file.readText()
        }

    @Test
    fun `a fetched detail seeds the hero with the images it already carries`() {
        assertTrue(
            "the hero's /images answer is already in Detail's append",
            repository.contains(
                "TmdbHeroArtworkRepository.seedFromDetail(normalizedType, tmdbId, it.images)"
            )
        )
    }

    @Test
    fun `a full enriched answer is also filed under its TMDB key`() {
        val src = repository
        assertTrue(
            "only a FULL answer may take the TMDB key - a rail projection " +
                "cannot answer a full caller",
            src.contains("val tmdbAlias = if (full && result.id > 0) {") &&
                src.contains("detailCache[tmdbAlias] = CachedDetail(now, result, DetailCompleteness.FULL)")
        )
        assertTrue(
            "and the disk alias survives the memory entry being evicted",
            src.contains("cacheJson(detailDiskKey(tmdbAlias), fullJson, now)")
        )
    }

    /** The body of getDetailByTmdbId, up to the next function declaration. */
    private fun detailBody(): String {
        val src = repository
        // The lookup is the one that fetches and caches; getDetailByTmdbId
        // delegates to it and keeps nothing of its own (see TmdbDetailLookup).
        val start = src.indexOf("suspend fun lookupDetailByTmdbId(")
        assertTrue("lookupDetailByTmdbId must exist", start >= 0)
        val end = src.indexOf("suspend fun cachedDetailByTmdbId(", start)
        assertTrue("the body must be bounded by the next function", end > start)
        return src.substring(start, end)
    }

    @Test
    fun `the repository keeps an in-flight detail map`() {
        assertTrue(
            "a concurrent detail fetch must have somewhere to register",
            repository.contains("detailFetchInFlight")
        )
        assertTrue(
            "the registration must be a CompletableDeferred so a second " +
                "caller can await the first one's result",
            repository.contains(
                "ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>()"
            )
        )
    }

    @Test
    fun `a concurrent caller awaits the pending fetch instead of fetching again`() {
        val body = detailBody()
        assertTrue(
            "the map must be consulted before the network call",
            // F5b (2026-11-26) reported the shared answer's source inside this
            // branch, so the pin is its shape rather than one exact line:
            // the lookup still returns the pending fetch's result.
            body.contains("detailFetchInFlight[key]?.let { pending ->") &&
                body.contains("return pending.await()")
        )
        assertTrue(
            "the check-then-register window must be closed with putIfAbsent",
            body.contains("detailFetchInFlight.putIfAbsent(key, deferred)")
        )
        assertTrue(
            "the shared deferred must be completed with the fetch result",
            body.contains("deferred.complete(result)")
        )
        assertTrue(
            "the in-flight marker must be dropped once the fetch settles",
            body.contains("detailFetchInFlight.remove(key)")
        )
        assertFalse(
            "the old shape fired an unconditional request - if that call site " +
                "is back, so is the duplicate fetch",
            body.contains("val result = runCatchingCancellable {")
        )
    }

    /**
     * The body of fetchEnrichedMetaCached, up to the next function declaration.
     */
    private fun enrichedBody(): String {
        val src = repository
        val start = src.indexOf("suspend fun fetchEnrichedMetaCached(")
        assertTrue("fetchEnrichedMetaCached must exist", start >= 0)
        val end = src.indexOf("suspend fun resolveImdbId(", start)
        assertTrue("the body must be bounded by the next function", end > start)
        return src.substring(start, end)
    }

    @Test
    fun `the busier enriched path coalesces on the same rule`() {
        // The detail path was only half of it: every rail, browse grid, KB
        // folder and hero card resolves through fetchEnrichedMetaCached, and
        // Home fans that out over many rows at once - so two consumers of one
        // title (a card and the hero above it, or the same title on two rails)
        // both missed the cache and both fired a request. Same map, same
        // putIfAbsent, one level up.
        assertTrue(
            "the repository needs an in-flight map for the enriched fetch too",
            repository.contains("enrichedFetchInFlight")
        )
        val body = enrichedBody()
        val join = body.indexOf("enrichedFetchInFlight[fetchKey]?.let { pending ->")
        val net = body.indexOf("onSource?.invoke(\"net\")")
        assertTrue(
            "the map must be consulted before the network call",
            join >= 0 && net > join && body.contains("return awaitShared(pending)")
        )
        assertTrue(
            "the check-then-register window must be closed with putIfAbsent",
            body.contains("enrichedFetchInFlight.putIfAbsent(fetchKey, deferred)")
        )
        assertTrue(
            "the shared deferred must be completed with the fetch result",
            body.contains("deferred.complete(result)")
        )
        assertTrue(
            "the in-flight marker must be dropped once the fetch settles",
            body.contains("enrichedFetchInFlight.remove(fetchKey)")
        )
        assertFalse(
            "the old shape fired an unconditional request - if that call site is " +
                "back, so is the duplicate fetch",
            body.contains("val result = runCatchingCancellable { fetchEnrichedMeta(")
        )
        assertTrue(
            "a slim fetch and a full fetch must not share one in-flight answer",
            body.contains("val fetchKey = if (full) \"\$key|full\" else \"\$key|slim\"")
        )
    }

    private fun projectionBody(): String {
        val src = repository
        val start = src.indexOf("private suspend fun fetchEnrichedMetaProjection(")
        assertTrue("fetchEnrichedMetaProjection must exist", start >= 0)
        val end = src.indexOf("private suspend fun cachedTmdbId(", start)
        assertTrue("the body must be bounded by the next function", end > start)
        return src.substring(start, end)
    }

    @Test
    fun `the projection fetch leg never re-enters a coalescing lookup`() {
        val body = projectionBody()
        assertFalse(
            "a projection leg registered in canonicalDetailInFlight must not join " +
                "itself by calling lookupDetailByTmdbId (2026-12-18 deadlock)",
            body.contains("lookupDetailByTmdbId(")
        )
        assertTrue(
            "the full tt-known arm must check the full cache directly first",
            body.contains("cachedDetailByTmdbId(knownTmdbId, normalizedType)")
        )
        assertTrue(
            "and then fetch the detail directly, never through a coalescing lookup",
            body.contains("fetchDetailByTmdbId(knownTmdbId, normalizedType, full = true)")
        )
        val direct = body.indexOf("fetchDetailByTmdbId(knownTmdbId, normalizedType, full = true)")
        val find = body.indexOf("findAndFetch(", direct)
        assertTrue(
            "the /find fallback stays after the direct detail fetch",
            direct >= 0 && find > direct
        )
    }

    @Test
    fun `a slim fetch never enters the full-detail cache`() {
        val body = enrichedBody()
        val flat = body.replace(Regex("\\s+"), " ")
        assertTrue(
            "only a full response may answer a later full caller",
            flat.contains(
                "if (full) { detailCache[key] = " +
                    "CachedDetail(now, result, DetailCompleteness.FULL) }"
            )
        )
        assertTrue(
            "the slimmer append set reaches the wire",
            repository.contains("api.getTv(tmdbId, apiKey, tvAppendActual)") &&
                repository.contains("api.getMovie(tmdbId, apiKey, movieAppendActual)") &&
                repository.contains("if (full) TmdbAppend.TV_FULL else TmdbAppend.TV_SLIM") &&
                repository.contains("if (full) TmdbAppend.MOVIE_FULL else TmdbAppend.MOVIE_SLIM")
        )
    }

    @Test
    fun `canonical joins use the 30s cap and owners clean up in finally`() {
        val src = repository
        assertTrue(
            "the canonical join cap is 30 seconds",
            src.contains("CANONICAL_JOIN_TIMEOUT_MS = 30_000L")
        )
        assertTrue("canonical joins use the timeout wrapper", src.contains("withTimeoutOrNull(cap)"))
        assertTrue(
            "a join timeout is traced",
            src.contains("TmdbLegMeter.recordJoinTimeout(kind)")
        )
        assertTrue(
            "a timed-out join removes only its own canonical entry",
            src.contains("map.remove(key, pending)")
        )
        assertEquals(
            "all three canonical owners complete their deferred in a finally",
            3,
            Regex("if \\(!canonicalDeferred\\.isCompleted\\) canonicalDeferred\\.complete\\(null\\)")
                .findAll(src).count()
        )
        assertTrue(
            "all three canonical owners remove their identity-guarded entry in finally",
            Regex("finally \\{").findAll(src).count() >= 3 &&
                Regex("canonicalDetailInFlight\\.remove\\(canonicalKey, canonicalDeferred\\)")
                    .findAll(src).count() >= 3
        )
        listOf("enriched", "detailTmdb", "detailExternal", "heroProjection").forEach { kind ->
            assertTrue(
                "the join timeout carries its kind: $kind",
                src.contains("kind = \"$kind\"")
            )
        }
        assertTrue(
            "hero joins are traced under their own kind",
            src.contains("TmdbLegMeter.recordJoin(\"heroProjection\")")
        )
    }

    @Test
    fun `a timed-out canonical join returns null records timeout and unpoisons`() = runBlocking {
        TmdbLegMeter.resetForTest()
        try {
            val map = ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>()
            val key = "series:tmdb:42|full"
            val pending = CompletableDeferred<TmdbDetail?>()
            map[key] = pending

            val result = awaitCanonicalDetailJoin(
                map = map,
                key = key,
                pending = pending,
                kind = "detailTmdb",
                timeoutMs = 40L
            )

            assertNull("a timeout is a miss, not a detail", result)
            assertFalse("the poison entry is removed", map.containsKey(key))
            assertFalse("the joiner must not complete another owner's pending", pending.isCompleted)
            assertEquals(1, TmdbLegMeter.joinTimeoutCountForTest("detailTmdb"))
            assertTrue(
                "the diagnostics line names the timed-out kind",
                TmdbLegMeter.line().contains(" joinTimeouts=detailTmdb:1")
            )
        } finally {
            TmdbLegMeter.resetForTest()
        }
    }

    @Test
    fun `a healthy canonical join returns the shared detail without a timeout`() = runBlocking {
        TmdbLegMeter.resetForTest()
        try {
            val map = ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>()
            val key = "series:tmdb:43|full"
            val pending = CompletableDeferred<TmdbDetail?>()
            map[key] = pending
            val detail = TmdbDetail(id = 43)
            pending.complete(detail)

            val result = awaitCanonicalDetailJoin(
                map = map,
                key = key,
                pending = pending,
                kind = "detailTmdb",
                timeoutMs = 1_000L
            )

            assertEquals("a healthy join returns the owner's shared detail", detail, result)
            assertEquals(0, TmdbLegMeter.joinTimeoutCountForTest())
        } finally {
            TmdbLegMeter.resetForTest()
        }
    }

    @Test
    fun `a timed-out join leaves a newer canonical entry untouched`() = runBlocking {
        TmdbLegMeter.resetForTest()
        try {
            val map = ConcurrentHashMap<String, CompletableDeferred<TmdbDetail?>>()
            val key = "series:tmdb:44|full"
            val old = CompletableDeferred<TmdbDetail?>()
            val newer = CompletableDeferred<TmdbDetail?>()
            map[key] = newer

            val result = awaitCanonicalDetailJoin(
                map = map,
                key = key,
                pending = old,
                kind = "detailTmdb",
                timeoutMs = 30L
            )

            assertNull(result)
            assertEquals(
                "identity-guarded removal must not drop a newer entry",
                newer,
                map[key]
            )
            newer.complete(null)
            Unit
        } finally {
            TmdbLegMeter.resetForTest()
        }
    }

    @Test
    fun `a miss is never pinned as this title's metadata`() {
        // fetchEnrichedMetaCached already refuses to remember a miss, and this
        // call has to match it: one transient failure (500 / 429 / timeout) used
        // to be written into the 12h memory cache as a null, after which Detail,
        // Home and the watched-state preload were all told this title has no
        // metadata - with no way to retry inside the TTL. The disk write was
        // guarded all along; only the memory pin was not.
        val body = detailBody()
        val guard = body.indexOf("if (detail != null) {")
        val pin = body.indexOf("detailCache[key] = CachedDetail(now, detail, DetailCompleteness.FULL)")
        assertTrue("the body must guard its result", guard >= 0)
        assertTrue("the memory pin must exist", pin >= 0)
        assertTrue(
            "the pin must sit behind the null guard, or a miss is cached for 12h",
            guard in 0 until pin
        )
        assertTrue(
            "only a record is pinned, so a Not Found cannot outlive the fix to its id",
            body.contains("val detail = (result as? TmdbDetailLookup.Found)?.detail")
        )
    }
}
