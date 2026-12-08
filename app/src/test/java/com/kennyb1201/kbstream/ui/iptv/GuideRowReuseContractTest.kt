package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide reuses a row's model across page merges (round four F6a), and builds
 * a row's cells only when that row is actually read (2026-12-07).
 *
 * The list sat under a `remember` keyed on items + programs + window, which
 * reads like a cache and is not one: every page answer brings new list
 * identities, so the key changed and all of the lineup's row models were
 * allocated again on every merge - and every model that came out new made its
 * row recompose even when its cells were the same list the per-channel memo had
 * just returned.
 *
 * Reusing the model whose inputs are unchanged is what turns a merge into the
 * cost of the channels it carried. The memo itself (GuideRowCellMemo) is
 * untouched: this is the layer above it.
 *
 * The second half is the Fire TV paste of the same day: `guide.entry
 * first-row=10986ms stages[snapshot=2960ms matchCache=27ms resolve=268ms
 * query=2458ms]` - the window read accounted for 5,713 ms of 10,986, so the rest
 * was composition, and composition was building cells for all 18,463 rows. The
 * same build is keyed on `window`, so a page of the axis paid it again. The cell
 * list is lazy per row now; that is the rule this pins.
 */
class GuideRowReuseContractTest {

    private val guide by lazy { source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }

    @Test
    fun `a row whose item and cells are unchanged is the same instance`() {
        val build = guide
            .substringAfter("val previousRows = remember { mutableMapOf<String, GridRowModel>() }")
            .substringBefore("LaunchedEffect(rows)")
        assertTrue(
            "the previous build is kept by channel key: $build",
            build.contains("previousRows[channelKey]") &&
                build.contains("previousRows.clear()")
        )
        assertTrue(
            "and reused only when NOTHING about it changed - not just the key",
            build.contains("existing.item == item") &&
                build.contains("existing.window == window") &&
                build.contains("existing.programs == programs")
        )
        assertTrue(
            "a new model is built only for the channel that did change, and it " +
                "carries the inputs instead of a built cell list",
            build.contains("GridRowModel(") &&
                build.contains("programs = programs,") &&
                build.contains("window = window,") &&
                !build.contains("cells = cells")
        )
        val buildLoop = build
            .substringAfter("val rows = remember(items, programsVersion, window) {")
            .substringBefore("previousRows.clear()")
        assertTrue(
            "nothing in the build loop asks a row for its cells: on a five-figure " +
                "lineup that call was the whole cost of opening the guide and of " +
                "every page of the axis",
            !buildLoop.contains(".cells")
        )
        assertTrue(
            "the cell list is built on first read and nothing else",
            guide.contains("private val cellsLazy = lazy {") &&
                guide.contains("val cells: List<GridCell> get() = cellsLazy.value")
        )
        assertTrue(
            "the requester prune asks whether a row built, instead of forcing it",
            guide.contains("if (row.cellsBuilt) row.cells.forEach { liveCells += it.id }")
        )
    }

    private fun source(relative: String): String {
        val file = File(mainRootPath(), relative)
        if (!file.isFile) throw AssertionError("source missing: " + file.absolutePath)
        return file.readText()
    }

    private fun mainRootPath(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java")
                if (candidate.isDirectory) return candidate.absolutePath
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
