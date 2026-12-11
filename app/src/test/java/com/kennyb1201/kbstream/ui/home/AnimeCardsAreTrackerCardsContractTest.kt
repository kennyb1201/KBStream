package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anime Continue Watching cards are tracker cards, so every rule that weighs
 * tracker cards against local evidence sees them (spec 2026-11-29, audit G13).
 *
 * The audit finding these pin: [isTrackerSourcedCard] named four prefixes -
 * Simkl, MDBList, Trakt, BingeCat - while the anime legs' cards are built with
 * `anilist:next:` / `kitsu:next:`. Every guard downstream of that predicate (the
 * unaired naming, the locally-finished drop, the just-completed drop, the
 * sibling-profile ownership rule, and the merge passes' early-outs) therefore
 * treated an anime card as local: a finished anime's card could sit on Continue
 * Watching for ever, and one watched only on a sibling profile could resurface.
 *
 * One predicate, one change - which is the point of the predicate existing. A
 * fifth prefix list growing somewhere else, or a rule reaching past the
 * predicate to parse a card's own id, is the defect returning.
 *
 * G13's named follow-up is in too: MAL's live Continue Watching leg
 * (`mal:next:`, spec 2026-11-29 G4) made the G13 out-of-scope premise stale, and
 * `mal:` is the seventh prefix - so a MAL-only viewer's cards obey the same
 * rules rather than escaping them.
 */
class AnimeCardsAreTrackerCardsContractTest {

    private companion object {
        const val RULES = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val LEGS_TEST =
            "com/kennyb1201/kbstream/ui/home/ContinueWatchingTrackerLegsTest.kt"
        const val OWNERSHIP_TEST =
            "com/kennyb1201/kbstream/ui/home/TrackerProfileOwnershipTest.kt"
        const val FINISHED_TEST =
            "com/kennyb1201/kbstream/ui/home/LocallyFinishedTrackerCardTest.kt"
        const val COMPLETED_TEST =
            "com/kennyb1201/kbstream/ui/home/JustCompletedTrackerCardTest.kt"
    }

    private val projectRoot: File by lazy { findProjectRoot() }

    private fun findProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java").isDirectory) return dir
            if (File(dir, "app/src/main/java").isDirectory) return File(dir, "app")
            dir = dir.parentFile
        }
        throw AssertionError(
            "source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(projectRoot, "src/main/java/$path")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun testSource(path: String): String {
        val file = File(projectRoot, "src/test/java/$path")
        assertTrue("test missing: $file", file.isFile)
        return file.readText()
    }

    private val rules: String by lazy { source(RULES) }

    private val predicate: String by lazy {
        rules.substringAfter("internal fun isTrackerSourcedCard(item: UpNextItem): Boolean =")
            .substringBefore("/**")
    }

    @Test
    fun `the predicate names all seven tracker legs and no other`() {
        listOf("simkl:", "mdblist:", "trakt:", "bingecat:", "anilist:", "kitsu:", "mal:")
            .forEach { prefix ->
                assertTrue(
                    "the predicate must know $prefix",
                    predicate.contains("startsWith(\"$prefix\", ignoreCase = true)")
                )
            }
        assertTrue(
            "every branch is case-insensitive, like the four that came first",
            predicate.split("ignoreCase = true").size - 1 == 7
        )
    }

    @Test
    fun `the predicate's own doc names the seven sources`() {
        val doc =
            rules.substringBefore("internal fun isTrackerSourcedCard(")
                .substringAfterLast("/**")

        listOf("Simkl", "MDBList", "Trakt", "BingeCat", "AniList", "Kitsu", "MAL")
            .forEach { source ->
                assertTrue("the doc must name $source", doc.contains(source))
            }
    }

    @Test
    fun `every rule that weighs tracker cards stays behind the predicate`() {
        // `trackerCardOwnedByAnotherProfile` is gone (spec 2026-12-01): every
        // tracker leg resolves per ACTIVE profile, so a card on this rail can
        // only come from the account signed in here - the ownership drop had
        // nothing foreign left to withhold. The rules that remain all still
        // weigh PROVENANCE, so each stays behind the predicate.
        listOf(
            "upNextOwnEpisodeAirEpochDay",
            "trackerCardLocallyFinished",
            "trackerCardJustCompletedByProfile"
        ).forEach { rule ->
            val body =
                rules.substringAfter("internal fun $rule(")
                    .substringBefore("\n}\n")
            assertTrue(
                "$rule must be gated on the predicate, or anime cards keep escaping it",
                body.contains("isTrackerSourcedCard(item)")
            )
        }
        assertTrue(
            "and the merge pass that skips the reads for a local-only rail " +
                "(widened, not bypassed: a carried advance card with a verdict is " +
                "weighed by the same pass - spec 2026-12-10, F2)",
            rules.contains(
                "if (items.none { item -> isTrackerSourcedCard(item) || " +
                    "item.id in provisionalVerdicts }) {"
            )
        )
        assertTrue(
            "the Home passes that early-out on the same predicate - here under " +
                "the one `answersFor` that also admits a carried advance card " +
                "(spec 2026-12-10, F2)",
            source(VIEW_MODEL).contains(
                "if (items.none { item -> answersFor(item) }) return emptySet()"
            ) &&
                source(VIEW_MODEL).contains(
                    "isTrackerSourcedCard(item) ||\n" +
                        "                (includeCarriedAdvance && item.advanceProvisional)"
                )
        )
    }

    @Test
    fun `no rule parses a card's own id, so the anime prefixes need no vocabulary`() {
        // F2's finding, pinned: the grouping/identity keys are built from
        // parentId and tmdbId, and nothing hands a card's own `id` (which is
        // what carries "anilist:next:") to the prefix stripper. Widening
        // `upNextIdentifier` or RAW_ID_PREFIXES would therefore be dead code,
        // and widening it blindly is how two id vocabularies drift apart.
        assertFalse(
            "a card id is never an id to unwrap",
            source(RULES).contains("upNextIdentifier(item.id")
        )
        assertFalse(
            "nor in the view model",
            source(VIEW_MODEL).contains("upNextIdentifier(item.id")
        )
        val rawPrefixes =
            rules.substringAfter("private val RAW_ID_PREFIXES = setOf(")
                .substringBefore(")")
        assertFalse(rawPrefixes.contains("anilist"))
        assertFalse(rawPrefixes.contains("kitsu"))
        assertFalse(rawPrefixes.contains("mal"))
    }

    @Test
    fun `an anime card is shaped like a tracker card`() {
        // The other half of F2: parentId is the TMDB show id the title join
        // resolved, so the identity keys the rules match on resolve exactly as a
        // Simkl card's do.
        val builder =
            source(VIEW_MODEL).substringAfter("private suspend fun buildAnimeUpNextItem(")
                .substringBefore("private suspend fun loadAnimeCaughtUpCandidates(")
        assertTrue(
            "the card is built by the shared tracker builder",
            builder.contains("buildTrackerNextEpisodeUpNextItem(")
        )
        val shared =
            source(VIEW_MODEL).substringAfter("private suspend fun buildTrackerNextEpisodeUpNextItem(")
        assertTrue(shared.contains("id = \"\$idPrefix\$parentId\""))
        assertTrue(shared.contains("parentId = parentId"))
        assertTrue(shared.contains("parentType = \"series\""))
        assertTrue(shared.contains("tmdbId = detail?.id"))
    }

    @Test
    fun `the predicate adds exactly the anime prefixes the legs build cards with`() {
        val vm = source(VIEW_MODEL)
        assertEquals(1, vm.split("idPrefix = \"anilist:next:\"").size - 1)
        assertEquals(1, vm.split("idPrefix = \"kitsu:next:\"").size - 1)
        assertEquals(1, vm.split("idPrefix = \"mal:next:\"").size - 1)
    }

    @Test
    fun `MAL's live Continue Watching card now obeys the rules too`() {
        // G13's follow-up. G13 left `mal:` out because its out-of-scope list
        // assumed MAL has no Continue Watching leg; this tree builds one
        // (`idPrefix = "mal:next:"`, spec 2026-11-29 G4), so a MAL card escaped
        // every rule the predicate gates. The prefix is in, and the card it
        // classifies still exists - drop either half and this pair is a lie.
        assertTrue(
            "the predicate must classify a MAL card as a tracker card",
            predicate.contains("startsWith(\"mal:\", ignoreCase = true)")
        )
        assertTrue(
            "and the MAL Continue Watching leg it classifies is still built here",
            source(VIEW_MODEL).contains("idPrefix = \"mal:next:\"")
        )
    }

    @Test
    fun `the suites pin the anime cases`() {
        listOf(LEGS_TEST, OWNERSHIP_TEST, FINISHED_TEST, COMPLETED_TEST).forEach { path ->
            val text = testSource(path)
            assertTrue("$path must exercise an anilist card", text.contains("anilist:next:"))
        }
        assertTrue(testSource(OWNERSHIP_TEST).contains("kitsu:next:"))
        assertTrue(testSource(FINISHED_TEST).contains("kitsu:next:"))
        assertTrue(testSource(COMPLETED_TEST).contains("kitsu:next:"))
        assertTrue(
            "and the kept-local cases stay false",
            testSource(LEGS_TEST).contains("history:tt123:1:1") &&
                testSource(LEGS_TEST).contains("nextup:tt123")
        )
    }
}
