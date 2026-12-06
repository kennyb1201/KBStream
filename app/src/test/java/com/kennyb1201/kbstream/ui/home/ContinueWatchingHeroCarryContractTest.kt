package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero's Continue Watching card survives a rebuild, and updates with it
 * (2026-12-06).
 *
 * The hero was handed the `UpNextItem` that was current when focus landed. A
 * next-up rebuild republishes the same show with freshly enriched metadata (the
 * episode's rating, its title and still, the progress figure), so the card in
 * the rail updated while the hero above it kept the older snapshot until the
 * viewer moved away and back. And a publish that arrived without the show for a
 * pass - a tracker leg answering first - could blank the hero's episode block
 * under the viewer.
 *
 * The card is now read live from the rail's own list by the SHOW's key, with
 * the held snapshot as the fallback. This pins that wiring; the metadata merge
 * itself is the ViewModel's.
 */
class ContinueWatchingHeroCarryContractTest {

    private val home by lazy { File(findMainSourceRoot(), HOME_SCREEN).readText() }

    @Test
    fun `the hero's card is looked up in the rail's list by show identity`() {
        assertTrue(
            "the held card is matched by the same key the rail's items are keyed by",
            home.contains("val key = upNextRailKey(held)") &&
                home.contains("upNextCards.value.firstOrNull { upNextRailKey(it) == key }")
        )
        assertTrue(
            "and the held snapshot is the fallback: a publish without this show " +
                "for a pass must not blank the hero under the viewer",
            home.contains("?: held")
        )
    }

    @Test
    fun `the rail's list reaches the lookup as state, not as a captured value`() {
        // A derived state captures what it reads once. `upNext` is a new list on
        // every publish, so it has to arrive through a State or the lookup would
        // keep matching against the list that existed when it was created.
        assertTrue(
            "the list is carried as state",
            home.contains("val upNextCards = rememberUpdatedState(upNext)")
        )
        assertTrue(
            "and the hero's card is derived from the held card and that state",
            home.contains("val continueWatchingHeroItemState = remember {") &&
                home.contains("derivedStateOf {")
        )
    }

    @Test
    fun `the hero host reads the live card, not the snapshot`() {
        assertTrue(
            "the host is handed the derived state",
            home.contains("continueWatchingItem = continueWatchingHeroItemState,")
        )
        assertFalse(
            "the stale snapshot is no longer the hero's input",
            home.contains("continueWatchingItem = focusedContinueWatchingItemState,")
        )
        assertTrue(
            "which is still what focus records, so the two are not conflated",
            home.contains("focusedContinueWatchingItem = upNextItem")
        )
    }

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val HOME_SCREEN =
            "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
    }
}
