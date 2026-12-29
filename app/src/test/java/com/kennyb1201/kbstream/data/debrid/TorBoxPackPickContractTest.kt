package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract pins for the TorBox pack pick fix (spec F1-F5): every resolver entry
 * point carries the request context, diagnostics name the pick without leaking
 * release names, and both manual pickers share the honest no-match copy.
 */
class TorBoxPackPickContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String = File(sourceRoot, path).readText()

    private fun allMainSources(): List<Pair<String, String>> =
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(sourceRoot).path to it.readText() }
            .toList()

    @Test
    fun `every playableStream and premint call site passes request context`() {
        val call = Regex("""TorBoxResolve\.(playableStream|premint)\(([^)\n]*)\)""")
        var checked = 0
        for ((path, text) in allMainSources()) {
            if (path.endsWith("TorBoxResolve.kt")) continue
            call.findAll(text).forEach { match ->
                checked++
                val args = match.groupValues[2]
                assertTrue(
                    "$path must pass request context (or an explicit null reason): $match",
                    args.contains("request", ignoreCase = true)
                )
            }
        }
        assertTrue("expected resolver call sites to exist", checked > 0)
    }

    @Test
    fun `the resolver logs the pick verdict and never the release filename`() {
        val resolver = source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
        assertTrue(resolver.contains("declared=\$declared verdict=\${pick.verdict}"))
        assertTrue(resolver.contains("no file declares"))
        assertTrue(resolver.contains("files=\${torrent.files.size} declared=\${declaredSummary(torrent.files)}"))
        assertTrue(resolver.contains("pick = \"none\""))
        assertFalse(
            "the add-on index no longer wins over filename evidence",
            resolver.contains("right far more often than any guess")
        )
        assertTrue(
            "F5 deferral is documented at the pick site",
            resolver.contains("separate commission") &&
                resolver.contains("early exit") &&
                resolver.contains("manual")
        )
    }

    @Test
    fun `the manual pickers share the honest no-file-match toast`() {
        val tv = source("com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt")
        for (picker in listOf("TV" to tv, "mobile" to mobile)) {
            assertTrue(
                "${picker.first} picker must use playableResult",
                picker.second.contains("TorBoxResolve.playableResult(") &&
                    picker.second.contains("selected,") &&
                    picker.second.contains("torBoxRequest,") &&
                    picker.second.contains("approvedCreate = false")
            )
            assertTrue(
                "${picker.first} picker must use the requested-S/E toast copy",
                picker.second.contains(
                    "That source's pack doesn't contain \${torBoxRequest.seasonEpisodeLabel}"
                ) || picker.second.contains(
                    "R.string.app_that_source_s_pack_doesn_t_contain"
                )
            )
        }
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
