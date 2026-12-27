package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.IptvLocalImportRules
import com.kennyb1201.kbstream.data.iptv.IptvSetupRules
import com.kennyb1201.kbstream.data.iptv.IptvSourceCopy
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.search.ShareTargetRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G pure rules: paste append, source add/cap, local import, copy gate, share detection. */
class IptvBatchGRulesTest {

    @Test
    fun `G5 paste into extra lists appends a line and keeps both`() {
        val once = IptvSetupRules.appendPastedLine("", "https://a.test/one.m3u")
        assertEquals("https://a.test/one.m3u", once)
        val twice = IptvSetupRules.appendPastedLine(once, "https://b.test/two.m3u")
        assertEquals(
            "https://a.test/one.m3u\nhttps://b.test/two.m3u",
            twice
        )
        assertEquals(
            "https://a.test/one.m3u\nhttps://b.test/two.m3u\nhttps://c.test/three.m3u",
            IptvSetupRules.appendPastedLine(
                IptvSetupRules.appendPastedLine(twice, "https://c.test/three.m3u"),
                "   "
            )
        )
        assertEquals(
            "https://a.test/one.m3u\nhttps://b.test/two.m3u",
            IptvSetupRules.appendPastedLine(
                "https://a.test/one.m3u",
                "https://b.test/two.m3u\r\n"
            )
        )
    }

    @Test
    fun `G4 add playlist and guide sources draft-first with cap and duplicate checks`() {
        val empty = IptvSetupRules.Fields()
        val first = IptvSetupRules.addPlaylistSource(empty, "https://a.test/one.m3u")
        assertEquals("https://a.test/one.m3u", first.playlistUrl)
        val second = IptvSetupRules.addPlaylistSource(first, "https://b.test/two.m3u")
        assertEquals("https://b.test/two.m3u", second.extraPlaylistUrls)
        assertEquals(2, IptvSetupRules.playlistSourceCount(second))
        assertTrue(IptvSetupRules.hasPlaylistSource(second, " HTTPS://B.TEST/two.m3u "))
        assertFalse(IptvSetupRules.hasPlaylistSource(second, "https://c.test/three.m3u"))
        // Adding the same source is a defined no-op.
        assertEquals(second, IptvSetupRules.addPlaylistSource(second, "https://a.test/one.m3u"))

        val guide = IptvSetupRules.addGuideSource(second, "https://a.test/guide.xml")
        assertEquals("https://a.test/guide.xml", guide.epgUrl)
        val guide2 = IptvSetupRules.addGuideSource(guide, "https://b.test/guide.xml")
        assertEquals("https://b.test/guide.xml", guide2.extraEpgUrls)
        assertTrue(IptvSetupRules.hasGuideSource(guide2, "https://b.test/guide.xml"))
        assertFalse(IptvSetupRules.hasGuideSource(guide2, "https://c.test/guide.xml"))

        val full = IptvSetupRules.Fields(
            playlistUrl = "https://a.test/one.m3u",
            extraPlaylistUrls = (2..IptvSetupRules.MAX_SOURCES)
                .joinToString("\n") { "https://extra.test/$it.m3u" }
        )
        assertEquals(IptvSetupRules.MAX_SOURCES, IptvSetupRules.playlistSourceCount(full))
        val over = IptvSetupRules.addPlaylistSource(full, "https://overflow.test/x.m3u")
        assertEquals(IptvSetupRules.MAX_SOURCES + 1, IptvSetupRules.playlistSourceCount(over))
        assertEquals(
            IptvSetupRules.Error.TOO_MANY_SOURCES,
            IptvSetupRules.validate(over).error
        )
    }

    @Test
    fun `G4 local file keys are accepted only when produced by the importer`() {
        val m3u = "#EXTM3U\n#EXTINF:-1 group-title=\"News\",Alpha\nhttps://example.test/a.m3u8\n"
            .toByteArray()
        assertEquals(IptvLocalImportRules.Kind.PLAYLIST, IptvLocalImportRules.detectKind(m3u))
        assertNull(IptvLocalImportRules.validateContent(IptvLocalImportRules.Kind.PLAYLIST, m3u))
        val key = IptvLocalImportRules.keyFor(
            IptvLocalImportRules.Kind.PLAYLIST,
            "0123456789abcdef01234567",
            "../../My List.m3u"
        )
        assertTrue(key.startsWith("kbstream-local://playlist/0123456789abcdef01234567/"))
        assertFalse(key.contains(".."))
        assertFalse(key.contains(" "))
        assertTrue(IptvLocalImportRules.isPlaylistKey(key))
        assertEquals("My_List.m3u", IptvLocalImportRules.displayNameOf(key))
        assertEquals(
            IptvLocalImportRules.Kind.PLAYLIST,
            IptvLocalImportRules.kindOf(key)
        )
        assertFalse(IptvLocalImportRules.isLocalKey("file:///sdcard/list.m3u"))
        assertFalse(IptvLocalImportRules.isLocalKey("content://media/external/list.m3u"))
        assertFalse(IptvLocalImportRules.isLocalKey("intent://list.m3u"))

        assertNull(IptvSetupRules.validate(IptvSetupRules.Fields(playlistUrl = key)).error)
        assertEquals(
            IptvSetupRules.Error.MALFORMED_URL,
            IptvSetupRules.validate(
                IptvSetupRules.Fields(playlistUrl = "content://media/list.m3u")
            ).error
        )
        assertEquals(
            IptvSetupRules.Error.MALFORMED_URL,
            IptvSetupRules.validate(
                IptvSetupRules.Fields(playlistUrl = "file:///sdcard/list.m3u")
            ).error
        )

        val xml = """<?xml version="1.0"?><tv><channel id="a"><display-name>A</display-name></channel><programme channel="a" start="20260101000000 +0000" stop="20260101010000 +0000"><title>T</title></programme></tv>"""
            .toByteArray()
        assertEquals(IptvLocalImportRules.Kind.GUIDE, IptvLocalImportRules.detectKind(xml))
        assertNull(IptvLocalImportRules.validateContent(IptvLocalImportRules.Kind.GUIDE, xml))
        assertEquals(
            IptvLocalImportRules.FileImportError.NO_CHANNELS,
            IptvLocalImportRules.validateContent(
                IptvLocalImportRules.Kind.GUIDE,
                "<tv></tv>".toByteArray()
            )
        )
        // A header-only playlist has no channels; validate must refuse it.
        assertEquals(
            IptvLocalImportRules.FileImportError.NO_CHANNELS,
            IptvLocalImportRules.validateContent(
                IptvLocalImportRules.Kind.PLAYLIST,
                "#EXTM3U\n".toByteArray()
            )
        )
        assertEquals(
            IptvLocalImportRules.FileImportError.TOO_LARGE,
            IptvLocalImportRules.validateContent(
                IptvLocalImportRules.Kind.PLAYLIST,
                ByteArray((IptvLocalImportRules.MAX_IMPORT_BYTES + 1).toInt())
            )
        )
    }

    @Test
    fun `G3 copy gate consumes the addon PIN rule and blocks Guest and kids destinations`() {
        val locked = ProfileManager.Profile(id = "src", name = "Adult", pinHash = "salt:hash")
        assertTrue(IptvSourceCopy.requiresPin(locked))
        assertFalse(IptvSourceCopy.verify(locked, null))
        assertFalse(IptvSourceCopy.verify(locked, "0000"))
        val open = ProfileManager.Profile(id = "open", name = "Open")
        assertFalse(IptvSourceCopy.requiresPin(open))
        assertTrue(IptvSourceCopy.verify(open, null))

        assertTrue(IptvSourceCopy.canCopyInto(open))
        assertFalse(IptvSourceCopy.canCopyInto(null))
        assertFalse(IptvSourceCopy.canCopyInto(open.copy(guest = true)))
        assertFalse(IptvSourceCopy.canCopyInto(open.copy(kidsMaxAge = 8)))
    }

    @Test
    fun `G4 shared playlist detection offers only playlist links`() {
        assertEquals(
            "https://example.test/list.m3u?token=x",
            ShareTargetRules.playlistShareUrl(
                "Try this https://example.test/list.m3u?token=x",
                null
            )
        )
        assertNotNull(
            ShareTargetRules.playlistShareUrl(
                "http://provider.test/get.php?username=a&password=b&type=m3u_plus&output=ts",
                null
            )
        )
        assertNull(
            ShareTargetRules.playlistShareUrl(
                "https://example.test/guide.xml",
                null
            )
        )
        assertNull(
            ShareTargetRules.playlistShareUrl(
                "https://example.test/article",
                null
            )
        )
    }
}
