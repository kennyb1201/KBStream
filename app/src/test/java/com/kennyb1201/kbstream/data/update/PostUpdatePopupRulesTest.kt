package com.kennyb1201.kbstream.data.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pure decision table for the post-update popup (spec 2026-12-17, F1). */
class PostUpdatePopupRulesTest {

    private fun decide(
        lastSeen: Long,
        pendingPopup: Long = 0L,
        current: Long,
        firstInstallTime: Long = 1_000L,
        lastUpdateTime: Long = 2_000L,
        pendingInstallCode: Long = 0L
    ) = PostUpdatePopupRules.decide(
        lastSeen = lastSeen,
        pendingPopup = pendingPopup,
        current = current,
        firstInstallTime = firstInstallTime,
        lastUpdateTime = lastUpdateTime,
        pendingInstallCode = pendingInstallCode
    )

    @Test
    fun `fresh install seeds silently`() {
        assertEquals(
            PostUpdatePopupRules.Decision.SEED,
            decide(
                lastSeen = 0L,
                current = 100L,
                firstInstallTime = 1_000L,
                lastUpdateTime = 1_000L
            )
        )
    }

    @Test
    fun `a pending popup for the running build shows again after a crash`() {
        assertEquals(
            PostUpdatePopupRules.Decision.SHOW,
            decide(lastSeen = 100L, pendingPopup = 100L, current = 100L)
        )
    }

    @Test
    fun `first build with the feature shows only when the in-app marker proves it`() {
        assertEquals(
            PostUpdatePopupRules.Decision.SHOW,
            decide(
                lastSeen = 0L,
                current = 100L,
                pendingInstallCode = 100L
            )
        )
        assertEquals(
            PostUpdatePopupRules.Decision.SEED,
            decide(
                lastSeen = 0L,
                current = 100L,
                pendingInstallCode = 0L
            )
        )
    }

    @Test
    fun `an increased version shows`() {
        assertEquals(
            PostUpdatePopupRules.Decision.SHOW,
            decide(lastSeen = 99L, current = 100L)
        )
    }

    @Test
    fun `same version is quiet`() {
        assertEquals(
            PostUpdatePopupRules.Decision.NONE,
            decide(lastSeen = 100L, current = 100L)
        )
    }

    @Test
    fun `a downgrade follows down silently`() {
        assertEquals(
            PostUpdatePopupRules.Decision.DOWNGRADE,
            decide(lastSeen = 100L, current = 99L)
        )
    }

    @Test
    fun `a package manager failure never guesses`() {
        assertEquals(
            PostUpdatePopupRules.Decision.NONE,
            decide(lastSeen = 99L, current = 0L)
        )
    }
}
