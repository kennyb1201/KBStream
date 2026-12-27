package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamDrm
import com.kennyb1201.kbstream.data.addon.StreamProxyHeaders
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SourcePicker Batch A: identity and launch/handoff correctness, parser side. */
class SourcePickerBatchAPlayerTest {

    @Test
    fun `hash rows stay and each row keeps its own add-on attribution`() {
        val raw = """
            [
              {"infoHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","fileIdx":0,"addon":"HashAddon"},
              {"url":"https://cdn.example/film.mkv","addon":"UrlAddon","addonKey":"key-url"}
            ]
        """.trimIndent()
        val parsed = parseSourcesJson(raw)
        assertEquals(2, parsed.size)
        assertEquals("HashAddon", parsed[0].addonName)
        assertEquals("UrlAddon", parsed[1].addonName)
        assertEquals(listOf("HashAddon", "UrlAddon"), addonsFor(parsed))
    }

    @Test
    fun `dropping any row never shifts a survivor's add-on`() {
        val rows = listOf(
            """{"url":"https://a.example/1.mkv","addon":"AddonA","addonKey":"ka"}""",
            """{"infoHash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","addon":"AddonB","addonKey":"kb"}""",
            """{"url":"https://c.example/3.mkv","addon":"AddonC","addonKey":"kc"}"""
        )
        val expected = listOf("AddonA", "AddonB", "AddonC")
        for (drop in rows.indices) {
            val keptRows = rows.filterIndexed { index, _ -> index != drop }
            val keptNames = expected.filterIndexed { index, _ -> index != drop }
            val parsed = parseSourcesJson(JSONArray(keptRows).toString())
            assertEquals(keptRows.size, parsed.size)
            assertEquals(keptNames, addonsFor(parsed))
            assertEquals(keptNames, parsed.map { it.addonName })
        }
    }

    @Test
    fun `a legacy add-on array is applied only at parse and row metadata wins`() {
        val raw = """[{"url":"https://a.example/1.mkv","addon":"RowAddon"},{"url":"https://b.example/2.mkv"}]"""
        val legacy = """["LegacyA","LegacyB"]"""
        val parsed = parseSourcesJson(raw, legacy)
        assertEquals(listOf("RowAddon", "LegacyB"), addonsFor(parsed))
        val onlyLegacy = parseSourcesJson(
            """[{"url":"https://a.example/1.mkv"},{"infoHash":"cccccccccccccccccccccccccccccccccccccccc"}]""",
            legacy
        )
        assertEquals(listOf("LegacyA", "LegacyB"), addonsFor(onlyLegacy))
    }

    @Test
    fun `launch round trip keeps every row field`() {
        val raw = """
            [{
              "name":"Row",
              "title":"Film 2024 1080p",
              "description":"desc",
              "url":"https://cdn.example/movie.mkv",
              "audioUrl":"https://cdn.example/audio.mka",
              "infoHash":"dddddddddddddddddddddddddddddddddddddddd",
              "fileIdx":2,
              "headers":{"Referer":"https://host.example/","Cookie":"token=abc"},
              "externalUrl":"https://external.example/watch",
              "ytId":"dQw4w9WgXcQ",
              "drm":{"type":"widevine","licenseUrl":"https://drm.example/license","headers":{"Authorization":"Bearer x"}},
              "behaviorHints":{
                "bingeGroup":"prov|1080p",
                "notWebReady":true,
                "filename":"Film.2024.1080p.mkv",
                "videoSize":4294967296,
                "proxyHeaders":{
                  "request":{"Referer":"https://proxy.example/","User-Agent":"KB"},
                  "response":{"Access-Control-Allow-Origin":"*"}
                }
              },
              "addon":"AddonX",
              "addonKey":"addon-key-x",
              "sourceKey":"stable-key"
            }]
        """.trimIndent()
        val row = parseSourcesJson(raw).single()
        assertEquals("https://external.example/watch", row.externalUrl)
        assertEquals("dQw4w9WgXcQ", row.ytId)
        assertEquals(
            StreamDrm(
                type = "widevine",
                licenseUrl = "https://drm.example/license",
                headers = mapOf("Authorization" to "Bearer x")
            ),
            row.drm
        )
        assertEquals(
            StreamBehaviorHints(
                bingeGroup = "prov|1080p",
                notWebReady = true,
                filename = "Film.2024.1080p.mkv",
                videoSize = 4294967296L,
                proxyHeaders = StreamProxyHeaders(
                    request = mapOf("Referer" to "https://proxy.example/", "User-Agent" to "KB"),
                    response = mapOf("Access-Control-Allow-Origin" to "*")
                )
            ),
            row.behaviorHints
        )
        assertEquals(mapOf("Referer" to "https://host.example/", "Cookie" to "token=abc"), row.headers)
        assertEquals("AddonX", row.addonName)
        assertEquals("addon-key-x", row.addonKey)
        assertEquals("stable-key", row.sourceKey)
    }

    @Test
    fun `the four collision shapes get four distinct stable keys`() {
        val raw = """
            [
              {"infoHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","fileIdx":0,"addon":"A"},
              {"infoHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","fileIdx":1,"addon":"A"},
              {"url":"https://same.example/f.mkv","addon":"A"},
              {"url":"https://same.example/f.mkv","addon":"B"},
              {"addon":"A"},
              {"addon":"A"}
            ]
        """.trimIndent()
        val parsed = parseSourcesJson(raw)
        assertEquals(6, parsed.size)
        val keys = parsed.mapNotNull { it.sourceKey }
        assertEquals(6, keys.size)
        assertEquals(6, keys.toSet().size)
        assertTrue(keys.all { it.isNotBlank() })

        // Name/title are add-on-controlled and never part of identity: a
        // debrid-named final publish keeps the same key.
        val first = parseSourcesJson(
            """[{"url":"https://same.example/f.mkv","infoHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","fileIdx":0,"addon":"A","name":"Original"}]"""
        ).single().sourceKey
        val final = parseSourcesJson(
            """[{"url":"https://same.example/f.mkv","infoHash":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","fileIdx":0,"addon":"A","name":"TorBox"}]"""
        ).single().sourceKey
        assertNotNull(first)
        assertEquals(first, final)
    }
}
