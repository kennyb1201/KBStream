package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TorBox web-download validation, hoster matching, copy and wiring (spec F2). */
class TorBoxWebDownloadsTest {

    @Test
    fun `only syntactic http and https URLs enable Add`() {
        assertTrue(TorBoxWebRules.isValidUrl("https://host.example/file.mkv"))
        assertTrue(TorBoxWebRules.isValidUrl("http://host.example/a?b=1"))
        assertFalse(TorBoxWebRules.isValidUrl(""))
        assertFalse(TorBoxWebRules.isValidUrl("host.example/file"))
        assertFalse(TorBoxWebRules.isValidUrl("ftp://host.example/file"))
        assertFalse(TorBoxWebRules.isValidUrl("https://"))
        assertFalse(TorBoxWebRules.isValidUrl("https://host.example/a b"))
    }

    @Test
    fun `hoster patterns come from the API and match case-insensitively`() {
        val patterns = TorBoxClient.parseWebHosterPatterns(
            """{"success":true,"data":[
                {"name":"Rapidgator","regex":"^https?://(?:[^./]+\\.)*(rapidgator\\.net|rg\\.to)(/|$)"},
                {"name":"Broken","regex":null}
            ]}"""
        )
        assertTrue(
            TorBoxWebRules.matchesHoster(
                patterns,
                "https://RAPIDGATOR.net/file/123"
            )
        )
        assertFalse(
            TorBoxWebRules.matchesHoster(patterns, "https://unknown.example/file")
        )
        assertEquals(
            "a failed hoster fetch never blocks submitting",
            "-",
            TorBoxWebRules.diagnosticsMatch(null, "https://host/file")
        )
    }

    @Test
    fun `web download copy matches the spec states`() {
        assertTrue(TorBoxWebRules.ROW_DESCRIPTION.contains("Paste a file-host link"))
        assertTrue(TorBoxWebRules.HINT.contains("supported file hosts"))
        assertTrue(TorBoxWebRules.HOSTER_WARNING.contains("may be refused"))
        assertTrue(TorBoxWebRules.SUCCESS_MESSAGE.contains("Added — TorBox is fetching it"))
        assertTrue(TorBoxWebRules.refusalMessage("LINK_INVALID").contains("TorBox refused that link"))
        assertTrue(TorBoxWebRules.TIMEOUT_MESSAGE.contains("Couldn't confirm"))
    }

    @Test
    fun `web download add is one explicit form post and webdl playback uses requestdl`() {
        val root = sourceRoot()
        val client = File(root, "com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt").readText()
        val resolve = File(root, "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt").readText()
        val dialog = File(
            root,
            "com/kennyb1201/kbstream/ui/settings/TorBoxAddWebDownloadDialog.kt"
        ).readText()
        val tv = File(root, "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt").readText()
        val mobile = File(root, "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt").readText()
        val search = File(root, "com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt").readText()
        val sync = File(root, "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt").readText()
        val viewModel = File(
            root,
            "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
        ).readText()

        assertTrue(client.contains("createwebdownload"))
        assertTrue(client.contains("FormBody.Builder().add(\"link\", clean)"))
        assertTrue(client.contains("webdl/hosters"))
        assertTrue(client.contains("deleteAccountItem"))
        assertTrue(resolve.contains("webdl/requestdl"))
        assertTrue(resolve.contains("web_id=\$webId"))
        assertTrue(resolve.contains("requestWebDownloadUrl("))
        assertTrue(dialog.contains("TorBoxWebRules.HOSTER_WARNING"))
        assertTrue(dialog.contains("TorBoxWebRules.TIMEOUT_MESSAGE"))
        assertTrue(dialog.contains("TvKBTextField("))
        assertTrue(dialog.contains("TouchKBPasteChip("))
        assertTrue(dialog.contains("R.string.torbox_web_cancel"))
        assertTrue(dialog.contains("R.string.torbox_web_add"))
        assertTrue(
            tv.contains("label = \"Add a web download\"") ||
                tv.contains("R.string.settings_add_a_web_download")
        )
        assertTrue(mobile.contains("TorBoxAddWebDownloadDialog("))
        assertTrue(search.contains("\"Add a web download\""))
        assertTrue(sync.contains("seedWebDownloads(webDownloads"))
        assertTrue(viewModel.contains("matchesWebDownloads("))
        assertTrue(
            "the pasted link is never logged",
            !client.contains("Log.w(TAG, \"createwebdownload \$") &&
                !dialog.contains("Log.")
        )
    }

    private fun sourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
