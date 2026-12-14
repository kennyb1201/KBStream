package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watched badges on More Like This, and the picker's checkmark
 * (spec 2026-12-13, the bare-rail report and F4).
 *
 * A JVM test cannot compose either screen, so these pin the wiring at the
 * source: which flag reaches the card, which flag a marker is decided from, and
 * whether the pass that builds the badge sets can leave the rail bare.
 */
class DetailRecsWatchedMarkerContractTest {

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
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun mobileDetail(): String =
        source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")

    private fun tvDetail(): String =
        source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")

    private fun detailViewModel(): String =
        source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")

    private fun pickerScreen(): String =
        source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt")

    // ── F1: the phone eye ──────────────────────────────────────────────────

    @Test
    fun `the phone More Like This tile carries both badges`() {
        val mobile = mobileDetail()
        val tile = mobile
            .substringAfter("private fun RecommendationTile(")
            .substringBefore("private fun ReviewTile(")

        assertTrue(
            "the tile takes the eye state as its own parameter",
            tile.contains("isPartiallyWatched: Boolean")
        )
        assertTrue(
            "and forwards BOTH to the card, or the eye can never draw",
            tile.contains("isWatched = isWatched") &&
                tile.contains("isPartiallyWatched = isPartiallyWatched")
        )
        assertTrue(
            "the rail passes the page's own partially-watched lookup",
            mobile.contains(
                "isWatched = isPosterWatched(item.id, normalizedType), " +
                    "isPartiallyWatched = isPosterPartiallyWatched(item.id, normalizedType)"
            )
        )
        assertTrue(
            "both lookups exist and are keyed the same way as the TV rail",
            mobile.contains("fun isPosterPartiallyWatched(tmdbId: Int, mediaType: String)")
        )
    }

    @Test
    fun `the TV rail still draws both badges, keyed on the normalized type`() {
        val tv = tvDetail()

        assertEquals(
            "both rails above More Like This hand the card a partial flag too: the " +
                "collection rail and the recommendations rail",
            3,
            tv.split("isPartiallyWatched =").size - 1
        )
        assertTrue(
            "and both badge sets are read, so the eye has a source",
            tv.contains("in partialWatchedKeys") && tv.contains("in watchedKeys")
        )
    }

    // ── F2: a pass always publishes ────────────────────────────────────────

    @Test
    fun `a badge pass never abandons the rail on screen`() {
        val vm = detailViewModel()

        assertFalse(
            "the old shape returned without publishing and trusted a caller that " +
                "may have lost its own race; that is the bare rail",
            vm.contains("poster watched refresh superseded")
        )
        assertTrue(
            "the pass re-runs against the list now on screen",
            vm.contains("poster watched refresh re-runs items=")
        )
        assertTrue(
            "one pass at a time, so a caller waits instead of racing a second one",
            vm.contains("posterRefreshLock.withLock { runPosterWatchedRefresh(type) }")
        )
        assertTrue(
            "bounded rounds, so a rail that never settles cannot hold the pass open",
            vm.contains("POSTER_REFRESH_MAX_ROUNDS") &&
                vm.contains("private const val POSTER_REFRESH_MAX_ROUNDS = ")
        )
        assertTrue(
            "and a resolved id is memoised across rounds: no extra network",
            vm.contains("resolvedPosterIds[item] ?: runCatchingCancellable {")
        )
    }

    @Test
    fun `the last round publishes even when the rail moved again`() {
        val round = detailViewModel()
            .substringAfter("private suspend fun posterWatchedRound(")
            .substringBefore("private fun refreshPosterWatchedStatus")

        val movedAt = round.indexOf("posterWatchItems(normalizedType) != rawItems")
        val publishAt = round.indexOf("_watchedKeys.value = watchedKeys")

        assertTrue("the round checks the rail it resolved against", movedAt >= 0)
        assertTrue(
            "and the publish comes after that check, so every exit that is not " +
                "\"look again\" has already published",
            publishAt > movedAt
        )
        assertTrue(
            "the check answers the caller instead of returning bare",
            round.contains("return true") &&
                round.contains(
                    "if (posterWatchItems(normalizedType) != rawItems && " +
                        "round < POSTER_REFRESH_MAX_ROUNDS)"
                )
        )
        assertTrue(
            "and the bound is IN that condition, so the last round publishes " +
                "instead of learning the rail moved and giving up",
            round.indexOf("round < POSTER_REFRESH_MAX_ROUNDS") <
                round.indexOf("_watchedKeys.value = watchedKeys")
        )
    }

    // ── F4: the picker's checkmark means complete ──────────────────────────

    @Test
    fun `the picker draws the eye for a started title`() {
        val picker = pickerScreen()

        assertEquals(
            "both card call sites ask for COMPLETE: the grid tile and the shuffle " +
                "overlay, which must agree",
            2,
            picker.split("isWatched = candidate.completeWatched").size - 1
        )
        assertFalse(
            "no card asks for the source rule's \"started\" flag any more - the " +
                "checkmark is drawn before the eye, so that flag hid the eye",
            picker.contains("isWatched = candidate.watched")
        )
        assertEquals(
            "and both still pass the eye state beside it",
            2,
            picker.split("isPartiallyWatched = candidate.partiallyWatched").size - 1
        )
    }
}
