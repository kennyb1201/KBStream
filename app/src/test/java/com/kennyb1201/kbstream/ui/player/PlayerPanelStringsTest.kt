package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * i18n and copy fences for the below-cast panel (spec 2026-12-21).
 *
 * New panel strings must land in en/es/de/ja together with placeholder parity;
 * no visible "X-Ray", no "Filmed in", no scene-implying copy; new sections sit
 * below the cast band and the extension is gone at summon.
 */
class PlayerPanelStringsTest {

    private val resDir: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        error("src/main/res not found above ${System.getProperty("user.dir")}")
    }

    private fun strings(locale: String): Map<String, String> {
        val file = File(resDir, "$locale/strings.xml")
        assertTrue("missing strings file: $file", file.isFile)
        val regex = Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        return regex.findAll(file.readText()).associate { m ->
            m.groupValues[1] to m.groupValues[2]
                .replace("\\'", "'")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }
    }

    private fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    @Test
    fun `panel strings exist in en-es-de-ja with placeholder parity`() {
        val base = strings("values")
        val panelKeys = base.keys.filter { it.startsWith("panel_") }
        assertTrue("panel strings must exist", panelKeys.containsAll(listOf(
            "panel_about", "panel_about_title", "panel_crew", "panel_keywords",
            "panel_awards", "panel_review", "panel_origin", "panel_production",
            "panel_chapters", "panel_previously_on", "panel_bonus_videos",
            "panel_facts", "panel_director", "panel_writer",
            "panel_badge_mid_season", "panel_badge_season", "panel_badge_series",
            "panel_segment_intro", "panel_segment_recap", "panel_segment_credits",
            "panel_segment_post_credits", "panel_guest_also"
        )))
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            val translated = strings(locale)
            panelKeys.forEach { key ->
                val value = translated[key]
                assertTrue("$locale is missing $key", value != null)
                assertEquals(
                    "$locale placeholder mismatch for $key",
                    placeholders(base.getValue(key)),
                    placeholders(value!!)
                )
            }
        }
    }

    @Test
    fun `more from headings exist translated in every full locale`() {
        val base = strings("values")
        val keys = listOf(
            "panel_more_from_director_writer" to "MORE FROM DIRECTOR & WRITER",
            "panel_more_from_director" to "MORE FROM DIRECTOR",
            "panel_more_from_writer" to "MORE FROM WRITER"
        )
        keys.forEach { (key, value) ->
            assertEquals("en $key", value, base[key])
        }
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            val translated = strings(locale)
            keys.forEach { (key, english) ->
                val value = translated[key]
                assertTrue("$locale is missing $key", !value.isNullOrBlank())
                assertFalse("$locale must translate $key", value == english)
            }
        }
    }

    @Test
    fun `overlay guest labels exist in every full locale`() {
        val expected = mapOf(
            "values" to ("Guest" to "Guest star"),
            "values-es" to ("Invitado" to "Estrella invitada"),
            "values-de" to ("Gast" to "Gaststar"),
            "values-ja" to ("ゲスト" to "ゲスト出演")
        )
        expected.forEach { (locale, labels) ->
            val table = strings(locale)
            assertEquals("$locale player_cast_guest", labels.first, table["player_cast_guest"])
            assertEquals("$locale player_cast_guest_star", labels.second, table["player_cast_guest_star"])
        }
    }

    @Test
    fun `panel copy carries no trademark, fictional location or scene-implied claim`() {
        val base = strings("values")
        val panelValues = base.filterKeys { it.startsWith("panel_") }.values
        panelValues.forEach { value ->
            assertFalse("user-visible X-Ray", value.contains("X-Ray", ignoreCase = true))
            assertFalse("never claim filming locations", value.contains("Filmed in", ignoreCase = true))
            assertFalse("cast stays episode-level, never scene-implied", value.contains("scene", ignoreCase = true))
        }
        listOf("values", "values-es", "values-de", "values-ja").forEach { locale ->
            val file = File(resDir, "$locale/strings.xml")
            assertFalse(
                "$locale must not ship the X-Ray trademark",
                file.readText().contains("X-Ray", ignoreCase = true)
            )
        }
        // Bonus video / chapter rows render content as authored; no source
        // string in the panel path claims a filming location.
        val panelSource = File(
            resDir.parentFile,
            "java/com/kennyb1201/kbstream/ui/player/PlayerChrome.kt"
        ).readText() + File(
            resDir.parentFile,
            "java/com/kennyb1201/kbstream/data/player/PlayerPanelData.kt"
        ).readText()
        assertFalse("panel code must never print Filmed in", panelSource.contains("Filmed in", ignoreCase = true))
    }

    @Test
    fun `new sections are declared below the cast band and hidden at summon`() {
        val chrome = File(resDir, "layout/player_chrome.xml").readText()
        fun indexOf(id: String): Int {
            val i = chrome.indexOf("@+id/$id")
            assertTrue("layout missing $id", i >= 0)
            return i
        }
        assertTrue(indexOf("chrome_clear_logo") < indexOf("chrome_item_name"))
        assertTrue(indexOf("chrome_info") < indexOf("chrome_cast_section"))
        assertTrue(
            "the extension must sit below the cast band, never inside the info block",
            indexOf("chrome_cast_section") < indexOf("chrome_panel_extension")
        )
        val extensionTag = chrome.substringAfter("@+id/chrome_panel_extension").substringBefore(">")
        assertTrue("extension is GONE at summon", extensionTag.contains("android:visibility=\"gone\""))
    }

    @Test
    fun `panel builder is pure in-hand data and adds no player-side extras fetch`() {
        val panelData = File(
            resDir.parentFile,
            "java/com/kennyb1201/kbstream/data/player/PlayerPanelData.kt"
        ).readText()
        assertFalse("no OMDb from the panel", panelData.contains("omdb", ignoreCase = true))
        assertFalse("no network client in the panel builder", panelData.contains("TmdbApiService"))
        assertFalse("no repository call in the panel builder", panelData.contains("Repository"))
        val chrome = File(
            resDir.parentFile,
            "java/com/kennyb1201/kbstream/ui/player/PlayerChrome.kt"
        ).readText()
        val panelSection = chrome.substringAfter("// ── below-cast panel extension")
            .substringBefore("private fun showPanel")
        assertFalse("no extras fetch from the panel UI", panelSection.contains("TmdbRepository"))
        assertFalse("no OMDb from the panel UI", panelSection.contains("Omdb", ignoreCase = true))
    }
}
