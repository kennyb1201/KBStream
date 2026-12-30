package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TorBox Cloud dialog fix spec (2026-12-18): plates, search, header, button backstop. */
class TorBoxCloudDialogFixContractTest {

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
    fun `dialog rows are plates with ellipsis and delete is danger on touch`() {
        val dialog = read("com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt")
        assertTrue(dialog.contains("private const val PANEL_SUBTITLE = \"Tap a finished file to play it\""))
        assertTrue(
            dialog.contains("placeholder = \"Search your cloud…\"") ||
                dialog.contains("R.string.settings_search_your_cloud")
        )
        assertTrue(dialog.contains("torBoxAccountRows(rows, query)"))
        assertTrue(dialog.contains("TorBoxManageRules.header(rows, shown.size)"))
        assertTrue(
            dialog.contains("No items match “") ||
                dialog.contains("R.string.settings_torbox_no_items_match")
        )
        assertTrue(
            dialog.contains("combinedClickable(\n                        enabled = !inert,") &&
                dialog.contains("onClick = onSelect,") &&
                dialog.contains("onLongClick = { expanded = !expanded }")
        )
        assertTrue(dialog.contains("isDestructive = true,") || dialog.contains("danger = true,"))
        assertTrue(
            Regex("""maxLines = 2,\s*overflow = TextOverflow\.Ellipsis""").containsMatchIn(dialog)
        )
        assertFalse(dialog.contains("label = item.name"))
        assertFalse(dialog.contains("label = row.fileName"))
        assertTrue(dialog.contains(".then(if (touch) Modifier else Modifier.heightIn(max = 400.dp))"))
        assertTrue(dialog.contains("CLOUD_PANEL_HEIGHT_FRACTION = 0.92f"))
        assertTrue(dialog.contains("maxHeight = panelCap"))
    }

    @Test
    fun `button twins cap their labels and no button call passes a content name`() {
        val tv = read("com/kennyb1201/kbstream/ui/components/KBButton.kt")
        val touch = read("com/kennyb1201/kbstream/ui/components/touch/TouchButton.kt")
        assertTrue(tv.contains("Label is a short fixed action word"))
        assertTrue(touch.contains("Label is a short fixed action word"))
        assertTrue(tv.contains("maxLines = 2,\n                    overflow = TextOverflow.Ellipsis"))
        assertTrue(touch.contains("maxLines = 2,\n                    overflow = TextOverflow.Ellipsis"))
        val root = sourceRoot()
        val violations = ArrayList<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            var index = 0
            val open = Regex("""(?<![A-Za-z0-9_])(TouchKBButton|KBButton)\(""").findAll(text)
            for (match in open) {
                val start = match.range.last
                if (text.substring(maxOf(0, match.range.first - 4), match.range.first) == "fun ") continue
                val end = matchingParen(text, start)
                if (end < 0) continue
                val call = text.substring(start, end + 1)
                val dynamicLabel = Regex("""\blabel\s*=\s*[A-Za-z0-9_.?]+\.(?:name|fileName)\s*(?:,|\n|$)""")
                    .find(call)
                if (dynamicLabel != null) {
                    val line = text.substring(0, match.range.first).count { it == '\n' } + 1
                    violations += "${file.name}:$line ${dynamicLabel.value}"
                }
                index = end
            }
            assertTrue(index >= 0)
        }
        assertTrue("content names must not be button labels: $violations", violations.isEmpty())
    }

    private fun matchingParen(text: String, openIndex: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        var i = openIndex
        while (i < text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun sourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
