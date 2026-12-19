package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pinned-rail fixes, pinned where a JVM test can see them (spec 2026-12-10,
 * F1-F6).
 *
 * The rules are unit-tested in PinnedRailGuardTest, PinnedRailIdentityTest and
 * PinnedRailSyncAdoptionTest. What is left is the wiring: the one shared guard
 * every reconcile caller goes through, the held rail published before the
 * network, the loader's re-run triggers and fan-out, the merge receiving every
 * pin, and the diagnostic block a paste is read from.
 */
class PinnedRailWiringContractTest {

    private val loader: String by lazy { read(LOADER) }
    private val rails: String by lazy { read(RAILS) }
    private val sync: String by lazy { read(SYNC) }
    private val diagnostics: String by lazy { read(DIAGNOSTICS) }
    private val bingecat: String by lazy { read(BINGECAT) }
    private val trace: String by lazy { read(TRACE) }

    // ── F1: one guarded prune ──────────────────────────────────────────────

    @Test
    fun `every reconcile caller goes through the one guarded decision`() {
        assertTrue(
            "the store's reconcile applies the collapse guard itself",
            rails.contains("guardPinnedRailPrune(")
        )
        assertTrue(
            "and only an answer the guard allowed reaches the identity decision",
            rails.contains("if (verdict.allow) allowed[source] = rows")
        )
        assertTrue(
            "the guard's state is kept for the next launch, so two reads two launches apart still add up",
            rails.contains("PinnedRailStateStore.putGuardStates(context, touched)")
        )
    }

    @Test
    fun `a prune names what it removed, and the holds go with it`() {
        assertTrue(
            "the removed pins are recorded before the smaller set is published",
            rails.contains("pinnedReconcileLine(current, decision, live, guards)")
        )
        assertTrue(
            "a hold is a promise about a pin, so a pruned pin's hold goes too",
            rails.contains("PinnedRailHoldStore.drop(context, decision.removed.map { it.key })")
        )
        assertTrue(
            "the prune is also what the summary line counts",
            rails.contains("pruned = decision.removed.size")
        )
    }

    @Test
    fun `a filtered-to-empty answer is unanswered, not an empty account`() {
        assertTrue(
            "the launch reconcile drops ref-less rows and keeps the source unanswered when nothing survives",
            // Since spec 2026-12-11 (F5) the leg answers with a map, so the
            // unanswered case is a null return rather than an omitted key.
            read(RECONCILE).contains("if (rows.isEmpty() && raw.isNotEmpty()) return null")
        )
        assertTrue(
            "and so does the Library's own prune map",
            read(VIEW_MODEL).contains("if (liveRows.isNotEmpty() || bingecatSnapshot.lists.isEmpty())")
        )
    }

    // ── F2: ref or nothing ────────────────────────────────────────────────

    @Test
    fun `a bingecat pin carries the ref, and a positional one is never re-pointed by index`() {
        assertTrue(
            "the pin builder refuses a BingeCat row with no ref",
            read(RULES).contains("list.source == LibrarySource.BINGECAT_LIST && list.remoteId.isNullOrBlank()")
        )
        assertTrue(
            "the live spelling is the ref alone",
            read(RULES).contains("spellings = if (ref.isEmpty()) emptySet() else setOf(ref)")
        )
        assertTrue(
            "the reconcile asks whether a pinpoint is positional before it prunes",
            read(PINNED_RULES).contains("isPositionalBingeCatPin(")
        )
        assertTrue(
            "and resolves it only by a unique name match",
            read(PINNED_RULES).contains("val named = rows.filter { row ->")
        )
    }

    // ── F3/F4: the loader ─────────────────────────────────────────────────

    @Test
    fun `a held rail is published before the network is asked`() {
        val heldAt = loader.indexOf("heldState.rails.forEach")
        val networkAt = loader.indexOf("val visible = pins.filterNot")
        assertTrue("the held pass exists", heldAt >= 0)
        assertTrue("and it runs before any pin is read", networkAt > heldAt)
        assertTrue(
            "the hold is written only from a non-empty loaded rail",
            read(HOLD_STORE).contains("if (cards.isEmpty()) return")
        )
    }

    @Test
    fun `the loader re-runs on every fact a rail depends on`() {
        assertTrue(
            "the feed is read as Compose state",
            loader.contains("PinnedRailFeed.revision.collectAsState()")
        )
        assertTrue(
            "and it is one of the produceState keys beside the pins, the arrangement and the mapping",
            loader.contains("produceState(") &&
                loader.contains("revision,") &&
                loader.contains("mappedId")
        )
        assertTrue(
            "the facts that bump it are the ones the loader cannot see",
            bingecat.contains("PinnedRailFeed.bump()")
        )
    }

    @Test
    fun `a hidden pin is not loaded, and the fan-out is bounded`() {
        assertTrue(
            "hidden pins never reach a read",
            loader.contains("val visible = pins.filterNot { it.key in hidden }")
        )
        assertTrue(
            "one slow list cannot hold the rest off the screen",
            loader.contains("Semaphore(RAIL_FANOUT)") && loader.contains("private const val RAIL_FANOUT = 3")
        )
        assertTrue(
            "each landed rail is published, not saved for the end",
            loader.contains("onProgress(snapshot())")
        )
    }

    @Test
    fun `held rows still pass the kids ceiling and the digital filter`() {
        assertTrue(
            "the held pass runs the same two filters as the fresh one",
            loader.contains("internal suspend fun filtered(") &&
                loader.contains("tmdb.kidsFilterMetas(") &&
                loader.contains("filterByHomeAvailabilityById(")
        )
        assertTrue(
            "and both the held-first and held-after-failure paths use it",
            loader.contains("val items = filtered(metas, tmdb)")
        )
    }

    @Test
    fun `home publishes every pin to the merge, not only the loaded rails`() {
        listOf(HOME_TV, HOME_MOBILE).forEach { path ->
            val body = read(path)
            assertTrue(
                "$path hands the merge every pin, so a loading or held rail keeps its slot",
                body.contains("libraryPins = pinnedLibraryPins")
            )
            assertTrue(
                "$path tells the loader which pins the arrangement hides",
                body.contains("rememberLibraryHomeRailsState(") &&
                    body.contains("hidden = libraryHiddenKeys")
            )
        }
    }

    // ── F6: diagnostics ───────────────────────────────────────────────────

    @Test
    fun `the diagnostics block names every pin's outcome`() {
        assertTrue(
            "a protected block, so the clipboard trim cannot take it",
            diagnostics.contains("report.begin(\"pinned-rails\", protected = true)")
        )
        assertTrue(
            "one summary line and one line per pin",
            trace.contains("pinned-rails: profile=") && trace.contains("pinned-rail: source=")
        )
        assertTrue(
            "the last prune and the last adopted shrink outlive the process",
            diagnostics.contains("PinnedRailStateStore") &&
                rails.contains("PinnedRailStateStore.recordReconcile(") &&
                sync.contains("PinnedRailStateStore.recordSync(")
        )
    }

    @Test
    fun `a row read's outcome is counted on every exit`() {
        for (outcome in listOf("notReady", "cache", "backoff", "truncated", "network")) {
            assertTrue(
                "the $outcome exit is counted, so listRows=0 means nobody asked",
                bingecat.contains("done(\"$outcome\"")
            )
        }
        assertTrue(
            "and the legs are split by outcome",
            read(LEG_METER).contains("LIST_ROWS_CACHE") &&
                read(LEG_METER).contains("LIST_ROWS_BACKOFF") &&
                read(LEG_METER).contains("LIST_ROWS_NOT_READY")
        )
    }

    // ── F5: sync adoption ─────────────────────────────────────────────────

    @Test
    fun `a stamped shrink is held for one pull`() {
        assertTrue(
            "the applier goes through the holding rule",
            sync.contains("adoptStampedPins(")
        )
        assertTrue(
            "with the removals a previous pull held",
            sync.contains("pendingSyncRemovals(context, profileId)")
        )
        assertTrue(
            "and the result replaces the held set",
            sync.contains("putPendingSyncRemovals(")
        )
        assertTrue(
            "a blob whose entries all failed to parse is not an empty pin set",
            sync.contains("parsed.pins.isEmpty() && railEntries > 0 && parsed.dropped > 0")
        )
        assertFalse(
            "the old whole-replace for a stamped blob is gone",
            sync.contains("} else {\n            rails\n        }")
        )
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/$path")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $path")
    }

    private companion object {
        const val BASE = "com/kennyb1201/kbstream"
        const val LOADER = "$BASE/ui/home/LibraryHomeRailLoader.kt"
        const val HOME_TV = "$BASE/ui/home/HomeScreen.kt"
        const val HOME_MOBILE = "$BASE/ui/mobile/HomeScreenMobile.kt"
        const val RAILS = "$BASE/data/library/LibraryHomeRails.kt"
        const val RULES = "$BASE/data/library/LibraryHomeRailRules.kt"
        const val PINNED_RULES = "$BASE/data/library/PinnedRailRules.kt"
        const val HOLD_STORE = "$BASE/data/library/PinnedRailHoldStore.kt"
        const val RECONCILE = "$BASE/data/library/LibraryHomeRailReconcile.kt"
        const val VIEW_MODEL = "$BASE/ui/library/LibraryViewModel.kt"
        const val SYNC = "$BASE/data/sync/SyncPrefsPayload.kt"
        const val DIAGNOSTICS = "$BASE/data/reporting/Diagnostics.kt"
        const val TRACE = "$BASE/data/reporting/PinnedRailTrace.kt"
        const val BINGECAT = "$BASE/data/bingecat/BingeCatRepository.kt"
        const val LEG_METER = "$BASE/data/bingecat/BingeCatLegMeter.kt"
    }
}
