package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The order a cold resolve asks its questions in (spec F1, F2, F7).
 *
 * The behaviour itself is network- and android-bound, so the *order* is what a
 * unit can pin, and the order is the whole fix: the account used to be
 * downloaded in full to find one hash, and then asked again for that torrent's
 * files, on every cold start. The rules the memo already answers are tested
 * apart (see TorBoxResolveMemoTest); these are source pins for the wiring that
 * has to call it.
 */
class TorBoxResolveOrderContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun resolve(): String = source(RESOLVER).substringAfter("private suspend fun resolve(")

    private fun knownTorrent(): String = resolve()
        .substringAfter("private suspend fun knownTorrent(")
        .substringBefore("/**\n     * The account's entry for [hash] as the cloud snapshot")

    /** Only the resolve function itself, not the helpers defined after it. */
    private fun resolveBody(): String = resolve().substringBefore("private fun memoEntry(")

    // ── F1: the memo answers first, and the list is the last resort ──────────

    @Test
    fun `the memo is read before create-first, and there is no mylist walk`() {
        val body = knownTorrent()
        val memoHit = body.indexOf("TorBoxResolveMemo.usable(")
        val snapshot = body.indexOf("snapshotTorrent(apiKey, hash)")
        val create = body.indexOf("createFirstTorrent(context, apiKey, hash, story, profileId)")
        assertTrue("the memo is consulted at all", memoHit >= 0)
        assertTrue("a usable memo entry is the first answer", memoHit < snapshot)
        assertTrue("the snapshot saves the download", snapshot < create)
        assertTrue(
            "press never walks the 7.7k-row account list",
            !body.contains("findInAccount(apiKey, hash)") &&
                !body.contains("story.account = \"mylist\"")
        )
    }

    @Test
    fun `a memo hit with files goes straight to the link, with no refetch`() {
        val body = resolve()
        val memoBranch = body.substringAfter(
            "if (usableMemo != null) {\n            story.account = \"memo\""
        ).substringBefore("story.accountMs +=")
        assertTrue(
            "the files are in the entry, so the play mints its link from them",
            memoBranch.contains("requestDownloadUrl(") &&
                memoBranch.contains("torrent.id,") &&
                memoBranch.contains("file.id,") &&
                memoBranch.contains("guard = { resolveIdentity.createRefusal(context) }")
        )
        assertFalse(
            "no `mylist?id` refetch on the memo path - that second call is what F1 removes",
            memoBranch.contains("fetchTorrent(")
        )
    }

    @Test
    fun `a stale memo entry falls through to the live path exactly once`() {
        val body = resolve()
        assertTrue(
            "a refused link proves the entry dead and drops it",
            body.contains("forgetMemo(context, apiKey, hash, profileId)")
        )
        assertTrue(
            "and the live path runs after it, not instead of it",
            body.indexOf("forgetMemo(context, apiKey, hash, profileId)") <
                body.indexOf("knownTorrent(context, apiKey, hash, story, allowCreate, profileId)")
        )
        assertFalse(
            "nothing loops back to the memo inside one resolve",
            resolveBody().contains("while (")
        )
    }

    @Test
    fun `the snapshot is only trusted for the key that read it`() {
        val picker = source(PICKER)
        assertTrue(
            "an account list read with another key must not answer this resolve",
            picker.contains("keyFingerprint != torboxKeyFingerprint(apiKey)")
        )
        assertTrue(
            "and the resolver reaches it through that check",
            resolve().contains("TorBoxCloudCache.snapshotFor(apiKey)")
        )
    }

    // ── F2: the tail is short, cancellable, and a duplicate is not a failure ──

    @Test
    fun `no blocking sleep is left in the resolver`() {
        assertFalse(
            "the file-list wait used Thread.sleep, which a cancel cannot reach",
            source(RESOLVER).contains("Thread.sleep(")
        )
        assertTrue(
            "both waits are the shared backoff, on a cancellable delay",
            source(RESOLVER).contains("delay(TorBoxBackoff.delayMs(")
        )
    }

    @Test
    fun `a duplicate create reads the snapshot instead of walking the account`() {
        val body = knownTorrent()
        val createFirst = resolve().substringAfter("private suspend fun createFirstTorrent(")
            .substringBefore("private sealed interface CreateFirst")
        assertTrue(
            "a duplicate with an id hydrates that id, without a mylist walk",
            createFirst.contains("is CreateFirst.Duplicate -> {") &&
                createFirst.contains("if (created.id != null) {") &&
                createFirst.contains("snapshotTorrent(apiKey, hash)") &&
                !createFirst.contains("findInAccount(apiKey, hash)")
        )
        assertTrue(
            "the reason is named, so the next paste can see it",
            body.contains("the account already held it") ||
                createFirst.contains("the account already held it")
        )
        assertTrue(
            "TorBox's code is read as an answer, not a rejection",
            source(RESOLVER).contains("errorCodeOf(text) == DUPLICATE_CODE") ||
                source(RESOLVER).contains("code == DUPLICATE_CODE")
        )
    }

    @Test
    fun `a slow resolve names its stage`() {
        assertTrue(
            "the story is finished on the way out of every resolve",
            source(RESOLVER).contains(
                "story.totalMs = System.currentTimeMillis() - resolveStartedAt"
            )
        )
        assertTrue(
            "and printed once, after the failure path too",
            source(RESOLVER).contains("TorBoxTrace.note(story.line())")
        )
    }

    // ── the invariants the spec does not trade ───────────────────────────────

    @Test
    fun `nothing persisted is a link or a key`() {
        val memo = source(MEMO)
        assertFalse("a minted link carries the key, so it may never be stored", memo.contains("url"))
        assertTrue(
            "the entry is id, time and files - nothing else",
            memo.contains("data class Entry(val torrentId: Long, val atMs: Long, val files: List<File>)")
        )
        val store = source(MEMO_STORE)
        assertFalse(
            "the key itself is not written; the entries are scoped by its fingerprint",
            store.contains("putString(KEY, apiKey")
        )
    }

    @Test
    fun `checkcached is not a pre-gate for resolve, create answers cached-not`() {
        val body = source(RESOLVER).substringAfter("private suspend fun resolveHash(")
            .substringBefore("private suspend fun resolve(")
        assertTrue(
            "resolve no longer calls checkcached before create",
            !body.contains("TorBoxClient.checkCached(context, listOf(hash))")
        )
        assertTrue(
            "the setting still feeds the uncached add-offer decision",
            body.contains("AppPreferences.getTorboxResolveCreate(context)")
        )
        assertTrue(
            "create-first is the cached answer",
            body.contains("resolve(context, apiKey, stream, hash, story, premint, request, allowCreate, profileId)")
        )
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

    private companion object {
        const val RESOLVER = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
        const val PICKER = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudPicker.kt"
        const val MEMO = "com/kennyb1201/kbstream/data/debrid/TorBoxResolveMemo.kt"
        const val MEMO_STORE = "com/kennyb1201/kbstream/data/debrid/TorBoxResolveMemoStore.kt"
    }
}
