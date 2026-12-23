package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three Spotlight defects, pinned (spec 2026-11-12).
 *
 * All three were layout/plumbing failures that a build cannot see and a
 * source-reading test can:
 *
 *  - the hero was sized by the phone's width math, which on a television is
 *    taller than the screen, so the rails got a zero-height viewport and the
 *    D-pad had nowhere to go;
 *  - the billboard's pills were touch clickables with no focus treatment and no
 *    anchor, so nothing held focus on Spotlight entry, and with no rails
 *    viewport the top-bar shortcut (Settings' only door from Home) could not be
 *    reached at all;
 *  - the TV's feed chooser was a hardcoded four builtins, two of which are
 *    progress rails rather than catalogs, instead of the Home's rails.
 *
 * Local harness: kotlinc -nowarn -cp kotlin-stdlib.jar:junit.jar:hamcrest.jar
 * -d out app/src/test/java/.../SpotlightFixContractTest.kt, then JUnitCore with
 * -Duser.dir at the repository root so the source reader finds src/main/java.
 */
class SpotlightFixContractTest {

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    // ── (a) the hero keeps the rails a viewport ───────────────────────────

    @Test
    fun `the Spotlight hero is capped by a fraction of the viewport, not by width`() {
        val section = source(SPOTLIGHT_HOME)
        assertTrue(
            "one named fraction, so the cap is a rule rather than a number in a call",
            section.contains("SPOTLIGHT_HERO_FRACTION = 0.60f")
        )
        assertTrue(
            "and it is the VIEWPORT height that is fractioned - the fix has to " +
                "hold at every TV density. One helper now does the multiplication, " +
                "because the hero is a LIST ITEM as well as the hero: the item's " +
                "reserved height and the billboard's height are one number.",
            section.contains("(screenHeightDp * SPOTLIGHT_HERO_FRACTION).dp")
        )
        assertTrue(
            "the section hands that height to the billboard",
            section.contains("heroHeight = heroHeight,")
        )

        val mobile = source(MOBILE)
        val hero = mobile.substring(
            mobile.indexOf("private fun MobileHero("),
            mobile.indexOf("fun MobileBillboard(")
        )
        assertTrue(
            "the hero honours a handed-down height...",
            hero.contains("Modifier.height(heroHeight)")
        )
        assertTrue(
            "...and keeps its width-driven frame only when there is none, which " +
                "is what leaves the phone's own frame to the phone's own rule " +
                "(16:11 since 2026-11-25, 16:10 before it)",
            hero.contains("Modifier.aspectRatio(16f / 11f)")
        )
        assertTrue(
            "a fixed height travels through the pager to every page",
            mobile.contains("heroHeight = heroHeight,")
        )

        val home = source(HOME)
        assertTrue(
            "and the rails keep the rest of the screen - the viewport the D-pad " +
                "needs is the weight, not a guess",
            home.contains("LazyColumn(") && home.contains(".weight(1f)")
        )
    }

    @Test
    fun `the phone's billboard is untouched by the cap`() {
        val mobile = source(MOBILE)
        // F3 of the adaptive-layout spec gives the phone a cap as well, but the
        // cap this test is about is the TELEVISION's fixed hero height. The
        // phone's is the window rule's answer, and that answer is null on a
        // compact window - which is the width-derived frame the phone draws
        // (16:11), so nothing about the phone's billboard is the TV's cap at
        // 599dp or below.
        val start = mobile.indexOf("MobileBillboard(")
        assertTrue("the phone must still draw the billboard", start >= 0)
        val call = mobile.substring(start, mobile.indexOf("onPlay = { page ->", start))
        assertTrue(
            "the phone's height must be the rule's answer and nothing else: " +
                "null below 600dp is the width-derived frame this test protects, " +
                "and a literal in its place would be the television's cap leaking in",
            call.contains("heroHeight = billboardHeightDp.takeIf { it > 0 }?.dp")
        )
        assertFalse(
            "and no focus anchor: touch has no D-pad to park",
            call.contains("firstPillFocusRequester")
        )
    }

    // ── (b) the pills are the TV's focus, and the way out is intact ───────

    @Test
    fun `the hero's pills take D-pad focus and show it`() {
        val mobile = source(MOBILE)
        assertTrue(
            "focus is read from the pill's own interaction source, the same one " +
                "its click uses",
            mobile.contains("val focused by interactionSource.collectIsFocusedAsState()")
        )
        assertTrue(
            "focused, the pill grows - the scale language the rail cards speak",
            mobile.contains("focused -> com.kennyb1201.kbstream.ui.theme.KBFocusButton")
        )
        assertTrue(
            "and wears the accent ring, so the viewer can SEE which pill has it",
            mobile.contains("focused -> KBAccent")
        )
        assertTrue(
            "the anchored pill is the one the Home points at",
            // The Play pill takes the requester through one alias since
            // 2026-11-17: the caller's entry requester IS the Play pill's, so the
            // Home's park-on-entry still lands where it always did, and the
            // page-change hand-off has a requester to reuse.
            mobile.contains("val playPillRequester = firstPillFocusRequester") &&
                mobile.contains("focusRequester = playPillRequester,")
        )
    }

    @Test
    fun `Spotlight parks focus on the hero's Play pill on entry`() {
        val section = source(SPOTLIGHT_HOME)
        // The requester is the HOME's now (spec: scroll-away hero): the hero is a
        // list item, so it is not composed while scrolled away and a requester
        // remembered inside it would be gone exactly when UP needs it.
        assertTrue(
            "a requester is held for the pill, handed in by the Home",
            section.contains("pillFocusRequester: FocusRequester,") &&
                section.contains("val firstPillFocus = pillFocusRequester")
        )
        assertTrue(
            "and asked for once the hero has rows and a frame",
            section.contains("withFrameNanos { }") &&
                section.contains("firstPillFocus.requestFocus()")
        )
        assertTrue(
            "the request cannot crash an entry that has no node yet",
            section.contains("runCatching { firstPillFocus.requestFocus() }")
        )
    }

    @Test
    fun `the rails keep the top bar in Spotlight too`() {
        val home = source(HOME)
        assertTrue(
            "the bar the rails summon is drawn by the same screen, not by a layout",
            home.contains("topBarFocusRequester")
        )
        // The trap this class of fix must not re-ship: a hero that consumes the
        // viewport, so the list has none.
        // The hero's own branch: Home may hold other Spotlight-only blocks above
        // it (the top-of-screen artwork tint, spec 2026-11-16 Part B), so this
        // anchors on the LAST gate before the hand-off to HomeHeroHost rather
        // than the first one in the file.
        val host = home.indexOf("} else HomeHeroHost(")
        val hero = home.substring(
            home.lastIndexOf("if (spotlightActive) {", host),
            host
        )
        assertFalse(
            "the Spotlight branch must not size the hero to the whole screen",
            hero.contains("fillMaxSize()")
        )
    }

    // ── (c) the chooser is the Home's rails, not a hardcoded four ─────────

    @Test
    fun `the TV chooser enumerates the Home's rails with friendly labels`() {
        val settings = source(SETTINGS)
        val options = settings.substring(
            settings.indexOf("private fun billboardFeedOptions(context: Context)"),
            // The section takes the sync revision (spec 2026-11-30); the
            // boundary it marks is unchanged.
            settings.indexOf("internal fun BillboardSettingsSection(syncedRevision: Long)")
        )
        assertTrue("the builder exists", options.isNotEmpty())
        assertTrue(
            "it reads the arrangement Home actually renders",
            options.contains("KBHomeOrderPrefs.get(context)")
        )
        assertTrue(
            "and every installed add-on catalog, so an unarranged rail is offered too",
            options.contains("getCatalogConfigurations()")
        )
        assertTrue(
            "keyed the way Home keys its rails, not by a name it invented",
            options.contains("KBHomeOrderPrefs.addonKeyFromManifest(")
        )
        assertTrue(
            "labelled through the shared chip rule, never a raw key",
            options.contains("billboardFeedLabel(title)")
        )
        assertFalse(
            "the hardcoded builtin list is gone",
            options.contains("BUILTIN_CONTINUE_WATCHING to")
        )
        assertTrue(
            "and the section offers what the builder found",
            settings.contains("catalogOptions = withContext(kotlinx.coroutines.Dispatchers.IO) {") &&
                settings.contains("billboardFeedOptions(context)")
        )
    }

    @Test
    fun `Continue Watching and Upcoming are offered by neither picker`() {
        assertTrue(
            "the exclusion is one named set both surfaces read",
            BILLBOARD_EXCLUDED_FEED_KEYS.contains(com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING) &&
                BILLBOARD_EXCLUDED_FEED_KEYS.contains(com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE)
        )
        assertTrue("a catalog key is still offered", billboardFeedOffered("addon:https://a.example:movie:top"))
        assertFalse(
            "and neither progress rail is",
            billboardFeedOffered(com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING) ||
                billboardFeedOffered(com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE)
        )

        val phone = source(PHONE_MANAGER)
        assertTrue(
            "the phone's picker filters its rail rows by the same rule",
            phone.contains("billboardFeedOffered(row.key)")
        )
        val settings = source(SETTINGS)
        assertTrue(
            "and so does the TV's",
            settings.contains("billboardFeedOffered(key)")
        )
    }

    // ── (d) stored selections are normalised ──────────────────────────────

    @Test
    fun `a stored feed is normalised on write and ignored on read`() {
        val cw = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING
        val upcoming = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE
        assertEquals(
            "the excluded keys are dropped, not merely hidden",
            listOf("addon:https://a.example:movie:top"),
            normalizeBillboardFeeds(listOf(cw, "addon:https://a.example:movie:top", upcoming))
        )
        assertEquals(
            "and an all-excluded selection is the default, never an empty feed",
            com.kennyb1201.kbstream.data.settings.AppPreferences.DEFAULT_BILLBOARD_FEEDS,
            normalizeBillboardFeeds(listOf(cw, upcoming))
        )
        assertEquals(
            "duplicates collapse too, so one rail is one chip",
            listOf("addon:https://a.example:movie:top"),
            normalizeBillboardFeeds(
                listOf("addon:https://a.example:movie:top", "addon:https://a.example:movie:top")
            )
        )

        val rules = source(RULES)
        assertTrue(
            "the hero's own resolution filters them as well, so an older pref " +
                "cannot resurrect a progress rail",
            rules.contains("val order = keys.filter(::billboardFeedOffered)")
        )
        assertTrue(
            "both pickers write through the shared normaliser",
            source(PHONE_MANAGER).contains("normalizeBillboardFeeds(next)") &&
                source(SETTINGS).contains("normalizeBillboardFeeds(next)")
        )
    }

    // ── (e) nothing else moved ────────────────────────────────────────────

    @Test
    fun `Modern and the phone keep their own layout`() {
        val home = source(HOME)
        assertTrue(
            "Modern is still the focus-following hero, in the same if's else",
            home.contains("} else HomeHeroHost(")
        )
        assertTrue(
            "and the layout still chooses between the two",
            home.contains("val spotlightActive = homeLayout == HomeLayout.SPOTLIGHT")
        )
        val settings = source(SETTINGS)
        assertTrue(
            "the expand delay and its steps are untouched",
            settings.contains("HomeExpandDelay.OPTIONS_MS")
        )
        assertTrue(
            "and the three billboard controls still write the phone's prefs",
            settings.contains("AppPreferences.setHomeBillboardFeeds(context, normalized)") &&
                settings.contains("AppPreferences.setHomeBillboardCycleMs(context, option)") &&
                settings.contains("AppPreferences.setHomeBillboardTrailerMode(context, mode)")
        )
    }

    private companion object {
        const val HOME = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val SPOTLIGHT_HOME = "com/kennyb1201/kbstream/ui/home/SpotlightHome.kt"
        const val RULES = "com/kennyb1201/kbstream/ui/home/BillboardRules.kt"
        const val MOBILE = "com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt"
        const val PHONE_MANAGER = "com/kennyb1201/kbstream/ui/mobile/HomeManagerDialogMobile.kt"
        const val SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
    }
}
