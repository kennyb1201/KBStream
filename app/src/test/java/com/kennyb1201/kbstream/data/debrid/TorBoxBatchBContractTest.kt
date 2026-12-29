package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B — resolve / list truth.
 *
 * The behaviors are network- and Android-bound, so these pin the exact wiring
 * the acceptance depends on: the paginated account lookup, raw-size page
 * termination, typed failures that never become a create, failure envelopes
 * that never become an empty cloud, and sync failures that seed nothing.
 */
class TorBoxBatchBContractTest {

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
        const val CLIENT = "com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt"
        const val RESOLVER = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
        const val PICKER = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudPicker.kt"
        const val SYNC = "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt"
        const val STORE = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudStore.kt"
        const val DIALOG = "com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt"
    }

    @Test
    fun `B1 account lookup walks pages with raw-size termination and a truncation failure`() {
        val resolver = source(RESOLVER)
        val lookup = resolver.substringAfter("private suspend fun findInAccount(")
            .substringBefore("private const val LOOKUP_PAGE_LIMIT")
        assertTrue(
            "the walk pages with offset and a page cap",
            lookup.contains("while (page < LOOKUP_MAX_PAGES)") &&
                lookup.contains("limit=\$LOOKUP_PAGE_LIMIT&offset=\$offset") &&
                lookup.contains("offset += rawSize")
        )
        assertTrue(
            "termination uses the raw page size, not the parsed row count",
            lookup.contains("val rawSize = data.size") &&
                lookup.contains("if (rawSize < LOOKUP_PAGE_LIMIT) return@use AccountLookup.NotFound")
        )
        assertTrue(
            "duplicate ids are deduped before matching",
            lookup.contains("seen.add(entry.second)")
        )
        assertTrue(
            "hitting the page cap is a failure answer, never absence",
            lookup.contains("AccountLookup.Failure(\"mylist truncated\")")
        )
    }

    @Test
    fun `B2 snapshot miss falls through to the live list before create`() {
        val resolver = source(RESOLVER)
        val body = resolver.substringAfter("private suspend fun knownTorrent(")
            .substringBefore("/**\n     * The account's entry for [hash] as the cloud snapshot")
        val snapshot = body.indexOf("snapshotTorrent(apiKey, hash)?.let { torrent ->")
        val live = body.indexOf("findInAccount(apiKey, hash)")
        val create = body.indexOf("createTorrent(apiKey, hash)")
        assertTrue("the snapshot is tried first", snapshot >= 0)
        assertTrue("a miss falls through to the live list", snapshot < live)
        assertTrue("create is only after the live list answered", live < create)
    }

    @Test
    fun `B3 lookup failures are typed and never create`() {
        val resolver = source(RESOLVER)
        val body = resolver.substringAfter("private suspend fun knownTorrent(")
            .substringBefore("/**\n     * The account's entry for [hash] as the cloud snapshot")
        val failure = body.indexOf("is AccountLookup.Failure -> {")
        val create = body.indexOf("createTorrent(apiKey, hash)")
        assertTrue(
            "a failed lookup throws the named failure before create",
            failure >= 0 && failure < create &&
                body.contains("throw Rejection(found.reason)")
        )
        assertTrue(
            "a failed read-back after DUPLICATE_ITEM is named too",
            body.contains("is AccountLookup.Failure -> throw Rejection(lookup.reason)")
        )
        val lookup = resolver.substringAfter("private suspend fun findInAccount(")
            .substringBefore("private const val LOOKUP_PAGE_LIMIT")
        assertTrue(
            "HTTP, auth and rate-limit refusals are typed failures",
            lookup.contains("return@use AccountLookup.Failure(named)") &&
                lookup.contains("failureName(\"mylist\", response.code, response.body?.string())")
        )
    }

    @Test
    fun `B4 list walks use raw page size, dedupe and paint truncation`() {
        val client = source(CLIENT)
        val library = client.substringAfter("private fun queryLibrary(")
            .substringBefore("private fun queryWebDownloads(")
        val web = client.substringAfter("private fun queryWebDownloads(")
            .substringBefore("internal fun parseCloudTorrents(")
        listOf("torrent" to library, "web" to web).forEach { (leg, body) ->
            assertTrue("$leg walk terminates on raw page size", body.contains("if (rawSize < requestLimit) return@use true"))
            assertTrue("$leg walk advances by raw page size", body.contains("offset += rawSize"))
            assertTrue("$leg walk dedupes by id before adding", body.contains("seen.add("))
            assertTrue("$leg walk returns the truncation flag", body.contains("PageResult(out, truncated)"))
            assertTrue("$leg walk derives later pages from measured bytes", body.contains("nextCloudPageLimit("))
        }
        val picker = source(PICKER)
        assertTrue(picker.contains("lastTorrentTruncated = page.truncated"))
        assertTrue(picker.contains("lastWebTruncated = page.truncated"))
        val dialog = source(DIALOG)
        assertTrue(
            "the screen includes truncation in its partial state",
            dialog.contains("TorBoxCloudCache.lastTorrentTruncated ||") &&
                dialog.contains("TorBoxCloudCache.lastWebTruncated") &&
                dialog.contains("if (partialLeg && rows.isNotEmpty() && !loading) {")
        )
    }

    @Test
    fun `B5 error envelopes throw and never stamp checkcached or cache an empty cloud`() {
        val client = source(CLIENT)
        val cloud = client.substringAfter("private fun cloudDataArray(")
            .substringBefore("private fun queryLibrary(")
        assertTrue(
            "list envelopes reject failure, absent data and non-JSON shapes",
            cloud.contains("throw IllegalStateException(\"\$route envelope answered failure\")") &&
                cloud.contains("throw IllegalStateException(\"\$route body had no data array\")") &&
                cloud.contains("throw IllegalStateException(\"\$route body was not a JSON object\")")
        )
        val query = client.substringAfter("private fun query(")
            .substringBefore("private data class CachedQueryResult")
        assertTrue(
            "checkcached rejects failure and malformed bodies",
            query.contains("throw IllegalStateException(\"checkcached envelope answered failure\")") &&
                query.contains("?: throw IllegalStateException(\"checkcached body was not the expected shape\")")
        )
        val check = client.substringAfter("suspend fun checkCached(")
            .substringBefore("private fun query(")
        assertTrue(
            "failed batches are never stamped into the memo",
            check.indexOf("awaitAll()") >= 0 &&
                check.indexOf("awaitAll()") < check.indexOf("cache[cacheKey(fp, hash)] = Entry(")
        )
        val fresh = source(PICKER).substringAfter("suspend fun fresh(")
            .substringBefore("suspend fun freshWebDownloads(")
        assertTrue(
            "a failed list read keeps the prior good cache",
            fresh.contains("val page = TorBoxClient.cloudTorrentsPage(context)") &&
                fresh.contains("if (page == null) return@withLock held.orEmpty()") &&
                !fresh.contains("entries = emptyList()")
        )
    }

    @Test
    fun `B6 sync failure seeds nothing, files no empty report, and recovers on a good round`() {
        val sync = source(SYNC)
        val read = sync.substringAfter("val torrentPage = TorBoxClient.cloudTorrentsPage(context)")
            .substringBefore("val syncTorrents =")
        assertTrue(
            "a failed torrent read files FAILED with the named reason",
            read.contains("if (torrentPage == null) {") &&
                read.contains("failure = \"torrent-list\"") &&
                read.contains("outcome = Outcome.FAILED")
        )
        val failureReport = read.indexOf("failure = \"torrent-list\"")
        val seed = read.indexOf("TorBoxCloudCache.seed(")
        assertTrue("nothing is seeded on the failure path", seed > failureReport)
        assertTrue(
            "the seed carries the walk's truncation state and clears stale failure",
            read.contains("TorBoxCloudCache.seed(torrents, apiKey, truncated = torrentPage.truncated)") &&
                read.contains("TorBoxCloudCache.seedWebDownloads(") &&
                read.contains("truncated = webPage.truncated")
        )
        val emptyBranch = sync.substringAfter("if (syncTorrents.isEmpty()) {")
            .substringBefore("// The shared cloud's title set")
        assertTrue(
            "a partial outage never files CLOUD_EMPTY",
            emptyBranch.contains("val outcome = if (partial) Outcome.FAILED else Outcome.CLOUD_EMPTY")
        )
        val store = source(STORE)
        assertTrue(
            "the status line names the failure reason",
            store.contains("\"Last sync \$at — failed\" + (round.failure?.let { \" (\$it)\" } ?: \"\")")
        )
        val picker = source(PICKER)
        val seedBody = picker.substringAfter("fun seed(").substringBefore("fun seedWebDownloads(")
        assertTrue(
            "a good seed clears the outage mark and carries truncation",
            seedBody.contains("lastTorrentReadFailed = false") &&
                seedBody.contains("lastTorrentTruncated = truncated")
        )
        val webSeed = picker.substringAfter("fun seedWebDownloads(").substringBefore("fun invalidate()")
        assertTrue(
            "the web seed does the same for its leg",
            webSeed.contains("lastWebReadFailed = false") &&
                webSeed.contains("lastWebTruncated = truncated")
        )
    }
}
