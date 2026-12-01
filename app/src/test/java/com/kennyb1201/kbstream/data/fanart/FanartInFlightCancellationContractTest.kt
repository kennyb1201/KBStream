package com.kennyb1201.kbstream.data.fanart

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Season posters that went dead for the rest of the process (spec 2026-11-30).
 *
 * The field report: posters missing for some items, and not as a timing matter -
 * no poster lines at all, counters agreeing, a 60-second wait changing nothing.
 * The cause is the coalescing slot in [FanartArtRepository.lookup], not any of
 * the artwork decisions above it:
 *
 * - a lookup registers a `CompletableDeferred` for the
 *   title's fanart key and owns the fetch;
 * - the fetch is the one step that gets CANCELLED - a focus move, or leaving
 *   Detail, cancels the effect that asked - and the release used to be a bare
 *   `mutex.withLock { inFlight.remove(key) }` + `deferred.complete(answer)`
 *   AFTER it, which a cancelled coroutine never reaches;
 * - so the key kept a slot whose deferred nobody would ever complete, and the
 *   `shared?.let { return it.await() }` path made every later lookup for that
 *   SHOW (the key is the title's bundle, not a season: every season poster, its
 *   clearlogo, its backdrop) wait on it forever;
 * - the repository is process-wide, so re-entering Detail changed nothing and
 *   only a force-stop cleared it - "they work until the first orphaned fetch,
 *   then they're dead for the process".
 *
 * The release is now a helper that runs on the cancellation path as well, and
 * un-cancellably (a plain `withLock` throws at once in a cancelled coroutine,
 * leaving the entry exactly as it was). This is the same fix the hero cache
 * already carries as `TmdbHeroArtworkRepository.abandonFetch`; that one is
 * pinned here too so the two do not drift apart again.
 *
 * Pinned by reading the source: the repository is a singleton over Room, TMDB
 * and the network, so a unit test cannot land a real cancellation inside its
 * fetch. The shape below was verified behaviourally against the real class with
 * the client held mid-fetch (cancel the owner, then ask again): before the fix
 * the second lookup never returned and fanart was never asked again; after it,
 * the second lookup refetches and answers exactly like a show that was never
 * cancelled, and a waiter sharing the cancelled fetch is released with the
 * fail-soft "did not answer".
 */
class FanartInFlightCancellationContractTest {

    private val repository by lazy { read("data/fanart/FanartArtRepository.kt") }
    private val hero by lazy { read("data/tmdb/TmdbHeroArtworkRepository.kt") }

    private val lookup by lazy {
        repository.slice(
            "internal suspend fun lookup(kind: FanartKind, id: Int?): Lookup {",
            "private suspend fun releaseLookup("
        )
    }

    private val release by lazy {
        repository.slice("private suspend fun releaseLookup(", "private fun <T> trimOldest(")
    }

    @Test
    fun `a cancelled fetch still releases the slot`() {
        assertTrue(
            "the fetch must be the try's body, so its failure (cancellation included) " +
                "reaches the release instead of skipping it",
            lookup.contains("val result = try {") &&
                lookup.contains("} catch (failure: Throwable) {")
        )
        val releaseAt = lookup.indexOf("releaseLookup(key, deferred, answer = null)")
        val rethrowAt = lookup.indexOf("throw failure")
        assertTrue("the cancellation path releases the slot", releaseAt >= 0)
        assertTrue(
            "the cancellation still propagates - the caller's scope is the one that was " +
                "cancelled",
            rethrowAt >= 0
        )
        assertTrue(
            "and the slot is freed BEFORE the cancellation is rethrown, so the free order " +
                "is unambiguous",
            releaseAt in 0 until rethrowAt
        )
    }

    @Test
    fun `the success path releases through the same helper`() {
        assertTrue(
            "one release path, not two: the answer is handed over by the helper",
            lookup.contains("releaseLookup(key, deferred, answer)\n        return answer")
        )
        assertFalse(
            "the bare remove/complete pair after the fetch is what a cancellation skipped - " +
                "it must not come back",
            lookup.contains("mutex.withLock { inFlight.remove(key) }\n        deferred.complete(answer)")
        )
        assertEquals(
            "only the helper touches the slot",
            1,
            repository.split("inFlight.remove(").size - 1
        )
    }

    @Test
    fun `the release itself cannot be cancelled away`() {
        assertTrue(
            "the release suspends on the mutex, so it runs un-cancellable",
            release.contains("withContext(NonCancellable) {")
        )
        val guarded = release.substringAfter("withContext(NonCancellable) {")
        assertTrue(
            "the slot is removed inside that block",
            guarded.contains("mutex.withLock { inFlight.remove(key) }")
        )
        assertTrue(
            "and the deferred is completed inside it too",
            guarded.contains("deferred.complete(")
        )
    }

    @Test
    fun `waiters are released fail-soft, never cancelled with the owner`() {
        assertTrue(
            "a cancelled owner has no answer, and the waiters get the fail-soft " +
                "'did not answer' rather than a cancellation they did not ask for",
            release.contains(
                "deferred.complete(answer ?: Lookup(art = null, answered = false))"
            )
        )
        assertFalse(
            "and the abandoned fetch files nothing: no cache map is written on the " +
                "cancellation path, so the next lookup really does ask again",
            release.contains("memory[") || release.contains("misses[") ||
                release.contains("failures[")
        )
        assertTrue(
            "sharing an in-flight fetch is still the one await, now guaranteed to end",
            lookup.contains("shared?.let { return it.await() }") &&
                lookup.contains("inFlight[key] = registered")
        )
    }

    @Test
    fun `the slot is keyed by the show, which is why one orphan killed every surface`() {
        assertEquals(
            "one fanart bundle per title: the key is the kind and the resolved id, so every " +
                "season poster, clearlogo and backdrop of that show shared the slot the " +
                "cancelled fetch left behind",
            "val key = fanartCacheKey(kind, resolvedId)",
            lookup.lineStartingWith("val key =")
        )
    }

    @Test
    fun `the hero cache keeps the same shape`() {
        assertTrue(
            "the sibling coalescer already had this fix - the two releases must not drift",
            hero.contains("private suspend fun abandonFetch(") &&
                hero.contains("withContext(kotlinx.coroutines.NonCancellable) {") &&
                hero.contains("mutex.withLock { inFlight.remove(key) }")
        )
        assertTrue(
            "and it also hands its waiters a miss instead of a cancellation",
            hero.contains("deferred.complete(null)")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val base = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                val candidate = File(base, relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        require(start >= 0) { "$startMarker is missing" }
        val end = indexOf(endMarker, start)
        require(end > start) { "$endMarker must follow $startMarker" }
        return substring(start, end)
    }

    /** The single code line that starts with [prefix], trimmed; prose cannot satisfy a pin. */
    private fun String.lineStartingWith(prefix: String): String? =
        lines().map { it.trim() }.firstOrNull { it.startsWith(prefix) }
}
