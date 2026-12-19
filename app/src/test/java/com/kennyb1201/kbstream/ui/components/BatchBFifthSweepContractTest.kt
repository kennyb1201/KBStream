package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B (fifth sweep): settled glow gate for direct Glow sites. */
class BatchBFifthSweepContractTest {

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
    fun `settled glow helper exists and direct sites use it`() {
        val card = read("com/kennyb1201/kbstream/ui/components/KBCard.kt")
        assertTrue(card.contains("fun rememberSettledGlow("))
        assertTrue(card.contains("FOCUS_GLOW_SETTLE_MS"))
        val search = read("com/kennyb1201/kbstream/ui/search/SearchScreenPart2.kt")
        val browse = read("com/kennyb1201/kbstream/ui/search/BrowseBrowser.kt")
        val library = read("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
        val profile = read("com/kennyb1201/kbstream/ui/profiles/ProfilePickerScreen.kt")
        val genre = read("com/kennyb1201/kbstream/ui/components/GenreChipRow.kt")
        val picker = read("com/kennyb1201/kbstream/ui/components/LibraryPicker.kt")
        assertTrue(search.contains("rememberSettledGlow("))
        assertTrue(browse.contains("rememberSettledGlow("))
        assertTrue(library.contains("rememberSettledGlow("))
        assertTrue(profile.contains("rememberSettledGlow("))
        assertTrue(genre.contains("rememberSettledGlow("))
        assertTrue(picker.contains("rememberSettledGlow("))
        listOf(
            "ui/detail/DetailScreen.kt",
            "ui/actor/ActorScreen.kt",
            "ui/components/VoiceSearch.kt",
            "ui/components/StudioChip.kt",
            "ui/addons/CatalogBuilderScreen.kt",
            "ui/addons/AddonsComponents.kt",
            "ui/onboarding/OnboardingScreen.kt"
        ).forEach { path ->
            assertTrue(
                "$path must route its focus glow through rememberSettledGlow",
                read("com/kennyb1201/kbstream/$path").contains("rememberSettledGlow(")
            )
        }
    }

    @Test
    fun `no direct Glow remains outside KBCard`() {
        val root = sourceRoot()
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { it to it.readText() }
            .filter { (file, text) ->
                file.name != "KBCard.kt" && Regex("\\bGlow\\(").containsMatchIn(text)
            }
            .map { (file, _) -> file.relativeTo(root).invariantSeparatorsPath }
            .toList()
        assertTrue("raw Glow sites left: $offenders", offenders.isEmpty())
    }

    private fun sourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
