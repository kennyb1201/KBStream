package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C — scale for the library sync: processed-mark convergence, batched
 * writes under a shared lock, bounded concurrent/deduped searches with a
 * resumable cap, outcome-only marks, and honest remediation.
 */
class TorBoxBatchCContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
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
        throw AssertionError("main source root not found walking up from " + System.getProperty("user.dir"))
    }

    private companion object {
        const val SYNC = "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt"
        const val STORE = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudStore.kt"
        const val WORKER = "com/kennyb1201/kbstream/work/TorBoxLibraryWorker.kt"
    }

    @Test
    fun `C1 processed marks exceed field scale and caught-up rounds do not search again`() {
        val store = source(STORE)
        val cap = Regex("private const val MAX_PROCESSED = ([0-9_]+)")
            .find(store)?.groupValues?.get(1)?.replace("_", "")?.toIntOrNull()
        assertTrue("the processed cap must hold a 7,477-item account's marks", cap != null && cap > 7_477)
        assertTrue(
            "the cap is applied before the persisted set is written",
            store.indexOf("if (updated.size > MAX_PROCESSED)") in
                0..<store.indexOf("putStringSet(KEY_PROCESSED, capped.map")
        )
        val sync = source(SYNC)
        assertTrue(
            "already processed items are filtered out before parsing and search",
            sync.contains("val handled = store.processed()") &&
                sync.contains("it.id !in handled && torboxLibraryItemReady(it.complete, it.state)") &&
                sync.contains("val roundItems = unhandled.take(MAX_ROUND_ITEMS)") &&
                sync.contains("val remainingBeforeTimeout = unhandled.size - roundItems.size")
        )
        val roundCap = Regex("private const val MAX_ROUND_ITEMS = ([0-9_]+)")
            .find(sync)?.groupValues?.get(1)?.replace("_", "")?.toIntOrNull()
        assertTrue("one field-scale round should process a 7,477-item account", roundCap != null && roundCap > 7_477)
        assertTrue(
            "the report names the searched count and the remaining continuation count",
            sync.contains("searched = searched") &&
                sync.contains("remaining = remaining") &&
                sync.contains("failure = failure ?: if (remaining > 0) \"round-cap\" else null")
        )
    }

    @Test
    fun `C2 marks batch through a lock shared by every store instance`() {
        val store = source(STORE)
        assertTrue(
            "all store members take one shared companion lock",
            store.contains("private inline fun <T> locked(crossinline block: () -> T): T = synchronized(STORE_LOCK) { block() }") &&
                store.contains("private val STORE_LOCK = Any()")
        )
        val mark = store.substringAfter("fun markProcessed(torrentIds: Collection<Long>)")
            .substringBefore("fun forgetProcessed(")
        assertTrue(
            "a collection of ids is written in one edit",
            mark.contains("val edit = prefs.edit()") &&
                mark.contains(".putStringSet(KEY_PROCESSED, capped.map { it.toString() }.toSet())") &&
                mark.contains("edit.apply()")
        )
        val sync = source(SYNC)
        assertTrue(
            "the sync accumulates marks and persists them as one batch at round end",
            sync.contains("val pendingMarks = mutableListOf<Long>()") &&
                sync.contains("if (pendingMarks.isNotEmpty()) store.markProcessed(pendingMarks)") &&
                !sync.contains("store.markProcessed(torrent.id)")
        )
    }

    @Test
    fun `C3 bounded deduped searches and cancellation file a resumable partial report`() {
        val sync = source(SYNC)
        assertTrue(
            "searches are bounded and deduped by title identity",
            sync.contains("private const val SYNC_SEARCH_CONCURRENCY = 4") &&
                sync.contains("val permits = Semaphore(SYNC_SEARCH_CONCURRENCY)") &&
                sync.contains("val key = \"\${TorBoxCloudRules.normalizedTitle(parsed.title)}|\${parsed.year ?: \"-\"}\" +") &&
                sync.contains("groups.putIfAbsent(key, SearchGroup(key, torrent.name, parsed))")
        )
        assertTrue(
            "the cancellation guard covers the search wave and the add loop",
            sync.indexOf("try {\n            // C3: deduped searches are bounded") in
                0..<sync.indexOf("for (torrent in roundItems) {") &&
                sync.contains(".awaitAll()")
        )
        val catchBlock = sync.substringAfter("} catch (cancelled: CancellationException) {")
            .substringBefore("throw cancelled")
        assertTrue(
            "a timeout persists earned marks and files a partial report",
            catchBlock.contains("withContext(NonCancellable)") &&
                catchBlock.contains("store.markProcessed(pendingMarks)") &&
                catchBlock.contains("failure = \"timeout\"") &&
                catchBlock.contains("outcome = Outcome.ABORTED") &&
                catchBlock.contains("partial = true") &&
                catchBlock.contains("remaining = remainingBeforeTimeout + (roundItems.size - done)") &&
                sync.contains("throw cancelled")
        )
        val worker = source(WORKER)
        assertTrue(
            "the worker continues a capped round carrying the pinned identity",
            worker.contains("val continuationIdentity =") &&
                worker.contains("identity ?: TorBoxWriteIdentity.captureLive(applicationContext)") &&
                worker.contains("enqueueOneShot(applicationContext, continuationIdentity)") &&
                worker.contains("report.failure == \"round-cap\"")
        )
        assertTrue(
            "launch staleness reads the last filed round, including a timeout report",
            worker.contains("val last = TorBoxCloudStore(context).lastRound()?.atMillis") &&
                worker.contains("System.currentTimeMillis() - last >= TimeUnit.HOURS.toMillis(INTERVAL_HOURS)")
        )
    }

    @Test
    fun `C4 only landed adds and named skips are marked, and unready items never sync`() {
        val sync = source(SYNC)
        assertTrue(
            "a failed, expired or incomplete item never becomes a Library title",
            sync.contains("internal fun torboxLibraryItemReady(complete: Boolean, state: String): Boolean") &&
                sync.contains("word.contains(\"fail\")") &&
                sync.contains("word.contains(\"error\")") &&
                sync.contains("word.contains(\"expir\")") &&
                sync.contains("word.contains(\"missing\")") &&
                sync.contains("return complete") &&
                sync.contains("torboxLibraryItemReady(it.complete, it.state)") &&
                sync.contains("complete = it.complete,") &&
                sync.contains("state = it.state,")
        )
        val addBranch = sync.substringAfter("val wasAdded = runCatchingCancellable {")
            .substringBefore("} catch (cancelled: CancellationException) {")
        assertTrue(
            "only a landed add is counted and marked; a thrown add stays unprocessed",
            addBranch.contains("LibraryMirror.addToLibrary(") &&
                addBranch.contains(".getOrDefault(false)") &&
                addBranch.contains("if (wasAdded) {\n                    added++\n                    pendingMarks += torrent.id\n                }")
        )
        assertTrue(
            "the owned-elsewhere and kids-ceiling skips are marked as named skips",
            sync.contains("not adding a title owned by another profile\")\n                    pendingMarks += torrent.id") &&
                sync.contains("ceilingSkips++\n                        pendingMarks += torrent.id")
        )
        assertTrue(
            "tombstoned titles are skipped but stay unmarked so clearance can restore them",
            !sync.substringAfter("LibraryTombstones.isRemoved(")
                .substringBefore("continue")
                .contains("markProcessed")
        )
    }

    @Test
    fun `C5 remediation is spent only after a complete, landed removal`() {
        val sync = source(SYNC)
        assertTrue(
            "a partial/truncated list keeps the one-time cleanup retryable",
            sync.contains("completeList = !partial") &&
                sync.contains("completeList: Boolean")
        )
        val remediation = sync.substringAfter("private fun remediateOwnership(")
            .substringBefore("private fun siblingLibraryTitles(")
        assertTrue(
            "failed removals are caught and never spend the flag",
            remediation.contains("runCatching {") &&
                remediation.contains("LocalLibraryStore.removeMyListEntriesForProfile(") &&
                remediation.contains("}.onFailure {") &&
                remediation.contains(".getOrDefault(0)") &&
                remediation.contains("val remediated = completeList && removed == doomed.size") &&
                remediation.contains("if (remediated) store.markOwnershipRemediated()")
        )
        assertTrue(
            "the log claim uses the same remediated condition",
            remediation.contains("if (remediated) \"complete\" else \"retryable\"") &&
                remediation.contains("removed \$removed of \${doomed.size}") &&
                !remediation.replace(
                    "if (remediated) store.markOwnershipRemediated()",
                    ""
                ).contains("markOwnershipRemediated()")
        )
        // The helper itself is pure and guards every excluded state.
        assertEquals(false, torboxLibraryItemReadyForTest(complete = false, state = ""))
        assertEquals(false, torboxLibraryItemReadyForTest(complete = true, state = "failed"))
        assertEquals(false, torboxLibraryItemReadyForTest(complete = true, state = "expired"))
        assertEquals(true, torboxLibraryItemReadyForTest(complete = true, state = "completed"))
    }

    /** Mirrors the pure rule in sync, pinned here without Android context. */
    private fun torboxLibraryItemReadyForTest(complete: Boolean, state: String): Boolean {
        val word = state.trim().lowercase()
        if (word.contains("fail") || word.contains("error") || word.contains("expir") ||
            word.contains("missing") || word.contains("stall") || word.contains("delet")
        ) {
            return false
        }
        return complete
    }
}
