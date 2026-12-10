package com.kennyb1201.kbstream.data.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The notification id bands are disjoint (audit 2026-12-10).
 *
 * An id collision in one NotificationManager namespace makes the later alert
 * replace the earlier one, and the survivor's tap opens the wrong target. The
 * three rules files each masked their hash into "their own" band, but nothing
 * held the table: the app's install-complete alert shipped as a bare 4001, which
 * is inside the new-episode band because a show's id there is a raw 29-bit hash.
 *
 * So the table is pinned here - every kind reads back as its own band, for hashes
 * at both ends of the Int range - and the old 4001 is pinned as the bug it was.
 */
class NotificationIdBandsTest {

    private val edges = intArrayOf(0, 1, -1, 4001, Int.MAX_VALUE, Int.MIN_VALUE, 0x1FFFFFFF)

    @Test
    fun `every kind reads back as its own band`() {
        assertEquals(NotificationIdBands.EPISODE, NotificationIdBands.bandOf(
            NotificationIdBands.inBand(NotificationIdBands.EPISODE, "tt1234567".hashCode())
        ))
        assertEquals(NotificationIdBands.LIVE_REMINDER, NotificationIdBands.bandOf(
            NotificationIdBands.inBand(NotificationIdBands.LIVE_REMINDER, "bbc1|1".hashCode())
        ))
        assertEquals(NotificationIdBands.SPORTS_GAME, NotificationIdBands.bandOf(
            NotificationIdBands.inBand(NotificationIdBands.SPORTS_GAME, "401".hashCode())
        ))
        assertEquals(NotificationIdBands.APP, NotificationIdBands.bandOf(
            NotificationIdBands.app(4001)
        ))
    }

    @Test
    fun `no two kinds can meet, whatever the hash`() {
        val bands = intArrayOf(
            NotificationIdBands.EPISODE,
            NotificationIdBands.LIVE_REMINDER,
            NotificationIdBands.SPORTS_GAME,
            NotificationIdBands.APP
        )
        bands.forEachIndexed { i, band ->
            edges.forEach { hash ->
                val id = NotificationIdBands.inBand(band, hash)
                bands.forEachIndexed { j, other ->
                    if (i != j) {
                        assertNotEquals(
                            "$band with hash $hash must not land in band $other",
                            other,
                            NotificationIdBands.bandOf(id)
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `the app's own alert is out of the episode band`() {
        val update = NotificationIdBands.app(4001)
        assertEquals(NotificationIdBands.APP, NotificationIdBands.bandOf(update))
        // The bug this fixes: the shipped value belonged to a show's id space.
        assertEquals(NotificationIdBands.EPISODE, NotificationIdBands.bandOf(4001))
        assertEquals(0x60000FA1, update)
    }

    @Test
    fun `the rules keep their shipped ranges`() {
        // The bands must not drift: an existing posted alert is replaced by an
        // id, so a moved band is a duplicate alert on the next launch.
        assertEquals(0x00000000, NotificationIdBands.EPISODE)
        assertEquals(0x20000000, NotificationIdBands.LIVE_REMINDER)
        assertEquals(0x40000000, NotificationIdBands.SPORTS_GAME)
        assertEquals(0x60000000, NotificationIdBands.APP)
    }

    @Test
    fun `a show hashing to the old update id now lands in its own band`() {
        // Exact tie of the two keys that used to collide: the hash 4001.
        val episode = NotificationIdBands.inBand(NotificationIdBands.EPISODE, 4001)
        val update = NotificationIdBands.app(4001)
        assertNotEquals(episode, update)
        assertTrue(NotificationIdBands.bandOf(episode) < NotificationIdBands.bandOf(update))
    }
}
