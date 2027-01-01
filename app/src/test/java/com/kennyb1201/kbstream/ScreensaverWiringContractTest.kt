package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TV screensaver's wiring, which the app itself cannot assert.
 *
 * This module carries no Compose harness, so everything that would fail silently
 * on a TV is pinned by reading the sources: a Settings row that changes nothing,
 * a pref that leaks onto the account, an overlay that lets the dismissing press
 * through to a rail, a trailer that keeps playing underneath, or a phone screen
 * that grew a TV-only control.
 */
class ScreensaverWiringContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val strings: String by lazy {
        File(sourceRoot.parentFile, "res/values/strings.xml").readText()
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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    /**
     * Kotlin string concatenation collapsed into the sentence it renders, so a
     * copy assertion can quote what a viewer reads rather than the source's
     * line breaks: `"a " + "b"` becomes `a b`.
     */
    private fun copy(text: String): String =
        squash(text.replace(Regex("\"\\s*\\+\\s*\""), ""))

    private val prefs =
        source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
    private val payload = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    private val settings = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    private val search = source("com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt")
    private val timeoutRow =
        source("com/kennyb1201/kbstream/ui/settings/ScreensaverTimeoutRow.kt")
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
    private val detail = source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
    private val host = source("com/kennyb1201/kbstream/ui/screensaver/ScreensaverHost.kt")
    private val pool =
        source("com/kennyb1201/kbstream/ui/screensaver/DetailScreensaverPool.kt")
    private val overlay = source("com/kennyb1201/kbstream/ui/home/HomeScreensaver.kt")
    private val rules = source("com/kennyb1201/kbstream/ui/home/ScreensaverRules.kt")
    private val homeVm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")

    @Test
    fun `the switch is on by default and the wait is five minutes`() {
        assertTrue(
            "the overlay must default to ON: a television left on a static Home is " +
                "the case it exists for, and a device that never opened Settings has " +
                "no stored answer to fall back on",
            prefs.contains("KEY_SCREENSAVER_ENABLED = \"screensaver_enabled\"") &&
                prefs.contains("getBoolean(KEY_SCREENSAVER_ENABLED, true)")
        )
        assertTrue(
            "but an explicit OFF must survive, which means the switch writes the key " +
                "rather than relying on the default",
            prefs.contains("fun setScreensaverEnabled(context: Context, enabled: Boolean)") &&
                prefs.contains("putBoolean(KEY_SCREENSAVER_ENABLED, enabled)")
        )
        assertTrue(
            "and the wait defaults to 5 minutes, out of the offered set",
            prefs.contains("DEFAULT_SCREENSAVER_TIMEOUT_MINUTES = 5") &&
                prefs.contains("SCREENSAVER_TIMEOUT_OPTIONS_MINUTES = listOf(2, 5, 10, 15)") &&
                prefs.contains("DEFAULT_SCREENSAVER_TIMEOUT_MINUTES")
        )
        assertTrue(
            "a stored wait that is not one of the chips snaps to the nearest",
            prefs.contains("fun screensaverTimeoutFromStored(raw: Int): Int")
        )
    }

    @Test
    fun `both prefs are device-local, so neither reaches the account`() {
        val synced = payload.substringAfter("internal val SYNCED_PREF_KEYS = setOf(")
            .substringBefore("\n    )")
        assertFalse(
            "the switch and the wait are this television's, not the account's: " +
                "neither may be a synced key",
            synced.contains("screensaver")
        )
        // ...and both are declared device-local beside the allow-list they are
        // kept out of, which is the tree's own record of that decision.
        val excluded = payload.substringAfter("internal val EXCLUDED_PREF_KEYS = setOf(")
            .substringBefore("\n    )")
        listOf("screensaver_enabled", "screensaver_timeout").forEach { key ->
            assertTrue("$key must be declared device-local", excluded.contains("\"$key\""))
        }
        val setters = prefs.substringAfter("fun setScreensaverEnabled(")
            .substringBefore("// ── 24-hour clock")
        assertFalse(
            "publishing the display blob would sync a device-local wait: $setters",
            setters.contains("syncDisplayPrefsBlob") ||
                setters.contains("notifyDisplayPrefChanged")
        )
    }

    @Test
    fun `the TV settings page draws the switch and the wait, and search can find them`() {
        assertTrue(
            "no toggle row labelled \"TV Screensaver\" on the TV page",
            squash(settings).contains("label = stringResource(R.string.settings_tv_screensaver),")
        )
        assertTrue(
            "the toggle writes the pref it reads",
            squash(settings).contains("AppPreferences.setScreensaverEnabled(context, enabled)")
        )
        assertTrue(
            "the wait row is the screen's own chips, beside the toggle",
            squash(settings).contains(
                squash(
                    """
                    ScreensaverTimeoutRow(
                        selectedMinutes = screensaverTimeoutMinutes,
                        enabled = screensaverEnabled,
                        chip = { text, isSelected -> PillChip(text, isSelected) },
                        onPick = { minutes ->
                            screensaverTimeoutMinutes = minutes
                            AppPreferences.setScreensaverTimeoutMinutes(context, minutes)
                        }
                    )
                    """
                )
            )
        )
        assertTrue(
            "a wait nothing waits for is dimmed, like the trailer delay row",
            timeoutRow.contains("Modifier.alpha(dim)") &&
                timeoutRow.contains("AppPreferences.SCREENSAVER_TIMEOUT_OPTIONS_MINUTES")
        )
        // Search: the row is indexed (the screen's contract test enforces the
        // other direction), and the phone's results must not name it.
        assertTrue(
            "the screensaver toggle is drawn but no query can name it",
            search.contains("\"interface.tv-screensaver\"") &&
                search.contains("\"TV Screensaver\"")
        )
        assertTrue(
            "the phone draws no such row, so its search must not offer it",
            search.substringAfter("internal val TV_ONLY_SEARCH_KEYS")
                .substringBefore(")")
                .contains("interface.tv-screensaver")
        )
    }

    @Test
    fun `the host arms the timer from real keys, gates it, and re-reads the pref`() {
        val block = squash(host)
        assertTrue(
            "a key press has to push the deadline out",
            block.contains("onActivity = { lastKeyAt = SystemClock.uptimeMillis() }")
        )
        assertTrue(
            "idle is measured from the LAST press, not from a fixed deadline",
            block.contains("val idleFor = SystemClock.uptimeMillis() - lastKeyAt")
        )
        assertTrue(
            "the gate is one expression, and every hold is in it: $block",
            block.contains(
                "val armed = enabled && resumed && !visible && pool.isNotEmpty() && " +
                    "!shellBlocked && !blocked && !trailerPlaying"
            )
        )
        assertTrue(
            "a PLAYING trailer gates it too: watching one produces no key presses, " +
                "so the overlay used to arm over the trailer and stop it",
            block.contains("!trailerPlaying")
        )
        assertTrue(
            "returning to a screen (from Settings included) has to pick up a changed pref",
            block.contains("LifecycleEventEffect(Lifecycle.Event.ON_RESUME)") &&
                block.contains("enabled = AppPreferences.getScreensaverEnabled(context)")
        )
        val paused = block
            .substringAfter("LifecycleEventEffect(Lifecycle.Event.ON_PAUSE)")
            .substringBefore("// Armed only while")
        assertTrue(
            "a paused screen (sleep, HDMI switch, background) is not an idle one, so " +
                "the overlay drops: $paused",
            paused.contains("resumed = false") &&
                paused.contains("visible = false")
        )
    }

    @Test
    fun `Home and Detail each hand the host their own gate, without a second copy`() {
        assertTrue(
            "a key press on Home is activity for the host's clock",
            squash(home).contains("screensaver.onActivity()")
        )
        assertTrue(
            "a modal open means the viewer is mid-task: every Home overlay gates arming",
            squash(home).contains(
                squash(
                    """
                    blocked = showTopBar ||
                        continueWatchingMenu != null ||
                        upcomingMenu != null ||
                        posterMenu != null ||
                        browseShortcutMenu != null,
                    """
                )
            )
        )
        assertTrue(
            "the gate's trailer flag is every Home surface's: the Modern hero, the " +
                "Spotlight billboard and the expanded card",
            squash(home).contains("trailerPlaying = anyTrailerPlaying,") &&
                squash(home).contains("heroTrailerPlaying || spotlightBillboardTrailerPlaying ||") &&
                squash(home).contains("spotlightPanelTrailerPlaying")
        )
        assertTrue(
            "Detail hands over its own modal state, not a shared guess",
            squash(detail).contains(
                squash(
                    """
                    blocked = studioChipMenu != null ||
                        posterMenu != null ||
                        seasonMenu != null ||
                        episodeMenu != null ||
                        mediaImageMenu != null ||
                        playButtonMenu ||
                        libraryButtonMenu ||
                        ratingDialog,
                    """
                )
            )
        )
        listOf(home, detail).forEach { screen ->
            assertFalse(
                "neither screen may keep its own copy of the wait: the host owns it",
                squash(screen).contains("LaunchedEffect(screensaverArmed") ||
                    squash(screen).contains("val screensaverArmed =")
            )
        }
    }

    @Test
    fun `the pool is Home's own loaded titles, snapshotted per arming`() {
        assertTrue(
            "the pool is snapshotted when the rails change, not re-read per slide",
            squash(home).contains(
                "val screensaverPool = remember(rails) { screensaverSlides(rails.flatMap { rail -> rail.items }) }"
            )
        )
        assertTrue(
            "the pool's own gate is the clearlogo: a rail item's backdrop is the " +
                "catalog's single default image (the Top 10 promo art), so the " +
                "picture is the RESOLVED one instead",
            rules.contains("fun MetaPreview.hasScreensaverArt(): Boolean") &&
                squash(rules).contains(
                    "fun MetaPreview.hasScreensaverArt(): Boolean = !logo.isNullOrBlank()"
                )
        )
        assertTrue(
            "and what the overlay shows is built at arm time from the clean art",
            squash(host).contains("val arming = latestResolveSlides(latestPool)") &&
                squash(host).contains("if (arming.isEmpty()) return@LaunchedEffect") &&
                squash(host).contains("val arming = latestResolveSlides(latestPool)") &&
                // Superseded by the rotation (spec 2026-11-30, F2): the
                // snapshot is the draw, not the whole warmed set.
                squash(host).contains("slidesShown = rotation.slides")
        )
    }

    @Test
    fun `Detail's pool is the title being viewed, then the rail's own related titles`() {
        assertTrue(
            "the pool is built from the page's own state, current title first",
            squash(detail).contains(
                "val screensaverPool = remember( tmdbDetail?.id, normalizedType, " +
                    "recommendations, screensaverSimilar ) { detailScreensaverCandidates("
            ) &&
                squash(detail).contains("title = tmdbDetail?.title ?: tmdbDetail?.name ?: m.name,")
        )
        assertTrue(
            "the related titles are the page's filtered recommendations, in rail order",
            squash(pool).contains("related.asSequence()") &&
                squash(detail).contains("related = recommendations.map { rec ->")
        )
        assertTrue(
            "and the /similar fallback rung is appended after the rail, not before it " +
                "(spec 2026-11-30, F5): rotation cannot rotate through a fixed 31",
            squash(pool).contains("moreRelated.asSequence()") &&
                squash(detail).contains("moreRelated = screensaverSimilar.map { rec ->")
        )
        assertTrue(
            "the current title is only added when the page has one to show",
            squash(pool).contains("if (tmdbId != null && tmdbId > 0 && !title.isNullOrBlank()) {")
        )
        assertTrue(
            "no second filter may narrow the pool beyond what the rail drew - the rule " +
                "knows nothing but the model its test pins: " +
                pool.lines().filter { it.startsWith("import ") }.joinToString(),
            pool.lines().filter { it.startsWith("import ") }
                .all { it.contains("data.addon.MetaPreview") }
        )
        assertTrue(
            "and the art gate is the same one: a clean backdrop AND a clearlogo, or no slide",
            squash(detail).contains(
                "val backdrop = art.first?.takeIf { it.isNotBlank() } " +
                    "val logo = art.second?.takeIf { it.isNotBlank() } "
            ) &&
                squash(detail).contains(
                    "if (backdrop == null || logo == null) " +
                        "screensaverNegativeCache.markUnresolvable(key, nowMs) " +
                        "if (backdrop == null || logo == null) return null"
                )
        )
    }

    @Test
    fun `the show's order is shuffled once per show, and nothing else is`() {
        assertTrue(
            "the resolved slides are dealt a fresh order at the one place a show " +
                "is armed, or every idle evening is the same tour in rail order",
            squash(host).contains("arming = arming.shuffled(),") &&
                squash(host).contains("slidesShown = rotation.slides")
        )
        assertTrue(
            "the shuffle is of the SHOWN snapshot, after the clean-art filter, so " +
                "the resolve pass and its ordered prefix are untouched",
            squash(host).contains("val arming = latestResolveSlides(latestPool)") &&
                squash(home).contains(
                    "resolveSlides = { items -> screensaverCleanSlides(items) { meta -> " +
                        "viewModel.screensaverCleanBackdrop(meta.id, meta.type) } }"
                )
        )
        assertFalse(
            "and the rules stay order-preserving: a shuffled clean-slide list or " +
                "resolve prefix would make one show differ from itself between reads",
            rules.contains("shuffled()")
        )
        assertTrue(
            "the pool itself is still the ordered rail snapshot the pass walks",
            squash(home).contains(
                "val screensaverPool = remember(rails) { screensaverSlides(" +
                    "rails.flatMap { rail -> rail.items }) }"
            )
        )
    }

    @Test
    fun `the show draws the hero's ranked artwork, never the rail's raw backdrop`() {
        assertTrue(
            "the resolve has to go through the hero-artwork path, which ranks " +
                "textless art first - the raw rail backdrop is the default promo image",
            squash(homeVm).contains("tmdbHeroArtworkRepository.resolve(") &&
                homeVm.contains("screensaverCleanBackdrops[key] = cleanBackdrop")
        )
        assertTrue(
            "and arming reads only what RESOLVED",
            squash(home).contains(
                "viewModel.screensaverCleanBackdrop(meta.id, meta.type)"
            )
        )
        // Bounded by the next declaration, so a hit elsewhere in the file cannot
        // stand in for the clean-slide rule itself.
        val clean = squash(rules).substringAfter("internal fun screensaverCleanSlides(")
            .substringBefore("internal fun screensaverGenre(")
        assertTrue("the clean backdrop replaces the item's background: $clean", clean.contains("item.copy(background = backdrop)"))
        assertTrue(
            "and a title without one is DROPPED, never shown with its raw art: $clean",
            clean.contains("?: return@mapNotNull null")
        )
        assertFalse(
            "no fallback to the rail's own background may exist on this path: $clean",
            clean.contains("item.background")
        )
        assertTrue(
            "nothing resolved is no show at all, not an empty overlay",
            squash(host).contains("if (arming.isEmpty()) return@LaunchedEffect")
        )
    }

    @Test
    fun `the pool is resolved during the idle wait, never while the show arms`() {
        val pass = squash(host)
            .substringAfter("LaunchedEffect(armed, pool)")
            .substringBefore("// The wait itself")
        assertTrue(
            "the pass lives on the arm gate, so exiting the overlay, opening a menu " +
                "or pausing the screen cancels it: $pass",
            pass.contains("if (!armed) return@LaunchedEffect") &&
                pass.contains("latestWarmPool(pool)")
        )
        assertTrue(
            "and each screen supplies its own pool's resolve",
            squash(home).contains("warmPool = { items -> viewModel.warmScreensaverPool(items) }") &&
                squash(detail).contains(
                    "warmPool = { items -> items.forEach { screensaverSlideOf(it) } }"
                )
        )
        assertTrue(
            "the pass is a suspend function over the pool, capped by the rules' bound",
            homeVm.contains("internal suspend fun warmScreensaverPool(items: List<MetaPreview>)") &&
                // Superseded by the rotation's F1: the budget is spent through
                // the candidates rule, on titles that are not warm yet.
                squash(homeVm).contains("screensaverWarmCandidates(") &&
                squash(homeVm).contains("items = items.shuffled(),")
        )
        assertTrue(
            "the sample is taken here, not in the rules: the take-30 stays the pure " +
                "function its own tests pin, and nothing in the rules shuffles",
            rules.contains("SCREENSAVER_PRERESOLVE_LIMIT = 30") &&
                squash(rules).contains(
                    "internal fun screensaverPreresolveItems(items: List<MetaPreview>): List<MetaPreview> = items.take(SCREENSAVER_PRERESOLVE_LIMIT)"
                ) &&
                !rules.contains("shuffled()")
        )
        assertTrue(
            "and the shuffle is at the call site, so successive waits warm different " +
                "titles and the resolved set grows across an evening",
            squash(homeVm)
                .substringAfter("internal suspend fun warmScreensaverPool(")
                .substringBefore("private suspend fun screensaverDetailOf")
                .contains("items.shuffled()")
        )
        val warm = squash(homeVm)
            .substringAfter("internal suspend fun warmScreensaverPool(")
            .substringBefore("private suspend fun screensaverDetailOf")
        assertTrue(
            "a failure is per title and silent: no error state, no emptied show",
            warm.contains("safeSuspend {") &&
                warm.contains("skipped++")
        )
        assertTrue(
            "and the counts are a log line, not the UI",
            warm.contains("\"HOME_SAVER\"") && warm.contains("Log.d(")
        )
        assertFalse(
            "it must never touch the focused hero's own job: $warm",
            warm.contains("heroResolveJob")
        )
    }

    @Test
    fun `the genre map is state-observed, and the pass fills it for every slide`() {
        assertTrue(
            "the memo is snapshot state, so a genre landing mid-slide redraws that " +
                "slide's corner instead of waiting a cycle",
            squash(homeVm).contains(
                "private val resolvedHeroGenres = androidx.compose.runtime.mutableStateMapOf<String, String>()"
            )
        )
        assertTrue(
            "the idle-wait pass writes each resolved title's genre line, by the " +
                "overlay's own rule",
            squash(homeVm).contains("screensaverGenre(detail?.genres?.map { it.name })") &&
                squash(homeVm).contains("resolvedHeroGenres[key] = line")
        )
        assertTrue(
            "which is the first two joined, so the label reads \"ACTION · DRAMA\"",
            rules.contains("internal const val SCREENSAVER_GENRE_SEPARATOR = \" · \"") &&
                squash(rules).contains("?.take(2)") &&
                squash(rules).contains(".joinToString(SCREENSAVER_GENRE_SEPARATOR)")
        )
        assertEquals(
            "the rule has exactly three callers, all of them screensaver memos: the " +
                "hero's resolve, the idle wait, and the on-slide lookup for a title the " +
                "wait never reached - the hero draws its own genre and keeps one",
            3,
            homeVm.split("screensaverGenre(").size - 1
        )
        assertTrue(
            "and the overlay still reads it without a fetch",
            squash(home).contains("genreOf = { meta -> viewModel.resolvedHeroGenre(meta.id, meta.type) }")
        )
    }

    @Test
    fun `the corner label is centered on the wordmark and reads as a label`() {
        assertTrue(
            "a fitted wordmark centers ITSELF in its box, so the label has to be " +
                "centered too or it pins to the box's left edge",
            squash(overlay).contains("horizontalAlignment = Alignment.CenterHorizontally")
        )
        val label = squash(overlay)
            .substringAfter("genre?.let { line ->")
            .substringBefore("private val ScreensaverCornerPadding")
        assertTrue("the genre is drawn as tracked capitals: $label", label.contains("line.uppercase()"))
        assertTrue("tracked", label.contains("letterSpacing = ScreensaverGenreTracking"))
        assertTrue(
            "at a small label size, in the app's primary white rather than the " +
                "muted grey (2026-11-25: the grey line disappeared into the " +
                "backdrop at TV distance)",
            label.contains("color = KBTextHi") &&
                label.contains("style = MaterialTheme.typography.bodySmall")
        )
        assertTrue(
            "one line, ellipsized: a long genre may not run past the art it labels",
            label.contains("maxLines = 1") &&
                label.contains("overflow = TextOverflow.Ellipsis") &&
                label.contains("textAlign = TextAlign.Center") &&
                label.contains(".width(ScreensaverLogoWidth)")
        )
        assertTrue(
            "two letterspaced points, in the range the app's other labels use, " +
                "tightened for this line",
            overlay.contains("private val ScreensaverGenreTracking = 2.sp")
        )
    }

    @Test
    fun `the overlay consumes its dismissing press and stays above Home`() {
        assertTrue(
            "the overlay is drawn from Home, last enough to cover the rails",
            squash(home).contains(
                "if (screensaver.visible && screensaver.slides.isNotEmpty()) { HomeScreensaver("
            )
        )
        assertTrue(
            "what it shows is the snapshot it armed with, not the live rails",
            squash(host).contains("slidesShown = rotation.slides")
        )
        assertTrue(
            "Back exits the overlay instead of leaving Home",
            squash(home).contains("BackHandler(enabled = screensaver.visible)")
        )
        // Comments sit between the exit call and the return, so this is read
        // structurally: the handler calls onExit() on the key-down and then
        // ends on a bare `true` - consuming the press rather than passing it on
        // to the focused rail behind.
        val handler = Regex("\\.onPreviewKeyEvent \\{ event ->[\\s\\S]*?onExit\\(\\)[\\s\\S]*?\\n\\s*true\\n")
            .find(overlay)
        assertTrue(
            "one press = exit and nothing else: the key handler must CONSUME",
            handler != null
        )
        assertTrue(
            "...and only a key DOWN exits, so the matching up event cannot exit twice",
            handler!!.value.contains("event.type == KeyEventType.KeyDown")
        )
        assertTrue(
            "the D-pad has to land on the overlay, or its keys never reach that handler",
            overlay.contains("focusRequester.requestFocus()")
        )
    }

    @Test
    fun `focus goes back to the card it armed on, with a fallback when that card is gone`() {
        assertTrue(
            "the target is captured when the overlay arms",
            squash(host).contains("restoreTarget = latestCaptureFocus()") &&
                squash(home).contains(
                    "captureFocus = { focusedCardRequester ?: lastPosterFocusRequester }"
                )
        )
        val exit = squash(host).substringAfter("fun exit()")
            .substringBefore("// The resolve pass")
        assertTrue(
            "exit must hand focus back through the screen's own registry: $exit",
            exit.contains("latestRestoreFocus(restoreTarget)")
        )
        assertTrue(
            "Home's hand-back keeps every rung of its fallback ladder",
            squash(home).contains("target ?: railFocusRequesters[viewModel.lastFocusedRailItemKey] " +
                "?: focusedCardRequester ?: lastPosterFocusRequester")
        )
        assertTrue(
            "and Detail's page keeps its focus state under the overlay, so it restores " +
                "to the control that held it",
            squash(detail).contains("captureFocus = { null },") &&
                squash(detail).contains("restoreFocus = {}") &&
                squash(detail).contains("focusRestorer()")
        )
    }

    @Test
    fun `the hero trailer stops underneath, through its own switch`() {
        assertTrue(
            "the overlay tells the hero it is covered",
            squash(home).contains("trailerSuppressed = screensaver.visible")
        )
        assertTrue(
            "and suppression is the hero's own autoPlayTrailer switch, not a second stop path",
            squash(home).contains("!trailerSuppressed &&")
        )
    }

    @Test
    fun `the sweep is the billboard's own, run on the image, and still with reduced motion`() {
        assertTrue(
            // The sweep carries no clock any more (spec audit 2026-11-18, Home
            // L2): its pace is the renderer's fixed BILLBOARD_KEN_BURNS_MANUAL_MS,
            // so the dwell is not an argument and this overlay cannot ask for a
            // faster move than the hero's - it cuts one short instead.
            "the overlay must reuse billboardSweep rather than copy the move",
            Regex("billboardSweep\\(\\w+\\)").containsMatchIn(overlay) &&
                overlay.contains("import androidx.compose.animation.core.Animatable")
        )
        assertTrue(
            "the parity is the CYCLE's, so a one-title pool still alternates",
            squash(overlay).contains("var cycle by remember { mutableIntStateOf(0) }") &&
                overlay.contains("slides[shownCycle % slides.size]")
        )
        assertTrue(
            "the move is a graphics layer on the image, so nothing recomposes per frame",
            squash(overlay).contains("graphicsLayer {")
        )
        assertTrue(
            "animations off is a still slide, not a slower sweep",
            overlay.contains("rememberReducedMotion()") &&
                squash(overlay).contains("if (reducedMotion) return@graphicsLayer")
        )
        assertFalse(
            "nothing on an ambient overlay may be clickable",
            overlay.contains("clickable(")
        )
    }

    @Test
    fun `the panel stays awake while the overlay is up, and only then`() {
        assertTrue(
            "the overlay must hold the screen on",
            overlay.contains("view.keepScreenOn = true")
        )
        assertTrue(
            "and hand the flag back exactly as it found it",
            overlay.contains("onDispose { view.keepScreenOn = previous }")
        )
    }

    @Test
    fun `the genre comes from a resolved memo, with a bounded on-slide lookup for the rest`() {
        assertTrue(
            "the overlay asks the ViewModel for a resolved genre only",
            squash(home).contains("genreOf = { meta -> viewModel.resolvedHeroGenre(meta.id, meta.type) }")
        )
        assertTrue(
            "the memo records the hero's own genres when they resolve",
            homeVm.contains("private val resolvedHeroGenres") &&
                homeVm.contains("screensaverGenre(finalMeta.genres)")
        )
        assertTrue(
            "and reading it is a plain lookup, with no fetch",
            squash(homeVm).contains(
                "internal fun resolvedHeroGenre( id: String, type: String ): String? ="
            )
        )
    }

    @Test
    fun `TV Detail draws the same overlay, gated and dismissed like Home`() {
        assertTrue(
            "the overlay is drawn over the page, last, from the shared composable",
            squash(detail).contains("if (screensaver.visible && screensaver.slides.isNotEmpty()) {") &&
                squash(detail).contains("HomeScreensaver( slides = screensaver.slides,")
        )
        assertTrue(
            "a key press is activity for the idle clock",
            squash(detail).contains("screensaver.onActivity()")
        )
        assertTrue(
            "and Back exits the overlay instead of leaving the title",
            squash(detail).contains("BackHandler(enabled = screensaver.visible)") &&
                squash(detail).contains("screensaver.dismiss()")
        )
        assertFalse(
            "the phone's Detail owns its own screen timeout, so it must not learn about this",
            source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
                .contains("creensaver")
        )
    }

    @Test
    fun `the settings copy names every screen, without promising the phone one`() {
        assertTrue(
            "the timeout row's first sentence names every surface the host arms on: " +
                "Home, Library, Browse (the Search browser and its drill-downs), a " +
                "title's page and Settings",
            strings.contains(
                "How long Home, Library, Browse, a title's page or Settings must sit " +
                    "untouched before the screensaver takes the screen. Any press on the " +
                    "remote brings the screen straight back, exactly where it was. " +
                    "Trailers stop while it is up, and a title without both a backdrop and " +
                    "a logo is skipped rather than shown as a poster."
            ) &&
                timeoutRow.contains("R.string.screensaver_after_caption")
        )
        assertFalse(
            "no Home-only phrasing is left in the copy",
            timeoutRow.contains("brings Home straight back")
        )
        assertTrue(
            "the toggle's description agrees - Library and Browse joined the list on " +
                "2026-11-29, and a description that stops at Settings would read as if " +
                "those pages were exempt",
            settings.contains(
                "R.string.settings_show_title_artwork_when_home_library_browse"
            )
        )
        assertTrue(
            "and the search keywords can find the row by those names, or a viewer who " +
                "saw the overlay on Library searches for a word that is not indexed",
            squash(search).contains("logo timeout home library browse detail title settings tv")
        )
    }

    @Test
    fun `the TV Library, the Search browser and the five drill-downs host the overlay`() {
        // Spec 2026-11-29, F1-F3: one host call per screen, following the three
        // that already existed. No copy of the wait is built here - what each
        // screen supplies is its own pool, its own gate and its own hand-back.
        val screens = listOf(
            "com/kennyb1201/kbstream/ui/library/LibraryScreen.kt",
            "com/kennyb1201/kbstream/ui/search/SearchScreen.kt",
            "com/kennyb1201/kbstream/ui/tag/TagScreen.kt",
            "com/kennyb1201/kbstream/ui/studio/StudioScreen.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeScreen.kt",
            "com/kennyb1201/kbstream/ui/collection/CollectionScreen.kt",
            "com/kennyb1201/kbstream/ui/actor/ActorScreen.kt"
        )
        screens.forEach { path ->
            val src = squash(source(path))
            assertTrue("$path must arm the shared host", src.contains("val screensaver = rememberScreensaver("))
            assertTrue(
                "$path plays no on-screen trailer, so the flag is false",
                src.contains("trailerPlaying = false,")
            )
            assertTrue(
                "$path must draw the overlay last, from the shared composable",
                src.contains("if (screensaver.visible && screensaver.slides.isNotEmpty()) { HomeScreensaver(")
            )
            assertTrue(
                "a press must feed the idle clock",
                src.contains("screensaver.onActivity()")
            )
            if (path.endsWith("ui/library/LibraryScreen.kt")) {
                assertTrue(
                    "C4: Library feeds the idle clock on KeyDown and marks directional presses without consuming them",
                    src.contains("if (event.type == KeyEventType.KeyDown) { screensaver.onActivity()") &&
                        src.contains("viewerNavigatedDuringEntry = true") &&
                        src.contains("} false")
                )
            } else {
                assertTrue(
                    "and only a KeyDown counts, without consuming the press",
                    src.contains("if (event.type == KeyEventType.KeyDown) { screensaver.onActivity()") &&
                        src.contains("} false")
                )
            }
            assertTrue(
                "Back exits the overlay instead of leaving the page",
                src.contains("BackHandler(enabled = screensaver.visible)") &&
                    src.contains("screensaver.dismiss()")
            )
            assertTrue(
                "nothing is captured (the page stays composed) and the restorer on the root " +
                    "hands the D-pad back",
                src.contains("captureFocus = { null },") &&
                    src.contains("restoreFocus = {}") &&
                    src.contains("focusRestorer()")
            )
            assertFalse(
                "no screen may keep its own copy of the wait: the host owns it",
                src.contains("LaunchedEffect(screensaverArmed") ||
                    src.contains("val screensaverArmed =")
            )
        }
    }

    @Test
    fun `each new screen gates the overlay on its own menus`() {
        // The gate is the screen's own answer to "is the viewer mid-task", not a
        // shared guess: a poster menu on a genre page is as much a reason not to
        // cover the screen as Home's top bar is.
        fun gate(path: String): String {
            val src = squash(source(path))
            val start = src.indexOf("blocked = ")
            assertTrue("$path has no blocked gate", start >= 0)
            return src.substring(start).substringBefore("trailerPlaying = false")
        }
        val library = gate("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
        listOf("menuItem != null", "listMenu != null", "listPendingRename != null", "listPendingDelete != null", "showCreateField", "showTvdbField")
            .forEach { term ->
                assertTrue("the Library's gate must name every overlay on the page: $term", library.contains(term))
            }
        // The create field lives in the LISTS pane, so its state is hoisted to
        // the screen for this reason alone.
        assertTrue(
            "and the field's own text has no key handler to prove the viewer is busy",
            source("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
                .contains("var showCreateField by remember { mutableStateOf(false) }")
        )

        val search = gate("com/kennyb1201/kbstream/ui/search/SearchScreen.kt")
        listOf("recentMenu != null", "menuResult != null", "hiddenChipMenu != null", "categoryChipMenu != null")
            .forEach { term ->
                assertTrue("the Search gate must name every menu on the page: $term", search.contains(term))
            }
        listOf("heroSearchEditing", "browseFilterEditing").forEach { term ->
            assertTrue(
                "and both text fields: while the leanback IME is up the D-pad goes to " +
                    "the IME, so typing produces no key press the screen's handler sees: $term",
                search.contains(term)
            )
        }
        // The return records are where a CLOSED menu wants focus back, not open
        // menus - gating on them would hold the overlay after the menu is gone.
        listOf("browseChipMenuReturn", "categoryTabMenuReturn").forEach { term ->
            assertFalse("$term is not an open menu and must not gate", search.contains(term))
        }

        /** The `blocked =` expression alone: its one line, without the comment above it. */
        fun expression(path: String): String = gate(path).substringBefore("//").trim()

        listOf(
            "com/kennyb1201/kbstream/ui/tag/TagScreen.kt",
            "com/kennyb1201/kbstream/ui/studio/StudioScreen.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeScreen.kt"
        ).forEach { path ->
            assertEquals("$path gates on its poster menu alone", "blocked = menuItem != null,", expression(path))
        }
        assertEquals(
            "a collection gates on its part menu",
            "blocked = menuPart != null,",
            expression("com/kennyb1201/kbstream/ui/collection/CollectionScreen.kt")
        )
        assertEquals(
            "an actor page gates on its credit menu",
            "blocked = menuCredit != null,",
            expression("com/kennyb1201/kbstream/ui/actor/ActorScreen.kt")
        )
    }

    @Test
    fun `each new screen's pool is its own page's titles`() {
        // The pool is the page's own content, in the page's own order - not a
        // second feed and not a filtered-down approximation of what it draws.
        assertTrue(
            "the Library's pool is the rows the GRID is showing: the calendar pane " +
                "returns no rows by construction, which is how the host is told not to " +
                "arm there",
            squash(source("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt"))
                .contains("val screensaverPool = remember(state) { browseScreensaverPool( " +
                    "libraryGridRows(state).mapNotNull")
        )
        listOf("tag/TagScreen.kt", "studio/StudioScreen.kt", "decade/DecadeScreen.kt").forEach { path ->
            assertTrue(
                "$path's pool is its own sections, through the shared builder",
                squash(source("com/kennyb1201/kbstream/ui/$path"))
                    .contains("val screensaverPool = remember(sections) { studioScreensaverPool(sections) }")
            )
        }
        val collectionScreen = squash(
            source("com/kennyb1201/kbstream/ui/collection/CollectionScreen.kt")
        )
        assertTrue(
            "a collection's pool is its PARTS, not the collection - the show tours the " +
                "films in it",
            collectionScreen.contains("collection?.parts.orEmpty()")
        )
        assertTrue(
            "and each part converts through the existing identity converter, which is " +
                "already the movie the kids ceiling is checked under",
            collectionScreen.contains(".map { part -> part.toMetaPreview() }")
        )
        assertTrue(
            "an actor's pool is the three credit rails the page draws",
            squash(source("com/kennyb1201/kbstream/ui/actor/ActorScreen.kt"))
                .contains("(movies + tvShows + crewCredits).mapNotNull { credit ->")
        )
        // The art gate: resolved like Detail (TMDB or nothing), warmed like Home
        // (a sampled prefix of a shuffled pool), so arming never waits on the
        // network and a page of hundreds costs the same wait a rail does.
        val art = squash(source("com/kennyb1201/kbstream/ui/screensaver/BrowseScreensaver.kt"))
        assertTrue(
            "the gate requires a clean backdrop AND a clearlogo, or the title is dropped: $art",
            art.contains("val cleanBackdrop = art.first?.takeIf { it.isNotBlank() } ?: return@mapNotNull null") &&
                art.contains("val clearlogo = art.second?.takeIf { it.isNotBlank() } ?: return@mapNotNull null")
        )
        assertTrue(
            "the wait warms a sampled prefix of a SHUFFLED pool, so successive waits " +
                "warm different titles and the resolved set grows across an evening",
            art.contains("screensaverWarmCandidates(") &&
                art.contains("items = items.shuffled(),")
        )
        assertTrue(
            "and arming reads only the memo - a title that never warmed is dropped " +
                "rather than holding the overlay",
            art.contains("GlobalLandscapeArtCache.peek(request)")
        )
        assertTrue(
            "TMDB or nothing: a page's own art is a poster, and a poster is not a backdrop",
            // The warm pass's requests, named structurally: the rotation's
            // warm-check lookup is a third `tmdbOnly = true` in this file, so
            // counting occurrences no longer means "both passes".
            art.contains(
                "batch.map { item -> LandscapeArtRequest(id = item.id, type = item.type, " +
                    "tmdbOnly = true) }"
            )
        )
    }

    @Test
    fun `the Search browser borrows Home's pool rather than its own chips`() {
        val searchScreen = squash(source("com/kennyb1201/kbstream/ui/search/SearchScreen.kt"))
        assertTrue(
            "the browser shows chips, never titles, so the pool is Home's - the same " +
                "borrow Settings makes",
            searchScreen.contains("val screensaverHomeViewModel: HomeViewModel = hiltViewModel()") &&
                searchScreen.contains("screensaverPool = screensaverHomeViewModel.screensaverPoolForSettings()")
        )
        assertTrue(
            "its warm and resolve are Home's own, so the art and the genre labels are the " +
                "ones this device already resolved",
            searchScreen.contains("warmPool = { items -> screensaverHomeViewModel.warmScreensaverPool(items) }") &&
                searchScreen.contains("screensaverHomeViewModel.screensaverCleanBackdrop(meta.id, meta.type)")
        )
        assertTrue(
            "and the overlay asks Home's memo for the corner label, with the on-slide " +
                "request behind it",
            searchScreen.contains("genreOf = { meta -> screensaverHomeViewModel.resolvedHeroGenre(meta.id, meta.type) }") &&
                searchScreen.contains("onMissingGenre = { meta -> screensaverHomeViewModel.requestScreensaverGenre(meta) }")
        )
    }

    @Test
    fun `no phone surface and no sports hub learned about the overlay`() {
        // The phone's own screen timeout owns those surfaces (the fence the
        // Detail spec drew), and the Sports Hub is explicitly out (Kenny,
        // 2026-11-29) - pinned here so a later sweep cannot quietly add it.
        listOf(
            "com/kennyb1201/kbstream/ui/mobile/LibraryScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/TagScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/StudioScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/DecadeScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/CollectionScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/ActorScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt"
        ).forEach { path ->
            assertFalse(
                "$path must not learn about the TV screensaver",
                source(path).contains("creensaver")
            )
        }
    }

    @Test
    fun `no phone screen grew a TV control`() {
        listOf(
            "com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        ).forEach { path ->
            assertFalse(
                "$path must not learn about the TV screensaver",
                source(path).contains("creensaver")
            )
        }
    }
}
