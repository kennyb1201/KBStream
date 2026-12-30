package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule behind the shared Simkl disk-cache table.
 *
 * Reported bug: after switching profiles, the previous profile's Upcoming rail
 * sometimes stayed on the new profile until a force-close - and not always
 * even then. The memory half is cleared on a switch; the 12h DISK blob was the
 * part a restart could not fix, because the key named only the profile. A
 * fetch started under the outgoing profile resolves its Simkl token before the
 * switch but its cache key after it, so it filed the old account's library
 * under the incoming profile's slot. The key therefore has to name the account
 * as well as the profile.
 */
class SimklCacheKeysTest {

    private val tokenA = "simkl-token-account-a"
    private val tokenB = "simkl-token-account-b"

    @Test
    fun `the same account always resolves to the same key`() {
        // Stability is what makes the blob reusable at all: a value that
        // changed between calls would miss the blob the previous call wrote
        // and re-download the whole show library on every launch.
        assertEquals(
            SimklCacheKeys.discriminator(tokenA),
            SimklCacheKeys.discriminator(tokenA)
        )
        assertEquals(
            SimklCacheKeys.scoped("profile-1/simkl:all_show_items", tokenA),
            SimklCacheKeys.scoped("profile-1/simkl:all_show_items", tokenA)
        )
    }

    @Test
    fun `two accounts never share a key`() {
        assertNotEquals(
            SimklCacheKeys.discriminator(tokenA),
            SimklCacheKeys.discriminator(tokenB)
        )
        assertNotEquals(
            SimklCacheKeys.scoped("profile-1/simkl:all_show_items", tokenA),
            SimklCacheKeys.scoped("profile-1/simkl:all_show_items", tokenB)
        )
    }

    @Test
    fun `two profiles never share a key`() {
        // The account half alone is not enough: two profiles can be connected
        // to one account, but one profile can also hold two accounts across a
        // session. Both dimensions have to be in the key.
        assertNotEquals(
            SimklCacheKeys.scoped("profile-1/simkl:all_show_items", tokenA),
            SimklCacheKeys.scoped("profile-2/simkl:all_show_items", tokenA)
        )
    }

    @Test
    fun `the key carries a fixed-width digest, not the token`() {
        val discriminator = SimklCacheKeys.discriminator(tokenA)

        // 6 bytes as hex - short enough to stay well inside the cache key
        // limit, long enough that two accounts cannot collide by accident.
        assertEquals(12, discriminator.length)
        assertTrue(discriminator.all { it in "0123456789abcdef" })

        val key = SimklCacheKeys.scoped("profile-1/simkl:all_show_items", tokenA)
        assertTrue(key.startsWith("profile-1/simkl:all_show_items#"))
        assertTrue(key.endsWith(discriminator))

        // These keys sit as plain text in the shared cache table, so a working
        // credential must never be readable from one.
        assertFalse(key.contains(tokenA))
    }

    @Test
    fun `an empty token still yields a usable key`() {
        // A profile that never connected Simkl reaches the cache with a blank
        // token; that must resolve to a key rather than throwing out of a
        // lookup.
        val key = SimklCacheKeys.scoped("simkl:continue_watching", "")

        assertTrue(key.startsWith("simkl:continue_watching#"))
        assertFalse(key.contains("null"))
    }

    /*
     * The Continue Watching fetch's publish guard.
     *
     * Reported bug: a finished show stayed on the rail for about three minutes
     * - exactly the feed's TTL - after the viewer went home. The completion
     * push invalidates the feed, but the resume refresh Home had already
     * issued was still in flight and re-cached the pre-completion list with a
     * fresh timestamp; the read the completion then asked for hit that fresh
     * copy and skipped the network, so nothing re-resolved until the TTL
     * expired. The publish guard refuses that write.
     */

    @Test
    fun `a fetch may publish when nothing moved while it ran`() {
        assertTrue(
            SimklCacheKeys.mayPublishContinueWatchingFetch(
                fetchedOwner = "profile-1",
                currentOwner = "profile-1",
                fetchedEpoch = 3L,
                currentEpoch = 3L
            )
        )
    }

    @Test
    fun `a fetch refuses to publish once the feed was invalidated`() {
        // The completion push bumps the epoch while the fetch is in flight.
        assertFalse(
            SimklCacheKeys.mayPublishContinueWatchingFetch(
                fetchedOwner = "profile-1",
                currentOwner = "profile-1",
                fetchedEpoch = 3L,
                currentEpoch = 4L
            )
        )
    }

    @Test
    fun `a fetch refuses to publish once the profile changed`() {
        assertFalse(
            SimklCacheKeys.mayPublishContinueWatchingFetch(
                fetchedOwner = "profile-1",
                currentOwner = "profile-2",
                fetchedEpoch = 3L,
                currentEpoch = 3L
            )
        )
    }

    @Test
    fun `a fetch refuses to publish when both moved`() {
        assertFalse(
            SimklCacheKeys.mayPublishContinueWatchingFetch(
                fetchedOwner = "profile-1",
                currentOwner = "profile-2",
                fetchedEpoch = 3L,
                currentEpoch = 9L
            )
        )
    }

    @Test
    fun `a stored blob carries the token fingerprint and only decodes for that token`() {
        val payload = "{\"items\":[1,2]}"
        val encoded = SimklCacheKeys.encodeTokenBlob(tokenA, payload)

        assertTrue(encoded.startsWith("simkl-blob-1|"))
        assertFalse("the token itself is never stored", encoded.contains(tokenA))
        assertEquals(payload, SimklCacheKeys.decodeTokenBlob(tokenA, encoded))
        assertNull(
            "a rotated or different account token must not read the old blob",
            SimklCacheKeys.decodeTokenBlob(tokenB, encoded)
        )
    }

    @Test
    fun `a legacy raw blob is discarded instead of being served`() {
        assertNull(SimklCacheKeys.decodeTokenBlob(tokenA, "{\"items\":[]}"))
        assertNull(SimklCacheKeys.decodeTokenBlob(tokenA, "simkl-blob-1|"))
        assertNull(SimklCacheKeys.decodeTokenBlob(tokenA, "simkl-blob-1||payload"))
    }
}
