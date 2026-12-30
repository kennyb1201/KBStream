package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The resume bar under the detail page's PLAY control follows the theme.
 *
 * Reported: it did not. It painted with `LocalContentColor`, on the theory
 * that a card's content color is the accent while focused - but [KBCard]
 * deliberately keeps its content bright in BOTH states (`KBTextHi` idle and
 * focused), so the bar sat there as plain white while every other progress bar
 * in the app (poster tiles, Up Next cards - see `KBProgressBar`) moved with the
 * viewer's accent.
 *
 * The accent is profile-scoped live state, so the read has to happen INSIDE the
 * composable: a top-level val is evaluated once when the class loads and freezes
 * on the first-loaded theme, which is exactly how the watch markers broke (see
 * [com.kennyb1201.kbstream.ui.components.WatchMarkerAccentContractTest]).
 *
 * Read from the source: this is a Brush on a Box behind a composable that needs
 * a device to lay out.
 */
class DetailPlayProgressThemeContractTest {

    private val detail: String by lazy {
        val file = File(findMainSourceRoot(), DETAIL)
        assertTrue("source missing: $file", file.isFile)
        file.readText()
    }

    /** The button body alone, up to the next top-level declaration's doc. */
    private val buttonBody: String by lazy {
        val afterSignature = detail.substringAfter("private fun IconButtonBody(")
        assertTrue(
            "the detail page must still have the shared button body",
            afterSignature != detail
        )
        afterSignature.substringBefore("\n/**")
    }

    private fun findMainSourceRoot(): File {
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

    @Test
    fun `the bar follows focus, and is neutral when nothing is focused`() {
        // Spec 2026-11-28, F2: the bar is part of PLAY's accent presence, so it
        // takes the accent only while PLAY is the focused button and KBTextHi
        // otherwise. Leaving it accent-coloured at all times would leave the
        // button half-accented whenever nothing is focused.
        assertTrue(
            "the bar branches on the focused flag",
            buttonBody.contains("val barColor = if (focused) KBAccent else KBTextHi")
        )
        assertTrue(
            "the fill is that colour",
            buttonBody.contains(".background(barColor)")
        )
        assertTrue(
            "the track is that colour too, at 0.3 alpha",
            buttonBody.contains(".background(barColor.copy(alpha = 0.3f))")
        )
        assertFalse(
            "an unconditional accent bar is exactly what Kenny asked to lose",
            buttonBody.contains("val barColor = KBAccent\n")
        )
        assertFalse(
            "the neutral is KBTextHi, not the card content colour (whose own " +
                "value is the same today, but is not this test's contract)",
            buttonBody.contains("val barColor = androidx.tv.material3.LocalContentColor.current")
        )
    }

    @Test
    fun `the accent is not captured into a top-level val`() {
        // The exact freeze: a top-level val is evaluated once, when the file's
        // class loads, so it never moves on an accent or profile switch.
        val captured = Regex("""^\s*private val \w+\s*=\s*KBAccent\s*$""", RegexOption.MULTILINE)
        assertFalse(
            "DetailScreen.kt must not capture KBAccent into a top-level val",
            captured.containsMatchIn(detail)
        )
    }

    @Test
    fun `the glyph tint follows focus, not the accent index`() {
        // Spec 2026-11-28, F1: one rule for every glyph on the row, PLAY
        // included - white unfocused, theme accent focused. The old brand-mark
        // rule (untinted brass at the default accent, accent once one is
        // chosen) is GONE, not preserved: it is what painted Kenny's Emerald
        // Play mark with nothing focused.
        assertTrue(
            "the glyph branches on the focused flag",
            buttonBody.contains(
                "tint = if (focused) KBAccentText else androidx.tv.material3.LocalContentColor.current"
            )
        )
        listOf("kbAccentIndexState", "DEFAULT_ACCENT_INDEX", "brandMark", "Color.Unspecified")
            .forEach { gone ->
                assertFalse(
                    "$gone must not decide this row's tint any more",
                    buttonBody.contains(gone)
                )
            }
    }

    @Test
    fun `every button on the row hoists its own focus and passes it in`() {
        // The tint is only as good as the flag behind it: each button has to
        // report ITS OWN focus, which is why the row is wired one button at a
        // time rather than from a single group-level flag. `hasFocus` is the
        // Trailer button's established test - it keeps the accent while the
        // button's own menu is open (the Play and Library long presses).
        val flags = listOf(
            "playFocused",
            "randomFocused",
            "libraryFocused",
            "likeFocused",
            "dislikeFocused",
            "rateFocused"
        )
        flags.forEach { flag ->
            assertTrue(
                "$flag is not hoisted on the row",
                detail.contains("var $flag by remember { mutableStateOf(false) }")
            )
            assertTrue(
                "$flag is never set from onFocusChanged",
                detail.contains("$flag = it.isFocused || it.hasFocus")
            )
        }
        // Six glyph buttons, six flags passed through - and no brand-mark
        // special case left at the Play call site.
        listOf(
            "playFocused",
            "randomFocused",
            "libraryFocused",
            "likeFocused",
            "dislikeFocused"
        ).forEach { flag ->
            assertTrue(
                "the button behind $flag does not pass it into the shared body",
                detail.contains("focused = $flag")
            )
        }
        assertFalse(
            "the Play call site must not still ask for the brand mark",
            detail.contains("brandMark = true")
        )
        assertTrue(
            "the Trailer button reuses the flag that already warms the pipeline",
            detail.contains("focused = trailerActionFocused")
        )
        // Rate is text, and it reads as one set with the glyphs beside it.
        assertTrue(
            "the Rate text must go accent on focus",
            detail.contains("color = if (rateFocused) KBAccentText else KBTextHi")
        )
    }

    private companion object {
        const val DETAIL = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
    }
}
