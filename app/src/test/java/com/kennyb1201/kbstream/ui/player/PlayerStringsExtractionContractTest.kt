package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C1.2 level check: player layouts carry resource references, never
 * hardcoded text or descriptions, and every `player_` string exists in all four
 * full locales with matching placeholders.
 */
class PlayerStringsExtractionContractTest {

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
        return regex.findAll(file.readText()).associate { m -> m.groupValues[1] to m.groupValues[2] }
    }

    private fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    private fun playerLayouts(): List<File> =
        File(resDir, "layout").listFiles().orEmpty()
            .filter {
                it.name.endsWith(".xml") &&
                    (it.name.startsWith("player_") || it.name == "activity_player.xml" ||
                        it.name == "activity_mpv_player.xml" ||
                        it.name == "activity_external_player.xml")
            }
            .sortedBy { it.name }

    @Test
    fun `player layouts have no hardcoded text or contentDescription`() {
        val layouts = playerLayouts()
        assertTrue("expected player layouts", layouts.isNotEmpty())
        val hardcoded = Regex("android:(text|contentDescription|hint)=\"([^\"]*)\"")
        layouts.forEach { file ->
            hardcoded.findAll(file.readText()).forEach { m ->
                val value = m.groupValues[2]
                assertTrue(
                    "${file.name} hardcodes ${m.groupValues[1]}: $value",
                    value.isEmpty() || value.startsWith("@")
                )
            }
        }
    }

    @Test
    fun `every player layout resource reference resolves in en-es-de-ja`() {
        val base = strings("values")
        val refs = playerLayouts().flatMap { file ->
            Regex("@string/([A-Za-z0-9_]+)").findAll(file.readText())
                .map { it.groupValues[1] }
                .toList()
        }
        assertTrue("expected player layout string references", refs.isNotEmpty())
        refs.distinct().forEach { key ->
            assertTrue("layout references missing string $key", base.containsKey(key))
            listOf("values-es", "values-de", "values-ja").forEach { locale ->
                assertTrue("$locale is missing layout string $key", strings(locale).containsKey(key))
            }
        }
    }

    @Test
    fun `every player_ string referenced from player UI code exists in all locales`() {
        val uiDir = File(resDir, "../java/com/kennyb1201/kbstream/ui/player").canonicalFile
        assertTrue("missing player UI source dir: $uiDir", uiDir.isDirectory)
        val refs = uiDir.listFiles().orEmpty()
            .filter { it.name.endsWith(".kt") }
            .flatMap { file ->
                Regex("R\\.string\\.(player_[A-Za-z0-9_]+)").findAll(file.readText())
                    .map { it.groupValues[1] }
                    .toList()
            }
            .distinct()
        assertTrue("expected player string references", refs.isNotEmpty())
        val locales = listOf("values", "values-es", "values-de", "values-ja")
            .associateWith { strings(it) }
        refs.forEach { key ->
            locales.forEach { (locale, map) ->
                assertTrue("$locale is missing $key referenced from player UI", map.containsKey(key))
            }
        }
    }

    @Test
    fun `player strings exist in en-es-de-ja with placeholder parity`() {
        val base = strings("values")
        val keys = base.keys.filter { it.startsWith("player_") }
        assertTrue("player strings must exist", keys.isNotEmpty())
        keys.forEach { key ->
            assertTrue("English $key is blank", base.getValue(key).isNotBlank())
        }
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            val translated = strings(locale)
            keys.forEach { key ->
                val value = translated[key]
                assertTrue("$locale is missing $key", value != null)
                assertTrue("$locale has a blank $key", value!!.isNotBlank())
                assertEquals(
                    "$locale placeholder mismatch for $key",
                    placeholders(base.getValue(key)),
                    placeholders(value)
                )
            }
        }
    }

    @Test
    fun `player locale files do not carry stray untranslated player keys`() {
        val baseKeys = strings("values").keys.filter { it.startsWith("player_") }.toSet()
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            val localeKeys = strings(locale).keys.filter { it.startsWith("player_") }.toSet()
            assertEquals("$locale player_ key drift", baseKeys, localeKeys)
        }
    }
}
