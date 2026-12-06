package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home restores focus to where the viewer actually IS.
 *
 * Two reported bugs, one mechanism. First, `lastPosterFocusRequester` - the
 * restore target for the top bar's dismiss - was written only where a target is
 * CAPTURED (a long press, a short-press Up on the top rail), so plain D-pad
 * traversal never updated it: summoning the bar five rails down and dismissing
 * came back to the last card that had been long-pressed, and on a session that
 * had not long-pressed anything the var was still null, so the dismiss was a
 * silent no-op while the bar's chip was disposed by AnimatedVisibility - focus
 * fell to nothing and the D-pad was dead. There is now a second var, kept
 * current by every rail's own focus callback, that the dismiss reads.
 *
 * Second, the Continue Watching menu's "Mark as Watched" and "Remove" both
 * deleted the row the stored requester pointed at and then asked it for focus:
 * a detached requester answers false, the boolean was discarded, and the D-pad
 * was stranded - worse when the rail emptied. They now land the rail on its new
 * head, with the verified request the rail's own landing already uses.
 *
 * Read from the source: this is Compose focus wiring, which needs a device and
 * a remote to press.
 */
class HomeFocusedCardContractTest {

    private val home = normalized(stripComments(source(HOME)))
    private val focus = normalized(stripComments(source(FOCUS)))
    private val slots = normalized(stripComments(source(SLOTS)))

    @Test
    fun `a focused-card target exists apart from the long-press one`() {
        assertTrue(
            "the card D-pad focus is on is tracked in its own var",
            home.contains("var focusedCardRequester by remember { mutableStateOf<FocusRequester?>(null) }")
        )
        assertTrue(
            "and the long-press capture target is still there for the menus",
            home.contains("var lastPosterFocusRequester by remember { mutableStateOf<FocusRequester?>(null) }")
        )
    }

    @Test
    fun `the top bar's dismiss reads where focus is`() {
        assertTrue(
            "the dismiss prefers the focused card and falls back to the captured " +
                "target, for a rail kind that reports no focused card at all",
            home.contains(
                "fun dismissTopBar() { showTopBar = false " +
                    "restoreFocus(focusedCardRequester ?: lastPosterFocusRequester) }"
            )
        )
        assertTrue(
            "and a bare `?.requestFocus()` is not how it gets there: the bar is " +
                "inside an AnimatedVisibility, so the ask can race the frame that " +
                "re-attaches the card - a request that answers false (never " +
                "throws) was discarded by runCatching, the bar closed onto no " +
                "card, and the D-pad went dead",
            !home.contains("(focusedCardRequester ?: lastPosterFocusRequester)?.requestFocus()") &&
                home.contains("val handFocusBack = rememberFocusHandBack()") &&
                home.contains(
                    "fun restoreFocus(requester: FocusRequester?) = " +
                        "handFocusBack(requester)"
                )
        )
        assertTrue(
            "and the hand-back is the shared one, whose FIRST ask happens inside " +
                "the caller's callback: Home's own loop asked a frame late, after " +
                "the menu had left the tree, so the framework filled the empty " +
                "focus owner with the page's default target and scrolled to it - " +
                "the reported 'marked a movie as watched and it lost focus of the " +
                "card and the screen scrolled up'",
            !home.contains("var focusRestoreJob by remember") &&
                home.contains("import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack")
        )
        assertTrue(
            "and every other hand-back goes through it too, so no path can " +
                "silently drop the focus it is responsible for",
            home.contains("fun dismissContinueWatchingMenu() { continueWatchingMenu = null " +
                "restoreFocus(lastPosterFocusRequester) }") &&
                home.contains("fun dismissPosterMenu() { posterMenu = null " +
                    "restoreFocus(lastPosterFocusRequester) }")
        )
    }

    @Test
    fun `every rail kind keeps the focused-card target current`() {
        // The card's own focus block, sliced out of the chain: it hands its
        // requester to the focused-card target AND to the return-from-Detail
        // restore, and swaps the hero. (It used to also write a local
        // `lastFocusedItemKey` that nothing ever read - a dead state write that
        // invalidated the whole HomeScreen composition on every D-pad move; the
        // remembered key is `viewModel.lastFocusedRailItemKey` below.)
        // Sliced from the CATALOG rail's own marker rather than from the first
        // `.onFocusChanged` in the file: every poster rail reports focus now
        // (the built-in rows included), so an unanchored slice reads whichever
        // rail happens to be composed first.
        val catalogFocusBlock = home.substringAfter("val catalogCardKeyPrefix")
            .substringAfter(".onFocusChanged { focusState ->")
            .substringBefore(".then(")
        assertTrue(
            "a catalog card reports itself on focus, not only on long press - " +
                "through rememberUpdatedState, since the chain is remembered now",
            home.contains("if (focusState.isFocused) {") &&
                catalogFocusBlock.contains("focusedCardRequester = requester") &&
                catalogFocusBlock.contains("currentSelectHero") &&
                catalogFocusBlock.contains(".value(meta)")
        )
        assertTrue(
            "and the card's key reaches the return-from-Detail restore, so the " +
                "focus the viewer left Home with is one it can land on again",
            catalogFocusBlock.contains(".lastFocusedRailItemKey =") &&
                catalogFocusBlock.contains("catalogCardKey")
        )
        // ...and its REQUESTER is registered when the card composes, not when a
        // card happens to take focus. Home is disposed while its Detail page is
        // open, so a map only focus filled was empty for the whole restore
        // window on the way back - which made the remembered place impossible to
        // land on (see the card's DisposableEffect).
        val cardRegistrationBlock = home.substringAfter("DisposableEffect(requester) {")
            .substringBefore("onDispose {")
        assertTrue(
            "the requester is registered under the card's own key as it composes",
            cardRegistrationBlock.contains("railFocusRequesters[cardKey] = requester")
        )
        assertTrue(
            "and dropped again when the card leaves, so a disposed node is " +
                "never asked for focus",
            home.contains("railFocusRequesters.remove(cardKey)")
        )
        assertTrue(
            "the Continue Watching rail reports the card its focus lands on, " +
                "with its KEY: the key is what the return-from-Detail restore " +
                "looks up, and a rail that reported only a requester left the " +
                "remembered place nameless",
            // Read through rememberUpdatedState since the perf item-4
            // remainder made the whole focus chain a remembered instance.
            home.contains("currentOnFocusedCard.value(cardKey, requester)") &&
                home.contains("onFocusedCard = { cardKey, requester ->") &&
                home.contains("viewModel.lastFocusedRailItemKey = cardKey")
        )
        assertTrue(
            "and the rails whose requester is made inside the row - the KB " +
                "collection tiles and the browse tiles - hand it up too, under " +
                "the same key their requester is registered with",
            slots.contains("onFocusedCard?.invoke(cardKey, requester)") &&
                slots.contains(
                    "onFocusedCard: ((cardKey: String, requester: FocusRequester) -> Unit)? = null"
                )
        )
    }

    @Test
    fun `every rail kind registers its cards under its own key as they compose`() {
        // The key families' spelling lives in HomeReturnFocus.kt beside the row
        // lookup the return restore uses - one declaration, so a card's key and
        // the row it is found back on cannot disagree.
        assertTrue(
            "the Continue Watching cards, in the built-in row's own key family - " +
                "one title can be a catalog card and a Continue Watching card at " +
                "once, and one key must not mean two places to put the D-pad back. " +
                "The content half is the SHOW's key (upNextRailKey), not the leg " +
                "that won this rebuild: the leg flips between rebuilds, and a key " +
                "that flips with it disposes and re-decodes every visible card",
            home.contains(
                "val cardKey = CONTINUE_WATCHING_CARD_KEY_PREFIX + upNextRailKey(item)"
            ) &&
                focus.contains(
                    "internal const val CONTINUE_WATCHING_CARD_KEY_PREFIX = \"upnext:\""
                )
        )
        assertTrue(
            "and the Upcoming cards, likewise",
            home.contains("val cardKey = UPCOMING_CARD_KEY_PREFIX + upcoming.id") &&
                focus.contains("internal const val UPCOMING_CARD_KEY_PREFIX = \"upcoming:\"")
        )
        assertTrue(
            "and the KB tiles put themselves in Home's map rather than only " +
                "reporting the one focus happens to be on",
            slots.contains("cardFocusRequesters?.put(cardKey, requester)") &&
                slots.contains("cardFocusRequesters?.remove(cardKey)")
        )
    }

    @Test
    fun `a Continue Watching action lands focus on the rail's new head`() {
        assertTrue(
            "the signal the rail's landing watches is bumped by the screen",
            home.contains("var continueWatchingLandOnHeadSignal by remember { mutableStateOf(0) }") &&
                home.contains("continueWatchingLandOnHeadSignal++")
        )
        assertFalse(
            "and neither action asks the deleted card for focus any more: its " +
                "node is the one going away, so the request was guaranteed to " +
                "fail and the boolean was thrown away",
            home.contains("viewModel.markContinueWatchingAsWatched( selectedItem ) " +
                "lastPosterFocusRequester?.requestFocus()") ||
                home.contains("viewModel.removeFromContinueWatching( selectedItem ) " +
                    "lastPosterFocusRequester?.requestFocus()")
        )
        assertTrue(
            "the rail takes the signal and forces a landing on the head, " +
                "clearing the walk latch - the place the viewer had chosen is gone",
            home.contains("landOnHeadSignal: Int = 0,") &&
                home.contains("var answeredLandingSignal by remember { mutableStateOf(landOnHeadSignal) }") &&
                home.contains("if (landOnHeadSignal != answeredLandingSignal) {") &&
                home.contains("viewerWalkedRail = false")
        )
        assertTrue(
            "and that landing is the verified one: scrolled to the head, then " +
                "retried until the request's own answer says it landed",
            home.contains("railState.scrollToItem(CONTINUE_WATCHING_HEAD_INDEX)") &&
                home.contains("runCatching { headRequester.requestFocus() }.getOrDefault(false)") &&
                home.contains("landed = headRequester != null && verdict.accepted(")
        )
    }

    private fun source(path: String): String =
        File(findMainSourceRoot(), path).readText()

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()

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
        const val HOME = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val FOCUS = "com/kennyb1201/kbstream/ui/home/HomeReturnFocus.kt"
        const val SLOTS = "com/kennyb1201/kbstream/ui/kb/KBHomeSlots.kt"
    }
}
