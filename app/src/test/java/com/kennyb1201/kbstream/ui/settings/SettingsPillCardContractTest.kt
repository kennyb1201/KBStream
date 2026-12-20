package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings' choice pills are capsules, so the card that owns their focus ring
 * must be a capsule too. [SettingsPillCard] is the one wrapper that passes
 * KBShapePill to KBCard; this test keeps every wrap-content pill row on it. A
 * full-width dialog row uses the row-variant KBChoiceChip (shape = KBShapeRow),
 * guarded app-wide by ShapeFamilyContractTest.
 */
class SettingsPillCardContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val settingsDir: File by lazy {
        File(sourceRoot, "com/kennyb1201/kbstream/ui/settings")
    }

    private data class CardCall(
        val file: String,
        val line: Int,
        val header: String,
        val content: String,
        val snippet: String
    ) {
        val pillShape: Boolean
            get() = Regex(
                "shape\\s*=\\s*(?:com\\.kennyb1201\\.kbstream\\.ui\\.theme\\.)?KBShapePill\\b"
            ).containsMatchIn(header)
        val pillContent: Boolean
            get() = content.contains("PillChip(") ||
                Regex("(?<![A-Za-z0-9_])chip\\s*\\(").containsMatchIn(content)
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

    private fun settingsFiles(): List<File> =
        settingsDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .sortedBy { it.name }
            .toList()

    private fun cardsIn(file: File, original: String): List<CardCall> {
        val code = maskCommentsAndStrings(original)
        val cards = mutableListOf<CardCall>()
        Regex("(?<![A-Za-z0-9_])KBCard\\s*\\(").findAll(code).forEach { match ->
            val open = match.range.last
            val close = matching(code, open, '(', ')')
            if (close < 0) return@forEach
            val header = code.substring(match.range.first, close + 1)
            var next = close + 1
            while (next < code.length && code[next].isWhitespace()) next++
            val content = if (next < code.length && code[next] == '{') {
                val end = matching(code, next, '{', '}')
                if (end < 0) "" else code.substring(next + 1, end)
            } else {
                ""
            }
            val line = code.substring(0, match.range.first).count { it == '\n' } + 1
            val lineText = original.lineSequence().drop(line - 1).firstOrNull().orEmpty().trim()
            cards += CardCall(file.name, line, header, content, lineText)
        }
        return cards
    }

    private fun matching(code: String, open: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        for (i in open until code.length) {
            when (code[i]) {
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    /** Source with comment and string bodies blanked, preserving offsets and lines. */
    private fun maskCommentsAndStrings(source: String): String {
        val out = CharArray(source.length)
        var i = 0
        var lineComment = false
        var blockComment = false
        var string = false
        var rawString = false
        var char = false
        var escaped = false
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            when {
                lineComment -> {
                    out[i] = if (c == '\n') c else ' '
                    if (c == '\n') lineComment = false
                }
                blockComment -> {
                    if (c == '*' && next == '/') {
                        out[i] = ' '
                        out[i + 1] = ' '
                        blockComment = false
                        i++
                    } else {
                        out[i] = if (c == '\n') c else ' '
                    }
                }
                rawString -> {
                    if (source.startsWith("\"\"\"", i)) {
                        out[i] = ' '
                        out[i + 1] = ' '
                        out[i + 2] = ' '
                        rawString = false
                        i += 2
                    } else {
                        out[i] = if (c == '\n') c else ' '
                    }
                }
                string -> {
                    when {
                        escaped -> {
                            out[i] = ' '
                            escaped = false
                        }
                        c == '\\' -> {
                            out[i] = ' '
                            escaped = true
                        }
                        c == '"' -> {
                            out[i] = c
                            string = false
                        }
                        else -> out[i] = if (c == '\n') c else ' '
                    }
                }
                char -> {
                    when {
                        escaped -> {
                            out[i] = ' '
                            escaped = false
                        }
                        c == '\\' -> {
                            out[i] = ' '
                            escaped = true
                        }
                        c == '\'' -> {
                            out[i] = c
                            char = false
                        }
                        else -> out[i] = ' '
                    }
                }
                else -> when {
                    c == '/' && next == '/' -> {
                        out[i] = ' '
                        out[i + 1] = ' '
                        lineComment = true
                        i++
                    }
                    c == '/' && next == '*' -> {
                        out[i] = ' '
                        out[i + 1] = ' '
                        blockComment = true
                        i++
                    }
                    source.startsWith("\"\"\"", i) -> {
                        out[i] = ' '
                        out[i + 1] = ' '
                        out[i + 2] = ' '
                        rawString = true
                        i += 2
                    }
                    c == '"' -> {
                        out[i] = c
                        string = true
                    }
                    c == '\'' -> {
                        out[i] = c
                        char = true
                    }
                    else -> out[i] = c
                }
            }
            i++
        }
        return String(out)
    }

    @Test
    fun `no pill row uses a default-shape KBCard`() {
        val cards = settingsFiles().flatMap { file ->
            cardsIn(file, file.readText())
        }
        val defaultPillCards = cards.filter { it.pillContent && !it.pillShape }
        assertTrue(
            "pill rows must use SettingsPillCard (KBCard shape = KBShapePill) or " +
                "the row-variant KBChoiceChip under KBShapeRow:\n" +
                defaultPillCards.joinToString("\n") {
                    "${it.file}:${it.line}: ${it.snippet}"
                },
            defaultPillCards.isEmpty()
        )
    }

    @Test
    fun `SettingsPillCard is the only settings wrapper passing KBShapePill to KBCard`() {
        val cards = settingsFiles().flatMap { file ->
            cardsIn(file, file.readText())
        }
        val shaped = cards.filter { it.pillShape }
        assertEquals(
            "SettingsPillCard.kt must be the only settings KBCard that passes KBShapePill",
            listOf("SettingsPillCard.kt"),
            shaped.map { it.file }.distinct()
        )
        val wrapper = File(settingsDir, "SettingsPillCard.kt").readText()
        assertTrue(wrapper.contains("internal fun SettingsPillCard("))
        assertTrue(wrapper.contains("shape = KBShapePill"))
        assertTrue(
            "DialogueBoostRow shares the wrapper rather than a local shape argument",
            File(settingsDir, "DialogueBoostRow.kt").readText().contains("SettingsPillCard(")
        )
    }
}
