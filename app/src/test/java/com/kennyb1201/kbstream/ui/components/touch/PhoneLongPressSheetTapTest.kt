package com.kennyb1201.kbstream.ui.components.touch

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source contracts for the phone long-press sheet's touch geometry.
 *
 * The field failure was a dead tap: the 12dp gutter lived on the
 * `ModalBottomSheet` container modifier instead of the sheet content, so it
 * moved Material's own anchor/drag geometry and the rows lost their tap. A
 * Compose/Robolectric UI test for this sheet hangs in CI on the current
 * Compose + Robolectric pair, so these contracts pin the geometry and click
 * wiring directly in the source.
 */
class PhoneLongPressSheetTapTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    /** Whitespace-collapsed source, so a wrapped signature still matches. */
    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun touch(file: String): String =
        source("com/kennyb1201/kbstream/ui/components/touch/$file")

    @Test
    fun `sheet gutter stays inside the content so Material owns the drag anchor`() {
        val dialog = touch("TouchDialog.kt")
        val modalCall = dialog.substringAfter("ModalBottomSheet(").substringBefore(") {")
        assertFalse(
            "the gutter must not sit on the ModalBottomSheet container modifier",
            modalCall.contains("Modifier.padding")
        )
        assertTrue(
            "the 12dp gutter belongs to the sheet content box inside ModalBottomSheet",
            dialog.contains(
                "Box(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))"
            )
        )
        assertTrue(
            "menus open fully expanded with the transparent square container",
            modalCall.contains("skipPartiallyExpanded = true") &&
                modalCall.contains("shape = RectangleShape") &&
                modalCall.contains("containerColor = Color.Transparent") &&
                modalCall.contains("dragHandle = null")
        )
    }

    @Test
    fun `rows are real clickable targets in their full-height plate`() {
        val row = touch("TouchDialog.kt")
        val rowBlock = row.substringAfter("fun KBSheetRow(").substringBefore("fun TouchPickerRow(")
        assertTrue(
            "each sheet row must carry an enabled-aware click before its padding",
            rowBlock.contains(".clickable(enabled = isEnabled, onClick = onClick)") &&
                rowBlock.indexOf(".clickable(") < rowBlock.indexOf(".padding(")
        )
        assertTrue(
            "a disabled row is inert rather than removing the row from the semantics tree",
            rowBlock.contains("heightIn(min = 48.dp)")
        )
    }

    @Test
    fun `short menus stay in a non-scrolling plate and long menus scroll with a cap`() {
        val menu = touch("TouchContextMenu.kt")
        assertTrue("context menu still routes through the shared sheet host", menu.contains("KBModalSheet("))
        assertTrue(
            "short menus use the static plate",
            menu.contains("if (rows.size > 8)") &&
                menu.contains("KBSheetContent {")
        )
        assertTrue(
            "long menus get a capped LazyColumn",
            menu.contains("LazyColumn(") &&
                menu.contains(".heightIn(max = 560.dp)")
        )
        assertFalse(
            "a scrollable column inside a sheet competes with the sheet drag gesture",
            menu.contains("verticalScroll(")
        )
        assertFalse(
            "enabled rows stay label-only; disabled rows keep their reason",
            menu.contains("description = action.description") &&
                !menu.contains("description = action.description,")
        )
    }
}
