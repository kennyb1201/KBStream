package com.kennyb1201.kbstream.ui.sync

import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two launch dialogs of 2026-12-13: the sync password prompt and the update
 * offer.
 *
 * The phone report is `the sync password dialog keeps showing up in the
 * background on phone behind the update dialog even after entering pw`, and it
 * had two causes:
 *
 *  - the ring reads LOCKED from process start until the local key restores, so a
 *    prompt drawn in that window asks a device that is not locked;
 *  - both are separate `Dialog` windows, and nothing ordered them, so the update
 *    offer drew over the password prompt.
 *
 * These cases are the whole decision table, so neither cause can come back
 * without a red test.
 */
class SyncRingLaunchDialogContractTest {

    private fun prompt(
        signedIn: Boolean = true,
        restoreSettled: Boolean = true,
        ringState: SyncKeyRing.State = SyncKeyRing.State.LOCKED,
        profileCount: Int = 0,
        skippedLocked: Int = 0,
        dismissed: Boolean = false,
        launchDialogHeld: Boolean = false
    ) = SyncRingDialogRules.shouldPromptUnlock(
        signedIn = signedIn,
        restoreSettled = restoreSettled,
        ringState = ringState,
        profileCount = profileCount,
        skippedLocked = skippedLocked,
        dismissed = dismissed,
        launchDialogHeld = launchDialogHeld
    )

    private fun notice(
        signedIn: Boolean = true,
        restoreSettled: Boolean = true,
        ringState: SyncKeyRing.State = SyncKeyRing.State.NEEDS_RECONNECT,
        dismissed: Boolean = false,
        launchDialogHeld: Boolean = false
    ) = SyncRingDialogRules.shouldShowReconnect(
        signedIn = signedIn,
        restoreSettled = restoreSettled,
        ringState = ringState,
        dismissed = dismissed,
        launchDialogHeld = launchDialogHeld
    )

    // ── F1: a restore that has not answered is not a locked device ──────────

    @Test
    fun `no prompt while the restore has not answered`() {
        assertFalse(
            "the transient LOCKED window of a cold start is not a missing key",
            prompt(restoreSettled = false, profileCount = 0)
        )
    }

    @Test
    fun `no prompt while the restore has not answered, even with skipped keys`() {
        // The phone's own shape: profiles present, secret rows skipped, ring not
        // yet restored. This is what drew the dialog behind the update offer.
        assertFalse(
            "a skip counted before the restore answered proves nothing",
            prompt(restoreSettled = false, profileCount = 4, skippedLocked = 3)
        )
    }

    // ── The case the prompt exists for (2026-12-12, Fire Stick) ────────────

    @Test
    fun `a settled locked device with no profiles is asked`() {
        assertTrue(
            "the downgrade case: the session came back, the key did not",
            prompt(restoreSettled = true, profileCount = 0)
        )
    }

    @Test
    fun `a settled locked device with skipped secret rows is asked`() {
        assertTrue(
            "profiles but no key: the tracker rows were skipped, so ask",
            prompt(restoreSettled = true, profileCount = 4, skippedLocked = 2)
        )
    }

    @Test
    fun `a settled locked device with nothing skipped is not nagged`() {
        assertFalse(
            "profiles, no key, nothing secret in the account: there is nothing to say",
            prompt(restoreSettled = true, profileCount = 4, skippedLocked = 0)
        )
    }

    @Test
    fun `an unlocked device is never asked`() {
        assertFalse(
            "UNLOCKED is the ordinary case",
            prompt(restoreSettled = true, ringState = SyncKeyRing.State.UNLOCKED)
        )
        assertFalse(
            "and a ring that needs a reconnect gets the notice, not a password field",
            prompt(restoreSettled = true, ringState = SyncKeyRing.State.NEEDS_RECONNECT)
        )
    }

    @Test
    fun `a signed-out device is never asked`() {
        assertFalse(prompt(signedIn = false))
        assertFalse(notice(signedIn = false))
    }

    @Test
    fun `a dismissed prompt stays dismissed`() {
        assertFalse(prompt(dismissed = true))
        assertFalse(notice(dismissed = true))
    }

    // ── F2: one launch dialog at a time ────────────────────────────────────

    @Test
    fun `a higher-or-equal dialog holds the password prompt`() {
        assertTrue(
            "its own condition holds",
            prompt(profileCount = 0)
        )
        assertFalse(
            "a higher-or-equal holder keeps the slot, so it waits",
            prompt(profileCount = 0, launchDialogHeld = true)
        )
        assertTrue(
            "and draws once the holder goes",
            prompt(profileCount = 0, launchDialogHeld = false)
        )
    }

    @Test
    fun `a higher-or-equal dialog holds the reconnect notice`() {
        assertTrue(notice())
        assertFalse(notice(launchDialogHeld = true))
    }

    @Test
    fun `the reconnect notice waits for the restore too`() {
        assertFalse(
            "NEEDS_RECONNECT cannot be concluded before a restore answered",
            notice(restoreSettled = false)
        )
        assertTrue(notice(restoreSettled = true))
    }

    // ── The gate itself ────────────────────────────────────────────────────

    @Test
    fun `the update dialog holds and releases the gate`() {
        LaunchDialogGate.noteUpdateDialog(true)
        assertTrue(LaunchDialogGate.updateDialogShowing.value)
        LaunchDialogGate.noteUpdateDialog(false)
        assertFalse(
            "a dialog that stopped drawing must not keep the window",
            LaunchDialogGate.updateDialogShowing.value
        )
    }

    @Test
    fun `the gate orders sync keys before setup before post-update before offer`() {
        val all = setOf(
            LaunchDialogGate.Request.UPDATE_OFFER,
            LaunchDialogGate.Request.POST_UPDATE_POPUP,
            LaunchDialogGate.Request.SETUP_APPROVAL,
            LaunchDialogGate.Request.SYNC_UNLOCK
        )
        assertEquals(
            "sync keys outrank everything below",
            LaunchDialogGate.Request.SYNC_UNLOCK,
            LaunchDialogGate.decide(all)
        )
        assertEquals(
            "setup approval outranks the post-update popup and the offer",
            LaunchDialogGate.Request.SETUP_APPROVAL,
            LaunchDialogGate.decide(all - LaunchDialogGate.Request.SYNC_UNLOCK)
        )
        assertEquals(
            "the post-update popup outranks the offer",
            LaunchDialogGate.Request.POST_UPDATE_POPUP,
            LaunchDialogGate.decide(
                setOf(
                    LaunchDialogGate.Request.UPDATE_OFFER,
                    LaunchDialogGate.Request.POST_UPDATE_POPUP
                )
            )
        )
        assertEquals(
            "the offer draws when nothing higher is eligible",
            LaunchDialogGate.Request.UPDATE_OFFER,
            LaunchDialogGate.decide(setOf(LaunchDialogGate.Request.UPDATE_OFFER))
        )
        assertEquals("nothing eligible means no dialog", null, LaunchDialogGate.decide(emptySet()))
    }

    @Test
    fun `the gate grants one request and releases to the next`() {
        try {
            LaunchDialogGate.request(LaunchDialogGate.Request.UPDATE_OFFER)
            LaunchDialogGate.request(LaunchDialogGate.Request.POST_UPDATE_POPUP)
            assertTrue(LaunchDialogGate.granted(LaunchDialogGate.Request.POST_UPDATE_POPUP))
            assertFalse(LaunchDialogGate.granted(LaunchDialogGate.Request.UPDATE_OFFER))

            LaunchDialogGate.request(LaunchDialogGate.Request.SYNC_UNLOCK)
            assertTrue(LaunchDialogGate.granted(LaunchDialogGate.Request.SYNC_UNLOCK))
            assertTrue(
                "a lower dialog sees the higher-or-equal holder",
                LaunchDialogGate.heldAtOrAbove(LaunchDialogGate.Priority.POST_UPDATE_POPUP)
            )
            assertFalse(
                "the holder excludes itself when reading the gate",
                LaunchDialogGate.heldAtOrAbove(
                    LaunchDialogGate.Priority.SYNC_KEYS,
                    except = LaunchDialogGate.Request.SYNC_UNLOCK
                )
            )

            LaunchDialogGate.release(LaunchDialogGate.Request.SYNC_UNLOCK)
            assertTrue(
                "dismissing the higher dialog releases the slot in the same launch",
                LaunchDialogGate.granted(LaunchDialogGate.Request.POST_UPDATE_POPUP)
            )
            LaunchDialogGate.release(LaunchDialogGate.Request.POST_UPDATE_POPUP)
            assertTrue(LaunchDialogGate.granted(LaunchDialogGate.Request.UPDATE_OFFER))
            LaunchDialogGate.release(LaunchDialogGate.Request.UPDATE_OFFER)
            assertEquals(null, LaunchDialogGate.holder.value)
        } finally {
            listOf(
                LaunchDialogGate.Request.UPDATE_OFFER,
                LaunchDialogGate.Request.POST_UPDATE_POPUP,
                LaunchDialogGate.Request.SYNC_UNLOCK
            ).forEach { request ->
                while ((LaunchDialogGate.activeRequests.value[request] ?: 0) > 0) {
                    LaunchDialogGate.release(request)
                }
            }
        }
    }

    @Test
    fun `the shell composes each ring dialog once, not once per screen`() {
        // The second half of the phone report was a per-screen COMPOSITION of the
        // prompt: it lived inside `renderScreen`, and an AnimatedContent
        // transition composes the outgoing and incoming screen together, so the
        // password dialog existed twice for every transition. One call site at
        // the shell is what makes the arbitration above a real "one dialog".
        val shell = read("com/kennyb1201/kbstream/MainActivity.kt")
        assertEquals(
            "one unlock prompt for the whole shell",
            1,
            countOf(shell, "com.kennyb1201.kbstream.ui.sync.SyncRingUnlockPrompt()")
        )
        assertEquals(
            "one reconnect notice for the whole shell",
            1,
            countOf(shell, "com.kennyb1201.kbstream.ui.sync.SyncRingReconnectNotice()")
        )
    }

    @Test
    fun `exactly one of the two dialogs can draw per launch`() {
        val phases = listOf(false, true)
        phases.forEach { held ->
            val promptDrawn = prompt(profileCount = 0, launchDialogHeld = held)
            // `launchDialogHeld` is true WHILE the update offer draws a phase -
            // the offer sets it and both ring dialogs read it (see the rule's
            // own doc). So the offer is up in exactly the phases it holds, and
            // this model had it backwards, which made the two draw together in
            // the very case the test exists to forbid.
            val updateDrawn = held
            assertEquals(
                "held=$held: the prompt and the update offer must never share the window",
                1,
                listOf(promptDrawn, updateDrawn).count { it }
            )
        }
    }

    private fun countOf(text: String, token: String): Int {
        var found = 0
        var from = text.indexOf(token)
        while (from >= 0) {
            found++
            from = text.indexOf(token, from + token.length)
        }
        return found
    }

    private fun read(path: String): String {
        val file = File(sourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun sourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
