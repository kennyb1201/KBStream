package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Recovery tries the English rows before it crosses into the sunk class (spec
 * 2026-12-08 addendum, third paste).
 *
 * The 13:09 paste on 2026-12-09 read `no honest source left, crossing to #22/24
 * DUBBED/PL · above: 17-21 dead-addon` — and the viewer confirmed those English
 * rows above worked. The dead mark belonged to their ADD-ON and was set by an
 * earlier link's failure, so the walk counted five untried honest rows as
 * exhausted and started a Polish-only copy instead.
 *
 * The rule these pin: a dead mark is not exhaustion, and the sunk class is only
 * reached after every honest row has been offered. Plain list order is unchanged
 * inside each tier, and an all-sunk list still advances exactly as it did.
 */
class SourceRecoveryOrderTest {

    private fun row(title: String, addon: String, url: String = "https://h/$addon.mkv") =
        Stream(name = addon, title = title, url = url)

    // The paste's shape: honest/English rows in the middle, sunk rows after them.
    private val polish = row("WEB-DL MKV DUBBED/PL", "TorBox")
    private val english = row("PAW Patrol [Hindi & English] Dual Audio", "HubDrive")
    private val english2 = row("PAW Patrol 1080p WEB-DL", "HubDrive")
    private val russian = row("PAW Patrol 720p RUS", "RusAddon")

    private val sources = listOf(english, english2, polish, russian)
    private val addons = listOf("HubDrive", "HubDrive", "TorBox", "RusAddon")

    /**
     * The dead set as [SourceAddonSession.markDead] stores it: the add-on name is
     * normalized when it is marked, and [SourceAddonSession.isDead] normalizes the
     * list's name to compare - so a test that passes the raw label would be
     * testing nothing.
     */
    private fun dead(vararg addons: String): Set<String> =
        addons.map(SourceAddonSession::normalize).toSet()

    private fun next(fromIndex: Int, dead: Set<String>): Int? =
        SourceAddonSession.nextIndex(
            addons = addons,
            fromIndex = fromIndex,
            dead = dead,
            sunk = { i -> StreamRanker.isKnownBadStream(sources[i], "en") }
        )

    /** The ranker must agree with the rows this test calls sunk. */
    @Test
    fun `the test rows are what they claim to be`() {
        assertFalse(StreamRanker.isKnownBadStream(english, "en"))
        assertFalse(StreamRanker.isKnownBadStream(english2, "en"))
        assertTrue(StreamRanker.isKnownBadStream(polish, "en"))
        assertTrue(StreamRanker.isKnownBadStream(russian, "en"))
    }

    @Test
    fun `a dead add-on does not hand the walk a foreign row`() {
        // What the walk did: skip the dead-marked honest rows and land on the dub.
        // What it must do: offer the honest row anyway.
        assertEquals(
            "the honest row from the dead-marked add-on is the pick",
            1,
            next(fromIndex = 1, dead = dead("HubDrive"))
        )
    }

    @Test
    fun `a sunk row above an honest one is stepped past, not landed on`() {
        val sunkFirst = listOf(polish, english2, russian)
        val sunkAddons = listOf("TorBox", "HubDrive", "RusAddon")
        assertEquals(
            "the live honest row at 2 is the pick",
            1,
            SourceAddonSession.nextIndex(
                addons = sunkAddons,
                fromIndex = 0,
                dead = emptySet(),
                sunk = { i -> StreamRanker.isKnownBadStream(sunkFirst[i], "en") }
            )
        )
    }

    @Test
    fun `an all-sunk list still advances in rank order`() {
        val allSunk = listOf(polish, russian)
        val allSunkAddons = listOf("TorBox", "RusAddon")
        fun walk(from: Int, dead: Set<String>) = SourceAddonSession.nextIndex(
            addons = allSunkAddons,
            fromIndex = from,
            dead = dead,
            sunk = { i -> StreamRanker.isKnownBadStream(allSunk[i], "en") }
        )
        assertEquals("the best foreign row still heads it", 0, walk(0, emptySet()))
        assertEquals("and the walk still steps over a dead add-on", 1, walk(0, dead("TorBox")))
    }

    @Test
    fun `the dead-skip still works inside the honest tier`() {
        val honest = listOf(
            row("Some Film 720p WEB-DL", "DeadAddon"),
            row("Some Film 1080p WEB-DL", "LiveAddon")
        )
        val honestAddons = listOf("DeadAddon", "LiveAddon")
        assertEquals(
            "a live honest row outranks a dead-marked honest one",
            1,
            SourceAddonSession.nextIndex(
                addons = honestAddons,
                fromIndex = 0,
                dead = dead("DeadAddon"),
                sunk = { false }
            )
        )
    }

    @Test
    fun `the line above the pick names each row's reason`() {
        val above = SourceAddonSession.passedAbove(
            sources = sources,
            addons = addons,
            dead = dead("HubDrive"),
            fromIndex = 0,
            landed = 2,
            preferredLanguage = "en"
        )
        assertEquals(
            "the honest row is named as dead-marked, not as sunk",
            listOf("1 dead-addon", "2 dead-addon"),
            above
        )
        val aboveTheDub = SourceAddonSession.passedAbove(
            sources = sources,
            addons = addons,
            dead = emptySet(),
            fromIndex = 0,
            landed = 2,
            preferredLanguage = "en"
        )
        assertEquals(
            "and an honest row passed by the ranker's order says so",
            listOf("1 skipped", "2 skipped"),
            aboveTheDub
        )
    }
}
