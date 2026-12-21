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
    fun `surfaces no longer duplicate the default click and ratings keep real actions`() {
        val root = findMainRoot()
        expectedSurfaces.forEach { relative ->
            val source = File(root, relative).readText()
            assertTrue(
                "$relative must not keep a Go-to-Details-only custom action",
                !(source.contains("KBCustomAction(") &&
                    source.contains("R.string.action_go_to_details") &&
                    !source.contains("picker_play") &&
                    !source.contains("posterCardMenuActions(") &&
                    !source.contains("rememberPosterCardMenuActions("))
            )
        }
        val ratings = File(root, "ui/detail/DetailRatingsPhone.kt").readText()
        assertTrue(ratings.contains("KBCustomAction(") && ratings.contains("picker_play"))
        val model = File(root, "ui/components/PosterMenuModel.kt").readText()
        assertTrue(model.contains("enum class PosterMenuActionId"))
        assertTrue(model.contains("fun posterMenuRows("))
        assertTrue(model.contains("fun List<PosterMenuRowDescriptor>.toKBCustomActions("))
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
