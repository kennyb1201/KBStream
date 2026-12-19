package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch O2: string extraction scaffold and behavior-identical English.
 */
class BatchO2StringsContractTest {

    @Test
    fun `extracted strings live in resources and English text is unchanged`() {
        val res = findResRoot()
        val strings = File(res, "values/strings.xml").readText()
        val expected = listOf(
            "poster_no_image" to "No Image",
            "badge_watched" to "Watched",
            "badge_started" to "Started, not finished",
            "action_retry" to "RETRY",
            "action_close" to "CLOSE",
            "guide_watch_now" to "WATCH NOW",
            "guide_dismiss" to "DISMISS",
            "actor_movies" to "MOVIES",
            "actor_tv_shows" to "TV SHOWS",
            "actor_directing_writing" to "DIRECTING &amp; WRITING",
            "actor_no_credits" to "No credits to show for this person.",
            "search_hint" to "Search titles, people, collections, studios, keywords…",
            "search_field_label" to "Search",
            "filter_titles_label" to "Filter titles"
        )
        expected.forEach { (name, value) ->
            assertTrue("missing string $name", strings.contains("<string name=\"$name\">$value</string>"))
        }
        assertFalse("no Nuvio in user-visible strings", strings.contains("Nuvio"))
        // Extracted strings are referenced through stringResource in the tree.
        val main = File(findMainRoot())
        val source = main.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }
        expected.forEach { (name, _) ->
            assertTrue("stringResource(R.string.$name) not used", source.contains("R.string.$name"))
        }
    }

    @Test
    fun `per-app locale config and locale folders are scaffolded`() {
        val res = findResRoot()
        val locales = File(res, "xml/locales_config.xml").readText()
        assertTrue(locales.contains("android:name=\"en\""))
        assertTrue(locales.contains("android:name=\"de\""))
        assertTrue(locales.contains("android:name=\"ar\""))
        assertTrue(locales.contains("android:name=\"ja\""))
        listOf("values-de", "values-ar", "values-ja").forEach { dir ->
            assertTrue("missing locale scaffold $dir", File(res, dir).isDirectory)
        }
        val manifest = findManifest().readText()
        assertTrue(manifest.contains("android:localeConfig=\"@xml/locales_config\""))
        assertTrue(manifest.contains("android:supportsRtl=\"true\""))
        assertEquals(
            "English remains the only resource translation folder with strings",
            listOf("values", "values-v31"),
            File(res).listFiles { file ->
                file.isDirectory && file.name.startsWith("values") &&
                    file.listFiles()?.any { it.name.endsWith(".xml") } == true
            }?.map { it.name }?.sorted()
        )
    }

    private fun findResRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("res root not found")
    }

    private fun findMainRoot(): File = File(findResRoot().parentFile, "java")

    private fun findManifest(): File = File(findResRoot().parentFile, "AndroidManifest.xml")
}
