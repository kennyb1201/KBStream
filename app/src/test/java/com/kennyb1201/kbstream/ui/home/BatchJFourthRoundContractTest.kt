package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch J of the fourth-round spec (M7 phone pull-to-refresh, haptics, scrollbars). */
class BatchJFourthRoundContractTest {

    private fun read(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `phone pull refresh wraps the four named surfaces`() {
        val wrapper = read("com/kennyb1201/kbstream/ui/components/touch/PhonePullRefresh.kt")
        assertTrue(wrapper.contains("PullToRefreshBox("))
        assertTrue(wrapper.contains("if (!isRefreshing)"))
        assertTrue(wrapper.contains("rememberKBHapticTick()"))
        assertTrue(wrapper.contains("KBSpinner()"))
        val home = read("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
        val library = read("com/kennyb1201/kbstream/ui/mobile/LibraryScreenMobile.kt")
        val search = read("com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt")
        val grid = read("com/kennyb1201/kbstream/ui/mobile/CatalogGridScreenMobile.kt")
        assertTrue(home.contains("PhonePullRefresh(") && home.contains("viewModel.onHomeResumed()"))
        assertTrue(library.contains("PhonePullRefresh(") && library.contains("viewModel.refresh()"))
        assertTrue(search.contains("PhonePullRefresh(") && search.contains("viewModel.search(query)"))
        assertTrue(grid.contains("PhonePullRefresh(") && grid.contains("lazyItems.refresh()"))
    }

    @Test
    fun `one haptic helper respects system and reduced motion`() {
        val helper = read("com/kennyb1201/kbstream/ui/components/touch/KBHaptics.kt")
        assertTrue(helper.contains("isHapticFeedbackEnabled"))
        assertTrue(helper.contains("rememberReducedMotion()"))
        assertTrue(helper.contains("HapticFeedbackConstants.KEYBOARD_TAP"))
        assertTrue(read("com/kennyb1201/kbstream/ui/components/touch/TouchChips.kt").contains("tick()"))
        assertTrue(read("com/kennyb1201/kbstream/ui/components/touch/TouchButton.kt").contains("tick()"))
    }

    @Test
    fun `named phone lists carry the pill scrollbar`() {
        val files = listOf(
            "CatalogGridScreenMobile.kt",
            "PublicListsScreenMobile.kt",
            "CollectionScreenMobile.kt",
            "KBFolderScreenMobile.kt",
            "ActorScreenMobile.kt",
            "CatalogBuilderScreenMobile.kt"
        )
        files.forEach { name ->
            val text = read("com/kennyb1201/kbstream/ui/mobile/$name")
            assertTrue("$name scrollbar missing", text.contains(".mobileScrollbar("))
        }
        val scrollbar = read("com/kennyb1201/kbstream/ui/components/touch/MobileScrollbar.kt")
        assertTrue(scrollbar.contains("drawWithContent"))
        assertTrue(!scrollbar.contains("pointerInput"))
    }
}
