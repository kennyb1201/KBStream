package com.kennyb1201.kbstream.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The header's seven action buttons are handed a REMEMBERED key handler (0.9.648).
 *
 * The 0.9.646 paste carried the first `frame: detail-walk` line, and it named the
 * work rather than the fix to guess:
 *
 * ```
 * frame: detail-walk frames=36 p50=33ms ... decodeFrames=0 phaseFrames=37
 *   uiP50=13ms ... totalP50=48ms uiAnimP50=12ms uiAnimP95=18ms
 *   uiLayoutP50=0ms uiLayoutP95=0ms uiDrawP50=1ms uiDrawP95=2ms
 *   churn kbcard=218
 * ```
 *
 * `uiAnim` is where Compose's recomposition lands, and it held almost the whole
 * `ui` budget while layout and draw were flat and no decode landed. So the page
 * was re-running card bodies for no new pixels. The count says which:
 * `kbcard=218` over 36 frames, against the seven action buttons on this page, is
 * every one of them re-running about 31 times.
 *
 * The cause is a lambda identity, not a data change. [headerActionVerticalFocus]
 * builds a new lambda on every call, and `Modifier.onPreviewKeyEvent` puts that
 * lambda in a `Modifier` element - so the button's whole chain compared unequal
 * on every recomposition of the page, `KBCard`'s `modifier` parameter differed,
 * and its body ran again. Hoisting the handlers into a `remember` keyed on the
 * row presence makes the chain equal again, so Compose skips a button the page's
 * own recomposition did not change. This is the same shape the season chips
 * already use (`chipVerticalFocus`), for the same reason.
 *
 * ONE `remember` holding the seven columns, not seven `remember`s, and that is a
 * compile rule rather than a preference: `DetailScreen` is a 12k-line composable
 * already at the JVM's 64 KB method limit, and seven inline `remember` blocks
 * pushed `compileDebugKotlin` over it with `MethodTooLargeException`. The
 * remembered list is also smaller bytecode than seven direct calls, so the method
 * shrinks instead of growing.
 *
 * Source pins: a lambda's identity is not visible from a JVM test, so what is
 * pinned is the wiring that makes it stable.
 */
class HeaderActionKeyHandlersContractTest {

    private val detail: String by lazy { source(DETAIL) }

    private val columns = listOf(
        "playColumn",
        "randomColumn",
        "trailerColumn",
        "libraryColumn",
        "likeColumn",
        "dislikeColumn",
        "rateColumn"
    )

    @Test
    fun `the seven handlers are built once, in column order`() {
        val building = Regex(
            """val headerKeys = remember\(detailRowPresence\) \{\s*listOf\(([^)]*)\)\.map \{ column ->\s*headerActionVerticalFocus\(column, detailRowPresence\)\s*}"""
        ).find(detail)
        assertTrue(
            "one remembered list is what keeps the page's recomposition from " +
                "rebuilding seven lambdas - and seven separate `remember`s do not " +
                "compile in this method (64 KB limit)",
            building != null
        )
        assertEquals(
            "the list is in COLUMN order, because `headerKeys[playColumn]` is how a " +
                "button finds its own handler",
            columns,
            building!!.groupValues[1]
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        )
    }

    @Test
    fun `every button takes its own remembered handler`() {
        columns.forEach { column ->
            assertEquals(
                "`$column` must ride exactly one button",
                1,
                Regex("""onPreviewKeyEvent\(headerKeys\[$column\]\)""").findAll(detail).count()
            )
        }
        assertEquals(
            "and the buttons are the seven this page draws",
            7,
            Regex("""focusedScale = KBFocusButton,""").findAll(detail).count()
        )
    }

    @Test
    fun `no button hands a freshly built handler to its modifier`() {
        assertEquals(
            "a lambda built at the call site is a new Modifier element, which is " +
                "what made KBCard re-run on every page recomposition. The one call " +
                "left in the file is the one inside the `remember`",
            0,
            Regex("""onPreviewKeyEvent\(\s*headerActionVerticalFocus""").findAll(detail).count()
        )
    }

    @Test
    fun `the handler itself still answers DOWN through the chain and releases UP`() {
        val handler = detail.substringAfter("fun headerActionVerticalFocus(")
            .substringBefore("fun seasonChipVerticalFocus(")
        assertTrue(
            "remembering the lambda must not change what it does: DOWN is the " +
                "chain's, in this button's column",
            handler.contains("moveFocusVertical(") &&
                handler.contains("DetailFocusDirection.DOWN,") &&
                handler.contains("column,") &&
                handler.contains("presence")
        )
        assertTrue(
            "and UP is still released to the shell's top-bar answer",
            handler.contains("Key.DirectionUp -> {") &&
                handler.contains("detail header UP -> top bar")
        )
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val DETAIL = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
    }
}
