package com.kennyb1201.kbstream.data.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E: Downloads copy extraction, code persistence and metered/unmetered honesty. */
class DownloadsBatchEContractTest {

    private fun record(
        state: DownloadState = DownloadState.FAILED,
        reason: String? = null
    ) = DownloadRecord(
        id = "kbdl_e",
        key = "profile|tt1|feature|row",
        mediaKey = "tt1",
        title = "Title",
        qualityLabel = "1080p",
        sourceUrl = "https://host.test/file.mp4",
        state = state,
        reason = reason
    )

    @Test
    fun `persisted reasons are codes and legacy English maps or paints generically`() {
        assertEquals(DownloadFailureCode.BUDGET, DownloadFailureCode.fromMessage(DownloadBudget.REASON))
        assertEquals(
            DownloadFailureCode.DRM_REFUSED,
            DownloadFailureCode.fromMessage(DownloadGates.DRM_REASON)
        )
        assertEquals(
            DownloadFailureCode.MISSING,
            DownloadFailureCode.fromStored(DownloadFailureReasons.MISSING)
        )
        assertEquals(
            DownloadFailureCode.OUT_OF_SPACE,
            DownloadFailureCode.fromStored(DownloadSpace.OUT_OF_SPACE_REASON)
        )
        assertNull(DownloadFailureCode.fromStored("java.io.IOException: boom"))
        assertEquals(
            "a raw exception is never painted",
            "The download failed",
            DownloadText.failureReason("java.io.IOException: boom")
        )
        assertEquals(
            "Failed (${DownloadFailureReasons.MISSING})",
            record(reason = DownloadFailureReasons.MISSING).stateLabel()
        )
        assertEquals(
            "Paused · ${DownloadBudget.REASON}",
            record(state = DownloadState.PAUSED, reason = DownloadFailureCode.BUDGET).stateLabel()
        )
    }

    @Test
    fun `refusal and gate copy resolves through the localized helper`() {
        assertEquals(
            DownloadGates.DRM_REASON,
            DownloadText.refusalReason(DownloadGates.DRM_REASON)
        )
        assertEquals(
            DownloadGates.CONNECT_TO_DOWNLOAD,
            DownloadText.refusalReason(DownloadGates.CONNECT_TO_DOWNLOAD)
        )
        assertEquals(
            DownloadGates.DRM_REASON,
            DownloadText.gateReason(DownloadGates.DRM_REASON)
        )
        assertNotEquals("raw exception", DownloadText.gateReason("raw exception"))
        assertEquals("Waiting for unmetered network", WAITING_FOR_WIFI)
        assertEquals("Cancel download", DownloadText.actionCancelDownload())
        assertEquals("Play downloaded", DownloadText.actionPlayDownloaded())
    }

    @Test
    fun `new copy keys exist in every full locale and E3 names the real network rule`() {
        val keys = listOf(
            "download_state_queued",
            "download_state_downloading",
            "download_state_downloading_percent",
            "download_state_paused",
            "download_state_downloaded",
            "download_state_failed",
            "download_state_deleted",
            "download_state_failed_reason",
            "download_state_with_reason",
            "download_state_waiting_unmetered",
            "download_reason_network",
            "download_reason_out_of_space",
            "download_reason_missing",
            "download_reason_interrupted",
            "download_reason_failed",
            "download_reason_resolve_failed",
            "download_reason_no_source",
            "download_reason_not_enough_space",
            "download_reason_no_storage",
            "download_reason_offline",
            "download_reason_incomplete",
            "download_reason_storage_unavailable",
            "download_reason_budget",
            "download_reason_already_downloaded",
            "download_reason_not_found",
            "download_reason_tv_refused",
            "download_reason_live_refused",
            "download_gate_drm",
            "download_gate_offline",
            "download_action_download",
            "download_action_play_downloaded",
            "download_action_delete",
            "download_action_pause",
            "download_action_resume",
            "download_action_retry",
            "download_action_cancel_download",
            "download_toast_downloading_quality",
            "download_toast_preparing",
            "download_toast_retrying",
            "download_toast_open_failed",
            "download_notification_starting",
            "download_notification_cancel",
            "download_notification_paused_title",
            "download_notification_title_downloading",
            "download_notification_title_named",
            "download_notification_title_items",
            "download_notification_title_downloads"
        )
        listOf("values", "values-es", "values-de", "values-ja").forEach { dir ->
            val xml = source("res/$dir/strings.xml")
            keys.forEach { key ->
                assertTrue("$dir missing $key", xml.contains("name=\"$key\""))
            }
        }
        val english = source("res/values/strings.xml")
        assertTrue(
            "the toggle names metered networks",
            Regex("<string name=\"download_over_cellular\">([^<]*)</string>")
                .find(english)?.groupValues?.get(1)?.contains("metered") == true
        )
        assertTrue(
            "the toggle names the unmetered wait",
            Regex("<string name=\"download_over_cellular_desc\">([^<]*)</string>")
                .find(english)?.groupValues?.get(1)?.contains("unmetered") == true
        )
        listOf("values-es", "values-de", "values-ja").forEach { dir ->
            val xml = source("res/$dir/strings.xml")
            listOf("download_over_cellular", "download_over_cellular_desc", "download_state_waiting_unmetered")
                .forEach { key ->
                    val value = Regex("<string name=\"$key\">([^<]*)</string>")
                        .find(xml)?.groupValues?.get(1).orEmpty()
                    assertFalse("$dir $key still says Wi-Fi", value.contains("Wi-Fi", ignoreCase = true))
                }
        }
    }

    @Test
    fun `downloads surfaces paint through resources and the helper`() {
        val service = normalized(source("java/com/kennyb1201/kbstream/data/download/DownloadsService.kt"))
        val actions = normalized(source("java/com/kennyb1201/kbstream/ui/mobile/DownloadActions.kt"))
        val streams = normalized(source("java/com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"))
        assertTrue(service.contains("DownloadText.waitingUnmetered()"))
        assertTrue(service.contains("DownloadText.notificationStarting()"))
        assertTrue(service.contains("DownloadNotificationPolicy.title("))
        assertTrue(service.contains("DownloadText.notificationCancel()"))
        assertFalse(service.contains("\"Downloading \$firstTitle\""))
        assertTrue(actions.contains("DownloadText.statusLine(record)"))
        assertTrue(actions.contains("DownloadText.actionRetry()"))
        assertTrue(streams.contains("DownloadText.downloadLabel()"))
        assertTrue(streams.contains("DownloadText.gateReason("))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $relative")
    }

    private fun normalized(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("//[^\\n]*"), " ")
            .replace(Regex("\\s+"), " ")
}
