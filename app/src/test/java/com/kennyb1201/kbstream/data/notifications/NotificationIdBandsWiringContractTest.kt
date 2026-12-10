package com.kennyb1201.kbstream.data.notifications

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every kind of alert takes its id from the one band table.
 *
 * The audit finding was not that a band was wrong - three of them were right -
 * but that each file masked its own id by hand and the app's own fixed alert was
 * outside the scheme altogether. A fourth reader of that table could not exist
 * and go unnoticed, so this pins the call sites: the four producers ask
 * [NotificationIdBands], and none of them spells a band out as a literal again.
 */
class NotificationIdBandsWiringContractTest {

    private val bands = source("data/notifications/NotificationIdBands.kt")
    private val episodes = source("data/notifications/NewEpisodeRules.kt")
    private val reminders = source("data/notifications/ReminderRules.kt")
    private val games = source("data/notifications/SportsGameReminderRules.kt")
    private val center = source("data/notifications/NotificationCenter.kt")

    @Test
    fun `the three rule files ask the table`() {
        assertTrue(episodes.contains("NotificationIdBands.inBand(NotificationIdBands.EPISODE"))
        assertTrue(reminders.contains("NotificationIdBands.inBand(NotificationIdBands.LIVE_REMINDER"))
        assertTrue(games.contains("NotificationIdBands.inBand("))
        assertTrue(games.contains("NotificationIdBands.SPORTS_GAME"))
    }

    @Test
    fun `no rule file spells a band out again`() {
        assertFalse(
            "a literal band is the drift this table exists to stop",
            episodes.contains("0x20000000 or") || reminders.contains("0x20000000 or")
        )
        assertFalse(
            "the game band is stated once, in the table",
            games.contains("0x40000000 or")
        )
    }

    @Test
    fun `the app's own alert is filed under the app band`() {
        assertTrue(
            center.contains("NotificationIdBands.app(4001)")
        )
        assertFalse(
            "the bare id that collided with the episode band must not come back",
            // The legacy constant keeps the number on purpose, so this looks for
            // the declaration that POSTS with it, not for the digits.
            center.contains("const val UPDATE_INSTALLED_ID = 4001")
        )
        assertTrue(
            "and an upgrade must drop the alert a pre-fix build left behind",
            center.contains("LEGACY_UPDATE_INSTALLED_ID") &&
                center.contains("cancel(LEGACY_UPDATE_INSTALLED_ID)")
        )
    }

    @Test
    fun `the table states the four bands and their mask`() {
        listOf("EPISODE", "LIVE_REMINDER", "SPORTS_GAME", "APP").forEach { band ->
            assertTrue("the table names $band", bands.contains("val $band = 0x"))
        }
        assertTrue(bands.contains("const val MASK = 0x1FFFFFFF"))
        assertTrue(bands.contains("fun bandOf(id: Int): Int = id and MASK.inv()"))
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
