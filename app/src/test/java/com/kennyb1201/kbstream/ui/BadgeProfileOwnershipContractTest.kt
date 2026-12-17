package com.kennyb1201.kbstream.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Badge sites carry no sibling-ownership filter (spec 2026-12-01).
 *
 * The filter's field report was "paw patrol has an eye marker on profil 1 but
 * ive never watched it on this profile 1 only on the kids profile". Its premise
 * was that the watched state behind a badge is not per profile all the way
 * down: the tracker feeds were said to hold one library per ACCOUNT, and the
 * FIRST profile adopts the pre-profile history store. The rule was therefore "a
 * title another profile positively owns gets no badge", recorded from every
 * local card ([TitleProfileOwnership]).
 *
 * That premise is gone. Simkl and Trakt tokens live in `<profileId>.…` stores,
 * MDBList's key is profile-scoped, BingeCat's mapping is resolved through the
 * active profile, and the watched cache itself is profile-scoped Room. A badge
 * site can only resolve the account signed in on the active profile, so the
 * filter withheld nothing but that profile's OWN state - which is exactly the
 * reported Detail bug (the eye on Dad, bare episode cards beside it) one level
 * up. The filters went, on every surface; what stays is the predicate itself,
 * because the TorBox cloud-to-Library sync is a WRITE gate on a genuinely
 * shared household account (§11).
 */
class BadgeProfileOwnershipContractTest {

    @Test
    fun `home publishes both badge sets without an ownership pass`() {
        val body = functionBody(HOME_VM, "private fun refreshWatchedStatus(")

        assertFalse(
            "the marker pass must not resolve a sibling-owned id set",
            body.contains("siblingOwnedRailItemIds") ||
                body.contains("siblingOwnedMarkerIds")
        )
        assertTrue(
            "the completed set is published as the preload resolved it",
            body.contains("_watchedKeys.value = resolvedWatchedKeys")
        )
        assertTrue(
            "and the eye set only subtracts the completed one",
            body.contains("resolvedPartialWatchedKeys - resolvedWatchedKeys")
        )
        assertFalse(
            "with no key filter on either half",
            body.contains("filterNot { key ->") || body.contains("explicitWatched")
        )

        // A live write from any session is applied as it arrived (through the
        // shared coalescer, spec 2026-12-16 F14b).
        val collector = source(HOME_VM)
            .substringAfter("launchWatchStateUpdates(")
            .substringBefore("scheduleDynamicCatalogRefresh()")
        assertFalse(
            "the live collector must not re-apply an ownership filter",
            collector.contains("keyOwnedByAnotherProfile") ||
                collector.contains("explicitWatched")
        )
        assertTrue(
            "it just moves the batch into the published set",
            collector.contains("_watchedKeys.value = current") &&
                collector.contains("_partialWatchedKeys.value = partial")
        )
    }

    @Test
    fun `the library enrichment keeps every row's badge`() {
        val body = functionBody(LIBRARY_VM, "private fun enrich(")

        assertFalse(
            "the eye and the checkmark are this profile's own claims - no owner " +
                "map is consulted",
            body.contains("titleOwnedByAnotherProfile") ||
                body.contains("explicitWatchedKeys")
        )
        assertFalse(
            "and no branch clears them",
            body.contains("watched = null") || body.contains("partiallyWatched = null")
        )
        assertTrue(
            "the eye is still only drawn when the checkmark is not, so a row " +
                "never carries both",
            body.contains("if (imdbId != null && watched == null") &&
                body.contains("isPartiallyWatchedCached(imdbId, normalizedType)")
        )
    }

    @Test
    fun `the predicate survives for the TorBox write gate`() {
        // The rule is still real, and still positive-evidence only: no owner
        // recorded, no live profile or no title key all answer false. It is
        // pinned at the source so that its one remaining consumer - the shared
        // household TorBox account - keeps the exact semantics it was built on.
        val rule = source(OWNERSHIP)
        assertTrue(
            "an unnamed title owns nothing",
            rule.contains("titleProfileKey(type, title) ?: return false")
        )
        assertTrue(
            "an unattributed title is not somebody else's",
            rule.contains("val owners = ownerByTitleKey[key] ?: return false")
        )
        assertTrue(
            "and a missing live profile means no rule applies",
            rule.contains("activeProfileId?.takeIf { it.isNotBlank() } ?: return false")
        )
        assertTrue(
            "the TorBox sync is the consumer that keeps it",
            source(TORBOX_SYNC).contains("titleOwnedByAnotherProfile(")
        )
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    /** The body of the function starting at [signature], up to its closing brace. */
    private fun functionBody(path: String, signature: String): String {
        val src = source(path)
        val start = src.indexOf(signature)
        assertTrue("source missing function: $signature", start >= 0)
        val brace = src.indexOf('{', start)
        assertTrue("no body for function: $signature", brace >= 0)
        val rest = src.substring(brace + 1)
        val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    private companion object {
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val LIBRARY_VM = "com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt"
        const val OWNERSHIP = "com/kennyb1201/kbstream/data/history/TitleProfileOwnership.kt"
        const val TORBOX_SYNC = "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt"
    }
}
