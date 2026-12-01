package com.kennyb1201.kbstream.ui.browse

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The four browse pages' badge sets carry no sibling-ownership filter
 * (spec 2026-12-01).
 *
 * The filter was added because the watched cache key is `"type::id"` with no
 * profile component and the tracker feeds behind it were believed to be per
 * ACCOUNT - so a kids-profile completion could badge a title on Profile 1's
 * genre / studio / decade / collection page, and the same claim was made for
 * Home and the actor page. That premise was wrong by the time it was acted on:
 * every tracker leg resolves per ACTIVE profile (per-profile Simkl and Trakt
 * tokens, a profile-scoped MDBList key, a BingeCat mapping from the active
 * profile) and the watched cache is profile-scoped Room. The filter only ever
 * withheld the viewer's own signed-in state.
 *
 * So all four pages publish their badge keys exactly as the cache resolves
 * them. Browse sets are section-derived, so the sets are rebuilt per
 * publication - the subtraction of the completed set from the eye set is the
 * only arithmetic left, and it must stay a SET operation.
 */
class BrowseBadgeOwnershipContractTest {

    private val viewModels = listOf(
        "tag/TagViewModel.kt",
        "studio/StudioViewModel.kt",
        "decade/DecadeViewModel.kt",
        "collection/CollectionViewModel.kt"
    )

    @Test
    fun `both badge sets are published unfiltered`() {
        viewModels.forEach { path ->
            val vm = normalized(code(path))
            assertEquals(
                "$path: the checkmark AND the eye set publish their keys directly - " +
                    "filtering one of them is how Home's completed-vs-eye asymmetry " +
                    "was found in the first place",
                0,
                occurrences(vm, "filterNot { key ->")
            )
            assertFalse(
                "$path: no ownership helper may survive in the badge path",
                vm.contains("siblingOwnedMarkerIdsFor") ||
                    vm.contains("keyOwnedByAnotherProfile") ||
                    vm.contains("explicitWatchedKeys")
            )
            assertTrue(
                "$path: the eye still subtracts the completed set, as a Set",
                vm.contains(".toSet() - watchedKeys.value")
            )
            assertTrue(
                "$path: both halves still ask the cache through the shared key math",
                vm.contains("matches = watchedStatusRepository::isWatchedCached") &&
                    vm.contains(
                        "matches = watchedStatusRepository::isPartiallyWatchedCached"
                    )
            )
        }
    }

    @Test
    fun `the pages no longer import the ownership rule`() {
        viewModels.forEach { path ->
            val vm = source("com/kennyb1201/kbstream/ui/$path")
            assertFalse(
                "$path: the predicate import must be gone with the filter it served",
                vm.contains(
                    "import com.kennyb1201.kbstream.data.history.titleOwnedByAnotherProfile"
                )
            )
            assertFalse(
                "$path: and so must the ownership snapshot it read",
                vm.contains(
                    "import com.kennyb1201.kbstream.data.history.TitleProfileOwnership"
                )
            )
        }
    }

    @Test
    fun `the rule survives only where it still guards writes`() {
        // Dropping only on POSITIVE evidence is the whole rule: no live profile,
        // no key for this title or an EMPTY owner set all answer false. Pinned
        // at the source because its remaining consumer is the TorBox sync, a
        // write gate on a shared household account, not a badge.
        val rule = source(OWNERSHIP)
        assertTrue(
            "no title name, no ownership key, no owner map - all answer 'not owned'",
            rule.contains("val key = titleProfileKey(type, title) ?: return false") &&
                rule.contains("val owners = ownerByTitleKey[key] ?: return false") &&
                rule.contains("if (owners.isEmpty()) return false")
        )
        assertTrue(
            "and the sync is the consumer that keeps it (spec §11)",
            source(TORBOX_SYNC).contains("titleOwnedByAnotherProfile(")
        )
        viewModels.forEach { path ->
            assertFalse(
                "$path: no browse badge set may re-implement it as an id comparison",
                code(path).contains("titleOwnedByAnotherProfile")
            )
        }
    }

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /**
     * The source with comment lines dropped, so the rules above are stated about
     * the CODE: these files' comments explain the removal and name the old
     * helpers, and asserting against that prose would grade the documentation.
     */
    private fun code(path: String): String =
        File(sourceRoot, "com/kennyb1201/kbstream/ui/$path")
            .readText()
            .lines()
            .filterNot { line ->
                val trimmed = line.trimStart()
                trimmed.startsWith("//") || trimmed.startsWith("*") ||
                    trimmed.startsWith("/*")
            }
            .joinToString("\n")

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun occurrences(text: String, needle: String): Int =
        text.split(needle).size - 1

    private companion object {
        const val OWNERSHIP = "com/kennyb1201/kbstream/data/history/TitleProfileOwnership.kt"
        const val TORBOX_SYNC = "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt"
    }
}
