package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F4 of the CW unmark spec: the write that unmarks is the write that
 * invalidates.
 *
 * Field report of 2026-12-13 (build 885): "History's Greatest Myths" was not on
 * Continue Watching, and the paste said why in a way the report had never been
 * able to say before - its carried advance card was `held caught-up`, from the
 * local and MDBList legs, and no `cw.filter` line existed for the show at all.
 * The hold is deliberate for a genuinely finished show; it was wrong here
 * because the viewer had unmarked episodes 2-4.
 *
 * The stamp F3 reads (`explicitlyUnmarkedAt`) was written only when a manual
 * whole-title override was there to clear, so an episode-level unmark of a show
 * the viewer had never long-pressed left no stamp, and the stale tracker tally
 * kept deciding. These pins are about that pair:
 *
 *  - every unmark path stamps the title, override or not;
 *  - a held card names itself in the `cw.skip` block, which is the block a
 *    paste is read for;
 *  - and on a television the search field does not take the D-pad from the
 *    screen, which is the other half of the same report (the top bar could not
 *    be summoned from Search).
 */
class CwUnmarkInvalidationContractTest {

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

    private fun source(path: String): String = File(sourceRoot, path).readText()

    private val watched = source("com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt")
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val searchHero = source("com/kennyb1201/kbstream/ui/search/SearchScreenPart2.kt")

    @Test
    fun `an episode unmark stamps the title even with no override to clear`() {
        assertTrue(
            "the stamp has one writer, and it does not depend on an override existing",
            watched.contains("suspend fun noteExplicitUnmark(")
        )
        val stamper = watched.substringAfter("suspend fun noteExplicitUnmark(")
            .substringBefore("\n    /**")
        assertTrue(
            "it uses the same override write a manual unmark does, so the two " +
                "paths cannot disagree about what an unmark means",
            stamper.contains("applyOverrideKeys(formKeys, now, watched = false)")
        )
        assertFalse(
            "and it must not be skipped when the title carried no override - " +
                "that early return is the bug",
            stamper.contains("overrideKeys") || stamper.contains("return false")
        )

        val unmarkEpisodes = watched.substringAfter(
            "suspend fun markEpisodesUnwatchedLocal("
        ).substringBefore("\n    /**\n     * After PART of a series is unmarked")
        assertTrue(
            "the episode unmark is an explicit unmark, so it takes the stamp",
            unmarkEpisodes.contains("noteExplicitUnmark(normalizedId, normalizedType)")
        )
        assertFalse(
            "and it no longer goes through the clear-only path, which wrote " +
                "nothing when there was no override",
            unmarkEpisodes.contains("clearWatchedOverride(")
        )
    }

    @Test
    fun `the admission still refuses a stale tally for an unmarked show`() {
        val keys = home.substringAfter("private suspend fun caughtUpShowKeysFor(")
            .substringBefore("\n    /**\n     * The TMDB id of every completed row")
        assertTrue(
            "F3: an explicit unmark is the viewer's latest word",
            keys.contains("watchedStatusRepository.explicitlyUnmarkedAt(idForms, mediaType)")
        )
        assertTrue(
            "and a stamped show is skipped before the stale verdict is read",
            keys.contains("if (unmarkedAt != null) return@forEach")
        )
    }

    @Test
    fun `every leg's remove is parked before it is sent, and only a landed one goes`() {
        val unmarkEpisodes = watched.substringAfter("suspend fun markEpisodesUnwatchedLocal(")
            .substringBefore("\n    /**\n     * After PART of a series is unmarked")

        listOf("SIMKL", "MDBLIST", "TRAKT", "BINGECAT").forEach { leg ->
            assertTrue(
                "the $leg remove is parked,",
                unmarkEpisodes.contains("TrackerRemoveLeg.$leg")
            )
        }
        assertTrue(
            "and the park happens through the one helper, before the request",
            unmarkEpisodes.contains("fun parkEntry(")
        )
        assertTrue(
            "each leg's shared outcome is applied to its parked entry, and only LANDED drops it",
            unmarkEpisodes.contains("applyRemoveOutcome(context, simklParked, simklResult") &&
                unmarkEpisodes.contains("applyRemoveOutcome(context, mdbParked, mdbResult") &&
                unmarkEpisodes.contains("applyRemoveOutcome(context, traktParked, traktResult") &&
                unmarkEpisodes.contains("applyRemoveOutcome(context, bingeCatParked, bingeCatResult") &&
                watched.contains("TrackerRemoveOutcome.LANDED -> {\n                PendingTrackerRemovesStore.removeEntry(context, parked)")
        )
        assertTrue(
            "and a remove still parked asks for its own retry",
            unmarkEpisodes.contains("PendingTrackerRemovesDrain.requestDrain(context)")
        )
    }

    @Test
    fun `the drain tells a failure from a selector it could not resolve`() {
        val drain = source("com/kennyb1201/kbstream/data/trackers/PendingTrackerRemovesDrain.kt")

        assertTrue(
            "a failed answer spends an attempt",
            drain.contains("TrackerRemoveOutcome.FAILED -> {") &&
                drain.contains("PendingTrackerRemovesStore.markAttempt(")
        )
        assertTrue(
            "BingeCat's selector is the unresolved case, not a failure",
            drain.contains("TrackerRemoveOutcome.UNRESOLVED -> {") &&
                drain.contains("PendingTrackerRemovesStore.markUnresolved(")
        )
        assertTrue(
            "and a leg that is not configured parks without spending one",
            drain.contains("TrackerRemoveOutcome.NOT_CONFIGURED -> {") &&
                drain.contains("PendingTrackerRemovesStore.holdUntil(")
        )
        assertTrue(
            "a refused scope is held separately from a failure",
            drain.contains("TrackerRemoveOutcome.REFUSED -> {") &&
                drain.contains("TrackerRemoveOutcome.REFUSED,\n                        result.detail")
        )
    }

    @Test
    fun `a parked remove masks the detail tick`() {
        val detail = source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        assertTrue(
            "the page reads the parked queue for every id-form twin",
            detail.contains("PendingTrackerRemovesStore\n                    .entries(getApplication())") &&
                detail.contains("parentId in entry.allShowIds")
        )
        assertTrue(
            "and whole-title plus episode masks feed every publish branch",
            detail.contains("withoutParkedParked(") &&
                detail.contains("built = builtAfterParkedRemoves,")
        )
    }

    @Test
    fun `the skip ring dedupes so a repeat cannot evict a show`() {
        val trace = source("com/kennyb1201/kbstream/data/reporting/CwLoadTrace.kt")
        val noteSkip = trace.substringAfter("fun noteSkip(what: String) {")
            .substringBefore("/** The recorded skips")
        assertTrue(
            "a repeat moves the line to the end instead of adding a second copy",
            noteSkip.contains("skips.remove(what)") &&
                noteSkip.contains("skips.addLast(what)")
        )
    }

    @Test
    fun `the walk's watched state drops the legs for an unmarked show`() {
        val preload = home.substringAfter("private suspend fun preloadWatchedEpisodeStateForShow(")
            .substringBefore("    private suspend fun resolveSeriesTargetFromSharedWatchedState(")

        assertTrue(
            "the preload asks whether this title was explicitly unmarked",
            preload.contains("explicitlyUnmarkedAt(") &&
                preload.contains("val explicitlyUnmarked =")
        )
        assertTrue(
            "and when it was, the legs' watched set is not the walk's evidence",
            preload.contains("val watchedEpisodesForShow =") &&
                preload.contains("if (explicitlyUnmarked) emptySet() else trackerCompletedEpisodes")
        )
        assertTrue(
            "the keys are rebuilt from this device's rows alone",
            preload.contains("simklCompletedEpisodes = emptySet()")
        )
        assertTrue(
            "and both caches store the surviving pair, or the resolver reads the " +
                "old union back",
            preload.contains("trackerWatchedEpisodesByShow[parentId] =\n                            watchedEpisodesForShow") &&
                preload.contains("watchedEpisodeKeysByShow[parentId] =\n                            watchedKeysForShow")
        )
    }

    @Test
    fun `the caught-up walk names the show it drops`() {
        val resolver = home.substringAfter("private suspend fun resolveSeriesTargetFromSharedWatchedState(")
            .substringBefore("private suspend fun calculateEpisodesRemaining(")

        assertTrue(
            "the gate that answers nothing-left-to-watch writes a cw.skip line",
            resolver.contains("reason=caught-up-walk") &&
                resolver.contains("CwLoadTrace.noteSkip(")
        )
        assertTrue(
            "with the tallies that decided it, so the next paste can check them",
            resolver.contains("\"show=\$parentId watched=\$watchedAiredEpisodes \"")
        )
    }

    @Test
    fun `a held card names itself in the cw dot skip block`() {
        val held = home.substringAfter("private fun noteCwProvisionalHeld(")
            .substringBefore("\n    /**\n     * Drops TRACKER cards")
        assertTrue(
            "the held card says which show and which episode",
            held.contains("CwLoadTrace.noteSkip(") &&
                held.contains("show=\${card.parentId ?: \"unknown\"}")
        )
        assertTrue(
            "and which evidence class held it, as the reason word every other " +
                "skip line carries",
            held.contains("reason=held-") &&
                held.contains("reason.name.lowercase().replace('_', '-')")
        )
    }

    @Test
    fun `the tv search field leaves the dead press to the screen`() {
        assertTrue(
            "on a television the hero field must not open the IME on focus, or " +
                "the keyboard owns the D-pad and no dead Up/Left ever reaches the " +
                "top-bar summon",
            searchHero.contains("openKeyboardOnFocus = !com.kennyb1201.kbstream.FormFactor.isTv")
        )
        assertTrue(
            "a phone keeps the field that opens its keyboard on arrival",
            searchHero.contains("openKeyboardOnFocus = !") &&
                !searchHero.contains("openKeyboardOnFocus = false")
        )
    }
}
