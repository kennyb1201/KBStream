package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spotlight's hero scrolls away with the rails, and the panel actually opens
 * (spec 2026-11-12).
 *
 * The first Spotlight fix made the hero a fixed banner above the list and the
 * panel's dwell a key on the snapshot object. Both were wrong in the field: the
 * hero is meant to be the TOP OF THE LIST - it leaves as the viewer goes down
 * and comes back as they return - and a snapshot that is copied whenever a card
 * moves (a scroll, the hero landing, a feed re-resolve) restarted the two-second
 * dwell on every copy, so no card ever reached it.
 *
 * These pins are about STRUCTURE - which list the hero is in, which key the
 * dwell watches, which press reaches the top bar - because that is what the
 * screen cannot check for itself without a device. The arithmetic (the hero's
 * 52% and the panel's delay) is already pinned by SpotlightHomeContractTest and
 * HomeExpandDelay's own tests.
 *
 * Local harness: kotlinc -nowarn -cp kotlin-stdlib.jar:junit.jar:hamcrest.jar
 * -d out app/src/test/java/.../SpotlightScrollHeroContractTest.kt, then
 * JUnitCore with -Duser.dir at the repository root.
 */
class SpotlightScrollHeroContractTest {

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

    /** Whitespace collapsed: these pins are about shape, not layout of the source. */
    private fun flat(text: String): String = text.replace(Regex("\\s+"), " ")

    private fun between(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        if (from < 0) return ""
        val to = text.indexOf(end, from + start.length)
        if (to < 0) return ""
        return text.substring(from, to)
    }

    private fun home(): String = flat(source(HOME))
    private fun section(): String = flat(source(SECTION))
    private fun preview(): String = flat(source(PREVIEW))

    // ── (a) the hero is the list's first item, not a Column child ───────────

    @Test
    fun `the hero is the rails list's first item and no longer a Column child`() {
        assertTrue(
            "the item needs a stable key the landing math can find it by",
            source(SECTION).contains("internal const val SPOTLIGHT_HERO_ITEM_KEY")
        )
        val h = home()
        assertEquals(
            "the hero is drawn exactly once - as a list item",
            1,
            Regex("SpotlightHeroSection\\(").findAll(h).count()
        )
        val heroItemAt = h.indexOf("key = SPOTLIGHT_HERO_ITEM_KEY")
        val spacerAt = h.indexOf("item(key = \"hero_spacer\"")
        assertTrue("the hero item must exist", heroItemAt > 0)
        assertTrue(
            "and it must come before the hero spacer, so it is the list's first row",
            spacerAt > heroItemAt
        )
        assertTrue(
            "the Column branch keeps only the focus work, not the hero",
            between(h, "if (spotlightActive) {", "} else HomeHeroHost(")
                .let { branch -> !branch.contains("SpotlightHeroSection(") }
        )
    }

    // ── (b) the pill effect is a first-entry one-shot ───────────────────────

    @Test
    fun `the pill request is gated to first entry and stands down for a restore`() {
        val s = section()
        assertTrue(
            "the effect obeys the entry latch instead of firing on every composition",
            s.contains("LaunchedEffect(pages.isNotEmpty(), claimEntryFocus)") &&
                s.contains("if (!claimEntryFocus || pages.isEmpty()) return@LaunchedEffect")
        )
        val h = home()
        assertTrue(
            "and the Home closes the latch the moment the request is taken",
            h.contains("claimEntryFocus = !spotlightEntryFocusClaimed &&") &&
                h.contains("onEntryFocusClaimed = { spotlightEntryFocusClaimed = true }")
        )
        assertTrue(
            "the viewer's own first press closes it too",
            h.contains("!viewerMovedFocusSinceEntry &&")
        )
        assertTrue(
            // Repointed by the 2026-11-13 spec (F1): the claim used to be gated
            // on `isFreshEntry`, which is true once per ViewModel lifetime, so
            // the hero could claim entry focus exactly once per process. The
            // gate is now "this entry has no card to restore".
            "and a return from Detail never claims it: the remembered card owns " +
                "the landing there",
            h.contains("!entryHasRestoreTarget") &&
                h.contains("val entryHasRestoreTarget = remember { !viewModel.lastFocusedRailItemKey.isNullOrBlank() }") &&
                !h.contains("!viewerMovedFocusSinceEntry &&\n                                        isFreshEntry")
        )
    }

    // ── (c) the hero's space is reserved before the first page lands ────────

    @Test
    fun `a placeholder of the hero's height holds its space until it settles`() {
        val h = home()
        val item = between(h, "key = SPOTLIGHT_HERO_ITEM_KEY", "item(key = \"hero_spacer\"")
        assertTrue(
            "the item's box is the hero's height, whether or not the feed answered",
            item.contains(".height(spotlightHeroItemHeight)")
        )
        assertTrue(
            "and the billboard still draws nothing until a page has settled - the " +
                "box, not the component, is what reserves the space. (The gate now " +
                "reports which condition returned, spec 2026-11-12 follow-up F1; the " +
                "early return itself is unchanged.)",
            section().contains("if (!billboardEnabled || pages.none { page -> page.settled }) {") &&
                section().contains("SpotlightDiagTrace.billboardRenderHero(")
        )
        assertTrue(
            "one height for the item, the placeholder and the billboard",
            section().contains("internal fun spotlightHeroHeight(screenHeightDp: Int): Dp")
        )
    }

    // ── (d) short UP reaches the hero's pills ──────────────────────────────

    @Test
    fun `short Up returns to the hero pills and hold Up still opens the bar`() {
        val h = home()
        val hook = between(h, "fun topRailUpHook(entryIndex: Int)", "One pinned Library list")
        assertTrue("the hook exists", hook.isNotEmpty())
        assertTrue(
            "in Spotlight the first rail must NOT open the top bar on a short Up",
            hook.contains("spotlightActive -> {") &&
                !hook.contains("spotlightActive -> { requester")
        )
        assertTrue(
            "it brings the hero item back and lands on its Play pill",
            hook.contains("railListState.animateScrollToItem(0)") &&
                hook.contains("spotlightHeroPillRequester.requestFocus()")
        )
        assertTrue(
            "one requester for that pill, owned by the Home - the hero item is not " +
                "composed while it is scrolled away, so the request cannot live in it",
            h.contains("val spotlightHeroPillRequester = remember { FocusRequester() }") &&
                h.contains("pillFocusRequester = spotlightHeroPillRequester")
        )
    }

    // ── (e) the landing inset is dynamic ───────────────────────────────────

    @Test
    fun `the landing sits under the hero on entry and at the panel top once scrolled`() {
        val h = home()
        val spec = between(h, "val railRowsBringIntoViewSpec", "val railCardsBringIntoViewSpec")
        assertTrue("the spec exists", spec.isNotEmpty())
        // Repointed by the 2026-11-12 render follow-up (B5): the floor was
        // read from the hero's laid-out item, and on the first landing that item
        // can be missing from visibleItemsInfo - the `?: 0f` then handed the
        // landing to the header floor and scrolled the whole hero off the top.
        // The floor is the hero's own height now, whenever the list is at its
        // start - which includes the fresh-entry case the old gate described,
        // and also a landing after a restore that left the list at the top.
        assertTrue(
            "the hero's own height is the floor while the list is at its start",
            spec.contains("spotlightHeroItemHeight.toPx()") &&
                spec.contains("!railListState.canScrollBackward")
        )
        assertTrue(
            "and it is not read from a laid-out item that may not exist yet",
            !spec.contains("item.offset + item.size") &&
                !spec.contains("firstOrNull { item -> item.key == SPOTLIGHT_HERO_ITEM_KEY }")
        )
        assertTrue(
            "and the hero's bottom is a FLOOR, not a replacement for the header floor",
            spec.contains("floorPx = max(headerFloorPx, heroFloorPx)")
        )
        assertTrue(
            "which is the rule the landing function already applies",
            spec.contains("railLandingTarget(")
        )
    }

    // ── (f) CW and Upcoming cards report through the same card ─────────────

    @Test
    fun `the Continue Watching and Upcoming cards report focus like any rail card`() {
        // Both cards draw through PosterCard, which is the one component that
        // reports to the tracker - so the expand path already sees them. This is
        // the audit's F6(a) claim, checked rather than assumed.
        val h = home()
        val cw = between(h, "private fun CompactUpNextCard(", "private fun ")
        assertTrue("the CW card is a PosterCard", cw.contains("PosterCard("))
        val upcoming = between(h, "private fun UpcomingEpisodeCard(", "private fun ")
        assertTrue("and so is the Upcoming card", upcoming.contains("PosterCard("))
        assertTrue(
            "with the air date the panel's UNAVAILABLE rule needs",
            upcoming.contains("airDate =")
        )
        assertTrue(
            "the reporting itself is PosterCard's",
            preview().let {
                source(POSTER_CARD).contains("LocalSpotlightCardFocus.current") &&
                    source(POSTER_CARD).contains("onCardFocus(")
            }
        )
    }

    @Test
    fun `the landscape card reports too - with it on, no rail could expand`() {
        // F6(a2), the LIVE cause of the 240 field report: with Landscape Posters
        // (or Home Landscape Cards) on, every Home rail draws LandscapeCard
        // instead of PosterCard - and that card reported nothing, so no card on
        // Home could set a snapshot and the dwell never started on any rail.
        val landscape = flat(source(LANDSCAPE_CARD))
        assertTrue(
            "the landscape card reads the Spotlight tracker",
            landscape.contains("LocalSpotlightCardFocus.current")
        )
        assertTrue(
            "reports its focus, its bounds and its own node",
            // Repointed 2026-12-05: the blur has to name the card that is
            // reporting, so a late blur from the card just left cannot clear the
            // held card's focus bit (see SpotlightDwellContractTest).
            landscape.contains("onCardFocus(state.isFocused, spotlightCardRequester)") &&
                // Repointed by the 2026-11-14 scrolling spec (F5): the bounds
                // live in a plain holder now, so they are read at the moment
                // they are reported instead of being Compose state written on
                // every scroll frame.
                landscape.contains("spotlightFocus.updateBounds(spotlightBounds.rect)") &&
                landscape.contains("spotlightFocus.cardRequester = spotlightCardRequester")
        )
        assertTrue(
            "and hands the panel the art it actually draws - its backdrop",
            landscape.contains("stillUrl = backdropUrl")
        )
        assertTrue(
            "the rail passes the card's own identity with it",
            home().contains("spotlightId = meta.id") &&
                home().contains("spotlightType = meta.type")
        )
    }

    // ── (g) the dwell watches the card, not the snapshot object ────────────

    @Test
    fun `a bounds change repositions the panel without restarting the dwell`() {
        val p = preview()
        assertTrue(
            "the tracker carries a token that changes only when a card takes focus",
            p.contains("var focusToken by mutableIntStateOf(0)") &&
                p.contains("focusToken++")
        )
        assertTrue(
            "and updateBounds copies the snapshot without touching it - a scroll " +
                "moves the panel, it does not re-arm its delay",
            p.contains("fun updateBounds(bounds: Rect)") &&
                between(p, "fun updateBounds(bounds: Rect)", "fun onCardFocus")
                    .let { body -> !body.contains("focusToken") }
        )
        // Repointed by the 2026-11-12 dwell spec: the key is the card's
        // IDENTITY (debounced), not the focus token - a re-entrant focus on the
        // card already held bumped the token and restarted the two seconds.
        assertTrue(
            "the host's effect is keyed on the held card, not on the live snapshot",
            section().contains("LaunchedEffect(heldNode, expandDelayMs, menuOpen, heldSnapshotIdentity)")
        )
        assertFalse(
            "and not on the snapshot object, which is what restarted it",
            section().contains("LaunchedEffect(snapshot, expandDelayMs, menuOpen)")
        )
    }

    // ── (h) the expand delay is re-read after Settings (by construction) ────

    @Test
    fun `the delay is read per Home composition, and Home is disposed by the screen switch`() {
        // The trace the spec asks for: MainActivity switches screens with a
        // `when (current)` over a screen state, so leaving Home (for Settings or
        // Detail) removes the HomeScreen call from the composition entirely - the
        // remembers inside it are recreated, and the pref is read again on return.
        // No nav host keeps the previous destination composed here.
        val main = flat(source(MAIN))
        assertTrue(
            "the app's screen switch is a when over the current screen",
            main.contains("when (current) {")
        )
        assertTrue(
            "with Home one branch of it, so another destination disposes it",
            main.contains("is Screen.Home -> {") && main.contains("HomeScreen(")
        )
        assertFalse(
            "and no nav host is involved",
            main.contains("NavHost(")
        )
        val h = home()
        assertTrue(
            "the delay is a plain remember keyed on the profile - recreated with " +
                "the screen, so a new value applies on the way back",
            h.contains("val spotlightExpandMs by remember(activeProfileId) {")
        )
        assertFalse(
            "not rememberSaveable, which would survive the disposal and keep the old value",
            h.contains("rememberSaveable { mutableLongStateOf(")
        )
        assertTrue(
            "the finding is stated where the value is read",
            h.contains("re-read after Settings")
        )
    }

    // ── (j) F5 (2026-11-13): the SWEEP still holds off the pills, and the page
    //        hold is the caller's flag - the TV lifts it on 2026-11-30, because
    //        the hero is only on screen while the pills hold focus ───────────

    @Test
    fun `the TV hero's sweep holds off the pills, and neither surface holds its cycle`() {
        val mobile = flat(source(MOBILE))
        assertTrue(
            "the pill group reports its own focus as one node, so three pills cannot " +
                "race each other's booleans",
            mobile.contains("var pillsFocused by remember { mutableStateOf(false) }") &&
                mobile.contains("modifier = Modifier.onFocusChanged { state ->") &&
                mobile.contains("onPillFocusChange(held)")
        )
        assertTrue(
            "the hold refuses to advance while that is true",
            // The hold is a derived value since 2026-11-17: a caller asks for it,
            // and the billboard passes it off.
            mobile.contains("if (pillsHoldCycle) return@LaunchedEffect") &&
                mobile.contains("holdCycleWhilePillsFocused && pillsFocused")
        )
        assertTrue(
            "and the delay re-arms when it lifts: the value is a KEY of the hold effect",
            // `mobile` is flattened, so the key list's closing paren is one space
            // after the last key.
            mobile.contains("pillsHoldCycle ) {")
        )
        // Every surface that draws pills now cycles under them: the phone since
        // 2026-11-17 (Kenny: "let it cycle under focus too"), the TV since
        // 2026-11-30 - on the TV the hold hid the cycle entirely, because the hero
        // is only on screen while the pills hold focus. Both answer F5's fight the
        // same way: a press resolves against the page in front and a page change
        // hands focus to the equivalent pill.
        assertTrue(
            "both billboards opt out of the pill hold, and the default keeps it for " +
                "any surface that does not",
            mobile.contains("holdCycleWhilePillsFocused = false") &&
                flat(source(SECTION)).contains("holdCycleWhilePillsFocused = false") &&
                mobile.contains("holdCycleWhilePillsFocused: Boolean = true")
        )
        // The sweep gained a focus input of its own (2026-11-25, F1: "Pause it
        // while I'm on the rails"): on the D-pad surface, focus off the pills is
        // the viewer walking the rails underneath the billboard, and the pan must
        // hold still behind them. It is gated to that surface - the phone's pills
        // never take focus on touch, so a bare `!pillsFocused` would freeze the
        // phone's sweep for good.
        val sweepRungs = mobile
            .substringAfter("val sweepPaused = reducedMotion ||")
            .substringBefore("// The page this Animatable belongs to")
        assertTrue(
            "the sweep holds when focus leaves the pills on the D-pad surface",
            mobile.contains("val sweepHoldsForFocus = onPillUpPressed != null && !pillsFocused") &&
                sweepRungs.contains("sweepHoldsForFocus")
        )
        assertFalse(
            "and never on a bare focus test, which would freeze the phone's sweep for good",
            sweepRungs.contains("!pillsFocused")
        )
        assertTrue(
            "every other rung of the hold still pauses it",
            listOf(
                "backgrounded",
                "scrollHeld()",
                "pagerState.isScrollInProgress",
                "playbackPageKey != null",
                "playback != null",
                "autoTrailerArmed",
                "trailerSuppressed"
            ).all { sweepRungs.contains(it) }
        )
        assertTrue(
            "and the report falls with the pills, so a scrolled-away hero cannot " +
                "leave it stuck true for the UP carve-out to read",
            mobile.contains("onDispose { if (pillsFocused) onPillFocusChange(false) }")
        )
        assertTrue(
            "and the separate cycle hold is stated where the sweep's pause list is declared",
            mobile.contains("The PAGE cycle's pill hold stays separate") &&
                mobile.contains("This list only decides whether the still moves.")
        )
        assertFalse(
            "and no key maps Left/Right to a page change: the timer is the only " +
                "title-changer on the D-pad path",
            mobile.contains("Key.DirectionLeft ->") || mobile.contains("Key.DirectionRight ->")
        )
    }

    // ── (k) F6 (2026-11-13): UP from a pill reaches the top bar ────────────

    @Test
    fun `Up from a focused pill opens the top bar and the carve-out says so`() {
        val mobile = flat(source(MOBILE))
        assertTrue(
            "a pill takes an UP handler at all - it had none, which is where the " +
                "chain died",
            mobile.contains("onUp: (() -> Unit)? = null") &&
                mobile.contains("if (event.key != Key.DirectionUp) return@onKeyEvent false")
        )
        assertTrue(
            "all three pills carry it, including Trailer - the pause covers it too",
            mobile.split("onUp = onPillUpPressed").size - 1 == 3
        )
        val h = home()
        assertTrue(
            "the Home answers it with the bar, and the bar gets somewhere to return to",
            h.contains("onOpenTopBar = {") &&
                h.contains("spotlightHeroReturnRequester ?: spotlightHeroPillRequester")
        )
        assertTrue(
            "the return target is the rail card whose UP started the chain (settler S10), " +
                "captured by the carve-out rather than guessed at dismiss time",
            h.contains("spotlightHeroReturnRequester = railRequester")
        )
        val hook = between(h, "fun topRailUpHook(entryIndex: Int)", "One pinned Library list")
        assertTrue(
            "the carve-out retries on OBSERVED focus, so a miss is not a dead end",
            hook.contains("while (") &&
                hook.contains("!spotlightHeroPillFocused") &&
                hook.contains("SPOTLIGHT_CLAIM_RETRY_FRAMES")
        )
        val carveOut = between(h, "fun topRailUpHook(entryIndex: Int)", "One pinned Library list")
        assertFalse(
            "and its comment no longer claims the bar is only reachable by hold",
            carveOut.contains("the bar stays reachable from every rail by hold, and from the pills by")
        )
    }

    // ── (i) a scrolled-away hero stops its trailer ────────────────────────

    @Test
    fun `a hero that leaves composition reports its trailer stopped`() {
        val mobile = flat(source(MOBILE))
        assertTrue(
            "the billboard drops its playing flag on dispose, so a hero scrolled " +
                "out of the list cannot keep playing unseen",
            mobile.contains("DisposableEffect(Unit) { onDispose { onTrailerPlayingChange(false) } }")
        )
        assertTrue(
            "and the Home hands that signal to the screensaver's hold",
            home().contains("onTrailerPlayingChange = { playing ->") &&
                home().contains("spotlightBillboardTrailerPlaying = playing")
        )
    }

    private companion object {
        const val HOME = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val SECTION = "com/kennyb1201/kbstream/ui/home/SpotlightHome.kt"
        const val PREVIEW = "com/kennyb1201/kbstream/ui/home/SpotlightPreview.kt"
        const val POSTER_CARD = "com/kennyb1201/kbstream/ui/components/PosterCard.kt"
        const val LANDSCAPE_CARD = "com/kennyb1201/kbstream/ui/components/LandscapeCard.kt"
        const val MOBILE = "com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt"
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
    }
}
