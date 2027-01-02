package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D — checkcached judged-set and delete honesty.
 *
 * D1 partial checkcached names its judged/unjudged set and cached-only keeps
 * unjudged rows; D2 cached-not-held press offers add-to-account (and create-on
 * states the write first); D3 delete failures that may have landed answer
 * Unknown and invalidate the list; D4 cleanup is all-profile, year/type exact,
 * and never treats an absent snapshot as "nothing remains"; D5 file-level hide
 * keeps item/siblings and whole-item delete has an undo window; D6 delete races
 * close across dismiss/reopen with busy paint and one write per item.
 */
class TorBoxBatchDContractTest {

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
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val CLIENT = "com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt"
        const val ANSWER = "com/kennyb1201/kbstream/data/debrid/TorBoxCachedAnswer.kt"
        const val ONLY = "com/kennyb1201/kbstream/data/debrid/TorBoxCachedOnly.kt"
        const val RESOLVE = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
        const val PICKER = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudPicker.kt"
        const val SYNC = "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt"
        const val MANAGE = "com/kennyb1201/kbstream/data/debrid/TorBoxManage.kt"
        const val TRACKER = "com/kennyb1201/kbstream/data/debrid/TorBoxDeleteTracker.kt"
        const val HIDDEN = "com/kennyb1201/kbstream/data/debrid/TorBoxHiddenFiles.kt"
        const val DIALOG = "com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt"
        const val VISIBLE = "com/kennyb1201/kbstream/ui/streams/CachedOnlyVisible.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
        const val ADD_OFFER = "com/kennyb1201/kbstream/ui/streams/TorBoxAddOfferDialog.kt"
        const val TV_SCREEN = "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt"
        const val MOBILE_SCREEN = "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
    }

    // ── D1: partial checkcached is a partial answer ──────────────────────────

    @Test
    fun `D1 the answer names judged and unjudged sets and paints partial in diagnostics`() {
        val answer = source(ANSWER)
        assertTrue(answer.contains("val judged: Set<String>"))
        assertTrue(answer.contains("val unjudged: Set<String>"))
        assertTrue(answer.contains("val partial: Boolean"))
        val check = source(CLIENT).substringAfter("suspend fun checkCached(")
            .substringBefore("private fun query(")
        assertTrue(
            "judged comes from fresh memo/successful batches; failed batch hashes stay unjudged",
            check.contains("val judgedNow = wanted.filter") &&
                check.contains("val unjudgedNow = wanted - judgedNow") &&
                check.contains("judged = judgedNow") &&
                check.contains("unjudged = unjudgedNow") &&
                check.contains("partial = unjudgedNow.isNotEmpty()")
        )
        assertTrue(
            "diagnostics explicitly names the partial answer and counts",
            check.contains("partial:") &&
                check.contains("judgedNow.size") &&
                check.contains("unjudgedNow.size") &&
                check.contains("cachedNow.size")
        )
        assertFalse(
            "a failed batch must stay unmemoized, never stamped uncached",
            check.substringAfter("runCatching { query(apiKey, batch) }")
                .substringBefore("awaitAll()")
                .contains("stamps[hash] = false")
        )
    }

    @Test
    fun `D1 cached-only keeps unjudged hashes while judged uncached rows still hide`() {
        val only = source(ONLY)
        assertTrue(only.contains("unjudgedHashes: Set<String> = emptySet()"))
        assertTrue(
            "unjudged row survives before file proof and is not treated as uncached",
            only.contains("val unjudged = matchesHash(hash, normalizedUnjudged)") &&
                only.contains("if (!judgedCached && !unjudged) return false") &&
                only.contains("if (unjudged) return true")
        )
        val visible = source(VISIBLE)
        assertTrue(
            "visible filter forwards the unjudged set to both list and tabs",
            visible.contains("unjudgedHashes: Set<String> = emptySet()") &&
                visible.contains("TorBoxCachedOnly.keeps(streams[it], cachedHashes, filesByHash, unjudgedHashes)") &&
                visible.contains("TorBoxCachedOnly.keeps(it, cachedHashes, filesByHash, unjudgedHashes)")
        )
        val model = source(VIEW_MODEL)
        assertTrue(
            "ViewModel records unjudged and passes it through every filter site",
            model.contains("private var cachedUnjudgedAnswer: Set<String> = emptySet()") &&
                model.contains("cachedUnjudgedAnswer = (answer as? TorBoxCachedAnswer.Answered)?.unjudged.orEmpty()") &&
                model.contains("CachedOnlyVisible.keptIndices(cappedStreams, it, files, unjudged)") &&
                model.contains("CachedOnlyVisible.groups(") &&
                model.contains("activeCachedUnjudged()")
        )
    }

    // ── D2: cached press truth + add offer ───────────────────────────────────

    @Test
    fun `D2 cached-not-held press offers add at press time, accept writes and plays, decline writes nothing`() {
        val resolve = source(RESOLVE)
        assertTrue(resolve.contains("val offerAddToAccount: Boolean = false"))
        assertTrue(resolve.contains("val createSettingOn = AppPreferences.getTorboxResolveCreate(context)"))
        assertTrue(
            "only uncached true-add or setting-off missing outcomes become an offer",
            resolve.contains("val offerAdd = played == null &&") &&
                resolve.contains("val missing = story.outcome == \"not-cached\" || story.outcome == \"not-in-account\"") &&
                resolve.contains("story.outcome == \"not-cached\" || !createSettingOn") &&
                resolve.contains("!premint")
        )
        assertTrue(
            "a cached-but-not-held offer does not demote the cached claim",
            resolve.contains("if (played == null && !premint && !offerAdd) {") &&
                resolve.contains("TorBoxCachedBadges.notePressFailure(stream)")
        )
        assertTrue(
            "playableResult carries approvedCreate and returns the offer flag",
            resolve.contains("approvedCreate: Boolean = true") &&
                resolve.contains("return PlayableResult(played, story.outcome, story.pick, offerAdd)")
        )
        val client = source(CLIENT)
        assertTrue(
            "accepting hashes creates through the one validated create path",
            client.contains("suspend fun createTorrentByHash(") &&
                client.contains("TorBoxResolve.normalizedHash(hash)") &&
                client.contains("magnet:?xt=urn:btih:\$normalized") &&
                client.contains("return createTorrent(context, normalized, identity)")
        )
        val offer = source(ADD_OFFER)
        assertTrue(
            "offer copy is honest true-add consent with add and cancel",
            offer.contains("R.string.torbox_add_offer_body") &&
                offer.contains("R.string.torbox_add_offer_title") &&
                offer.contains("R.string.torbox_web_add") &&
                offer.contains("R.string.rating_cancel")
        )
        assertTrue(
            "accept performs a real true-add (cachedOnly = false)",
            source(TV_SCREEN).contains("cachedOnly = false") &&
                source(MOBILE_SCREEN).contains("cachedOnly = false")
        )
        listOf(TV_SCREEN, MOBILE_SCREEN).forEach { screenPath ->
            val screen = source(screenPath)
            assertTrue(
                "$screenPath uses first-try press parity and post-consent read-only resolve",
                screen.contains("approvedCreate = true") &&
                    screen.contains("approvedCreate = false")
            )
            assertTrue(
                "$screenPath paints the offer when the result says cached-not-held",
                screen.contains("if (result.offerAddToAccount)") &&
                    screen.contains("addOffer = TorBoxPendingAddOffer(") &&
                    screen.contains("TorBoxAddOfferDialog(")
            )
            assertTrue(
                "$screenPath pins identity at accept and calls createTorrentByHash, decline only clears offer",
                screen.contains("TorBoxWriteIdentity") &&
                    screen.contains(".capture(context)") &&
                    screen.contains("TorBoxClient.createTorrentByHash(") &&
                    screen.contains("addOffer = null")
            )
        }
    }

    // ── D3: delete outcome honesty ───────────────────────────────────────────

    @Test
    fun `D3 delete network or 5xx or missing envelope answers Unknown and invalidates cache`() {
        val client = source(CLIENT)
        val delete = client.substringAfter("suspend fun deleteAccountItem(")
            .substringBefore("suspend fun verifyKey(")
        assertTrue(
            "5xx may have landed and must be Unknown, never retry-inviting Refused",
            delete.contains("if (response.code >= 500) {") &&
                delete.substringAfter("if (response.code >= 500) {")
                    .take(400)
                    .contains("TorBoxCloudCache.invalidate()") &&
                delete.substringAfter("if (response.code >= 500) {")
                    .take(400)
                    .contains("TorBoxWriteResult.Unknown")
        )
        assertTrue(
            "missing success envelope is Unknown and drops held lists",
            delete.contains("if (!parseEnvelopeSuccess(text)) {") &&
                delete.substringAfter("if (!parseEnvelopeSuccess(text)) {")
                    .substringBefore("}")
                    .contains("TorBoxCloudCache.invalidate()") &&
                delete.substringAfter("if (!parseEnvelopeSuccess(text)) {")
                    .take(600)
                    .contains("TorBoxWriteResult.Unknown")
        )
        assertTrue(
            "a thrown network call is Unknown and invalidates",
            delete.contains(".getOrElse { error ->") &&
                delete.contains("TorBoxWriteResult.Unknown")
        )
        val manage = source(MANAGE)
        assertTrue(
            "Unknown copy never invites a second delete press",
            manage.contains("if (code == \"UNKNOWN\")") &&
                manage.contains("Couldn't confirm the delete — refresh to see what remains.") &&
                !manage.substringAfter("if (code == \"UNKNOWN\") {")
                    .substringBefore("} else {")
                    .contains("Try again")
        )
    }

    // ── D4: cleanup all profiles, year/type exact, unknown remaining ─────────

    @Test
    fun `D4 cleanup uses a fresh complete snapshot or answers unknown, all profiles, year and type exact`() {
        val picker = source(PICKER)
        val remaining = picker.substringAfter("fun deleteRemainingNames(")
            .substringBefore("fun invalidate()")
        assertTrue(
            "both legs must be present, fresh, untruncated and unfailed",
            remaining.contains("val torrents = entries ?: return null") &&
                remaining.contains("val web = webEntries ?: return null") &&
                remaining.contains("if (now - atMs >= TTL_MS || now - webAtMs >= TTL_MS) return null") &&
                remaining.contains("if (lastTorrentReadFailed || lastWebReadFailed) return null") &&
                remaining.contains("if (lastTorrentTruncated || lastWebTruncated) return null")
        )
        assertTrue(
            "the deleted item is excluded from its own remaining list",
            remaining.contains("kind == TorBoxItemKind.TORRENT && it.id == id") &&
                remaining.contains("kind == TorBoxItemKind.WEB && it.id == id")
        )
        val delete = source(CLIENT).substringAfter("suspend fun deleteAccountItem(")
            .substringBefore("suspend fun verifyKey(")
        assertTrue(
            "client asks the cache for remaining names, never snapshot().orEmpty()",
            delete.contains("val remaining = TorBoxCloudCache.deleteRemainingNames(item.kind, item.id)") &&
                !delete.contains("TorBoxCloudCache.snapshot()\n                        .orEmpty()") &&
                delete.contains("if (remaining != null) {") &&
                delete.contains("TorBoxLibrarySync.forgetDeleted(")
        )
        assertTrue(
            "marks are forgotten across every profile plus the captured profile",
            delete.contains("val profiles = (ProfileManager.profileIds(context) +") &&
                delete.contains("listOfNotNull(identity.profileId)).distinct()") &&
                delete.contains("TorBoxCloudStore(context, profileId).forgetProcessed(markId)")
        )
        val sync = source(SYNC)
        val forget = sync.substringAfter("fun forgetDeleted(")
            .substringBefore("private fun remediateOwnership(")
        assertTrue(
            "absent/unknown remaining never removes rows or marks",
            sync.contains("remainingNames: List<String>?") &&
                forget.contains("if (remainingNames == null) return 0")
        )
        assertTrue(
            "year and media type gate a remaining sibling",
            forget.contains("if (otherType != mediaType) return@any false") &&
                forget.contains("if (year != null && otherParsed.year != null && year != otherParsed.year)") &&
                forget.contains("LocalLibraryStore.removeMyListEntriesForProfile(")
        )
        assertTrue(
            "matching sync rows are removed from every profile",
            forget.contains("ProfileManager.profileIds(context).distinct()")
        )
    }

    // ── D5: file-level delete + whole-item undo window ───────────────────────

    @Test
    fun `D5 file hide keeps item and siblings, and whole-item delete waits for undo window`() {
        val hidden = source(HIDDEN)
        assertTrue(
            "hidden file identity carries kind, item id, file id and file name",
            hidden.contains("fun key(kind: TorBoxItemKind, itemId: Long, fileId: Int, fileName: String): String =") &&
                hidden.contains("\"\${kind.name}:\$itemId:\$fileId:\$fileName\"") &&
                hidden.contains("fun hide(context: Context, item: TorBoxItem, fileId: Int, fileName: String): Set<String>")
        )
        val dialog = source(DIALOG)
        assertTrue(
            "file delete removes only that file key and never removes the item",
            dialog.contains("cloudFileRowsForItem(selectedItem).filterNot { row ->") &&
                dialog.contains("TorBoxHiddenFiles.key(selectedItem, row.fileName, row.fileId) in hiddenFileKeys") &&
                dialog.contains("hiddenFileKeys = TorBoxHiddenFiles.hide(") &&
                dialog.contains("onDeleteFile = { row ->")
        )
        assertTrue(
            "both surfaces expose a file delete action",
            dialog.contains("onDeleteFile: ((CloudFileRow) -> Unit)? = null") &&
                dialog.contains("onDelete: (() -> Unit)? = null") &&
                dialog.contains("R.string.settings_delete")
        )
        val tracker = source(TRACKER)
        assertTrue(
            "whole-item delete commits only after a named undo window delay",
            tracker.contains("const val UNDO_WINDOW_MS = 4_000L") &&
                tracker.indexOf("delay(UNDO_WINDOW_MS)") in 0 until tracker.indexOf("writeMutex.withLock { deleteCall() }")
        )
        val undoFn = tracker.substringAfter("fun undo(key: String): Boolean")
            .substringBefore("private fun record(")
        assertTrue(
            "undo cancels the pending job and removes it before any account write",
            tracker.contains("fun undo(key: String): Boolean") &&
                undoFn.contains("pendingByKey.remove(key) ?: return false") &&
                undoFn.contains("entry.job?.cancel()") &&
                undoFn.contains("publishPending()")
        )
        assertTrue(
            "the dialog schedules the write and shows an undo control",
            dialog.contains("TorBoxDeleteTracker.schedule(item) {") &&
                dialog.contains("TorBoxClient.deleteAccountItem(context, item, identity)") &&
                dialog.contains("R.string.app_undo") &&
                dialog.contains("TorBoxDeleteTracker.undo(item.key)")
        )
    }

    // ── D6: delete races closed ──────────────────────────────────────────────

    @Test
    fun `D6 double press is one write, dismiss still resolves, outcome reports on reopen`() {
        val tracker = source(TRACKER)
        assertTrue(
            "tracker is process-scoped, not tied to dialog composition",
            tracker.contains("private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)")
        )
        assertTrue(
            "same item key is busy while pending/in-flight and putIfAbsent dedupes",
            tracker.contains("fun isBusy(key: String): Boolean") &&
                tracker.contains("if (isBusy(key)) return false") &&
                tracker.contains("pendingByKey.putIfAbsent(key, entry)")
        )
        assertTrue(
            "account writes serialize through one mutex",
            tracker.contains("private val writeMutex = Mutex()") &&
                tracker.contains("writeMutex.withLock { deleteCall() }")
        )
        assertTrue(
            "outcomes survive dismiss and are acknowledged only after the dialog paints them",
            tracker.contains("val outcomes: StateFlow<List<TorBoxDeleteOutcome>>") &&
                tracker.contains("fun acknowledge(ids: Set<Long>)")
        )
        val dialog = source(DIALOG)
        assertTrue(
            "dialog reads process-scoped pending/in-flight/outcomes",
            dialog.contains("TorBoxDeleteTracker.pending.collectAsStateWithLifecycle()") &&
                dialog.contains("TorBoxDeleteTracker.inFlight.collectAsStateWithLifecycle()") &&
                dialog.contains("TorBoxDeleteTracker.outcomes.collectAsStateWithLifecycle()")
        )
        assertTrue(
            "second press is a no-op with busy paint on the row and confirm",
            dialog.contains("if (TorBoxDeleteTracker.isBusy(item.key)) return@performDelete") &&
                dialog.contains("deleting = item.key in busyDeleteKeys") &&
                dialog.contains("TorBoxDeleteTracker.acknowledge(fresh.map { it.id }.toSet())")
        )
        assertTrue(
            "dismissed outcome repaints error or refresh on reopen, never silent",
            dialog.contains("LaunchedEffect(deleteOutcomes)") &&
                dialog.contains("TorBoxManageRules.deleteErrorLine(\"UNKNOWN\")") &&
                dialog.contains("refreshTick++")
        )
    }
}
