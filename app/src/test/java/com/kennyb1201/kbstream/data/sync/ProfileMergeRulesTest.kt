package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F3 (release blocker spec 2026-12-11): a profiles blob merges per record by
 * last-write-wins, a PIN clear propagates, and a legacy blob changes nothing.
 *
 * The old merge was "remote wins per id" with one exception - an absent
 * `pinHash` kept the local one. That is why a stale phone could revert a ceiling
 * the TV had just tightened, and why clearing a PIN never reached the other
 * devices. The rule is pure; the wiring is pinned at the source.
 */
class ProfileMergeRulesTest {

    private fun readSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `the newer record wins and a tie keeps local`() {
        assertEquals(ProfileMergeRules.TAKE_REMOTE, ProfileMergeRules.winner(1_000L, 2_000L))
        assertEquals(ProfileMergeRules.KEEP_LOCAL, ProfileMergeRules.winner(2_000L, 1_000L))
        assertEquals("a tie never flips the copy on screen", ProfileMergeRules.KEEP_LOCAL, ProfileMergeRules.winner(2_000L, 2_000L))
    }

    @Test
    fun `a legacy blob cannot revert a stamped local record`() {
        assertTrue(ProfileMergeRules.isLegacy(0L))
        assertEquals(
            "0 is the oldest claim, so a build without stamps loses",
            ProfileMergeRules.KEEP_LOCAL,
            ProfileMergeRules.winner(5_000L, 0L)
        )
    }

    @Test
    fun `a remote PIN clear propagates and a remote PIN set wins`() {
        assertEquals(
            "the clear is the newer statement",
            null,
            ProfileMergeRules.pinFor(
                chosen = ProfileMergeRules.TAKE_REMOTE,
                localPinHash = "old-hash",
                remotePinHash = null,
                remotePinClearedAtMs = 9_000L
            )
        )
        assertEquals(
            "a PIN set on the sibling replaces the local one",
            "new-hash",
            ProfileMergeRules.pinFor(
                chosen = ProfileMergeRules.TAKE_REMOTE,
                localPinHash = "old-hash",
                remotePinHash = "new-hash",
                remotePinClearedAtMs = 0L
            )
        )
    }

    @Test
    fun `a local win keeps this device's PIN`() {
        assertEquals(
            "an older sibling cannot clear a PIN this device set after it",
            "local-hash",
            ProfileMergeRules.pinFor(
                chosen = ProfileMergeRules.KEEP_LOCAL,
                localPinHash = "local-hash",
                remotePinHash = null,
                remotePinClearedAtMs = 1_000L
            )
        )
        assertNull(
            ProfileMergeRules.pinFor(
                chosen = ProfileMergeRules.KEEP_LOCAL,
                localPinHash = null,
                remotePinHash = "remote-hash",
                remotePinClearedAtMs = 0L
            )
        )
    }

    @Test
    fun `every record carries its own stamp and the merge is LWW per id`() {
        val source = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/ProfileManager.kt")
        assertTrue(
            "the blob carries each record's edit time",
            source.contains("put(\n                                \"updatedAtMs\",")
        )
        assertTrue(
            "and its PIN removal",
            source.contains("\"pinClearedAtMs\"")
        )
        assertTrue(
            "the applier decides through the rule",
            source.contains("ProfileMergeRules.winner(localStamp, remoteStamp)")
        )
        assertTrue(
            "and resolves the PIN through it",
            source.contains("ProfileMergeRules.pinFor(")
        )
        assertFalse(
            "the old blanket 'absent pinHash keeps local' rule is gone",
            source.contains("if (remote.pinHash == null && !localPin.isNullOrBlank())")
        )
    }

    @Test
    fun `local edits stamp the record, a pulled blob does not`() {
        val source = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/ProfileManager.kt")
        assertTrue(
            "saveProfiles records local edits",
            source.contains("editor.putLong(profileEditKey(profile.id), now)")
        )
        assertTrue(
            "the cloud-apply write must not claim the stamps as edits, and adopted stamps ride the same edit",
            source.contains("saveProfiles(") &&
                source.contains("cloudRepair = true,") &&
                source.contains("stampEdits = false,") &&
                source.contains("extraEdits = adoptedEdits")
        )
        assertTrue(
            "clearing a PIN records its own stamp",
            source.contains("editor.putLong(profilePinClearedKey(profileId), pinStamp)")
        )
        assertTrue(
            "setting one spends it",
            source.contains("editor.remove(profilePinClearedKey(profileId))")
        )
    }

    @Test
    fun `the active profile copy is refreshed in place`() {
        val source = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/ProfileManager.kt")
        assertTrue(
            "a remote change to the ACTIVE profile reaches the screen without a switch",
            source.contains("active profile refreshed from sync")
        )
        assertTrue(
            "and it replaces the copy, which is what re-applies the kids ceiling live",
            source.contains("_activeProfile.value = fresh")
        )
    }
}
