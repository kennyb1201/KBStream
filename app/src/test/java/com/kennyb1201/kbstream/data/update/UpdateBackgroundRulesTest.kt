package com.kennyb1201.kbstream.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Background updates (spec 2026-12-08, F2) and per-ABI asset choice (F3).
 *
 * The decisions live in [UpdateIdleGate] and [UpdateAssetSelection] so both can
 * be pinned without a WorkManager, a package installer or a release: the idle
 * table is the one that must never be wrong (an install mid-film restarts the
 * app), and the ABI table is the one that must never hand a v7a stick an arm64
 * APK.
 */
class UpdateBackgroundRulesTest {

    private fun idle(
        playback: Boolean = false,
        player: Boolean = false,
        guide: Boolean = false,
        foreground: Boolean = false,
        backgroundedMs: Long = 10 * 60 * 1000L
    ) = UpdateIdleState(
        playbackActive = playback,
        playerSessionActive = player,
        guideSessionActive = guide,
        appForeground = foreground,
        backgroundedForMs = backgroundedMs
    )

    // ── F2: the idle table ─────────────────────────────────────────

    @Test
    fun `an idle backgrounded app may install`() {
        assertTrue(UpdateIdleGate.mayInstall(idle()))
    }

    @Test
    fun `anything playing, in front, or inside the grace period refuses`() {
        assertFalse(
            "playback is the one thing the spec forbids installing over",
            UpdateIdleGate.mayInstall(idle(playback = true))
        )
        assertFalse(
            "a player activity exists even if the engine is between states",
            UpdateIdleGate.mayInstall(idle(player = true))
        )
        assertFalse(
            "the channel guide owns the screen",
            UpdateIdleGate.mayInstall(idle(guide = true))
        )
        assertFalse(
            "the app is in front",
            UpdateIdleGate.mayInstall(idle(foreground = true))
        )
        assertFalse(
            "a Home-and-back inside the grace period is not idle",
            UpdateIdleGate.mayInstall(idle(backgroundedMs = UpdateIdleGate.GRACE_MS - 1))
        )
        assertTrue(
            "exactly the grace is enough",
            UpdateIdleGate.mayInstall(idle(backgroundedMs = UpdateIdleGate.GRACE_MS))
        )
    }

    @Test
    fun `one attempt per version per day, and a new version gets its own`() {
        val day = UpdateIdleGate.ATTEMPT_INTERVAL_MS
        val now = 1_000_000_000_000L
        assertTrue(
            "never attempted",
            UpdateIdleGate.attemptAllowed(0L, 0L, 900L, now)
        )
        assertFalse(
            "spent a moment ago",
            UpdateIdleGate.attemptAllowed(900L, now - 1000L, 900L, now)
        )
        assertTrue(
            "a day later",
            UpdateIdleGate.attemptAllowed(900L, now - day, 900L, now)
        )
        assertTrue(
            "a different version is a different budget",
            UpdateIdleGate.attemptAllowed(900L, now - 1000L, 901L, now, intervalMs = day)
        )
        assertTrue("the window is a day", day == 86_400_000L)
    }

    @Test
    fun `playback presence survives a hand-over and cannot go negative`() {
        PlaybackPresence.reset()
        PlaybackPresence.exit()
        assertFalse("exiting with nobody in does nothing", PlaybackPresence.isActive)
        PlaybackPresence.enter()
        PlaybackPresence.enter()
        assertTrue(PlaybackPresence.isActive)
        PlaybackPresence.exit()
        assertTrue("the engine hand-over still counts as a session", PlaybackPresence.isActive)
        PlaybackPresence.exit()
        assertFalse(PlaybackPresence.isActive)
        PlaybackPresence.reset()
    }

    @Test
    fun `the background clock starts when the last activity stops`() {
        AppPresence.reset()
        AppPresence.enter()
        assertEquals(0L, AppPresence.backgroundedForMs(nowMs = 5_000L))
        AppPresence.exit(nowMs = 5_000L)
        assertEquals(0L, AppPresence.backgroundedForMs(nowMs = 5_000L))
        assertEquals(95_000L, AppPresence.backgroundedForMs(nowMs = 100_000L))
        // A second activity starting and immediately stopping restarts the
        // clock, not double-counts it.
        AppPresence.enter()
        AppPresence.exit(nowMs = 200_000L)
        assertEquals(0L, AppPresence.backgroundedForMs(nowMs = 200_000L))
        AppPresence.reset()
    }

    // ── F3: asset selection ────────────────────────────────────────

    private val arm64 = UpdateApkAsset("kbstream-0.9.700-build5-arm64-v8a.apk", "arm64-v8a", "a", 30)
    private val v7a = UpdateApkAsset("kbstream-0.9.700-build5-armeabi-v7a.apk", "armeabi-v7a", "b", 20)
    private val universal = UpdateApkAsset("app-release.apk", "universal", "c", 50)

    @Test
    fun `the device's own ABI order decides`() {
        assertEquals(
            arm64,
            UpdateAssetSelection.pick(listOf("arm64-v8a", "armeabi-v7a"), listOf(v7a, arm64, universal))
        )
        assertEquals(
            v7a,
            UpdateAssetSelection.pick(listOf("armeabi-v7a", "armeabi"), listOf(arm64, v7a, universal))
        )
        assertEquals(
            "an arm64 box that somehow reports v7a first still takes what it can run",
            v7a,
            UpdateAssetSelection.pick(listOf("armeabi-v7a", "arm64-v8a"), listOf(arm64, v7a, universal))
        )
    }

    @Test
    fun `an ABI the device cannot run is never picked`() {
        assertNull(
            "x86_64 with only ARM assets and no universal: nothing is safe",
            UpdateAssetSelection.pick(listOf("x86_64", "x86"), listOf(arm64, v7a))
        )
        assertEquals(
            universal,
            UpdateAssetSelection.pick(listOf("x86_64", "x86"), listOf(arm64, v7a, universal))
        )
    }

    @Test
    fun `a release with no per-ABI assets keeps the old single APK`() {
        assertNull(
            "the caller falls back to the first .apk asset and the top-level hash",
            UpdateAssetSelection.pick(listOf("arm64-v8a"), emptyList())
        )
        assertNull(
            "likewise for a release that only lists entries without an abi",
            UpdateAssetSelection.pick(
                listOf("arm64-v8a"),
                listOf(UpdateApkAsset("app-release.apk", null, "c"))
            )
        )
    }
}
