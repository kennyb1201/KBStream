package com.kennyb1201.kbstream.ui.streams

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 2027-01-01, Batch D: picker chrome pills draw their focus ring at the
 * pill bounds plus the uniform KBFocusRingInset, with no scale or glow growth.
 */
class PickerFocusGeometryContractTest {

    private val screen by lazy { source("com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt") }
    private val card by lazy { source("com/kennyb1201/kbstream/ui/components/KBCard.kt") }
    private val theme by lazy { source("com/kennyb1201/kbstream/ui/theme/Theme.kt") }

    @Test
    fun `the theme owns a uniform ring inset token`() {
        assertTrue(theme.contains("val KBFocusRingInset = 4.dp"))
    }

    @Test
    fun `KBCard can disable glow and use a transparent chrome container`() {
        assertTrue(card.contains("glowEnabled: Boolean = true"))
        assertTrue(card.contains("chrome: Boolean = false"))
        assertTrue(card.contains("if (chrome) Color.Transparent else KBSurface"))
        assertTrue(card.contains("if (chrome) Color.Transparent else KBSurfaceRaised"))
        assertTrue(card.contains("Border(border = KBFocusBorder, shape = shape)"))
    }

    @Test
    fun `picker pills use no scale or glow and paint the pill inside the ring inset`() {
        for (signature in listOf(
            "private fun StreamRefreshChip(",
            "private fun StreamTabChip(",
            "private fun FilterCycleChip(",
            "private fun PickerNoticeText("
        )) {
            val body = body(screen, signature)
            assertTrue("$signature uses no focus scale", body.contains("focusedScale = KBFocusNone"))
            assertTrue("$signature disables glow", body.contains("glowEnabled = false"))
            assertTrue("$signature uses transparent chrome", body.contains("chrome = true"))
            val chromeStart = if (signature.contains("PickerNoticeText")) {
                body.indexOf("onClick = { expanded = !expanded }")
            } else {
                0
            }
            val chrome = body.substring(chromeStart.coerceAtLeast(0))
            val inset = chrome.indexOf(".padding(KBFocusRingInset)")
            val background = if (inset >= 0) chrome.indexOf(".background(", inset) else -1
            assertTrue("$signature declares the ring inset", inset >= 0)
            assertTrue("$signature paints the pill inside the inset", background > inset)
        }
        assertFalse(screen.contains("focusedScale = KBFocusChip"))
    }

    @Test
    fun `refresh still keeps its 48dp target and long-text fit inside the ring`() {
        val refresh = body(screen, "private fun StreamRefreshChip(")
        val target = refresh.indexOf("sizeIn(minWidth = 48.dp, minHeight = 48.dp)")
        val inset = refresh.indexOf(".padding(KBFocusRingInset)")
        val background = refresh.indexOf(".background(")
        assertTrue(target >= 0)
        assertTrue("the target comes before the inset", target < inset)
        assertTrue("the pill is painted after the inset", inset < background)
        assertTrue(refresh.contains("widthIn(max = 160.dp)"))
    }

    private fun body(src: String, signature: String): String {
        val start = src.indexOf(signature)
        assertTrue("source missing function: $signature", start >= 0)
        val brace = src.indexOf('{', start)
        assertTrue("no body for function: $signature", brace >= 0)
        val rest = src.substring(brace + 1)
        val end = rest.indexOf("\n}")
        return if (end < 0) rest else rest.substring(0, end)
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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
        throw AssertionError("main source root not found")
    }
}
