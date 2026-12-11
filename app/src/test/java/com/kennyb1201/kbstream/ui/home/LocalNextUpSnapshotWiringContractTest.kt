package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk's cards survive a launch, so the cold rail does not wait for it
 * (spec 2026-12-02).
 *
 * The 13:10 paste: `cwload … t=+971ms publish cards=12` and then
 * `t=+15423ms localNextUp … walk=+12646ms`. The walk is one TMDB resolution per
 * finished show (92 of them), so the fix is not to make it faster - it is to
 * stop making the rail wait for it on every launch. The cards are written when
 * the walk answers, seeded into the advance slot at the next launch, and
 * replaced when that pass's walk answers.
 *
 * What is pinned is the wiring that keeps that honest: the file only seeds when
 * the rail has nothing newer, only an ANSWERED walk writes it (a failed walk is
 * not an empty answer), and the trace says which of the two seeded the slot.
 */
class LocalNextUpSnapshotWiringContractTest {

    private val home by lazy { source(HOME_VIEW_MODEL) }

    @Test
    fun `a cold rail is seeded from the last walk`() {
        assertTrue(
            "the seed is read where the rail's carried cards are resolved",
            home.contains("val snapshotAdvance =") &&
                home.contains("LocalNextUpSnapshot.load(")
        )
        assertTrue(
            "and only when the rail has no advance cards of its own: a warm " +
                "pass's newer cards must win over the file",
            home.contains("if (seedCards.none { card -> isLocalAdvanceCard(card) })")
        )
        assertTrue(
            "the seeded cards reach the advance slot through the same arrivals " +
                "object the rail's own carry uses",
            home.contains("previousTrackerCards = seedCards + snapshotAdvance")
        )
        assertTrue(
            "and the seed's own trace line says where it came from, so a paste " +
                "can tell a snapshot paint from a carried rail",
            home.contains("seedFrom=\${if (snapshotAdvance.isNotEmpty()) \"snapshot\" else \"rail\"}")
        )
    }

    @Test
    fun `only an answered walk is written`() {
        // 2026-12-11: there are two save sites now - the walk's own, and the
        // Upcoming rail's carried set (F4) - so the guard is read where the
        // walk's answer becomes a save, not at the first occurrence in the file.
        val guard = home.indexOf("if (freshNextUp != null) {")
        assertTrue("the walk's answer is not guarded at all", guard >= 0)
        val saveAt = home.indexOf("LocalNextUpSnapshot.save(", guard)
        assertTrue("the walk's answer is not saved at all", saveAt >= 0)
        assertTrue(
            "a failed walk must not stamp its emptiness over the cards the " +
                "viewer still has",
            saveAt - guard < 400
        )
    }

    @Test
    fun `the store is per profile and never reads disk on the main thread`() {
        val store = source(LOCAL_NEXT_UP_SNAPSHOT)
        // 2026-12-11: the key rule moved into the pure format file so the codec
        // and the scope are one testable unit; the store delegates to it.
        val scope = source(LOCAL_NEXT_UP_SNAPSHOT_FORMAT)

        assertTrue(
            "one profile's history-derived cards must never paint another's - and " +
                "since 2026-12-11 the key also names the surface, so the Upcoming " +
                "rail's snapshot cannot overwrite this one",
            store.contains("SnapshotScope.keyOf(profileId, kind)") &&
                scope.contains("const val NEXT_UP = \"nextup\"") &&
                scope.contains("\"profile:\$profileId\"")
        )
        assertTrue(
            "both halves dispatch to IO: the pass runs on the main dispatcher, " +
                "and a paint-first seed that costs the frame it saves is not a seed",
            Regex("withContext\\(Dispatchers\\.IO\\)").findAll(store).count() >= 2
        )
        assertTrue(
            "an empty answer clears the stored set instead of storing emptiness",
            store.contains("editor.remove(key(profileId, kind))")
        )
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val HOME_VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val LOCAL_NEXT_UP_SNAPSHOT =
            "com/kennyb1201/kbstream/ui/home/LocalNextUpSnapshot.kt"
        const val LOCAL_NEXT_UP_SNAPSHOT_FORMAT =
            "com/kennyb1201/kbstream/ui/home/LocalNextUpSnapshotFormat.kt"
    }
}
