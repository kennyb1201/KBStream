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
    fun `the memo is read before anything is asked of the account`() {
        val body = knownTorrent()
        val memoHit = body.indexOf("TorBoxResolveMemo.usable(")
        val snapshot = body.indexOf("snapshotTorrent(apiKey, hash)")
        val list = body.indexOf("findInAccount(apiKey, hash)")
        val create = body.indexOf("createTorrent(apiKey, hash)")
        assertTrue("the memo is consulted at all", memoHit >= 0)
        assertTrue("a usable memo entry is the first answer", memoHit < snapshot)
        assertTrue("the snapshot saves the download", snapshot < list)
        assertTrue("a create is the last resort", list < create)
    }

    @Test
    fun `a memo hit with files goes straight to the link, with no refetch`() {
        val body = resolve()
        val memoBranch = body.substringAfter(
            "if (usableMemo != null) {\n            story.account = \"memo\""
        ).substringBefore("story.accountMs +=")
        assertTrue(
            "the files are in the entry, so the play mints its link from them",
            memoBranch.contains("requestDownloadUrl(apiKey, torrent.id, file.id, story)")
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
            body.contains("forgetMemo(context, apiKey, hash)")
        )
        assertTrue(
            "and the live path runs after it, not instead of it",
            body.indexOf("forgetMemo(context, apiKey, hash)") < body.indexOf("knownTorrent(context, apiKey, hash, allowCreate, story)")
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
    fun `a duplicate create reads the account instead of failing the play`() {
        val body = knownTorrent()
        assertTrue(
            "createTorrent answers null for DUPLICATE_ITEM",
            body.contains("if (id == null) {")
        )
        val duplicateBranch = body.substringAfter(
            "val existing = snapshotTorrent(apiKey, hash) ?: when ("
        )
        assertTrue(
            "and the existing torrent is looked up through the same snapshot-then-live order",
            body.contains("val existing = snapshotTorrent(apiKey, hash) ?: when (") &&
                duplicateBranch.contains("val lookup = findInAccount(apiKey, hash)") &&
                duplicateBranch.contains("is AccountLookup.Found -> lookup.torrent")
        )
        assertTrue(
            "and a failed read-back stays a named failure, never absence (B3)",
            duplicateBranch.contains("is AccountLookup.Failure -> throw Rejection(lookup.reason)")
        )
        assertTrue(
            "the reason is named, so the next paste can see it",
            resolve().contains("the account already held it")
        )
        assertTrue(
            "TorBox's code is read as an answer, not a rejection",
            source(RESOLVER).contains("errorCodeOf(text) == DUPLICATE_CODE")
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
    fun `the cached check still gates every play`() {
        // The hash path moved into resolveHash in round 2 (the single flight
        // wraps it), so the pin follows it there: still BEFORE any account work.
        val body = source(RESOLVER).substringAfter("private suspend fun resolveHash(")
        assertTrue(
            "an uncached hash is still unplayable whatever the memo says",
            body.contains("if (hash !in cached)") &&
                body.indexOf("if (hash !in cached)") < body.indexOf("resolve(context, apiKey")
        )
        assertTrue(
            "and the create setting is read, not assumed",
            body.contains("AppPreferences.getTorboxResolveCreate(context)")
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
