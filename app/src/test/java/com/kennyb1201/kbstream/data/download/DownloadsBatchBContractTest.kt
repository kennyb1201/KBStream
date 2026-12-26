package com.kennyb1201.kbstream.data.download

import com.kennyb1201.kbstream.data.sync.KidsMode
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B (Downloads profile/kids ownership): each download carries its owning
 * profile's cellular rule, budget and headers; the kids ceiling re-gates list,
 * badge, play and notification through one gate; Downloads settings stay behind
 * the shared parent-PIN gate.
 */
class DownloadsBatchBContractTest {

    private fun record(
        id: String = "id",
        profileId: String? = "profile",
        state: DownloadState = DownloadState.DOWNLOADING,
        allowCellular: Boolean = false,
        rating: String? = null,
        ratingChecked: Boolean = false,
        sourceUrl: String = "https://host.test/$id.mp4",
        headers: Map<String, String> = emptyMap(),
        mediaKey: String = "tmdb:1",
        parentType: String = "movie"
    ) = DownloadRecord(
        id = id,
        key = "$profileId|$mediaKey|feature|row-$id",
        profileId = profileId,
        mediaKey = mediaKey,
        title = "Title $id",
        qualityLabel = "1080p",
        sourceUrl = sourceUrl,
        sourceHeaders = headers,
        allowCellular = allowCellular,
        rating = rating,
        ratingChecked = ratingChecked,
        parentType = parentType,
        state = state,
        addedAt = 1L,
        updatedAt = 1L
    )

    @Test
    fun `cellular permission belongs to the download, not the active profile`() {
        val adultWifiOnly = record(id = "adult", profileId = "adult", allowCellular = false)
        val kidCellular = record(id = "kid", profileId = "kids", allowCellular = true)

        assertEquals(
            "an adult download captured Wi-Fi-only stays held on cellular even " +
                "after the kid profile turns cellular on",
            DownloadHold.CELLULAR,
            DownloadOwnership.holdFor(adultWifiOnly, metered = true, 0L, 10L)
        )
        assertEquals(
            "the kid's own download may use the cellular network its profile allowed",
            DownloadHold.NONE,
            DownloadOwnership.holdFor(kidCellular, metered = true, 0L, 10L)
        )
        assertEquals(
            "the same adult download starts normally on Wi-Fi",
            DownloadHold.NONE,
            DownloadOwnership.holdFor(adultWifiOnly, metered = false, 0L, 10L)
        )
    }

    @Test
    fun `toggling one profile never re-stamps another profile's records`() {
        val adult = record(id = "adult", profileId = "adult", allowCellular = false)
        val kid = record(id = "kid", profileId = "kids", allowCellular = false)

        val kidsUpdated = DownloadOwnership.applyCellularToggle(
            listOf(adult, kid),
            enabled = true,
            ownerProfileId = "kids"
        )

        assertFalse(
            "the adult record keeps the permission captured for its own profile",
            kidsUpdated.first { it.id == "adult" }.allowCellular
        )
        assertTrue(kidsUpdated.first { it.id == "kid" }.allowCellular)
    }

    @Test
    fun `budget hold follows the owning profile stamp and paints only its rows`() {
        val exhaustedAt = 1_000L
        val insideWindow = exhaustedAt + 60_000L
        val afterWindow = exhaustedAt + DownloadBudget.QUIET_AFTER_TIMEOUT_MS

        assertEquals(
            DownloadHold.BUDGET,
            DownloadOwnership.holdFor(
                record(id = "adult", profileId = "adult", allowCellular = true),
                metered = false,
                ownerBudgetExhaustedAt = exhaustedAt,
                nowMs = insideWindow
            )
        )
        assertEquals(
            "a sibling profile with no spent budget is unaffected",
            DownloadHold.NONE,
            DownloadOwnership.holdFor(
                record(id = "kid", profileId = "kids", allowCellular = false),
                metered = false,
                ownerBudgetExhaustedAt = 0L,
                nowMs = insideWindow
            )
        )
        assertEquals(
            "the quiet window releases the hold",
            DownloadHold.NONE,
            DownloadOwnership.holdFor(
                record(id = "adult", profileId = "adult", allowCellular = true),
                metered = false,
                ownerBudgetExhaustedAt = exhaustedAt,
                nowMs = afterWindow
            )
        )
        val painted = DownloadOwnership.paint(
            record(state = DownloadState.DOWNLOADING),
            DownloadHold.BUDGET
        )
        assertEquals(DownloadState.PAUSED, painted.state)
        assertEquals(DownloadFailureCode.BUDGET, painted.reason)
        assertFalse(painted.waitingForNetwork)
    }

    @Test
    fun `cellular hold paints waiting, keeps bytes, and stop reasons do not collide`() {
        val painted = DownloadOwnership.paint(
            record(state = DownloadState.DOWNLOADING),
            DownloadHold.CELLULAR
        )
        assertEquals(DownloadState.PAUSED, painted.state)
        assertTrue(painted.waitingForNetwork)

        val done = DownloadOwnership.paint(
            record(state = DownloadState.DOWNLOADED),
            DownloadHold.CELLULAR
        )
        assertEquals(
            "completed bytes are never repainted as a held transfer",
            DownloadState.DOWNLOADED,
            done.state
        )
        assertNotEquals(0, DownloadOwnership.STOP_REASON_CELLULAR)
        assertNotEquals(1, DownloadOwnership.STOP_REASON_CELLULAR)
        assertNotEquals(DownloadBudget.STOP_REASON, DownloadOwnership.STOP_REASON_CELLULAR)
    }

    @Test
    fun `kids ceiling hides above-ceiling downloads and keeps bytes re-gated`() {
        val adult = record(profileId = "adult", rating = "R", ratingChecked = true)
        assertTrue(
            "an adult profile has no ceiling",
            DownloadAccess.visibleOnProfile(adult, "adult", kidsMaxAge = null)
        )

        val kidsR = record(profileId = "kids", rating = "R", ratingChecked = true)
        val kidsG = record(profileId = "kids", rating = "G", ratingChecked = true)
        assertFalse(
            "R above a PG-13 ceiling is hidden",
            DownloadAccess.visibleOnProfile(kidsR, "kids", KidsMode.CEIL_PG13)
        )
        assertTrue(
            "G under a PG ceiling is visible",
            DownloadAccess.visibleOnProfile(kidsG, "kids", KidsMode.CEIL_PG)
        )
        assertTrue(
            "raising the ceiling returns the same record without a re-download",
            DownloadAccess.visibleOnProfile(kidsR, "kids", kidsMaxAge = null)
        )
    }

    @Test
    fun `legacy unresolved ratings fail closed for kids and stay visible for adults`() {
        val legacy = record(profileId = "kids", rating = null, ratingChecked = false)
        assertFalse(
            "an unchecked legacy record is hidden on a kids profile until resolved",
            DownloadAccess.visibleOnProfile(legacy, "kids", KidsMode.CEIL_PG13)
        )
        assertTrue(
            "the same legacy record stays visible on an adult profile",
            DownloadAccess.visibleOnProfile(legacy, "kids", kidsMaxAge = null)
        )

        val checkedUnknown = record(profileId = "kids", rating = null, ratingChecked = true)
        assertFalse(
            "a resolved record with no US rating still fails closed for kids",
            DownloadAccess.visibleOnProfile(checkedUnknown, "kids", KidsMode.CEIL_PG13)
        )
    }

    @Test
    fun `owned bytes ignore the digital filter and never cross profiles`() {
        val ownedNotYetDigital = record(
            profileId = "kids",
            rating = "G",
            ratingChecked = true
        )
        assertTrue(
            "an owned download stays listed with no release-date metadata (digital exempt)",
            DownloadAccess.visibleOnProfile(ownedNotYetDigital, "kids", KidsMode.CEIL_PG)
        )
        val adultRecord = record(profileId = "adult", rating = "G", ratingChecked = true)
        assertFalse(
            "another profile's record is hidden on the active profile",
            DownloadAccess.visibleOnProfile(adultRecord, "kids", kidsMaxAge = null)
        )
    }

    @Test
    fun `legacy JSON defaults to Wi-Fi-only and unchecked rating`() {
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString(
            DownloadRecord.serializer(),
            """{"id":"legacy","key":"k","mediaKey":"tmdb:1","title":"T",""" +
                """"qualityLabel":"1080p","sourceUrl":"https://host.test/a.mp4"}"""
        )
        assertFalse(decoded.allowCellular)
        assertFalse(decoded.ratingChecked)
        assertNull(decoded.rating)
        assertFalse(
            "the decoded legacy record is hidden on kids until its rating resolves",
            DownloadAccess.visibleOnProfile(decoded, decoded.profileId, KidsMode.CEIL_PG13)
        )
    }

    @Test
    fun `headers survive a profile switch because they resolve across all records`() {
        val adult = record(
            id = "adult",
            profileId = "adult",
            sourceUrl = "https://gated.test/show/ep/master.m3u8",
            headers = mapOf("Referer" to "https://gated.test/", "Cookie" to "a=1")
        )
        val kids = record(
            id = "kids",
            profileId = "kids",
            sourceUrl = "https://other.test/kid.mp4",
            headers = mapOf("Cookie" to "b=2")
        )
        val all = listOf(adult, kids)

        assertEquals(
            adult.sourceHeaders,
            DownloadOwnership.headersForDownload(all, adult.id)
        )
        // Batch D5: headers attach by exact download identity, never by host or
        // directory prefix, so one download's cookies never reach another's
        // segment request on the same host.
        assertEquals(
            emptyMap<String, String>(),
            DownloadOwnership.headersForUrl(all, "https://gated.test/show/ep/seg-01.ts")
        )
        assertEquals(kids.sourceHeaders, DownloadOwnership.headersForDownload(all, kids.id))
        assertEquals(emptyMap<String, String>(), DownloadOwnership.headersForUrl(all, "https://gated.test/other/seg.ts"))
    }

    @Test
    fun `list, badge, play and notification read the one visibility gate`() {
        val manager = flat("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
        assertTrue(
            "the published list is filtered by the shared gate",
            manager.contains(
                "_records.value = DownloadAccess.visibleRecords(merged, profileId, activeNow, kidsMaxAge)"
            )
        )
        assertTrue(
            "the visible-record helper, total and badge share the one gate",
            manager.contains("fun visibleRecords(context: Context): List<DownloadRecord>") &&
                manager.contains("completedDownloadBytes(visibleRecords(context.applicationContext))") &&
                manager.contains("return visibleRecords(context.applicationContext).any { record ->")
        )
        val mobile = flat("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        assertTrue(
            "the Settings Downloads summary counts only visible records",
            mobile.contains("DownloadsManager.visibleRecords(context).count { it.state.isComplete }")
        )
        assertTrue(
            "play uses the status gate, not a bare byte check",
            manager.contains("fun playbackStatus(context: Context, downloadId: String?): DownloadPlaybackStatus") &&
                manager.contains(
                    "if (!DownloadAccess.visibleForOwner(record, located.profileId, activeProfileId, kidsMaxAge))"
                )
        )
        assertTrue(
            "legacy records get one background rating resolution per process",
            manager.contains("private fun scheduleRatingResolutions(") &&
                manager.contains("ratingAttempts.add(record.id)") &&
                manager.contains("DownloadRating.resolve(app, record.mediaKey, record.parentType)") &&
                manager.contains("existing.copy(rating = lookup.rating, ratingChecked = true)")
        )
        assertTrue(
            "enqueue captures the owner's cellular permission and rating",
            manager.contains("DownloadsStore.getDownloadOverCellularForProfile(app, profileId)") &&
                manager.contains("rating = ratingLookup.rating") &&
                manager.contains("ratingChecked = ratingLookup.checked")
        )
        assertTrue(
            "toggles re-stamp only the captured profile",
            manager.contains("DownloadOwnership.applyCellularToggle(current, enabled)")
        )

        val service = flat("com/kennyb1201/kbstream/data/download/DownloadsService.kt")
        assertTrue(
            "the notification title is painted through the shared gate",
            service.contains("DownloadAccess.visibleForOwner(") &&
                service.contains("located.profileId, activeId, activeKidsCeiling")
        )
    }

    @Test
    fun `a hidden download refuses playback without being marked missing`() {
        val actions = flat("com/kennyb1201/kbstream/ui/mobile/DownloadActions.kt")
        val native = flat("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(
            actions.contains("DownloadsManager.playbackStatus(context, record.id)") &&
                actions.contains("DownloadPlaybackStatus.HIDDEN ->") &&
                actions.contains("R.string.detail_kids_blocked")
        )
        assertTrue(
            "Native only reclassifies MISSING, never a hidden record",
            native.contains("val status = DownloadsManager.playbackStatus(this, downloadId)") &&
                native.contains("if (status == DownloadPlaybackStatus.MISSING)") &&
                native.contains("R.string.detail_kids_blocked")
        )
    }

    @Test
    fun `downloads settings row and both switches stay behind the shared parent PIN gate`() {
        val mobile = flat("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        val downloads = flat("com/kennyb1201/kbstream/ui/mobile/DownloadsScreenMobile.kt")
        assertTrue(
            "the Downloads page is composed inside the shared gate provider",
            mobile.contains("CompositionLocalProvider(LocalSettingsKidsGate provides settingsKidsGate)") &&
                mobile.contains("DownloadsScreenMobile(onBack = { downloadsOpen = false })")
        )
        assertTrue(
            "the Downloads row and the shared toggle row demand the parent PIN on kids",
            mobile.contains("kidsGate?.gate(null) { onClick() }") &&
                mobile.contains("kidsGate.gate(searchEntry?.key) { onChange(next) }")
        )
        assertTrue(
            "both downloads switches use the shared gated toggle component",
            downloads.split("SettingsToggleMobile(").size - 1 == 2 &&
                downloads.contains("R.string.download_over_cellular") &&
                downloads.contains("R.string.download_delete_after_finish")
        )
        assertFalse(
            "Downloads does not fork a second PIN prompt",
            downloads.contains("parentPinPromptSpec(") ||
                downloads.contains("SettingsKidsGateHost(")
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
