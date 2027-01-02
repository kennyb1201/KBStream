package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 2's decisions: what may be pre-minted, what may be raced, and which
 * hashes a press has already asked about (spec F1, F2, F3).
 *
 * These are the rules that keep the overlap honest. A pre-mint or a race that
 * spends a create is a write to the viewer's account for a row they did not
 * play, and a pair that spans two tiers can start a worse row first. All of it
 * is decided before any request, so it is pinned here rather than discovered on
 * a TV.
 */
class TorBoxInstantRulesTest {

    private val one = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
    private val two = "b1b2c3d4e5f60718293a4b5c6d7e8f9012345678"

    private fun hashRow(title: String = "Movie 1080p English WEB-DL", hash: String = one) =
        Stream(title = title, name = title, infoHash = hash)

    private fun linkRow(title: String = "Movie 1080p English WEB-DL") =
        Stream(title = title, name = title, url = "https://cdn/f.mp4")

    private val neverCreates: (Stream) -> Boolean = { false }
    private val alwaysCreates: (Stream) -> Boolean = { true }

    // ── F1: the pre-mint ────────────────────────────────────────────────────

    @Test
    fun `a cached hash head is pre-minted only when the account-write fence allows it`() {
        assertTrue(TorBoxInstantRules.shouldPremint(hashRow(), alwaysCreates))
        assertFalse(
            "kids or the setting being off blocks background registration",
            TorBoxInstantRules.shouldPremint(hashRow(), neverCreates)
        )
    }

    @Test
    fun `a row with a link is not pre-minted`() {
        assertFalse(
            "there is nothing to resolve, and the head already starts as it is",
            TorBoxInstantRules.shouldPremint(linkRow(), neverCreates)
        )
    }

    @Test
    fun `a head whose resolve could create is still pre-minted cached-only`() {
        assertTrue(
            "Batch C: add_only_if_cached=true can never add an uncached torrent",
            TorBoxInstantRules.shouldPremint(hashRow(), alwaysCreates)
        )
    }

    @Test
    fun `a row with no usable hash is not pre-minted`() {
        assertFalse(TorBoxInstantRules.shouldPremint(hashRow(hash = "abc"), neverCreates))
        assertFalse(TorBoxInstantRules.shouldPremint(null, neverCreates))
    }

    // ── F2: the race ────────────────────────────────────────────────────────

    @Test
    fun `two cached rows in one tier may race when both legs may register`() {
        assertTrue(
            TorBoxInstantRules.canRace(
                hashRow("Show S01E02 1080p English WEB-DL", one),
                hashRow("Show S01E02 1080p English BluRay", two),
                setOf(one, two),
                "en",
                alwaysCreates
            )
        )
        assertFalse(
            "kids or the setting being off blocks both race legs",
            TorBoxInstantRules.canRace(
                hashRow("Show S01E02 1080p English WEB-DL", one),
                hashRow("Show S01E02 1080p English BluRay", two),
                setOf(one, two),
                "en",
                neverCreates
            )
        )
    }

    @Test
    fun `a tier crossing never races`() {
        assertFalse(
            "a cached 720p must not race the 1080p the walk would have started",
            TorBoxInstantRules.canRace(
                hashRow("Show S01E02 1080p English WEB-DL", one),
                hashRow("Show S01E02 720p English WEB-DL", two),
                setOf(one, two),
                "en",
                neverCreates
            )
        )
    }

    @Test
    fun `a url row never races a hash row`() {
        assertFalse(
            TorBoxInstantRules.canRace(
                linkRow(),
                hashRow(hash = two),
                setOf(one, two),
                "en",
                neverCreates
            )
        )
    }

    @Test
    fun `a url row with a cached hash still never races`() {
        val urlWithHash = Stream(
            title = "Movie 1080p English WEB-DL",
            name = "Movie 1080p English WEB-DL",
            url = "https://cdn/f.mp4",
            infoHash = one
        )
        assertFalse(
            "the TorBox resolver skips a row that already has a URL",
            TorBoxInstantRules.canRace(
                hashRow("Movie 1080p English WEB-DL", two),
                urlWithHash,
                setOf(one, two),
                "en",
                neverCreates
            )
        )
        assertFalse(
            TorBoxInstantRules.canRace(
                urlWithHash,
                hashRow("Movie 1080p English WEB-DL", two),
                setOf(one, two),
                "en",
                neverCreates
            )
        )
    }

    @Test
    fun `a hash without a cached verdict never races`() {
        assertFalse(
            TorBoxInstantRules.canRace(hashRow(), hashRow(hash = two), setOf(one), "en", neverCreates)
        )
    }

    @Test
    fun `a race needs both legs inside the account-write fence`() {
        val first = hashRow(hash = one)
        val second = hashRow(hash = two)
        assertTrue(
            "both legs allowed: cached-only create-first may race",
            TorBoxInstantRules.canRace(first, second, setOf(one, two), "en") { true }
        )
        assertFalse(
            "one refused leg blocks the race, e.g. a kids/setting-off account",
            TorBoxInstantRules.canRace(first, second, setOf(one, two), "en") { row -> row === second }
        )
        assertTrue(
            "the pure rule without the fence still agrees on tier and cached proof",
            TorBoxInstantRules.canRace(first, second, setOf(one, two), "en")
        )
    }

    @Test
    fun `a row cannot race itself`() {
        val row = hashRow()
        assertFalse(TorBoxInstantRules.canRace(row, row, setOf(one), "en", neverCreates))
        assertFalse(TorBoxInstantRules.canRace(null, row, setOf(one), "en", neverCreates))
    }

    // ── F3: the per-answer check ────────────────────────────────────────────

    @Test
    fun `an answer offers only the hashes this press has not asked about`() {
        val rows = listOf(hashRow(hash = one), hashRow(hash = two), linkRow())
        val fresh = TorBoxInstantRules.freshHashes(rows, setOf(one))
        assertEquals("the asked hash is not asked again, and a link has none", listOf(two), fresh)
    }

    @Test
    fun `the same torrent from two add-ons costs one hash`() {
        val rows = listOf(hashRow(hash = one), hashRow(hash = one), hashRow(hash = one.uppercase()))
        assertEquals(listOf(one), TorBoxInstantRules.freshHashes(rows, emptySet()))
    }

    @Test
    fun `a press cannot ask past the badge pass's own scope`() {
        val rows = (0 until 10).map { index ->
            hashRow(hash = "%040x".format(index))
        }
        assertEquals(
            3,
            TorBoxInstantRules.freshHashes(rows, emptySet(), limit = 3).size
        )
        assertEquals(0, TorBoxInstantRules.freshHashes(rows, emptySet(), limit = 0).size)
    }

    @Test
    fun `a short hash the check could not look up is skipped`() {
        assertEquals(
            emptyList<String>(),
            TorBoxInstantRules.freshHashes(listOf(hashRow(hash = "abc")), emptySet())
        )
    }
}
