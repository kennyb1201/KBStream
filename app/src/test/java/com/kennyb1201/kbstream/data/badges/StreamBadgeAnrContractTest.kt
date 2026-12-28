package com.kennyb1201.kbstream.data.badges

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The badge ANR fix's wiring (spec F1/F2/F4/F5, Sentry ANDROID-1X).
 *
 * The engine and the two Settings screens need an Android Context, so the
 * facts that would fail SILENTLY - a count that parses during composition, a
 * cache that survives a pack change, an import that reads a whole body - are
 * read out of the source. The pure halves are covered by [BadgeSessionTest]
 * and [BadgePackCompilerTest].
 */
class StreamBadgeAnrContractTest {

    private val engine = source("com/kennyb1201/kbstream/data/badges/StreamBadges.kt")
    private val session = source("com/kennyb1201/kbstream/data/badges/BadgeSession.kt")
    private val settingsTv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    private val settingsPhone =
        source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")

    private fun flat(src: String): String = src.replace(Regex("\\s+"), " ")

    @Test
    fun `the engine owns the default-pool hop and one session per fetch`() {
        assertTrue(
            "parsing and matching must happen inside the engine's own hop, not at " +
                "the caller's discretion: $engine",
            flat(engine).contains(
                "internal suspend fun session(context: Context): BadgeSession = " +
                    "withContext(Dispatchers.Default) {"
            )
        )
        assertFalse(
            "the old blocking entry point let a caller match on Main again",
            engine.contains("fun apply(streams: List<Stream>, context: Context)")
        )
    }

    @Test
    fun `the compiled cache is invalidated on a pack change`() {
        val notify = flat(engine)
            .substringAfter("fun notifyPackChanged() {")
            .substringBefore("fun publish(")
        assertTrue(
            "a changed pack must not be matched with the previous filters: $notify",
            notify.contains("compiledPack = null")
        )
        assertTrue(
            "and the cache key must include the profile, so a switch cannot reuse " +
                "another profile's filters",
            flat(engine).contains("val key = prefsName + \"#\" + fingerprint(json)")
        )
    }

    @Test
    fun `the settings count never parses in composition`() {
        listOf("TV" to settingsTv, "phone" to settingsPhone).forEach { (form, src) ->
            val text = flat(src)
            assertTrue(
                "the $form count must be warmed off Main",
                text.contains("value = StreamBadgeEngine.filterCountAsync(context)")
            )
            assertTrue(
                "and seeded from the cached read: $form",
                text.contains("initialValue = StreamBadgeEngine.filterCount(context)")
            )
            assertFalse(
                "the $form status line must not build its count by parsing the pack",
                text.contains("StreamBadgeEngine.filterCount(context) +") ||
                    text.contains("StreamBadgeEngine.filterCount(context)} filters active")
            )
        }
    }

    @Test
    fun `an import reads a bounded body and reports a cap`() {
        val import = flat(engine)
            .substringAfter("suspend fun importFromUrl(")
            .substringBefore("fun clearPack(")
        assertTrue(
            "an oversized response must not be pulled whole into memory: $import",
            import.contains("readByteArray(") &&
                import.contains("MAX_PACK_BYTES.toLong() + 1L")
        )
        assertTrue(
            "and the import says WHICH cap it hit",
            import.contains("BadgePackCompiler.rejection(body)")
        )
    }

    @Test
    fun `the diagnostics line is built from the session`() {
        val viewModel = source("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
        assertTrue(
            "the report must carry the badge line: $viewModel",
            flat(viewModel).contains("val badgesLine = badgeSession.reportLine()")
        )
        assertTrue(
            "and hand it to the block the diagnostics report prints",
            flat(viewModel).contains("notes = listOfNotNull(typeGuardLine, rankerDropLine, schemeLine, badgesLine)")
        )
        assertTrue(
            "the line's own fields are the ones the field check reads",
            flat(session).contains("badges: filters=") &&
                flat(session).contains("budgetSkips=") &&
                flat(session).contains("truncated=")
        )
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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
