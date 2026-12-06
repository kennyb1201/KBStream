package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate in front of the next-episode preload (2026-12-06).
 *
 * The network work itself only runs on a device, but every reason NOT to run it
 * is a decision this rule owns - so they are all pinned here instead of being
 * trusted to the call site.
 */
class NextSourcePrewarmTest {

    @Test
    fun `an enabled, unused, ordinary episode target is warmed`() {
        assertTrue(
            NextSourcePrewarm.shouldWarm(
                enabled = true,
                alreadyWarmed = false,
                contentType = "series",
                streamId = "tt1234567:2:5"
            )
        )
    }

    @Test
    fun `the switch being off means nothing is fetched early`() {
        assertFalse(
            NextSourcePrewarm.shouldWarm(
                enabled = false,
                alreadyWarmed = false,
                contentType = "series",
                streamId = "tt1234567:2:5"
            )
        )
    }

    @Test
    fun `a session warms once, not on every card redraw`() {
        assertFalse(
            NextSourcePrewarm.shouldWarm(
                enabled = true,
                alreadyWarmed = true,
                contentType = "series",
                streamId = "tt1234567:2:5"
            )
        )
    }

    @Test
    fun `a live channel has no next episode to warm`() {
        assertFalse(
            NextSourcePrewarm.shouldWarm(
                enabled = true,
                alreadyWarmed = false,
                contentType = "channel",
                streamId = "https://example.com/live.m3u8"
            )
        )
    }

    @Test
    fun `a missing id or type cannot be asked of an add-on`() {
        assertFalse(
            NextSourcePrewarm.shouldWarm(
                enabled = true,
                alreadyWarmed = false,
                contentType = "series",
                streamId = " "
            )
        )
        assertFalse(
            NextSourcePrewarm.shouldWarm(
                enabled = true,
                alreadyWarmed = false,
                contentType = null,
                streamId = "tt1234567:2:5"
            )
        )
    }
}
