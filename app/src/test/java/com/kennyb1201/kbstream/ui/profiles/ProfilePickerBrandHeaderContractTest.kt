package com.kennyb1201.kbstream.ui.profiles

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker says which app it is (spec 2026-11-25).
 *
 * Field report: the profile picker is the launch screen on both a television
 * and a phone, and it was the one screen that opened with a bare "Who's
 * watching?" and no mark at all - so the first thing a new install showed was a
 * question with no brand behind it. The header is the splash's pair (the same
 * brass mark the app uses everywhere, now the CROPPED `ic_brand_mark` that hugs
 * its artwork, same accented "KBSTREAM" wordmark, same 6sp tracking) drawn
 * smaller, because this is a header and not a splash.
 *
 * Two surfaces, two widget trees: the television composes `androidx.tv.material3`
 * and the phone `androidx.compose.material3`, so the header is written once per
 * surface rather than shared - and that is exactly why it needs a pin: the two
 * copies are the drift. What is checked here is that both draw the same brand,
 * above the title, and that neither takes focus or a screen reader away from the
 * tiles below.
 *
 * The arrangement is a lockup (spec 2026-11-26): the mark to the LEFT of the
 * wordmark, centred against it, and not stacked above it as the first version
 * drew it - the icon read as a logo sitting on a caption rather than as the
 * app's icon leading its name.
 *
 * Two things the lockup got wrong, fixed 2026-11-28:
 *
 *  - the WORDMARK is what has to sit on the screen's centre line, because the
 *    heading under it ("Who's watching?") is a centred Text and its centre IS
 *    that line. Centring the Row as a box put the wordmark's centre half of
 *    (mark + gap) right of it - 40dp on TV - so each header now ends the Row
 *    with a Spacer exactly that wide, which makes the Row's centre the
 *    wordmark's centre.
 *  - the gap has to be VISIBLE 8dp. `ic_launcher_foreground` is an
 *    adaptive-icon layer: 62 units of artwork inside a 108 unit box, so at a
 *    72dp size the ring painted 41dp wide with ~15dp of transparent inset on
 *    each side, and the drawn gap was inset + padding (~23dp). The headers now
 *    draw `ic_brand_mark`, the same paths cropped to the artwork, at the ring's
 *    own 41dp (32dp on phone), so the padding beside it is the gap the viewer
 *    sees.
 *
 * And one thing the balance got slightly wrong (2026-11-28 field photo on
 * 6451): `letterSpacing = 6.sp` is added after every glyph, the last M
 * included, so the visible glyphs centre 3sp left of the Text box the Spacer
 * centres. Narrowing the Spacer by the whole trailing 6sp (49 -> 43dp on TV,
 * 40 -> 34dp on phone) moves the Row 3sp right, onto the line the centred
 * heading uses.
 */
class ProfilePickerBrandHeaderContractTest {

    private val tv: String by lazy { normalize(read(PICKER)) }
    private val phone: String by lazy { normalize(read(PICKER_MOBILE)) }

    private fun read(relative: String): String {
        val root = findSourceRoot()
        val file = File(root, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** Whitespace-collapsed, so a wrapped call still reads as one token. */
    private fun normalize(text: String): String = text.replace(Regex("\\s+"), " ")

    /** The header's own source, from its comment to the title it sits above. */
    private fun header(source: String, title: String): String {
        val start = source.indexOf("The app's own mark and name")
        assertTrue("the picker has no brand header", start >= 0)
        val end = source.indexOf(title, start)
        assertTrue("the title must follow the header", end > start)
        assertTrue(
            "the header must draw the app's own mark",
            source.indexOf("R.drawable.ic_brand_mark", start) in start until end
        )
        return source.substring(start, end)
    }

    @Test
    fun `the mark and the wordmark sit above the title on the television picker`() {
        val region = header(tv, "KBPageTitle(text = stringResource(R.string.profile_picker_title))")
        assertTrue(
            "the mark comes first, at the RING's size: the tight drawable hugs " +
                "the artwork, so 41dp is the 41dp ring the icon layer painted: $region",
            region.contains("Image(") && region.contains("Modifier.size(41.dp)")
        )
        assertTrue(
            "then the app's name, in the splash's accent: $region",
            region.contains("text = stringResource(R.string.splash_wordmark)") && region.contains("color = KBAccent")
        )
        assertTrue(
            "the gap to the title is the header's own, so the tiles keep theirs",
            region.contains("Modifier.padding(bottom = 16.dp)")
        )
    }

    @Test
    fun `the same header sits above the title on the phone picker`() {
        val region = header(phone, "text = stringResource(R.string.profile_picker_title)")
        assertTrue(
            "the mark, the phone's ring size: $region",
            region.contains("Image(") && region.contains("Modifier.size(32.dp)")
        )
        assertTrue(
            "and the app's name in the splash's accent: $region",
            region.contains("text = stringResource(R.string.splash_wordmark)") && region.contains("color = KBAccent")
        )
        assertTrue(
            "with the phone's gap to the title",
            region.contains("Modifier.padding(bottom = 12.dp)")
        )
    }

    @Test
    fun `the mark sits beside the wordmark, not above it`() {
        listOf(
            "tv" to header(tv, "KBPageTitle(text = stringResource(R.string.profile_picker_title))"),
            "phone" to header(phone, "text = stringResource(R.string.profile_picker_title)")
        ).forEach { (surface, region) ->
            assertTrue(
                "$surface: the pair is a row, so the mark's end is left of the " +
                    "wordmark's start: $region",
                region.contains("Row(")
            )
            assertFalse(
                "$surface: and no longer a column - that stacked the mark over " +
                    "the name",
                region.contains("Column(")
            )
            assertTrue(
                "$surface: the wordmark is centred against the mark, not just " +
                    "top-aligned with it",
                region.contains("verticalAlignment = Alignment.CenterVertically")
            )
            assertTrue(
                "$surface: the icon is drawn first, so it leads the name",
                region.indexOf("Image(") in 0 until region.indexOf("text = stringResource(R.string.splash_wordmark)")
            )
            assertTrue(
                "$surface: an 8dp gap replaces the old 6dp top padding",
                region.contains("Modifier.padding(start = 8.dp)")
            )
            assertFalse(
                "$surface: nothing is padded above the wordmark any more",
                region.contains("Modifier.padding(top = 6.dp)")
            )
        }
    }

    @Test
    fun `both pickers draw the splash's pair, not a second brand`() {
        assertEquals(
            "one mark for the app: the same tight mark on both surfaces",
            2,
            (tv.split("R.drawable.ic_brand_mark").size - 1) +
                (phone.split("R.drawable.ic_brand_mark").size - 1)
        )
        listOf("tv" to tv, "phone" to phone).forEach { (surface, source) ->
            assertTrue(
                "$surface: the wordmark is the splash's, with its 6sp tracking",
                source.contains("text = stringResource(R.string.splash_wordmark)") &&
                    source.contains("letterSpacing = 6.sp")
            )
            assertFalse(
                "$surface: the header must NOT go back to the adaptive-icon " +
                    "layer - its transparent insets are what made the drawn gap " +
                    "~23dp while the padding said 8dp",
                source.contains("R.drawable.ic_launcher_foreground")
            )
        }
        assertTrue(
            "a header, not a splash: the television ring is smaller than the " +
                "160dp splash mark and larger than the phone's",
            tv.contains("Modifier.size(41.dp)")
        )
        assertTrue(
            "and the phone's is smaller still",
            phone.contains("Modifier.size(32.dp)")
        )
    }

    @Test
    fun `the spacer balances the mark so the WORDMARK is what is centred`() {
        // The column centres the Row as a box. Without the balancing Spacer the
        // wordmark's centre sits half of (mark + gap) right of the screen's
        // centre line - 40dp on TV - which is exactly what the field photo
        // showed against the centred heading. The Spacer's width is that half
        // doubled: mark + gap, less the 6sp tracking compensation (the trailing
        // spacing after the final M is inside the Text box, so the glyphs' centre
        // is 3sp left of the box's; narrowing one side by the whole 6sp moves the
        // Row - and the mark with it - 3sp right, onto the visible centre).
        val cases = listOf(
            // mark 41dp + gap 8dp - 6sp = 43dp, and 32 + 8 - 6 = 34dp.
            Triple(
                "tv",
                header(tv, "KBPageTitle(text = stringResource(R.string.profile_picker_title))"),
                "Modifier.width(43.dp)"
            ),
            Triple(
                "phone",
                header(phone, "text = stringResource(R.string.profile_picker_title)"),
                "Modifier.width(34.dp)"
            )
        )
        cases.forEach { (surface, region, spacer) ->
            assertTrue(
                "$surface: the Row has no balancing Spacer ($spacer expected), so " +
                    "the wordmark is still off the centre line: $region",
                region.contains(spacer)
            )
            assertTrue(
                "$surface: the Spacer must sit AFTER the wordmark, or it balances " +
                    "the wrong side and doubles the offset",
                region.indexOf("text = stringResource(R.string.splash_wordmark)") in 0 until region.indexOf(spacer)
            )
        }
    }

    @Test
    fun `the header cannot take focus or a screen reader from the tiles`() {
        listOf(
            "tv" to header(tv, "KBPageTitle(text = stringResource(R.string.profile_picker_title))"),
            "phone" to header(phone, "text = stringResource(R.string.profile_picker_title)")
        ).forEach { (surface, region) ->
            assertTrue(
                "$surface: the mark is decorative - the wordmark is the name",
                region.contains("contentDescription = null")
            )
            listOf("focusable(", "FocusRequester", "focusRequester", "requestFocus").forEach {
                assertFalse(
                    "$surface: the header must not compete with the tiles for the " +
                        "landing ($it)",
                    region.contains(it)
                )
            }
        }
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                if (File(dir, "${prefix}src/main/java").isDirectory) {
                    return File(dir, "${prefix}src/main/java")
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("could not find the app source root")
    }

    private companion object {
        const val PACKAGE = "com/kennyb1201/kbstream/ui"
        const val PICKER = "$PACKAGE/profiles/ProfilePickerScreen.kt"
        const val PICKER_MOBILE = "$PACKAGE/mobile/ProfilePickerScreenMobile.kt"
    }
}
