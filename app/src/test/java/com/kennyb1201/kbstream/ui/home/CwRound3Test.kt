package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3, Batch C (spec 2026-12-17). */
class CwRound3Test {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private val vm by lazy { source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt") }
    private val store by lazy { source("com/kennyb1201/kbstream/ui/home/CwCardSnapshotStore.kt") }

    @Test
    fun `trakt concurrency is account-sized and bounded`() {
        assertEquals(4, traktUpNextConcurrency(0))
        assertEquals(4, traktUpNextConcurrency(160))
        assertEquals(5, traktUpNextConcurrency(200))
        assertEquals(12, traktUpNextConcurrency(478))
        assertEquals(12, traktUpNextConcurrency(9999))
    }

    @Test
    fun `publish runs outside the mutex and the semaphore permit`() {
        val batch = vm.substring(
            vm.indexOf("private suspend fun <T, R> buildInRecencyBatches("),
            vm.indexOf("private suspend fun loadSimklUpNextItems(")
        )
        assertTrue(batch.contains("Channel<List<R>>(Channel.UNLIMITED)"))
        assertTrue(batch.contains("publishChannel.send(batch)"))
        assertTrue(
            "onPartial is called by the publisher coroutine, not inside the permit",
            !batch.substringBefore("val publisher = launch").contains("onPartial(") &&
                batch.substringAfter("val publisher = launch").contains("onPartial(batch)")
        )
        assertTrue(vm.contains("concurrency = traktUpNextConcurrency(rows.size)"))
    }

    @Test
    fun `snapshot store is file-per-profile, backed up, fail-soft and seven-day bounded`() {
        assertTrue(store.contains("filesDir, \"cw_cards_"))
        assertTrue(store.contains(".bak"))
        assertTrue(store.contains("MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L"))
        assertTrue(store.contains("storedProfile != profileId"))
        assertTrue(store.contains("runCatching"))
        assertTrue(store.contains("fun invalidateAll("))
        val encode = store.substring(
            store.indexOf("private fun encodeItems("),
            store.indexOf("private fun decodeItem(")
        )
        assertTrue(
            "session-only fields never persist",
            !encode.contains("streamUrl") &&
                !encode.contains("playbackId") &&
                !encode.contains("advanceProvisional")
        )
        assertTrue(encode.contains("parentId") && encode.contains("resumeSource") &&
            encode.contains("episodesWatched") && encode.contains("tmdbId"))
    }

    /**
     * Profile-switch leak (2026-12-25): previous profile's CW cards on the
     * profile switched to. A pass outliving a switch wrote the NEW profile's
     * rail into the OLD profile's snapshot file, so the next switch served the
     * previous profile's shows until the fresh pass landed; the switch also
     * trusted the persisted snapshot even when that file was already poisoned.
     */
    @Test
    fun `profile switch ignores persisted snapshots and stale passes never write them`() {
        val switch = vm.substring(
            vm.indexOf("private fun observeProfileSwitches("),
            vm.indexOf("private fun onKidsCeilingChanged(")
        )
        assertTrue(
            switch.contains("publishInstantUpNextSnapshot(allowPersistedSnapshot = false)")
        )

        val persistAt = vm.indexOf("persistCwCardSnapshot(passProfileId, _upNext.value)")
        assertTrue("the settled pass still persists its own profile's snapshot", persistAt > 0)
        val persistGate = vm.substring((persistAt - 700).coerceAtLeast(0), persistAt)
        assertTrue(persistGate.contains("passProfileId == activeCwProfileId()"))
        assertTrue(persistGate.contains("isLatestUpNextRequest(requestVersion)"))

        val seedFn = vm.substring(
            vm.indexOf("private suspend fun publishInstantUpNextSnapshot("),
            vm.indexOf("private suspend fun seedUpNextFromHistory(")
        )
        assertTrue(seedFn.contains("allowPersistedSnapshot: Boolean = true"))
        assertTrue(seedFn.contains("allowPersistedSnapshot && snapshotProfile != null"))
        assertTrue(seedFn.contains("activeCwProfileId() == snapshotProfile"))
        assertTrue(seedFn.contains("if (activeCwProfileId() != snapshotProfile) return"))
    }

    @Test
    fun `snapshot stale-serves, revalidates and is invalidated by own writes`() {
        assertTrue(vm.contains("CwCardSnapshotStore.read("))
        assertTrue(vm.contains("CwCardSnapshotStore.write("))
        assertTrue(vm.contains("snapshot served=\${cards.size} painted=\${safeCards.size} age="))
        assertTrue(vm.contains("snapshot served=\$cwSnapshotServedCount age="))
        assertTrue(vm.contains("persistCwCardSnapshot(passProfileId, _upNext.value)"))
        assertTrue(vm.contains("dropCwCardAndPersist"))
        val remove = vm.substring(
            vm.indexOf("fun removeFromContinueWatching("),
            vm.indexOf("fun setContinueWatchingStatus(")
        )
        assertTrue(remove.contains("dropCwCardAndPersist"))
        val watched = vm.substring(
            vm.indexOf("fun markContinueWatchingAsWatched("),
            vm.indexOf("private suspend fun clearTrackerPlaybackSessions(")
        )
        assertTrue(watched.contains("dropCwCardAndPersist"))
        assertTrue(
            vm.contains("dropCwCardAndPersist { card ->") &&
                vm.contains("card.parentId == id || card.id == id || card.title == meta.name")
        )
        assertTrue(vm.contains("persistCurrentCwCardSnapshot()"))
        listOf(
            "ui/trakt/TraktViewModel.kt",
            "ui/simkl/SimklViewModel.kt",
            "ui/bingecat/BingeCatViewModel.kt"
        ).forEach { path ->
            assertTrue(
                "$path invalidates on disconnect",
                source("com/kennyb1201/kbstream/$path")
                    .contains("CwCardSnapshotStore.invalidateAll(")
            )
        }
    }
}
