package com.kennyb1201.kbstream.data.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A (Downloads correctness): non-destructive retry, profile-captured
 * stores, orphan reclaim accounting, scoped/private notification cancel, and
 * the downloaded-playback handoff fence.
 */
class DownloadsBatchAContractTest {

    private fun record(
        id: String,
        sourceUrl: String = "https://host.test/$id.mp4",
        infoHash: String? = null,
        state: DownloadState = DownloadState.FAILED,
        reason: String? = null
    ) = DownloadRecord(
        id = id,
        key = "profile|tt1|movie|row-$id",
        profileId = "profile",
        mediaKey = "tt1",
        title = "Title $id",
        qualityLabel = "1080p",
        sourceUrl = sourceUrl,
        infoHash = infoHash,
        state = state,
        reason = reason,
        addedAt = 1L,
        updatedAt = 1L
    )

    @Test
    fun `a direct-url retry keeps its source identity, a hash row drops its stale url`() {
        val direct = record("direct")
        assertEquals(
            "a failed direct download can retry from the URL it already stores",
            direct.sourceUrl,
            direct.retrySource().url
        )
        val hash = record("hash", infoHash = "abc123")
        assertNull(
            "a hash row still re-resolves instead of replaying its signed URL",
            hash.retrySource().url
        )
        assertEquals("abc123", hash.retrySource().infoHash)
    }

    @Test
    fun `a retry refusal does not erase the stored reason or the record`() {
        val stored = record("failed", state = DownloadState.FAILED, reason = "Connect to download")
        val fromLive = reconcile(
            stored,
            LiveDownload(state = LiveDownloadState.FAILED),
            indexReady = true,
            lowOnSpace = false,
            now = 2L
        )
        assertEquals("Connect to download", fromLive?.reason)
        val fromMissing = reconcile(
            stored,
            live = null,
            indexReady = true,
            lowOnSpace = false,
            now = 2L
        )
        assertEquals("Connect to download", fromMissing?.reason)
        assertEquals(DownloadState.FAILED, fromMissing?.state)
    }

    @Test
    fun `orphan accounting counts only live entries with no owning record in any profile`() {
        val live = mapOf(
            "owned-by-a" to LiveDownload(LiveDownloadState.DOWNLOADING, bytesDownloaded = 100L),
            "owned-by-b" to LiveDownload(LiveDownloadState.COMPLETED, bytesDownloaded = 200L),
            "orphan" to LiveDownload(LiveDownloadState.DOWNLOADING, bytesDownloaded = 300L),
            "orphan2" to LiveDownload(LiveDownloadState.FAILED, bytesDownloaded = 50L)
        )
        val owned = setOf("owned-by-a", "owned-by-b")
        assertEquals(setOf("orphan", "orphan2"), orphanDownloadIds(owned, live.keys))
        assertEquals(350L, reclaimableOrphanBytes(owned, live))
        val afterSweep = live.filterKeys { it in owned }
        assertEquals(0L, reclaimableOrphanBytes(owned, afterSweep))
    }

    @Test
    fun `notification title is private on kids or a different active profile`() {
        assertEquals(
            "Downloading Adult Movie",
            DownloadNotificationPolicy.title(
                runningCount = 1,
                firstTitle = "Adult Movie",
                owningProfileId = "adult",
                activeProfileId = "adult",
                activeProfileIsKids = false
            )
        )
        assertEquals(
            "Downloading",
            DownloadNotificationPolicy.title(
                runningCount = 1,
                firstTitle = "Adult Movie",
                owningProfileId = "adult",
                activeProfileId = "adult",
                activeProfileIsKids = true
            )
        )
        assertEquals(
            "Downloading",
            DownloadNotificationPolicy.title(
                runningCount = 1,
                firstTitle = "Adult Movie",
                owningProfileId = "adult",
                activeProfileId = "kids",
                activeProfileIsKids = false
            )
        )
        assertEquals(
            "Downloading 2 items",
            DownloadNotificationPolicy.title(
                runningCount = 2,
                firstTitle = "Adult Movie",
                owningProfileId = "adult",
                activeProfileId = "adult",
                activeProfileIsKids = false
            )
        )
    }

    @Test
    fun `manager retry validates before swapping, and sweep runs on init and profile delete`() {
        val manager = flat("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
        assertTrue(
            "retry must prepare the replacement before touching the old record",
            manager.contains("retryOf = old") &&
                manager.contains("paintRetryRefusal(") &&
                manager.contains("prepareEnqueue(")
        )
        assertFalse(
            "the destructive delete-before-enqueue retry is gone",
            manager.contains("DownloadsStore.remove(app, id) refresh(app, persist = true) return enqueue")
        )
        assertTrue(
            "the init listener sweeps orphans",
            manager.contains("sweepOrphansInternal(app, downloadManager)")
        )
        assertTrue(
            "profile delete is synchronous and sweeps afterwards",
            manager.contains("fun deleteAllForProfile(context: Context, profileId: String)") &&
                manager.contains("sweepOrphansInternal(app, downloadManager) refresh(app, persist = false)")
        )
        assertTrue(
            "reclaimable byte accounting is exposed",
            manager.contains("fun reclaimableBytes(context: Context): Long") &&
                manager.contains("reclaimableOrphanBytes(owned, live.byId)")
        )
    }

    @Test
    fun `store writes are locked, durable, and profile-explicit`() {
        val store = flat("com/kennyb1201/kbstream/data/download/DownloadsStore.kt")
        assertTrue(
            "per-store locks guard read-modify-write",
            store.contains("private val locks = ConcurrentHashMap") &&
                store.contains("fun mutateForProfile(") &&
                store.contains("synchronized(lockFor(name))")
        )
        assertTrue(
            "durability uses commit and reports refusal",
            store.contains("putString(KEY_RECORDS, encoded).commit()") &&
                store.contains("return false")
        )
        assertTrue(
            "profile-explicit read/write/locate APIs exist",
            store.contains("fun recordsForProfile(") &&
                store.contains("fun putForProfile(") &&
                store.contains("fun removeForProfile(") &&
                store.contains("fun locate(")
        )
    }

    @Test
    fun `cancel is scoped to the notification owning profile and ids`() {
        val service = flat("com/kennyb1201/kbstream/data/download/DownloadsService.kt")
        assertTrue(
            "the pending intent carries the owning profile and its scoped ids",
            service.contains("EXTRA_CANCEL_PROFILE_ID") &&
                service.contains("EXTRA_CANCEL_DOWNLOAD_IDS") &&
                service.contains("owned.filter { it.second == notificationOwner }")
        )
        assertTrue(
            "the service filters running transfers to the scoped ids",
            service.contains("current.filter { it.request.id in scopedIds }") &&
                service.contains("DownloadsManager.purgeCancelledNotificationRecord(")
        )
        assertTrue(
            "the title goes through the privacy policy",
            service.contains("DownloadNotificationPolicy.title(") &&
                service.contains("activeProfileIsKids")
        )
    }

    @Test
    fun `downloaded playback honors engine preference and every engine carries the download id`() {
        val actions = flat("com/kennyb1201/kbstream/ui/mobile/DownloadActions.kt")
        val native = flat("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val mpv = flat("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        val external = flat("com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt")

        assertTrue(
            "Play routes through the selected engine",
            actions.contains("PlayerEngine.selected(context)") &&
                actions.contains("AppPreferences.PLAYER_ENGINE_MPV") &&
                actions.contains("AppPreferences.PLAYER_ENGINE_EXTERNAL")
        )
        assertTrue(
            "Native resolves a downloaded session from its record and ignores streamed sources",
            native.contains("downloadId = intent.getStringExtra(DownloadsManager.EXTRA_DOWNLOAD_ID)") &&
                native.contains("currentUrl = record.sourceUrl") &&
                native.contains("if (downloadId != null) { emptyList() }") &&
                native.contains("private fun changeSourceAvailable(): Boolean")
        )
        assertTrue(
            "Native disables automatic MPV fallback for downloads but keeps manual SWITCH",
            native.contains("if (downloadId != null && !manual) return false")
        )
        assertTrue(
            "MPV and External read the download id and refuse before loading",
            mpv.contains("downloadId = intent.getStringExtra(DownloadsManager.EXTRA_DOWNLOAD_ID)") &&
                mpv.contains("if (downloadId != null) { refuseDownloadedSession() return }") &&
                external.contains("downloadId = intent.getStringExtra(DownloadsManager.EXTRA_DOWNLOAD_ID)") &&
                external.contains("if (downloadId != null) { refuseDownloadedSession() return }")
        )
        assertTrue(
            "handoffs keep the download id and omit the stream URL",
            native.contains("removeExtra(\"stream_url\")") &&
                mpv.contains("removeExtra(\"stream_url\")") &&
                external.contains("putExtra(DownloadsManager.EXTRA_DOWNLOAD_ID, downloadId)")
        )
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
}
