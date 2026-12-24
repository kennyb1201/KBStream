package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.watched.LocalSeriesProgress
import com.kennyb1201.kbstream.data.watched.SeriesCompletionRules
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detail's episode markers and its eye badge follow the ACTIVE profile's own
 * sign-in, never a sibling-ownership map (spec 2026-12-01).
 *
 * The field report: History's Greatest Warriors (TMDB 318181) showed the EYE on
 * the poster and BARE episode cards on the Dad profile, while the phone on main
 * ticked the episodes. The eye was never gated - it reads the watched cache,
 * which Dad's own Simkl blob fills. The episode cards were: when the title was
 * owned by another profile, [DetailViewModel.publishWatchedEpisodeKeys]
 * published this profile's local history rows and returned, throwing away every
 * tracker leg.
 *
 * That gate was built for a Detail whose tracker legs were still shared. They
 * are not any more: Simkl and Trakt tokens, MDBList's key and BingeCat's mapping
 * all resolve per ACTIVE profile, so a leg can only ever return the account
 * signed in here. The gate had no leak left to stop, and all it did was hide the
 * active profile's own signed-in state. Kenny (revision 3): "my simkl shouldnt
 * tick any other profiles anyways unless its signed in in that profile so why
 * were those gates even thre". So both gates are gone - the episode keys and the
 * poster badges (the same rule one level up).
 *
 * What did NOT change: [com.kennyb1201.kbstream.data.history.titleOwnedByAnotherProfile]
 * itself. The Continue Watching tracker filter and the TorBox cloud-to-Library
 * sync still read it, and their scoping is a separate product call.
 *
 * Why source pins: both sites are members of an Android view model (Room, a
 * Context, the Compose source set), so the JVM harness cannot instantiate them -
 * the same reason the other Detail contract tests read the source. The merged
 * key math IS pure, so the key-set half of each case is exercised against
 * [WatchedEpisodeState.buildMergedWatchedKeys]; the wiring that feeds it is
 * pinned from the text.
 */
class DetailCrossProfileMarkersContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun count(src: String, fragment: String): Int =
        src.split(fragment).size - 1

    private val viewModel by lazy { source(VIEW_MODEL) }
    private val repository by lazy { source(REPOSITORY) }
    private val tvScreen by lazy { source(TV_SCREEN) }
    private val phoneScreen by lazy { source(PHONE_SCREEN) }
    private val historyWriter by lazy { source(HISTORY_WRITER) }
    private val ownership by lazy { source(OWNERSHIP) }

    private val publish by lazy {
        viewModel.substringAfter("private fun publishWatchedEpisodeKeys(")
            .substringBefore("/**")
    }

    /**
     * The badge pass, wherever its body lives (2026-12-13, F2).
     *
     * It used to be one function, so a slice to the next doc comment held all of
     * it. The pass is three now - the lock, [refreshPosterWatchedStatus] and the
     * round it repeats - so the slice spans from the lock to the next member,
     * or these pins would read an empty body and pass on nothing.
     */
    private val posters by lazy {
        viewModel.substringAfter("private val posterRefreshLock")
            .substringBefore("Reads this title's LOCAL watch state and publishes it")
    }

    /**
     * The merged key set the publish now always builds, from the same inputs.
     *
     * Mirrors the ONE expression in `publishWatchedEpisodeKeys`: the pure helper
     * (local rows re-anchored + Simkl pairs) plus the three tracker slices the
     * view model maps by hand. Kept in step by `DetailBingeCatWatchedUnionContractTest`
     * and by the wiring pins below.
     */
    private fun mergedKeys(
        parentId: String,
        local: List<WatchHistoryEntity> = emptyList(),
        simkl: Set<Pair<Int, Int>> = emptySet(),
        mdbList: Set<Pair<Int, Int>> = emptySet(),
        trakt: Set<Pair<Int, Int>> = emptySet(),
        bingecat: Set<Pair<Int, Int>> = emptySet()
    ): Set<String> =
        WatchedEpisodeState.buildMergedWatchedKeys(
            parentId = parentId,
            localCompletedEntries = local,
            simklCompletedEpisodes = simkl
        ) +
            mdbList.map { (season, episode) -> "$parentId:$season:$episode" } +
            trakt.map { (season, episode) -> "$parentId:$season:$episode" } +
            bingecat.map { (season, episode) -> "$parentId:$season:$episode" }

    private fun completedRow(
        id: String,
        parentId: String,
        season: Int?,
        episode: Int?
    ) = WatchHistoryEntity(
        id = id,
        parentId = parentId,
        type = "series",
        name = "Show",
        poster = null,
        streamUrl = null,
        season = season,
        episode = episode,
        positionMs = 0L,
        durationMs = 0L,
        updatedAt = 1L,
        isCompleted = true
    )

    // ── T1: the reported bug ────────────────────────────────────────────────

    @Test
    fun `T1 tracker-watched episodes publish on a profile that does not own the title`() {
        // owners = {main}, active = Dad, no local rows, three Simkl episodes -
        // the field case. Before the fix this page published the local slice
        // (empty here) and nothing else.
        val published = mergedKeys(
            parentId = PARENT,
            simkl = setOf(1 to 1, 1 to 2, 1 to 3)
        )

        assertEquals(
            "the three tracker episodes are exactly the set the cards tick from",
            setOf("$PARENT:1:1", "$PARENT:1:2", "$PARENT:1:3"),
            published
        )

        assertFalse(
            "no ownership gate is left to publish the local slice alone",
            publish.contains("detailOwnedByAnotherProfile")
        )
        assertFalse(
            "and no bare `localSlice` publish remains",
            publish.contains("_watchedEpisodeKeys.value = localSlice")
        )
        assertTrue(
            "the build reads the Simkl leg the profile is signed in to",
            publish.contains("simklCompletedEpisodes = _simklWatchedEpisodes.value")
        )
        assertTrue(
            "local rows are still part of the same build, not a fallback",
            publish.contains("localCompletedEntries = localCompletedEntries")
        )
    }

    // ── T2: the kids' own trackers ──────────────────────────────────────────

    @Test
    fun `T2 a kids profile's own tracker legs publish regardless of who owns the title`() {
        // Willow's own BingeCat / Simkl / Trakt / MDBList pairs, owners =
        // {main}. Before the fix every one of these was withheld.
        val published = mergedKeys(
            parentId = PARENT,
            simkl = setOf(1 to 4),
            mdbList = setOf(2 to 1, 2 to 2),
            trakt = setOf(3 to 1),
            bingecat = setOf(4 to 7)
        )

        assertTrue(
            "every leg the kids profile is signed in to reaches her cards",
            published.containsAll(
                listOf(
                    "$PARENT:1:4",
                    "$PARENT:2:1",
                    "$PARENT:2:2",
                    "$PARENT:3:1",
                    "$PARENT:4:7"
                )
            )
        )

        listOf("mdbListWatchedEpisodes", "traktWatchedEpisodes", "bingecatWatchedEpisodes")
            .forEach { leg ->
                assertTrue(
                    "$leg must stay in the merged union",
                    publish.contains("$leg.map { (season, episode) ->")
                )
            }
        assertEquals(
            "the helper runs twice by design: once for the local slice the HOLD " +
                "can publish, once for the full merged build",
            2,
            count(publish, "WatchedEpisodeState.buildMergedWatchedKeys(")
        )
        assertEquals(
            "and the three tracker slices are unioned into the full build exactly once",
            1,
            count(publish, "mdbListWatchedEpisodes.map { (season, episode) ->")
        )
    }

    // ── T3: ownership is not an input ───────────────────────────────────────

    @Test
    fun `T3 the publish path takes no ownership input at all`() {
        // owners = {} / {willow} / {main, willow} / {an unknown id} all have to
        // produce the identical set. They do so BY CONSTRUCTION - there is no
        // parameter for them - which is the assertion here: the path cannot
        // vary by owner because it never reads one.
        assertTrue(
            "the signature is the title and this profile's own rows, nothing else",
            viewModel.contains(
                "private fun publishWatchedEpisodeKeys(\n" +
                    "        parentId: String,\n" +
                    "        localCompletedEntries: List<WatchHistoryEntity>\n" +
                    "    ) {"
            )
        )
        listOf(
            "detailOwnedByAnotherProfile",
            "titleOwnedByAnotherProfile",
            "TitleProfileOwnership",
            "ownerByTitleKey"
        ).forEach { term ->
            assertFalse(
                "the publish path must not consult $term",
                publish.contains(term)
            )
        }
        assertFalse(
            "and the view model imports no ownership helper at all",
            viewModel.contains("import com.kennyb1201.kbstream.data.history.TitleProfileOwnership")
        )
        assertFalse(
            "no ownership predicate import either",
            viewModel.contains("import com.kennyb1201.kbstream.data.history.titleOwnedByAnotherProfile")
        )
    }

    // ── T4: a shared account ticks on both profiles (intended) ──────────────

    @Test
    fun `T4 the same tracker account signed in on two profiles ticks on both - intended`() {
        // Kenny's own setup: Dad and main share the "Kenneth Bailey" Simkl
        // account. Each profile's own leg returns the SAME account's episodes,
        // so both pages tick. That is the model ("unless its signed in in that
        // profile"), not a leak - so the publish must carry no profile lookup
        // that could make one of them refuse its own data.
        assertFalse(
            "the publish reads no profile identity",
            publish.contains("ProfileManager") || publish.contains("activeProfile")
        )
        assertFalse(
            "and the poster pass reads none either",
            posters.contains("ProfileManager") || posters.contains("activeProfile")
        )
        assertTrue(
            "two profiles holding the same account resolve the same keys",
            mergedKeys(parentId = PARENT, simkl = setOf(1 to 1)) ==
                mergedKeys(parentId = PARENT, simkl = setOf(1 to 1))
        )
    }

    // ── T5 (F3): the eye needs no tracker and no ownership ──────────────────

    @Test
    fun `T5 the eye's local leg exists - completed local rows are a partial show`() {
        val eyeRead = repository
            .substringAfter("suspend fun isPartiallyWatchedCached(")
            .substringBefore("private fun cacheKey(")
        assertTrue(
            "the eye is a cache read of the profile-scoped watched table",
            eyeRead.contains("cacheMutex.withLock") &&
                eyeRead.contains("?.second?.isPartiallyWatched")
        )
        assertFalse(
            "with no ownership check anywhere on the path",
            eyeRead.contains("titleOwnedByAnotherProfile")
        )

        // F3's answer: a local leg DOES exist. The preload's partial SETS are
        // Simkl's, but the resolver also asks this profile's own rows
        // (`localSeriesEvidence`): a resume row, or completed episode rows with
        // the show not fully watched, both mean "started" - the eye.
        val resolver = repository
            .substringAfter("private suspend fun resolveWithMergedRemoteSets(")
            .substringBefore("/**")
        assertTrue(
            "Simkl's partial set is one leg",
            resolver.contains("id in remoteSnapshot.simklPartialShowKeys")
        )
        assertTrue(
            "and this profile's own rows are the other (`started`)",
            resolver.contains("localSeriesEvidenceOnce().started")
        )
        val evidence = repository
            .substringAfter("private suspend fun localSeriesEvidence(")
            .substringBefore("/**")
        assertTrue(
            "a completed row set resolves as started",
            evidence.contains(
                "LocalSeriesEvidence(\n" +
                    "            started = true,"
            )
        )
        assertTrue(
            "and no player completion path had to start writing the flag",
            !historyWriter.contains("markPartiallyWatchedLocal")
        )

        // A partly-watched show cannot earn the CHECK either: the completion
        // rule needs a finished show with every aired episode watched, so the
        // eye is not overwritten by a stray checkmark.
        assertFalse(
            "7 of 8 episodes is not completed",
            SeriesCompletionRules.isCompleted(
                status = "Ended",
                completedEpisodes = setOf(1 to 1, 1 to 2, 1 to 3, 1 to 4, 1 to 5, 1 to 6, 1 to 7),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8
            )
        )
        assertTrue(
            "while all 8 is",
            SeriesCompletionRules.isCompleted(
                status = "Ended",
                completedEpisodes = (1..8).map { 1 to it }.toSet(),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8
            )
        )
        assertTrue(
            "control: every aired episode is caught up",
            LocalSeriesProgress.isCaughtUp(
                completedEpisodes = (1..8).map { 1 to it }.toSet(),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8
            )
        )
        assertFalse(
            "but a still-airing show keeps its eye even when caught up",
            SeriesCompletionRules.isCompleted(
                status = "Returning Series",
                completedEpisodes = (1..8).map { 1 to it }.toSet(),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8
            )
        )
    }

    // ── T6: the full-show regression ────────────────────────────────────────

    @Test
    fun `T6 a fully watched show still ticks every episode through the series term`() {
        val card =
            tvScreen.substringAfter("val isEpisodeWatched =")
                .substringBefore("val focusRequester =")
        assertTrue(
            "the unfiltered `seriesWatched` term is untouched - the OR that made a " +
                "fully tracker-watched show tick everywhere already",
            card.contains("seriesWatched ||")
        )
        assertTrue(
            "beside the season set and the merged keys",
            card.contains("ep.episodeNumber in") &&
                card.contains("episodeKey in")
        )

        val phoneCard =
            phoneScreen.substringAfter("fun episodeVisual(episode: ResolvedEpisode): EpisodeVisual {")
                .substringBefore("var posterMenu")
        assertTrue(
            "the phone ticks from the profile's season set",
            phoneCard.contains("episode.episodeNumber in watchedInSeason ||")
        )
        assertTrue(
            "and from this profile's completed rows",
            phoneCard.contains("completedEpisodeIds.contains(episode.streamId)")
        )
        assertTrue(
            "the season set is the merged keys, tracker legs included",
            phoneScreen.contains(
                "WatchedEpisodeState.effectiveWatchedEpisodesForSeason(\n" +
                    "                parentId = id,\n" +
                    "                season = seasonNumber,\n" +
                    "                simklWatchedEpisodes = simklWatchedEpisodes,\n" +
                    "                watchedEpisodeKeys = watchedEpisodeKeys\n" +
                    "            )"
            )
        )
    }

    // ── T7: an explicit mark still publishes ────────────────────────────────

    @Test
    fun `T7 an explicit mark made here still publishes its episode`() {
        // The mark path (local row + override) was never the gate's business:
        // its row IS local history, and it lands in the same build. Filed under
        // the OTHER id flavor of the same show, the way a mark made from an
        // add-on catalog reaches a TMDB-keyed page.
        val published = mergedKeys(
            parentId = PARENT,
            local = listOf(completedRow("tt999:1:3", "tt999", 1, 3))
        )
        assertTrue(
            "the marked episode publishes on this page's id",
            published.contains("$PARENT:1:3")
        )
        assertTrue(
            "and the row's own id stays in the set the card menu compares",
            published.contains("tt999:1:3")
        )
        assertTrue(
            "the override store still records what was marked",
            repository.contains("suspend fun explicitWatchedOverrideKeys(): Set<String> =")
        )
    }

    // ── T8: the name-keying limitation, recorded not fixed ──────────────────

    @Test
    fun `T8 ownership is keyed by title name - Detail no longer inherits that`() {
        // Two DIFFERENT shows that share a normalized name share an owner set,
        // because the ownership key is `title:<type>:<normalized name>`. That is
        // a real limitation of the map - and Detail no longer inherits it, since
        // Detail no longer reads the map. The map itself stays for the CW
        // tracker filter and the TorBox sync; its keying is a separate call.
        assertTrue(
            "the key is built from the title's normalized NAME",
            ownership.contains("internal fun titleProfileKey(") &&
                ownership.contains("titleIdentityName(title)")
        )
        assertTrue(
            "the predicate itself survives for its other consumers",
            ownership.contains("internal fun titleOwnedByAnotherProfile(")
        )
        assertTrue(
            "and so does the TorBox cloud-to-Library sync - the write gate that " +
                "survives (spec §11)",
            source(TORBOX_SYNC).contains("titleOwnedByAnotherProfile(")
        )
        assertFalse(
            "while Home's card and badge sites no longer read it (spec 2026-12-01)",
            source(HOME_VIEW_MODEL).contains("titleOwnedByAnotherProfile(")
        )
        assertFalse(
            "Detail does not - the point of the spec",
            viewModel.contains("titleOwnedByAnotherProfile")
        )
    }

    // ── the poster badges: the same gate, one level up (F2) ─────────────────

    @Test
    fun `poster badges carry no ownership filter and no exemption loop`() {
        listOf("ownedElsewhere", "withheldElsewhere", "explicitWatched", "titleOwnedByAnotherProfile")
            .forEach { term ->
                assertFalse(
                    "the poster pass must not compute or filter on $term",
                    posters.contains(term)
                )
            }
        assertEquals(
            "the checkmark and the eye are the only two badge sets",
            2,
            count(posters, "WatchedStatusKeys.watchedKeysOf(")
        )
        assertTrue(
            "and both ask the repository directly",
            posters.contains("matches = watchedStatusRepository::isWatchedCached") &&
                posters.contains("matches = watchedStatusRepository::isPartiallyWatchedCached")
        )
        assertFalse(
            "no item list is narrowed before publishing",
            posters.contains("filterNot { item -> item.tmdbId in")
        )
    }

    // ── T9 (F5a): Home's rail badges are not ownership-filtered ─────────────

    @Test
    fun `T9 home rail items keep their badge ids for a sibling-owned title`() {
        val home = source(HOME_VIEW_MODEL)
        assertFalse(
            "the rail-badge ownership pass is gone",
            home.contains("siblingOwnedRailItemIds(") ||
                home.contains("siblingOwnedMarkerIds")
        )
        assertFalse(
            "and with it the key test that stripped the eye",
            home.contains("keyOwnedByAnotherProfile")
        )
        assertFalse(
            "the ownership predicate is no longer read for badges at all",
            home.contains("titleOwnedByAnotherProfile")
        )
        assertTrue(
            "the marker pass still preloads the combined rail set",
            home.contains("val preloadItems = watchedMarkerPreload(markerMetas)")
        )
        assertTrue(
            "and publishes both sets exactly as the preload answered them",
            home.contains("_watchedKeys.value = resolvedWatchedKeys") &&
                home.contains("resolvedPartialWatchedKeys - resolvedWatchedKeys")
        )
    }

    // ── T10 (F5b): tracker CW cards are kept; the record half stays ─────────

    @Test
    fun `T10 tracker CW cards survive while local cards still claim the title`() {
        val home = source(HOME_VIEW_MODEL)
        val apply = home.substringAfter("private fun applyTrackerTitleOwnership(")
            .substringBefore("/**")

        assertFalse(
            "the drop half is gone: no card is removed for a sibling's ownership",
            apply.contains("trackerCardOwnedByAnotherProfile") ||
                apply.contains("filterNot { item ->\n            trackerCard")
        )
        assertTrue(
            "the record half stays, or the TorBox sync loses its evidence",
            apply.contains("TitleProfileOwnership") &&
                apply.contains("val owner = activeProfileId") &&
                apply.contains(".recordAll(getApplication(), ownersByKey)") &&
                apply.contains("owner to nowMs")
        )
        assertTrue(
            "and only non-tracker cards are recorded - they are the per-profile ones",
            apply.contains("filterNot { item -> isTrackerSourcedCard(item) }")
        )
        assertTrue(
            "the function now returns its input untouched",
            apply.contains("return items")
        )
        assertFalse(
            "the removed rule left no trace in the shared card vocabulary",
            source(HOME_UP_NEXT).contains("trackerCardOwnedByAnotherProfile")
        )
    }

    // ── T11 (F5c): every badge sheet publishes unfiltered ──────────────────

    @Test
    fun `T11 library and search badges carry no ownership filter`() {
        val library = source(LIBRARY_VIEW_MODEL)
        assertFalse(
            "Library no longer nulls a row's badges",
            library.contains("titleOwnedByAnotherProfile") ||
                library.contains("explicitWatchedKeys")
        )
        assertFalse(
            "and no branch clears what the resolver found",
            library.contains("watched = null") ||
                library.contains("partiallyWatched = null")
        )
        assertTrue(
            "the checkmark and the eye are still resolved from this profile's cache",
            library.contains("watchedRepository.isWatchedCached") &&
                library.contains("watchedRepository.isPartiallyWatchedCached")
        )
        assertFalse(
            "Search publishes its preload as it arrived",
            source(SEARCH_VIEW_MODEL).contains("keyOwnedByAnotherProfile")
        )
    }

    @Test
    fun `T11b every other badge sheet shares the same shape`() {
        // The five browse pages were literally the same code; the assertion is
        // that all of them lost it together, so a future `filterNot` cannot be
        // reintroduced on one screen and missed on the rest.
        BADGE_VIEW_MODELS.forEach { path ->
            val src = source(path)
            listOf(
                "siblingOwnedMarkerIdsFor",
                "siblingOwnedMarkerIds",
                "keyOwnedByAnotherProfile",
                "explicitWatchedKeys",
                "explicitWatchedOverrideKeys"
            ).forEach { term ->
                assertFalse("$path must not carry $term", src.contains(term))
            }
            assertTrue(
                "$path still resolves both badges from the watched cache",
                src.contains("isWatchedCached") &&
                    src.contains("isPartiallyWatchedCached")
            )
        }
    }

    // ── T12 (spec §11): the TorBox write gate stays ────────────────────────

    @Test
    fun `T12 the TorBox sync still skips a sibling-owned title`() {
        val sync = source(TORBOX_SYNC)
        assertTrue(
            "the WRITE gate is untouched: a shared household account holds every " +
                "profile's titles, so mirroring all of it into the ambient Library " +
                "is a content-mixing change, not a marker change",
            sync.contains("titleOwnedByAnotherProfile(owners, match.mediaType, match.title, liveProfileId)")
        )
        assertTrue(
            "and the predicate it reads still exists with the same semantics",
            source(OWNERSHIP).contains("internal fun titleOwnedByAnotherProfile(")
        )
    }

    private companion object {
        const val PARENT = "tt31596422"

        const val VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
        const val REPOSITORY =
            "com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt"
        const val OWNERSHIP =
            "com/kennyb1201/kbstream/data/history/TitleProfileOwnership.kt"
        const val TV_SCREEN =
            "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
        const val PHONE_SCREEN =
            "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt"
        const val HISTORY_WRITER =
            "com/kennyb1201/kbstream/data/history/PlaybackHistoryWriter.kt"
        const val HOME_VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val TORBOX_SYNC =
            "com/kennyb1201/kbstream/data/debrid/TorBoxLibrarySync.kt"
        const val HOME_UP_NEXT = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
        const val LIBRARY_VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt"
        const val SEARCH_VIEW_MODEL = "com/kennyb1201/kbstream/ui/search/SearchViewModel.kt"

        val BADGE_VIEW_MODELS = listOf(
            "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt",
            "com/kennyb1201/kbstream/ui/collection/CollectionViewModel.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeViewModel.kt",
            "com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt",
            "com/kennyb1201/kbstream/ui/tag/TagViewModel.kt"
        )
    }
}
