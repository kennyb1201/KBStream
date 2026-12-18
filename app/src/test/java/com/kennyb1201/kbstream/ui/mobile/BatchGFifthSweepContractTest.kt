package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G (fifth sweep): stability annotations and lazy-list keys/content types. */
class BatchGFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `immutable models and lazy list stability contracts hold`() {
        val stremio = read("com/kennyb1201/kbstream/data/addon/StremioModels.kt")
        assertTrue(stremio.contains("@Immutable\n@JsonClass(generateAdapter = true)\ndata class Meta("))
        assertTrue(
            stremio.contains("@Immutable\n@JsonClass(generateAdapter = true)\ndata class InstalledAddon(")
        )
        assertTrue(read("com/kennyb1201/kbstream/data/kb/KBModels.kt").contains("@androidx.compose.runtime.Immutable\ndata class KBFolder("))
        assertTrue(read("com/kennyb1201/kbstream/data/iptv/IptvModels.kt").contains("@androidx.compose.runtime.Immutable\ndata class IptvChannelWithEpg("))
        assertTrue(read("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt").contains("@androidx.compose.runtime.Immutable\ndata class StudioSection("))
        assertTrue(read("com/kennyb1201/kbstream/ui/publiclists/PublicListsScreen.kt").contains("items(openable.size, key = { index -> \"detail-row:\$index\" })"))
        val sports = read("com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt")
        assertTrue(sports.contains("contentType = \"header\""))
    }
}
