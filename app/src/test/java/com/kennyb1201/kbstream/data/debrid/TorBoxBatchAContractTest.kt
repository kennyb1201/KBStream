package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A — identity and kids correctness.
 *
 * Between them these pin the cache-leg fingerprints, the key-change
 * invalidation, the profile/key capture on every async write, the kids
 * ceiling, the kids door hiding/PIN gate, the partial-failure paint, and the
 * account-status cache identity.
 */
class TorBoxBatchAContractTest {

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
        const val REVIEW = "com/kennyb1201/kbstream/data/debrid/TorBoxReview.kt"
        const val WORKER = "com/kennyb1201/kbstream/work/TorBoxLibraryWorker.kt"
        const val PREFS = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val SEARCH = "com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt"
        const val KIDS_LOCK = "com/kennyb1201/kbstream/ui/settings/SettingsKidsLock.kt"
        const val TV_SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val MOBILE_SETTINGS = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        const val LIST_DIALOG = "com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt"
        const val ADD_WEB = "com/kennyb1201/kbstream/ui/settings/TorBoxAddWebDownloadDialog.kt"
        const val ADD_MAGNET = "com/kennyb1201/kbstream/ui/settings/TorBoxAddMagnetDialog.kt"
        const val REVIEW_DIALOG = "com/kennyb1201/kbstream/ui/settings/TorBoxReviewDialog.kt"
        const val REVIEW_MOBILE = "com/kennyb1201/kbstream/ui/mobile/TorBoxReviewDialogMobile.kt"
    }

    @Test
    fun `A1 every cache leg is fingerprinted and a key change clears them all`() {
        val client = source(CLIENT)
        assertTrue(
            "the checkcached memo keys by key fingerprint, not profile alone",
            client.contains("private fun cacheKey(fingerprint: String, hash: String): String = \"\$fingerprint|\$hash\"") &&
                client.contains("val fp = torboxKeyFingerprint(apiKey)") &&
                client.contains("cacheKey(fp, hash)")
        )
        assertTrue(
            "invalidateCache clears the memo and hoster patterns",
            client.contains("fun invalidateCache() {\n        cache.clear()\n        hosterPatterns = null\n    }")
        )
        val picker = source(PICKER)
        assertTrue(
            "torrent and web lists carry separate key fingerprints",
            picker.contains("private var keyFingerprint: String? = null") &&
                picker.contains("private var webKeyFingerprint: String? = null")
        )
        assertTrue(
            "a TTL hit is only for the same fingerprint",
            picker.contains("if (!force && held != null && keyFingerprint == fp && now - atMs < TTL_MS)") &&
                picker.contains("if (!force && held != null && webKeyFingerprint == fp && now - webAtMs < TTL_MS)")
        )
        assertTrue(
            "a failed/other-key read never returns another account's held list",
            picker.contains("if (keyFingerprint != fp) {\n            entries = null") &&
                picker.contains("if (webKeyFingerprint != fp) {\n            webEntries = null")
        )
        val resolver = source(RESOLVER)
        val remembered = resolver.substringAfter("private fun rememberedLink(")
            .substringBefore("fun forgetLink(")
        assertTrue(
            "the minted-link memo checks both profile and key fingerprint",
            remembered.contains("if (entry.profile != ProfileStorage.activeProfileId(context)) return null") &&
                remembered.contains("if (entry.keyFingerprint != fp) return null")
        )
        assertTrue(
            "the single-flight key carries the key fingerprint too",
            resolver.contains("return \"\${ProfileStorage.activeProfileId(context).orEmpty()}:\$fp:\$hash:\${fileIdx ?: \"-\"}\" +")
        )
        assertTrue(
            "the link and flight memos drop on key change",
            resolver.contains("fun invalidateCache() {\n        links.clear()\n        flights.clear()\n    }")
        )
        val prefs = source(PREFS)
        val setter = prefs.substringAfter("fun setTorboxApiKey(context: Context, key: String) {")
            .substringBefore("// ── TorBox key verification")
        assertTrue(
            "a changed key clears every in-memory TorBox cache and the account cache",
            setter.contains("clearTorboxAccountStatus(context)") &&
                setter.contains("TorBoxCloudCache.invalidate()") &&
                setter.contains("TorBoxClient.invalidateCache()") &&
                setter.contains("TorBoxResolve.invalidateCache()")
        )
    }

    @Test
    fun `A2 every async write pins profile and key`() {
        assertTrue(
            "the identity type compares key and profile separately",
            source("com/kennyb1201/kbstream/data/debrid/TorBoxWriteIdentity.kt")
                .let { it.contains("fun matchesKey(context: Context)") && it.contains("fun matchesProfile(context: Context)") }
        )
        val list = source(LIST_DIALOG)
        assertTrue(
            "the cloud list dialog pins identity at delete press time",
            list.contains("val identity = TorBoxWriteIdentity.capture(context)") &&
                list.contains("TorBoxClient.deleteAccountItem(context, item, identity)")
        )
        val addWeb = source(ADD_WEB)
        val addMagnet = source(ADD_MAGNET)
        assertTrue(
            "the add doors capture identity before launching and pass it through",
            addWeb.contains("val identity = TorBoxWriteIdentity.capture(context)") &&
                addWeb.contains("TorBoxClient.createWebDownload(context, clean, identity)") &&
                addMagnet.contains("val identity = TorBoxWriteIdentity.capture(context)") &&
                addMagnet.replace(Regex("\\s+"), " ")
                    .contains("TorBoxClient.createTorrentFromMagnet( context, clean, identity )")
        )
        val client = source(CLIENT)
        val createWeb = client.substringAfter("suspend fun createWebDownload(")
            .substringBefore("private val COMPLETE_STATES")
        assertTrue(
            "both account-add paths refuse after a profile or key switch",
            createWeb.contains("if (!identity.matchesKey(context)) return@withContext TorBoxWriteResult.Refused(\"KEY_CHANGED\")") &&
                createWeb.contains("if (!identity.matchesProfile(context)) return@withContext TorBoxWriteResult.Refused(\"PROFILE_CHANGED\")")
        )
        assertTrue(
            "the review removal is pinned to identity too",
            source(REVIEW).contains("identity: TorBoxWriteIdentity = TorBoxWriteIdentity.capture(context)") &&
                source(REVIEW).contains("if (!identity.matches(context)) return 0") &&
                source(TV_SETTINGS).contains("TorBoxWriteIdentity.capture(context)") &&
                source(MOBILE_SETTINGS).contains("TorBoxWriteIdentity.capture(context)")
        )
        val sync = source(SYNC)
        assertTrue(
            "sync checks its pinned identity per item and files an ABORTED report",
            sync.contains("fun identityStillValid(): Boolean") &&
                sync.contains("if (!identityStillValid()) {") &&
                sync.contains("failure = \"identity-changed\"") &&
                sync.contains("outcome = Outcome.ABORTED")
        )
        assertTrue(
            "sync adds and marks go to the captured profile, never the incoming one",
            sync.contains("profileId = liveProfileId") &&
                sync.contains("val store = TorBoxCloudStore(context, liveProfileId)")
        )
        val worker = source(WORKER)
        assertTrue(
            "the worker input carries profile and key fingerprint",
            worker.contains("val inputProfile = inputData.getString(KEY_PROFILE_ID)") &&
                worker.contains("val inputFingerprint = inputData.getString(KEY_KEY_FINGERPRINT)") &&
                worker.contains("TorBoxWriteIdentity(inputProfile, inputFingerprint)") &&
                worker.contains(".putString(KEY_PROFILE_ID, identity.profileId)") &&
                worker.contains(".putString(KEY_KEY_FINGERPRINT, identity.keyFingerprint)")
        )
    }

    @Test
    fun `A3 sync applies the kids ceiling and counts skipped titles`() {
        val sync = source(SYNC)
        val ceiling = sync.indexOf("val kidsMaxAge = liveProfileId?.let")
        val add = sync.indexOf("LibraryMirror.addToLibrary(")
        assertTrue(
            "the ceiling is checked before an add",
            ceiling >= 0 && add > ceiling &&
                sync.contains("if (!KidsMode.allowed(kidsMaxAge, cert)) {")
        )
        assertTrue(
            "an above-ceiling title is counted as a ceiling skip, never added",
            sync.contains("ceilingSkips++") &&
                sync.contains("not adding a title above the active kids ceiling")
        )
        assertTrue(
            "the report carries the ceiling skip count",
            sync.contains("ceilingSkips = ceilingSkips") &&
                sync.contains("val ceilingSkips: Int = 0")
        )
    }

    @Test
    fun `A4 kids profiles hide TorBox doors and search, and dialogs gate on the PIN`() {
        val tv = source(TV_SETTINGS)
        val mobile = source(MOBILE_SETTINGS)
        assertTrue(
            "both Settings panes hide the browser/add/review doors on a kids profile",
            tv.contains("val torboxKidsHidden = settingsKidsGate.profile?.let {") &&
                tv.contains("if (torboxCloudOpen && !torboxKidsHidden)") &&
                tv.contains("if (torboxWebOpen && !torboxKidsHidden)") &&
                tv.contains("if (torboxMagnetOpen && !torboxKidsHidden)") &&
                tv.contains("if (torboxReviewOpen && !torboxKidsHidden)") &&
                mobile.contains("val torboxKidsHidden = LocalSettingsKidsGate.current?.profile?.let {") &&
                mobile.contains("if (!torboxKidsHidden) {")
        )
        val search = source(SEARCH)
        assertTrue(
            "Settings search drops every TorBox entry for a kids profile",
            search.contains("kidsTorboxHidden: Boolean = false") &&
                search.contains("if (kidsTorboxHidden) {\n            candidates = candidates.filterNot { it.key.startsWith(\"integrations.torbox\") }")
        )
        assertTrue(
            "both panes pass the kids state into the search index",
            tv.contains("kidsTorboxHidden = kidsTorboxHidden") &&
                mobile.contains("kidsTorboxHidden = kidsTorboxHidden")
        )
        assertTrue(
            "the picker cloud offer is hidden on a kids profile",
            source("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
                .contains("!KidsGate.isKids(activeProfile)")
        )
        listOf(LIST_DIALOG, ADD_WEB, ADD_MAGNET, REVIEW_DIALOG, REVIEW_MOBILE).forEach { path ->
            assertTrue("$path must sit behind TorBoxKidsDoorGate", source(path).contains("TorBoxKidsDoorGate {"))
        }
        val lock = source(KIDS_LOCK)
        assertTrue(
            "the door gate asks for the PIN before composing any content",
            lock.contains("if (gate.requiresPin(\"integrations.torbox\") && !gate.verified) {") &&
                lock.contains("LaunchedEffect(gate) { gate.gate(\"integrations.torbox\") { } }") &&
                lock.indexOf("if (gate.requiresPin(\"integrations.torbox\") && !gate.verified) {") <
                lock.lastIndexOf("content()")
        )
    }

    @Test
    fun `A5 partial failure paints partial with the failed leg named`() {
        val dialog = source(LIST_DIALOG)
        assertTrue(
            "the partial state includes both read failures and truncation",
            dialog.contains("TorBoxCloudCache.lastTorrentReadFailed ||") &&
                dialog.contains("TorBoxCloudCache.lastWebReadFailed ||") &&
                dialog.contains("TorBoxCloudCache.lastTorrentTruncated ||") &&
                dialog.contains("TorBoxCloudCache.lastWebTruncated")
        )
        assertTrue(
            "the failed leg(s) are named with the row labels already in use",
            dialog.contains("add(TorBoxItemKind.TORRENT.chip)") &&
                dialog.contains("add(TorBoxItemKind.WEB.chip)") &&
                dialog.contains("if (failedLegs.isBlank()) base else \"\$base (\$failedLegs)\"")
        )
        assertTrue(
            "header counts and bytes come only from the rows that loaded",
            dialog.contains("val items = TorBoxManageRules.items(freshTorrents, freshWeb)") &&
                dialog.contains("TorBoxManageRules.header(rows, shown.size)")
        )
        val manage = source("com/kennyb1201/kbstream/data/debrid/TorBoxManage.kt")
        assertFalse(
            "the header never claims the list is complete",
            manage.contains("return \"\$countPart · listed \${formatDownloadBytes(bytes)} complete")
        )
    }

    @Test
    fun `A6 account status cache is per profile and key fingerprint`() {
        val prefs = source(PREFS)
        val get = prefs.substringAfter("internal fun getCachedTorboxAccountStatus(context: Context)")
            .substringBefore("internal fun saveTorboxAccountStatus(")
        assertTrue(
            "a cached status is only returned for the current key fingerprint",
            get.contains("if (remembered.isEmpty() || remembered != torboxKeyFingerprint(key)) return null")
        )
        val save = prefs.substringAfter("internal fun saveTorboxAccountStatus(")
            .substringBefore("fun clearTorboxAccountStatus(")
        assertTrue(
            "a saved status is stamped with the current key fingerprint",
            save.contains(".putString(KEY_TORBOX_ACCOUNT_FOR, torboxKeyFingerprint(key))")
        )
        val clear = prefs.substringAfter("fun clearTorboxAccountStatus(context: Context)")
            .substringBefore("// ── TheTVDB key")
        assertTrue(
            "clearing removes both the fingerprint and the value",
            clear.contains(".remove(KEY_TORBOX_ACCOUNT_FOR)") &&
                clear.contains(".remove(KEY_TORBOX_ACCOUNT_STATUS)")
        )
        val statusLine = source("com/kennyb1201/kbstream/ui/settings/TorBoxAccountStatusLine.kt")
        assertTrue(
            "the status line only seeds from the current-key cached answer",
            statusLine.contains("AppPreferences.getCachedTorboxAccountStatus(context)?.let { cached ->")
        )
        val client = source(CLIENT)
        val account = client.substringAfter("suspend fun checkAccount(context: Context)")
            .substringBefore("private fun accountFailure(")
        assertTrue(
            "a rejected key clears the cached status",
            account.contains("AppPreferences.clearTorboxAccountStatus(context)")
        )
    }
}
