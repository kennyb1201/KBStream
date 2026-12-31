package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Continue Watching lands on its HEAD card when the rail finishes loading.
 *
 * Reported: the rail loaded in stages - the local snapshot's "most recent" card
 * arrived first and took focus, then the enriched merge put a newer card in
 * front of it. The cards are keyed by identity, so the focus node followed the
 * card that MOVED: focus stayed on the card that used to be first, the rail kept
 * that card at its leading edge, and the actual first card sat off-screen to the
 * left until the viewer pressed Left.
 *
 * The landing is a Compose effect, a `LazyListState` scroll and a focus request
 * - nothing a unit test can press - so the RULE it applies is a plain function
 * (asserted here directly) and the wiring that applies it is asserted from the
 * source, the way the rail-up hook and the collection rail's landing are (see
 * HomeRailUpHookContractTest, CollectionRailFocusLandingContractTest).
 */
class ContinueWatchingHeadLandingContractTest {

    private val home by lazy { source(HOME_SCREEN) }

    /** The Continue Watching rail's own body, to the Upcoming rail after it. */
    private val rail by lazy {
        home.substringAfter("private fun BuiltinContinueWatchingRail(")
            .substringBefore("private fun BuiltinUpcomingRail(")
    }

    /**
     * The landing effect's own body, from its key list to the Column it heads.
     *
     * Keyed on [headRailKey] rather than the head's raw id (spec 2026-11-30, F2):
     * the merge keeps the WINNING leg's id, so the id can flip for the same show
     * and re-run a landing the viewer never asked for.
     */
    private val landing by lazy {
        rail.substringAfter("LaunchedEffect(headRailKey, railHasFocus, landOnHeadSignal, billboardClaimInFlight)")
            .substringBefore("Column(")
    }

    /** The LazyRow's own arguments. */
    private val row by lazy {
        rail.substringAfter("LazyRow(").substringBefore(") {")
    }

    // ------------------------------------------------------------- the rule --

    @Test
    fun `the rail lands on its head only while the viewer is in it and has not walked it`() {
        assertTrue(
            "the reported case: the viewer is in the rail, so a load that " +
                "re-orders it must put focus back on the first card",
            continueWatchingLandsOnHead(railHasFocus = true, viewerWalkedRail = false)
        )
        assertFalse(
            "a load that lands while focus is in the top bar or another rail " +
                "must not pull the viewer into this one",
            continueWatchingLandsOnHead(railHasFocus = false, viewerWalkedRail = false)
        )
        assertFalse(
            "a rail the viewer walked is theirs, whatever loads behind them",
            continueWatchingLandsOnHead(railHasFocus = true, viewerWalkedRail = true)
        )
        assertFalse(
            "and still theirs once focus has left it",
            continueWatchingLandsOnHead(railHasFocus = false, viewerWalkedRail = true)
        )
    }

    @Test
    fun `relocation during a billboard turn or claim is not a rail entry`() {
        assertFalse(
            "a billboard turn/claim in flight stands the head landing down",
            continueWatchingLandsOnHead(
                railHasFocus = true,
                viewerWalkedRail = false,
                billboardClaimInFlight = true
            )
        )
        assertTrue(
            "once the turn/claim settles, genuine D-pad entry still lands on the head",
            continueWatchingLandsOnHead(
                railHasFocus = true,
                viewerWalkedRail = false,
                billboardClaimInFlight = false
            )
        )
    }

    @Test
    fun `focus on any card but the head is the viewer walking the rail`() {
        assertEquals(
            "the head is card 0 in this rail and nowhere else",
            0,
            CONTINUE_WATCHING_HEAD_INDEX
        )
        assertFalse(
            "what Compose focuses when Home opens, and what the landing asks " +
                "for, is not the viewer walking the rail",
            continueWatchingWalkedByFocus(CONTINUE_WATCHING_HEAD_INDEX)
        )
        assertTrue(
            "one D-pad step along the row is",
            continueWatchingWalkedByFocus(CONTINUE_WATCHING_HEAD_INDEX + 1)
        )
        assertTrue(
            "so is being four cards in, the field test's case",
            continueWatchingWalkedByFocus(CONTINUE_WATCHING_HEAD_INDEX + 4)
        )
    }

    // ----------------------------------------------------------- the wiring --

    @Test
    fun `the landing runs on the head's identity, not on every list emission`() {
        assertTrue(
            "the head is what the effect is keyed on",
            rail.contains("val headId = cards.firstOrNull()?.id")
        )
        assertTrue(
            "keyed on the head SHOW, on focus being in the rail - the second is " +
                "what corrects a load that landed while the viewer was elsewhere - " +
                "and on the remove signal, which is the one landing that is owed " +
                "even though the viewer had walked the rail",
            rail.contains("LaunchedEffect(headRailKey, railHasFocus, landOnHeadSignal, billboardClaimInFlight)")
        )
        assertTrue(
            "the key is the rail's own show identity, built the one way this " +
                "tree builds it",
            rail.contains("val headRailKey = cards.firstOrNull()?.let { item -> upNextRailKey(item) }")
        )
        assertFalse(
            "and NOT the winning leg's id: that flips between rebuilds of the " +
                "same show, which is the re-fire this keying closes (F2)",
            rail.contains("LaunchedEffect(headId,")
        )
        assertTrue(
            "a moved signal forces the landing and clears the walk latch: the " +
                "card the viewer had chosen has been deleted, so the head is " +
                "their new place rather than a load moving focus under them",
            rail.contains("var answeredLandingSignal by remember { mutableStateOf(landOnHeadSignal) }") &&
                landing.contains("if (landOnHeadSignal != answeredLandingSignal) {") &&
                landing.contains("viewerWalkedRail = false")
        )
        assertFalse(
            "keyed on the card list, every re-emission of the same cards would " +
                "re-run the landing",
            rail.contains("LaunchedEffect(cards")
        )
        assertTrue(
            "an empty rail has no head to land on",
            landing.contains("if (headId == null) return@LaunchedEffect")
        )
    }

    @Test
    fun `the landing asks the shared rule before it touches focus or the scroll`() {
        assertTrue(
            "focus and the scroll both hang off the one gate",
            landing.contains("continueWatchingLandsOnHead(railHasFocus, viewerWalkedRail, billboardClaimInFlight)")
        )
        assertEquals(
            "two call sites, one per rail: Continue Watching, and the Upcoming " +
                "rail whose own Hide deletes a card the same way (P2 H4). No " +
                "third rail lands a head of its own.",
            2,
            home.split("continueWatchingLandsOnHead(railHasFocus, viewerWalkedRail").size - 1
        )
    }

    @Test
    fun `the row is put back on its head before the focus is asked for`() {
        val scroll = landing.indexOf("railState.scrollToItem(CONTINUE_WATCHING_HEAD_INDEX)")
        val ask = landing.indexOf("headRequester.requestFocus()")
        assertTrue("the rail scrolls its head into view", scroll >= 0)
        assertTrue("and then asks for focus on it", ask >= 0)
        assertTrue(
            "in that order: a request against a card that is not laid out is a " +
                "silent miss",
            scroll < ask
        )
        val railLandings =
            home.split("railState.scrollToItem(").size - 1 +
                home.split("railState.landComposedRailTarget(").size - 1
        assertEquals(
            "the rail landings in Home are the two head landings plus the " +
                "Upcoming successor landing (one per step); Home also scrolls " +
                "its rails COLUMN when a return from Detail has to reach a row " +
                "that is not composed yet, which moves the column and not a " +
                "rail's head.",
            3,
            railLandings
        )
    }

    @Test
    fun `the focus ask reports its own failure, so it is retried rather than lost`() {
        assertTrue(
            "requestFocus() misses by RETURNING false, so the loop reads the " +
                "value - runCatching alone would look like success on frame one",
            landing.contains("runCatching { headRequester.requestFocus() }.getOrDefault(false)")
        )
        assertTrue(
            "and the answer goes through the shared verdict: an accepted request " +
                "that was disposed a frame later is not a landing",
            landing.contains("val verdict = FocusLandingVerdict()") &&
                landing.contains("landed = headRequester != null && verdict.accepted(")
        )
        assertTrue(
            "bounded, so a rail that never attaches its head cannot spin",
            landing.contains(
                "while (!landed && attempts < CONTINUE_WATCHING_LANDING_ATTEMPTS)"
            )
        )
        assertTrue(
            "a frame per try, so the card can be composed between them",
            landing.contains("awaitFrame()")
        )
        assertTrue(CONTINUE_WATCHING_LANDING_ATTEMPTS > 1)
    }

    @Test
    fun `the rail knows whether focus is inside it`() {
        assertTrue(
            // Owned by the rail, and carrying the idle pre-composition window
            // (spec 2026-11-18, F1) - the position is still the rail's own.
            "the rail holds its own scroll position now",
            row.contains("state = railState") &&
                rail.contains("val railState = rememberIdleLazyListState()")
        )
        assertTrue(
            "and observes focus on the ROW: hasFocus is \"this node or any " +
                "child of it\", which is what a rail's focus means",
            row.contains("railHasFocus = it.hasFocus") &&
                row.contains("Modifier.onFocusChanged")
        )
        assertTrue(
            "the flag is the rail's own state, starting false",
            rail.contains("var railHasFocus by remember { mutableStateOf(false) }")
        )
        assertTrue(
            "and the walk flag starts false for a fresh rail",
            rail.contains("var viewerWalkedRail by remember { mutableStateOf(false) }")
        )
    }

    @Test
    fun `every card owns its handle, and the landing names the head by its show`() {
        // 2026-12-06: the rail no longer owns one handle for position 0. That
        // handle belonged to the SLOT, so a reorder either moved it to another
        // show's card or left the focused card without the handle the landing
        // asked for - focus rode the position instead of the show.
        assertFalse(
            "no shared index-0 handle: position is not identity",
            rail.contains("val headRequester = remember { FocusRequester() }")
        )
        assertTrue(
            "every card keeps a requester of its own, in its own composition slot",
            rail.contains("val requester = remember { FocusRequester() }")
        )
        assertTrue(
            "the list is indexed so a card knows its own position",
            rail.contains("itemsIndexed(")
        )
        assertTrue(
            "the landing names the head by the SHOW's key and looks its handle " +
                "up in the rail's registry, so a reorder cannot repoint the ask " +
                "at a neighbour",
            rail.contains(
                "val headCardKey = headRailKey?.let { key ->\n" +
                    "            CONTINUE_WATCHING_CARD_KEY_PREFIX + key\n" +
                    "        }"
            ) &&
                rail.contains(
                    "val headRequester = headCardKey?.let { cardFocusRequesters[it] }"
                )
        )
        assertTrue(
            "and the card is still wired to its own handle",
            rail.contains("focusRequester = requester")
        )
        assertTrue(
            "the long-press restore keeps pointing at the card's own requester " +
                "(read through rememberUpdatedState since the perf item-4 " +
                "remainder made the callback a remembered instance)",
            rail.contains("currentOnCardFocusRequester.value(requester)")
        )
    }

    @Test
    fun `the card's identity key is untouched, which is what makes the landing necessary`() {
        // The key is the SHOW's stable identity ([upNextRailKey]), not the
        // winning leg's id - so a rebuild no longer disposes the node, while a
        // card that actually moves still keeps its focus. Either way it is an
        // identity key, not the position, which is why the landing exists.
        assertTrue(
            "keyed by card identity: that is why focus follows the card that " +
                "moved rather than staying on position 0",
            rail.contains("key = { _, item -> upNextRailKey(item) }")
        )
    }

    @Test
    fun `a card's own focus marks the rail walked, and the hero callback still fires`() {
        assertTrue(
            "the walk is decided from the card's index",
            rail.contains("if (continueWatchingWalkedByFocus(index)) {")
        )
        assertTrue(
            "and it is the viewer's own place, so the landing's focus on the " +
                "head is not mistaken for one",
            rail.contains("viewerWalkedRail = true")
        )
        assertTrue(
            "the hero still follows every card focus",
            rail.contains("currentOnSelectHero.value(hero, item)")
        )
        assertEquals(
            "one hero callback per card: the wrapper is not a second call site",
            1,
            rail.split("currentOnSelectHero.value(hero, item)").size - 1
        )
    }

    // ------------------------------------------------- the Upcoming rail too --

    /**
     * The Upcoming rail lands the same way, for the same reason.
     *
     * It used to have no long press at all, so nothing on it could delete a
     * card and nothing there needed a landing. P2 gave its cards the app's
     * normal "Go to Details" + "Hide" menu, and Hide takes the card off this
     * rail exactly as the CW row's own removal does (see the Delete action) -
     * so the row lands on its new head from the same shared rule, and the
     * deleted card's own requester is never the one asked.
     */
    @Test
    fun `the Upcoming rail lands on its head when its own Hide deletes a card`() {
        val upcoming = home.substringAfter("private fun BuiltinUpcomingRail(")
            .substringBefore("private fun SectionTitle(")
        assertTrue(
            "the same machinery, keyed the same way and on the same rule",
            upcoming.contains("val headId = episodes.firstOrNull()?.id") &&
                upcoming.contains("LaunchedEffect(headId, railHasFocus, landOnHeadSignal)") &&
                upcoming.contains(
                    "continueWatchingLandsOnHead(railHasFocus, viewerWalkedRail)"
                )
        )
        assertTrue(
            "the row owns its state, and names its head by the card's own key",
            upcoming.contains("val railState = rememberIdleLazyListState()") &&
                upcoming.contains("val headCardKey = UPCOMING_CARD_KEY_PREFIX + headId")
        )
        val upcomingLanding = upcoming
            .substringAfter("LaunchedEffect(headId, railHasFocus, landOnHeadSignal)")
        val scroll = upcomingLanding.indexOf("railState.scrollToItem(")
        val ask = upcomingLanding.indexOf("headRequester.requestFocus()")
        assertTrue("the head is put on screen first", scroll >= 0)
        assertTrue("and then asked for", ask >= 0)
        assertTrue("in that order: a request against a card that is not laid out is a silent miss", scroll < ask)
        assertTrue(
            "through the handle the card registered under that key, never a " +
                "slot's (2026-12-06)",
            upcomingLanding.contains("val headRequester = cardFocusRequesters[headCardKey]")
        )
        assertTrue(
            "and the ask reports its own miss, so it is retried rather than lost",
            upcomingLanding.contains("runCatching { headRequester.requestFocus() }.getOrDefault(false)")
        )
        assertTrue(
            "through the same verified verdict as the Continue Watching head",
            upcomingLanding.contains("landed = headRequester != null && verdict.accepted(")
        )
    }

    // ------------------------------------------------------ nothing else moved --

    @Test
    fun `the card's own UI is untouched`() {
        val card = home.substringAfter("private fun CompactUpNextCard(")
            .substringBefore("fun HomeScreen(")
        assertFalse(
            "the CW card draws what it drew: the landing is the rail's to do, " +
                "so the card takes no part in it",
            card.contains("scrollToItem") ||
                card.contains("headRequester") ||
                card.contains("viewerWalkedRail")
        )
        assertTrue(
            "and the card still renders with no focus of its own to restore",
            card.contains("onFocusChanged") && card.contains("focused = it.isFocused")
        )
    }

    // ------------------------------------------------------------- test plumbing --

    private fun source(path: String): String {
        val file = File(findMainSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    private companion object {
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
    }
}
