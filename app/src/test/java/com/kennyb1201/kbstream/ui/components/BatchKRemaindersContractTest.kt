package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch K (fifth sweep remainders): production surfaces expose their menu actions to TalkBack. */
class BatchKRemaindersContractTest {

    private val expectedSurfaces = listOf(
        "ui/home/HomeScreen.kt",
        "ui/mobile/HomeScreenMobile.kt",
        "ui/detail/DetailScreen.kt",
        "ui/detail/DetailRatingsPhone.kt",
        "ui/library/LibraryScreen.kt",
        "ui/mobile/LibraryScreenMobile.kt",
        "ui/iptv/GuideScreen.kt"
    )

    @Test
    fun `every minimum surface wires kbCustomActions from its visual handler`() {
        val root = findMainRoot()
        expectedSurfaces.forEach { relative ->
            val source = File(root, relative).readText()
            assertTrue("$relative must expose custom actions", source.contains("kbCustomActions("))
            assertTrue("$relative must use the shared KBCustomAction type", source.contains("KBCustomAction("))
        }
        val production = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "KBSemantics.kt" }
            .count { file -> file.readText().contains("kbCustomActions(") }
        assertTrue("at least the minimum surfaces must call kbCustomActions", production >= expectedSurfaces.size)
    }

    private fun findMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main root not found")
    }
}
