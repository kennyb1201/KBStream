package com.kennyb1201.kbstream.ui.actor

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Actor Batch F: bio state, entry geometry, long text and in-page sort.
 *
 * The screen checks are source contracts because these behaviors are Compose
 * focus/layout wiring that needs a TV/phone to press; the pure sort and caption
 * room rules are asserted directly.
 */
class ActorBatchFContractTest {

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
    private val vmPath = "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt"

    @Test
    fun `bio state is keyed per person on both surfaces and overflow recomputes`() {
        val tv = flat(tvActorPath)
        assertTrue(
            "TV bio expanded, overflow and measurement are keyed by person and bio",
            tv.contains("var bioExpanded by remember(p.id, p.biography, expectedLoadIdentity)") &&
                tv.contains("var bioOverflows by remember(p.id, p.biography, expectedLoadIdentity)") &&
                tv.contains("var bioMeasured by remember(p.id, p.biography, expectedLoadIdentity)")
        )
        assertTrue(
            "TV overflow latch recomputes from the text layout instead of only latching true",
            tv.contains("bioOverflows = textLayoutResult.hasVisualOverflow") &&
                tv.contains("bioMeasured = true")
        )
        val phone = flat(phoneActorPath)
        assertTrue(
            "phone bio state lives at the screen and is keyed by actor/person/bio/identity",
            phone.contains("var bioExpanded by remember( actorId, person?.id, person?.biography, expectedLoadIdentity )") &&
                phone.contains("var bioOverflows by remember( actorId, person?.id, person?.biography, expectedLoadIdentity )")
        )
        assertTrue(
            "the phone block receives the hoisted state instead of owning unkeyed remember state",
            phone.contains("private fun BiographyBlock( biography: String, expanded: Boolean, overflows: Boolean,")
        )
        assertTrue(
            "phone collapse keeps a scroll anchor by feeding the pill position delta back into the grid",
            phone.contains("pillTopInRoot = coordinates.positionInRoot().y") &&
                phone.contains("gridState.scrollBy(delta)") &&
                phone.contains("withFrameNanos")
        )
    }

    @Test
    fun `entry lands bio pill with a shrunk header, crew entry unchanged`() {
        val tv = flat(tvActorPath)
        assertTrue(
            "default/cast entry asks for the bio pill and falls back to the first card",
            tv.contains("suspend fun focusBioEntry(): Boolean") &&
                tv.contains("focusPlaced = focusBioEntry()") &&
                tv.contains("if (bioOverflows) {") &&
                tv.contains("bioPillFocusRequester.requestFocus()") &&
                tv.contains("return focusFirstCard()")
        )
        assertTrue(
            "entry measures the bio before deciding whether a pill exists",
            tv.contains("if (biography.isNotBlank() && !bioMeasured)") &&
                tv.contains("browseListState.scrollToItem(0)")
        )
        assertTrue(
            "crew entry keeps Decision 3's crew-rail landing",
            tv.contains("entryRole != ActorEntryRole.CREW") &&
                tv.contains("focusCrewEntry()")
        )
        assertTrue(
            "the TV header shrinks portrait and top space while keeping its painted contents",
            tv.contains("val compactHeader = configuration.screenHeightDp <= 600 || density.fontScale > 1.15f") &&
                tv.contains(".width(if (compactHeader) 72.dp else 96.dp)") &&
                tv.contains(".height(if (compactHeader) 108.dp else 144.dp)") &&
                tv.contains("Spacer( modifier = Modifier.height(if (compactHeader) 12.dp else 36.dp) )")
        )
        val phone = flat(phoneActorPath)
        assertTrue(
            "the phone header is compact in landscape/large font and grows with its text",
            phone.contains("val compact = landscape || fontScale > 1.15f") &&
                phone.contains(".heightIn(min = headerMinHeight)") &&
                phone.contains("val portraitWidth = if (compact) 64.dp else 80.dp") &&
                phone.contains("val portraitHeight = if (compact) 96.dp else 120.dp")
        )
    }

    @Test
    fun `caption room scales with font and skeleton follows landscape poster shape`() {
        assertEquals(
            "at font scale 1.0 the caption room is unchanged",
            44f,
            actorCaptionRoom(1.0f).value,
            0.001f
        )
        assertEquals(
            "at font scale 1.3 the caption room grows with the text lines",
            44f * 1.3f,
            actorCaptionRoom(1.3f).value,
            0.001f
        )
        val tv = flat(tvActorPath)
        assertTrue(
            "the TV landing uses the scaled caption room",
            tv.contains("(KBFocusRowInset + actorCaptionRoom(density.fontScale)).toPx()")
        )
        assertTrue(
            "the TV skeleton takes landscape tile dimensions when that mode is on",
            tv.contains("val skeletonLandscape = rememberGlobalLandscape()") &&
                tv.contains("landscapeTileWidth(posterSize.width)") &&
                tv.contains("landscapeTileHeight(posterSize.width)") &&
                tv.contains("posterWidth = skeletonTileWidth") &&
                tv.contains("posterHeight = skeletonTileHeight")
        )
    }

    @Test
    fun `long name and meta have a focusable header read stop on both surfaces`() {
        val tv = flat(tvActorPath)
        assertTrue(
            "TV header is focusable and speaks its full merged announcement",
            tv.contains(".focusable()") &&
                tv.contains("clearAndSetSemantics { contentDescription = headerAnnouncement heading() }") &&
                tv.contains("p.name.takeIf { it.isNotBlank() }") &&
                tv.contains("p.metaLine().takeIf { it.isNotBlank() }")
        )
        val phone = flat(phoneActorPath)
        assertTrue(
            "phone header is a focusable stop carrying the full name, meta and Known-for",
            phone.contains(".focusable()") &&
                phone.contains("clearAndSetSemantics { contentDescription = headerAnnouncement heading() }") &&
                phone.contains("val headerAnnouncement = listOfNotNull(") &&
                phone.contains("meta.takeIf { it.isNotBlank() }")
        )
    }

    @Test
    fun `in-page sort is wired on both surfaces with focus preservation and session state`() {
        val vm = flat(vmPath)
        assertTrue(
            "the session sort is per profile and defaults to today's order",
            vm.contains("internal object ActorFilmographySortSession") &&
                vm.contains("byProfile[profileId ?: \"guest\"] ?: ActorFilmographySort.DEFAULT") &&
                vm.contains("fun actorSortedFilmography(")
        )
        val tv = flat(tvActorPath)
        assertTrue(
            "TV applies the sort to the collapsed cast and merged crew lists",
            tv.contains("actorSortedFilmography(viewModel.sortedCredits(p), filmographySort)") &&
                tv.contains("actorSortedFilmography(viewModel.sortedCrewCredits(p), filmographySort)")
        )
        assertTrue(
            "TV renders a sort row and restores focus to the previously focused title",
            tv.contains("private fun ActorSortRow(") &&
                tv.contains("pendingSortFocusItemId = sortFocusReturn") &&
                tv.contains("onSortFocusLanded = { sortFocusReturn = null }") &&
                tv.contains("onCreditFocused = { lastFocusedCreditId = it }") &&
                tv.contains("val index = credits.indexOfFirst { viewModel.creditItemId(it) == key }")
        )
        assertTrue(
            "sort labels reuse existing localized strings (Batch F adds zero strings)",
            tv.contains("R.string.player_default") &&
                tv.contains("R.string.collection_sort_release") &&
                tv.contains("R.string.collection_sort_title")
        )
        val phone = flat(phoneActorPath)
        assertTrue(
            "phone applies the same memoized sort to both lists off-main and renders the touch sort row",
            phone.contains("castSortMemo.sorted(viewModel.sortedCredits(person), filmographySort)") &&
                phone.contains("crewSortMemo.sorted(viewModel.sortedCrewCredits(person), filmographySort)") &&
                phone.contains("withContext(Dispatchers.Default)") &&
                phone.contains("private fun MobileActorSortRow(") &&
                phone.contains("TouchChoiceChip(")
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
