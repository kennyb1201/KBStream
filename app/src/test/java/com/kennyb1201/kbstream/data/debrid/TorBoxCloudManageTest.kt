package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TorBox management list, delete request shape and copy (spec F1). */
class TorBoxCloudManageTest {

    @Test
    fun `torrent size uses top-level size and falls back to file sizes`() {
        val top = TorBoxClient.parseCloudTorrents(
            """{"data":[{"id":1,"name":"A","size":5000,"files":[{"id":0,"name":"a.mkv","size":10}]}]}"""
        ).single()
        assertEquals(5000L, top.size)
        val fallback = TorBoxClient.parseCloudTorrents(
            """{"data":[{"id":2,"name":"B","files":[{"id":0,"name":"a.mkv","size":10},{"id":1,"name":"b.mkv","size":20}]}]}"""
        ).single()
        assertEquals(30L, fallback.size)
        assertEquals("", fallback.state)
    }

    @Test
    fun `web downloads parse without keeping the pasted link`() {
        val web = TorBoxClient.parseCloudWebDownloads(
            """{"data":[{"id":9,"name":"Film.2024.1080p","download_state":"completed",
                "size":1234,"original_url":"https://host/file?token=secret",
                "files":[{"id":0,"name":"Film.2024.1080p.mkv","size":1234}]}]}"""
        ).single()
        assertEquals(9L, web.id)
        assertEquals("Film.2024.1080p", web.name)
        assertTrue(web.complete)
        assertEquals(1234L, web.size)
        assertFalse(web.toString().contains("secret"))
    }

    @Test
    fun `delete bodies use the documented ids and never send all`() {
        val torrent = TorBoxManageRules.controlTorrentDeleteBody(42)
        val web = TorBoxManageRules.controlWebDeleteBody(7)
        assertEquals("""{"torrent_id":42,"operation":"delete"}""", torrent)
        assertEquals("""{"webdl_id":7,"operation":"delete"}""", web)
        assertFalse(torrent.contains("\"all\""))
        assertFalse(web.contains("\"all\""))
    }

    @Test
    fun `account items merge newest first and header sums sizes`() {
        val torrent = TorBoxClient.CloudTorrent(
            id = 1,
            name = "Old",
            complete = true,
            size = 1000,
            createdAtMs = 1_000
        )
        val web = TorBoxClient.CloudWebDownload(
            id = 2,
            name = "New",
            complete = false,
            progress = 0.42,
            size = 2000,
            createdAtMs = 2_000
        )
        val items = TorBoxManageRules.items(listOf(torrent), listOf(web))
        assertEquals(listOf("web:2", "torrent:1"), items.map { it.key })
        assertEquals("2 items · listed 3 KB", TorBoxManageRules.header(items))
        assertEquals("1 of 2 items · listed 3 KB", TorBoxManageRules.header(items, shown = 1))
        assertEquals("Downloading 42%", TorBoxManageRules.stateLabel(items[0]))
        assertEquals("Ready", TorBoxManageRules.stateLabel(items[1]))
        assertEquals("Web", items[0].kind.chip)
        assertEquals("Torrent", items[1].kind.chip)
    }

    @Test
    fun `pack-heavy account bytes match the per-item sizes without double counting`() {
        val torrents = (1..400).map { index ->
            TorBoxClient.CloudTorrent(
                id = index.toLong(),
                name = "Pack $index",
                complete = true,
                size = 25_000_000_000L + index * 1_000_000L,
                files = listOf(
                    TorBoxClient.CloudFile(0, "ep1.mkv", 12_000_000_000L),
                    TorBoxClient.CloudFile(1, "ep2.mkv", 13_000_000_000L)
                ),
                createdAtMs = index.toLong()
            )
        }
        val web = (1..3).map { index ->
            TorBoxClient.CloudWebDownload(
                id = index.toLong(),
                name = "Web $index",
                complete = true,
                size = 4_000_000_000L,
                createdAtMs = 1_000L + index
            )
        }
        val items = TorBoxManageRules.items(torrents, web)
        val expected = torrents.sumOf { it.size } + web.sumOf { it.size }
        assertEquals(expected, TorBoxManageRules.listedBytes(items))
        assertEquals(
            expected,
            TorBoxManageRules.items(torrents + torrents.take(5), web + web).let {
                TorBoxManageRules.listedBytes(it)
            }
        )
        assertTrue(TorBoxManageRules.header(items).contains("listed "))
    }

    @Test
    fun `listed bytes saturate instead of wrapping negative`() {
        val items = listOf(
            TorBoxItem(
                kind = TorBoxItemKind.TORRENT,
                id = 1,
                name = "Huge",
                complete = true,
                progress = 1.0,
                state = "completed",
                size = Long.MAX_VALUE - 1L,
                files = emptyList()
            ),
            TorBoxItem(
                kind = TorBoxItemKind.TORRENT,
                id = 2,
                name = "More",
                complete = true,
                progress = 1.0,
                state = "completed",
                size = 10L,
                files = emptyList()
            ),
            TorBoxItem(
                kind = TorBoxItemKind.TORRENT,
                id = 3,
                name = "Unknown",
                complete = true,
                progress = 1.0,
                state = "completed",
                size = -5L,
                files = emptyList()
            )
        )
        assertEquals(Long.MAX_VALUE, TorBoxManageRules.listedBytes(items))
    }

    @Test
    fun `header groups thousands and keeps singular with a filter`() {
        val items = (1..1_500).map { index ->
            TorBoxItem(
                kind = TorBoxItemKind.TORRENT,
                id = index.toLong(),
                name = "Item $index",
                complete = true,
                progress = 1.0,
                state = "completed",
                size = 1_000_000L,
                files = emptyList()
            )
        }
        val header = TorBoxManageRules.header(items)
        assertTrue(header.startsWith("1,500 items · listed "))
        assertTrue("filtered header names shown and total", TorBoxManageRules.header(items, 7).startsWith("7 of 1,500 items · listed "))
        val one = items.take(1)
        assertEquals("1 item · listed 1 MB", TorBoxManageRules.header(one))
    }

    @Test
    fun `unfinished state words and the delete confirm copy`() {
        val item = TorBoxItem(
            kind = TorBoxItemKind.TORRENT,
            id = 3,
            name = "Show.S01",
            complete = false,
            progress = 0.0,
            state = "stalled",
            size = 10,
            files = listOf(TorBoxClient.CloudFile(0, "a.mkv", 10))
        )
        assertEquals("Stalled", TorBoxManageRules.stateLabel(item))
        val body = TorBoxManageRules.deleteConfirmBody(item)
        assertTrue(body.contains("“Show.S01” and all 1 file in it"))
        assertTrue(body.contains("This affects every profile using this account and can't be undone."))
        assertTrue(TorBoxManageRules.deleteErrorLine("RATE_LIMIT").contains("TorBox said RATE_LIMIT"))
        assertFalse(TorBoxManageRules.sanitizeCode("prose <script>").contains("<"))
    }

    @Test
    fun `web cloud rows keep their own scheme and match the picker title`() {
        val match = TorBoxCloudPicker.matchesWebDownloads(
            downloads = listOf(
                TorBoxClient.CloudWebDownload(
                    id = 55,
                    name = "Landman.S01E10.1080p",
                    complete = true,
                    files = listOf(
                        TorBoxClient.CloudFile(0, "Landman.S01E10.1080p.mkv", 100)
                    )
                )
            ),
            mediaType = "series",
            title = "Landman",
            year = null,
            season = 1,
            episode = 10
        ).single()
        assertTrue(match.isWeb)
        val row = TorBoxCloudPicker.rowStream(match)
        val ref = TorBoxCloudPicker.refOf(row.url)!!
        assertTrue(ref.isWeb)
        assertEquals(55L, ref.torrentId)
        assertEquals(0, match.fileId)
    }

    @Test
    fun `dialog and both settings panes carry the management copy and controls`() {
        val root = sourceRoot()
        val dialog = File(root, "com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt")
            .readText()
        val tv = File(root, "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt").readText()
        val mobile = File(root, "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt").readText()
        assertTrue(
            dialog.contains("Delete from TorBox?") ||
                dialog.contains("R.string.settings_delete_from_torbox")
        )
        assertTrue(dialog.contains("TorBoxManageRules.deleteConfirmBody(item)"))
        assertTrue(
            dialog.contains("Nothing in your TorBox cloud yet.") ||
                dialog.contains("R.string.settings_nothing_in_your_torbox_cloud_yet")
        )
        assertTrue(dialog.contains("focusRequester"))
        assertTrue(tv.contains("R.string.settings_see_everything_in_your_torbox_cloud_play"))
        assertTrue(tv.contains("R.string.settings_add_a_torbox_api_key_first"))
        assertTrue(mobile.contains("R.string.settings_see_everything_in_your_torbox_cloud_play"))
        assertTrue(mobile.contains("R.string.settings_add_a_torbox_api_key_first"))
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
