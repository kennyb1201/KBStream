package com.kennyb1201.kbstream.ui.actor

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Actor Batch D: TalkBack truth (zero new strings).
 *
 * The card's accessibility actions must do what the visual menu does, series
 * credits must offer Remind Me while movies never do, the header/rails/tile
 * semantics must speak once in painted order, and landings after Detail, hide
 * or a menu dismissal must announce the card that landed. Read from the source:
 * TalkBack traversal, focus landing and live regions need a device.
 */
class ActorTalkBackTruthContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun read(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(path: String): String =
        read(path).replace(Regex("\\s+"), " ")

    private val tvActorPath = "com/kennyb1201/kbstream/ui/actor/ActorScreen.kt"
    private val phoneActorPath = "com/kennyb1201/kbstream/ui/mobile/ActorScreenMobile.kt"
    private val sharedSemanticsPath =
        "com/kennyb1201/kbstream/ui/components/PosterCardMenuSemantics.kt"

    private fun flatTv(): String = flat(tvActorPath)
    private fun flatPhone(): String = flat(phoneActorPath)

    // ── D1: card actions do what they announce ──────────────────────────

    @Test
    fun `tv credit card actions use the shared builder with real handlers`() {
        val tv = flatTv()
        val card = tv.substringAfter("private fun ActorCreditCard(")
            .substringBefore("GlobalPosterCard(")
        assertTrue(
            "the card action list must come from the shared full builder",
            card.contains("rememberPosterCardMenuActions(") &&
                card.contains("libraryTarget = LibraryAddTarget(") &&
                card.contains("hideTarget = hideTarget(")
        )
        listOf(
            "onWatched = onWatchedAction",
            "onPlayManually = onPlayManually",
            "onPlayFromBeginning = onPlayFromBeginning",
            "onBeforeHide = onBeforeHide",
            "onAfterHide = onAfterHide"
        ).forEach { action ->
            assertTrue("TV card must wire $action", card.contains(action))
        }
        val rail = tv.substringAfter("private fun ActorCreditRail(")
            .substringBefore("private fun ActorCreditCard(")
        assertTrue(
            "Mark Watched/Unwatched must write through the VM and announce the new state",
            rail.contains("viewModel.markAsWatched(") &&
                rail.contains("viewModel.markUnwatched(") &&
                rail.contains("watchedMenuLabel(isWatched = !creditWatched, mediaType = actionMediaType)")
        )
        assertTrue(
            "Play Manually requests the manual source handoff, not a plain Detail open",
            rail.contains("ManualSourceSelection.request() openDetail()")
        )
        assertTrue(
            "Play from Beginning requests the identity-scoped start-over handoff",
            rail.contains(
                "PlayFromBeginningSelection.request(actionMediaType, listOf(credit.id.toString()))"
            ) && rail.contains("openDetail()")
        )
        assertTrue(
            "Hide arms the neighbour handoff with the pressed card's own target",
            rail.contains("onBeforeHide = { onArmCreditHide(target) }") &&
                rail.contains("onAfterHide = onFinishCreditHide")
        )
    }

    @Test
    fun `phone credit tile actions use the shared builder with real handlers`() {
        val phone = flatPhone()
        val tile = phone.substringAfter("private fun CreditTile(")
        assertTrue(
            "phone tile action list must come from the shared full builder",
            tile.contains("rememberPosterCardMenuActions(") &&
                tile.contains("libraryTarget = LibraryAddTarget(") &&
                tile.contains("hideTarget = hideTarget(")
        )
        listOf(
            "onWatched = onWatchedAction",
            "onPlayManually = onPlayManually",
            "onPlayFromBeginning = onPlayFromBeginning",
            "onAfterHide = { onAnnounce(hiddenMessage) }"
        ).forEach { action ->
            assertTrue("phone tile must wire $action", tile.contains(action))
        }
        assertTrue(
            "phone cards request the same manual/start-over handoffs as the visual menu",
            phone.contains("ManualSourceSelection.request() creditClick()") &&
                phone.contains("PlayFromBeginningSelection.request(") &&
                phone.contains("creditActionType,") &&
                phone.contains("listOf(credit.id.toString())") &&
                phone.contains("creditClick()")
        )
        assertTrue(
            "phone watched toggle writes through the VM and announces the state",
            phone.contains("viewModel.markAsWatched(") &&
                phone.contains("viewModel.markUnwatched(") &&
                phone.contains(
                    "announce( watchedMenuLabel( isWatched = !currentlyWatched, " +
                        "mediaType = creditActionType ) )"
                )
        )
    }

    @Test
    fun `visual watched rows use canonical ids and announce their outcome`() {
        val tv = flatTv()
        assertTrue(
            "TV visual watched row carries the canonical menu id and selected state",
            tv.contains("menuId = if (isWatched) { PosterMenuActionId.MARK_UNWATCHED } else { PosterMenuActionId.MARK_WATCHED }") &&
                tv.contains("selected = isWatched") &&
                tv.contains("announce( watchedMenuLabel( isWatched = !isWatched, mediaType = menuMediaType ?: \"movie\" ) )")
        )
        val phone = flatPhone()
        assertTrue(
            "phone visual watched row carries the canonical menu id and announces its outcome",
            phone.contains("menuId = if (watched) { PosterMenuActionId.MARK_UNWATCHED } else { PosterMenuActionId.MARK_WATCHED }") &&
                phone.contains("selected = watched") &&
                phone.contains("announce( watchedMenuLabel( isWatched = !watched, mediaType = normalizedType ) )")
        )
    }

    // ── D2: Remind Me appears for series ────────────────────────────────

    @Test
    fun `series credits offer Remind Me through the canonical series check`() {
        val tv = flatTv()
        val phone = flatPhone()
        val shared = flat(sharedSemanticsPath)
        assertTrue(
            "both card builders derive reminder eligibility from actionMediaType through isSeriesType",
            tv.contains("hasReminder = isSeriesType(actionMediaType)") &&
                phone.contains("hasReminder = isSeriesType(actionMediaType)")
        )
        assertTrue(
            "the shared builder hides Remind Me unless the show id exists and the type is series",
            shared.contains("hasReminder = hasReminder && reminderShowId != null") &&
                shared.contains(".takeIf { isSeriesType(it.mediaType) }")
        )
        assertTrue(
            "the title overload canonicalizes mediaType before deciding Remind Me",
            shared.contains("hasReminder = isSeriesType(mediaType) && reminderShowId != null")
        )
        assertTrue(
            "TV visual menu targets the normalized media type",
            tv.contains("hideTarget = hideTarget(") &&
                tv.contains("menuMediaType ?: \"movie\"") &&
                tv.contains("mediaType = menuMediaType ?: \"movie\"")
        )
        assertTrue(
            "phone visual menu target/hide and watched label use the normalized type",
            phone.contains("hideTarget = hideTarget( credit.title ?: credit.name ?: \"\", normalizedType,") &&
                phone.contains("mediaType = normalizedType")
        )
        assertTrue(
            "shared reminder toggle announces the existing armed/unarmed feedback",
            shared.contains("R.string.poster_reminder_on") &&
                shared.contains("R.string.poster_reminder_off")
        )
    }

    // ── D3: header and structure semantics ──────────────────────────────

    @Test
    fun `headers announce once and rails are headings`() {
        val tv = flatTv()
        assertTrue(
            "TV header merges its name, meta and Known-for into one headed stop",
            tv.contains("val headerAnnouncement = listOfNotNull(") &&
                tv.contains("clearAndSetSemantics { contentDescription = headerAnnouncement heading() }") &&
                tv.contains(".focusable()")
        )
        assertTrue(
            "TV header art is decorative so the person is not read repeatedly",
            tv.contains("contentDescription = null, contentScale = ContentScale.Crop") ||
                tv.contains("contentDescription = null")
        )
        assertTrue(
            "TV rail headings are headings",
            Regex("stringResource\\(R\\.string\\.actor_(movies|tv_shows|directing_writing)\\).*?\\.kbHeading\\(\\)")
                .containsMatchIn(tv)
        )
        val phone = flatPhone()
        assertTrue(
            "phone header merges its name, meta and Known-for into one headed stop",
            phone.contains("val headerAnnouncement = listOfNotNull(") &&
                phone.contains("contentDescription = headerAnnouncement heading()")
        )
        assertTrue(
            "phone section labels are headings",
            phone.contains("private fun SectionLabel(text: String)") &&
                phone.substringAfter("private fun SectionLabel(text: String)")
                    .contains("modifier = Modifier .padding(top = 6.dp) .semantics { heading() }")
        )
    }

    @Test
    fun `tile description is title year and role in one stop`() {
        val tv = flatTv()
        val phone = flatPhone()
        assertTrue(
            "both surfaces use the shared tile description helper",
            tv.contains("contentDescription = actorCreditContentDescription(personName, credit)") &&
                phone.contains("contentDescription = actorCreditContentDescription(personName, credit)")
        )
    }

    @Test
    fun `bio pill announces expanded and collapsed state without focus theft`() {
        val tv = flatTv()
        val phone = flatPhone()
        assertTrue(
            "TV pill exposes a state description and announces its new state",
            tv.contains("stateDescription = if (bioExpanded) bioLessLabel else bioMoreLabel") &&
                tv.contains("announce( if (bioExpanded) bioLessLabel else bioMoreLabel )") &&
                tv.contains("stringResource(R.string.actor_view_less)") &&
                tv.contains("stringResource(R.string.actor_view_more)")
        )
        assertTrue(
            "phone pill exposes a state description and announces its new state",
            phone.contains("stateDescription = if (expanded) lessLabel else moreLabel") &&
                phone.contains("onAnnounce(if (expanded) lessLabel else moreLabel)")
        )
        assertTrue(
            "announcements ride a polite live region instead of moving focus",
            tv.contains("liveRegion = LiveRegionMode.Polite contentDescription = announcement") &&
                phone.contains("liveRegion = LiveRegionMode.Polite contentDescription = announcement")
        )
    }

    @Test
    fun `loading error and empty states announce via live regions`() {
        val status = flat("com/kennyb1201/kbstream/ui/components/KBStatusMessage.kt")
        val skeleton = flat("com/kennyb1201/kbstream/ui/components/KBSkeleton.kt")
        val chrome = flat("com/kennyb1201/kbstream/ui/components/touch/MobileChrome.kt")
        assertTrue(
            "shared status card is a polite live region",
            status.contains(".semantics { liveRegion = LiveRegionMode.Polite }")
        )
        assertTrue(
            "shared skeleton announces loading in a polite live region",
            skeleton.contains("liveRegion = LiveRegionMode.Polite contentDescription = KB_STATUS_LOADING")
        )
        assertTrue(
            "phone loading and status twins are polite live regions",
            chrome.contains("fun MobileLoading") &&
                chrome.contains("liveRegion = LiveRegionMode.Polite contentDescription = KB_STATUS_LOADING") &&
                chrome.contains("fun MobileStatus") &&
                chrome.contains(".semantics { liveRegion = LiveRegionMode.Polite }")
        )
    }

    // ── D4: focus return announced, not silent ──────────────────────────

    @Test
    fun `tv landings announce the landed card`() {
        val tv = flatTv()
        assertTrue(
            "a returned card announces itself after focus lands",
            tv.contains("if (landed) { val pressed = (movies + tvShows + crewCredits).firstOrNull {") &&
                tv.contains("announce(actorCreditContentDescription(p.name, pressed))")
        )
        assertTrue(
            "a hide names the neighbour and hands focus there before the card leaves",
            tv.contains("fun armCreditHide(target: BrowseReturnTarget?)") &&
                tv.contains("pendingHideAnnouncement = when { successor != null -> actorCreditContentDescription(p.name, successor)") &&
                tv.contains("fun finishCreditHide() { handFocusBack(lastCreditFocusRequester)")
        )
        assertTrue(
            "menu dismissal consumes the hide announcement instead of moving focus silently",
            tv.contains("fun dismissCreditMenu() {") &&
                tv.contains("val landing = pending ?: lastCreditDescription") &&
                tv.contains("if (!landing.isNullOrBlank()) announce(landing)")
        )
        assertTrue(
            "shared TalkBack hide invokes the before/after handoff around the hide",
            flat(sharedSemanticsPath).contains("onBeforeHide?.invoke()") &&
                flat(sharedSemanticsPath).contains("onAfterHide?.invoke()")
        )
    }

    @Test
    fun `phone return announces the card it scrolled to`() {
        val phone = flatPhone()
        assertTrue(
            "phone return derives the landed card and announces it",
            phone.contains("val landedCredit = when (target.railKey) {") &&
                phone.contains("if (landedCredit != null) { announce( actorCreditContentDescription(person?.name.orEmpty(), landedCredit) ) }")
        )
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
}
